"""GitHub runner: build immutable images, upload public hooks, deploy sequentially."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tarfile
import tempfile
import time
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parent
SERVICES = ['web', 'farm-api', 'insurance-api', 'wonbank-api', 'analysis-worker']


def need(ok, code):
    if not ok:
        raise RuntimeError(code)


def run(argv, capture=False, data=None):
    result = subprocess.run(argv, input=data, stdout=subprocess.PIPE if capture else None,
                            stderr=subprocess.PIPE if capture else None)
    need(result.returncode == 0, 'COMMAND_FAILED_' + argv[0])
    return result.stdout


def aws(*argv):
    return json.loads(run(['aws', '--region', 'ap-northeast-2', *argv, '--output', 'json', '--no-cli-pager'], capture=True))


def recipe():
    h = hashlib.sha256()
    for path in sorted(ROOT.iterdir()):
        if path.is_file():
            h.update(path.name.encode() + b'\0' + path.read_bytes())
    return h.hexdigest()[:12]


def copy(source, context, relative):
    start, end = source / relative, context / relative
    need(start.exists(), 'SOURCE_DEPENDENCY_MISSING_' + relative)
    end.parent.mkdir(parents=True, exist_ok=True)
    if start.is_dir():
        shutil.copytree(start, end, ignore=shutil.ignore_patterns('.git', '*.env', '.env*', '*.pem', '*.key',
                                                               '*.p12', 'node_modules', 'build', '__pycache__'))
    else:
        shutil.copy2(start, end)


def context_for(service, source, context, commit):
    if service in ['farm-api', 'insurance-api', 'wonbank-api']:
        for item in ['gradlew', 'gradle', 'settings.gradle', 'build.gradle', 'src']:
            copy(source / service, context, item)
        if (source / service / 'ci').exists():
            copy(source / service, context, 'ci')
        wrapper = context / 'gradle/wrapper/gradle-wrapper.properties'
        value = wrapper.read_text()
        checks = {'9.9.1': 'd8a18a7a841dd5df825d35a685fad6f2d7f12ac0c280e57b67c27b4a520ba228',
                  '9.9.3': '4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b'}
        version = re.search(r'gradle-([0-9.]+)-bin', value)
        need(version and version[1] in checks, 'REVIEW_NEW_GRADLE_VERSION')
        if 'distributionSha256Sum=' in value:
            need('distributionSha256Sum=' + checks[version[1]] in value, 'GRADLE_CHECKSUM_MISMATCH')
        else:
            wrapper.write_text(value + '\ndistributionSha256Sum=' + checks[version[1]] + '\n')
        shutil.copy2(ROOT / 'Dockerfile.backend', context / 'Dockerfile')
    elif service == 'web':
        for item in ['user-web', 'admin-web', 'shared',
                     'insurance-api/src/main/resources/platform-consent',
                     'farm-api/src/main/resources/reference/search-regions.csv']:
            copy(source, context, item)
        shutil.copy2(ROOT / 'Dockerfile.web', context / 'Dockerfile')
        shutil.copy2(ROOT / 'site.conf', context / 'site.conf')
        (context / 'version.json').write_text(json.dumps({'commit': commit, 'user': '/', 'admin': '/admin/'}))
    else:
        for item in ['worker/app', 'worker/code', 'worker/examples']:
            copy(source, context, item)
        shutil.copy2(ROOT / 'Dockerfile.worker', context / 'Dockerfile')
        shutil.copy2(ROOT / 'requirements.lock', context / 'requirements.lock')
    shutil.copy2(ROOT / '.dockerignore', context / '.dockerignore')


def bundle(path, service, image, commit):
    appspec = '''version: 0.0
os: linux
hooks:
  BeforeInstall:
    - location: hook.sh
      timeout: 900
      runas: root
  ApplicationStart:
    - location: hook.sh
      timeout: 600
      runas: root
  ValidateService:
    - location: hook.sh
      timeout: 300
      runas: root
'''
    with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED) as z:
        z.writestr('appspec.yml', appspec)
        z.writestr('release.json', json.dumps({'service': service, 'image': image, 'commit': commit}))
        for name in ['hook.sh', 'hook.py']:
            info = zipfile.ZipInfo(name)
            info.create_system = 3
            info.external_attr = (0o100755 if name.endswith('.sh') else 0o100644) << 16
            z.writestr(info, (ROOT / name).read_bytes())


def wait_deployment(deployment):
    for tick in range(360):
        info = aws('deploy', 'get-deployment', '--deployment-id', deployment)['deploymentInfo']
        state = info['status']
        if tick % 6 == 0:
            print('CODEDEPLOY_STATUS:', deployment, state, flush=True)
        if state == 'Succeeded':
            return
        need(state not in ['Failed', 'Stopped'], 'CODEDEPLOY_FAILED_' + deployment)
        time.sleep(5)
    # A runner timeout is not permission to start a concurrent deployment.
    raise RuntimeError('CODEDEPLOY_WAIT_TIMEOUT_REVIEW_EXISTING_DEPLOYMENT_' + deployment)


def main():
    commit = os.environ['SOURCE_COMMIT']
    need(re.fullmatch(r'[0-9a-f]{40}', commit), 'FULL_SOURCE_SHA_REQUIRED')
    registry, bucket = os.environ['ECR_REGISTRY'], os.environ['DEPLOY_BUCKET']
    need(re.fullmatch(r'[0-9]{12}\.dkr\.ecr\.ap-northeast-2\.amazonaws.com', registry), 'INVALID_REGISTRY')
    need(re.fullmatch(r'wonday-dev-deploy-[a-f0-9]{12}', bucket), 'INVALID_BUCKET')
    run(['git', 'merge-base', '--is-ancestor', commit, 'HEAD'])
    with tempfile.TemporaryDirectory(prefix='wonday-release-') as temp:
        base = Path(temp)
        receipt = Path(os.environ['RUNNER_TEMP']) / 'wonday-release-images.json'
        phase = os.environ['DEPLOY_PHASE']
        need(phase in ['build', 'deploy'], 'UNKNOWN_PHASE')
        if phase == 'build':
            archive = base / 'source.tar'
            run(['git', 'archive', '--format=tar', '--output=' + str(archive), commit])
            source = base / 'source'
            source.mkdir()
            with tarfile.open(archive) as tar:
                tar.extractall(source, filter='data')
            password = run(['aws', 'ecr', 'get-login-password', '--region', 'ap-northeast-2'], capture=True)
            docker_config = base / 'docker-config'
            docker_config.mkdir(mode=0o700)
            os.environ['DOCKER_CONFIG'] = str(docker_config)
            run(['docker', 'login', '--username', 'AWS', '--password-stdin', registry], capture=True, data=password)
            del password
            images = {}
            tag = commit + '-' + recipe()
            for service in SERVICES:
                repository = 'wonday/' + service
                check = subprocess.run(['aws', 'ecr', 'describe-images', '--region', 'ap-northeast-2',
                                        '--repository-name', repository, '--image-ids', 'imageTag=' + tag,
                                        '--output', 'json', '--no-cli-pager'], capture_output=True)
                if check.returncode:
                    need(b'ImageNotFoundException' in check.stderr, 'ECR_IMAGE_QUERY_FAILED_' + service)
                    context = base / service
                    context.mkdir()
                    context_for(service, source, context, commit)
                    ref = registry + '/' + repository + ':' + tag
                    run(['docker', 'build', '--platform', 'linux/amd64', '--build-arg', 'SOURCE_COMMIT=' + commit,
                         '--label', 'org.opencontainers.image.revision=' + commit, '-t', ref, str(context)])
                    if service == 'web':
                        run(['docker', 'run', '--rm', '--entrypoint', 'nginx', ref, '-t'])
                    if service == 'analysis-worker':
                        run(['docker', 'run', '--rm', '--network', 'none', ref, 'python', '-m', 'worker.app', '--check'])
                    run(['docker', 'push', ref])
                result = aws('ecr', 'describe-images', '--repository-name', repository, '--image-ids', 'imageTag=' + tag)
                digest = result['imageDetails'][0]['imageDigest']
                need(re.fullmatch(r'sha256:[0-9a-f]{64}', digest), 'INVALID_DIGEST')
                images[service] = registry + '/' + repository + '@' + digest
            print('ALL_5_IMAGES_READY:', commit, flush=True)
            receipt.write_text(json.dumps({'commit': commit, 'images': images}))
            return
        record = json.loads(receipt.read_text())
        need(record['commit'] == commit and set(record['images']) == set(SERVICES), 'BUILD_RECEIPT_INVALID')
        images = record['images']
        for service, image in images.items():
            need(re.fullmatch(re.escape(registry + '/wonday/' + service + '@sha256:') + '[a-f0-9]{64}', image), 'BUILD_DIGEST_INVALID')
        run_id = os.environ['GITHUB_RUN_ID'] + '-' + os.environ['GITHUB_RUN_ATTEMPT']
        for service in SERVICES:
            revision = base / (service + '.zip')
            bundle(revision, service, images[service], commit)
            key = 'revisions/' + run_id + '/' + service + '.zip'
            response = aws('s3api', 'put-object', '--bucket', bucket, '--key', key,
                           '--body', str(revision), '--server-side-encryption', 'AES256')
            s3_location = {'bucket': bucket, 'key': key, 'bundleType': 'zip', 'version': response['VersionId']}
            deployment = aws('deploy', 'create-deployment', '--application-name', 'wonday-dev-docker',
                             '--deployment-group-name', 'wonday-dev-' + service,
                             '--description', 'GitHub ' + run_id + ' source ' + commit,
                             '--revision', json.dumps({'revisionType': 'S3', 's3Location': s3_location}))['deploymentId']
            print('CODEDEPLOY_CREATED:', service, deployment, flush=True)
            wait_deployment(deployment)
        for path in ['/', '/admin/', '/api/farm/auth/csrf', '/api/insurance/auth/csrf', '/api/wonbank/auth/csrf']:
            with urllib.request.urlopen('https://wonday.life' + path, timeout=20) as response:
                need(response.status == 200, 'HTTPS_SMOKE_FAILED')
                if path.startswith('/api/'):
                    need('json' in response.headers.get('Content-Type', '') and
                         json.loads(response.read()).get('token'), 'HTTPS_API_RESPONSE_INVALID')
        print('AWS_ALL_5_SERVICES_DEPLOYED_AND_HTTPS_CHECKED:', commit)


if __name__ == '__main__':
    main()
