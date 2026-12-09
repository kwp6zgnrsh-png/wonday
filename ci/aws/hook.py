"""CodeDeploy hook. Server env and persistent data never leave the instance."""
import fcntl
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import tempfile
import time
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parent
STATE_DIR = Path('/opt/wonday/deploy-state')
LOCK_DIR = Path('/run')
SERVICES = {'web': ('wonday-nginx', 80), 'farm-api': ('wonday-farm-api', 8081),
            'insurance-api': ('wonday-insurance-api', 8080), 'wonbank-api': ('wonday-wonbank-api', 8082),
            'analysis-worker': ('wonday-weather-worker', None)}


def need(ok, code):
    if not ok:
        raise RuntimeError(code)


def run(args, timeout=120, data=None):
    p = subprocess.run(args, input=data, capture_output=True, timeout=timeout)
    need(p.returncode == 0, 'COMMAND_FAILED_' + args[0].replace('/', '_'))
    return p.stdout


def inspect(name):
    p = subprocess.run(['docker', 'inspect', '--format',
                        '{"id":{{json .Id}},"image":{{json .Image}},"running":{{json .State.Running}}}', name],
                       capture_output=True, timeout=20)
    return json.loads(p.stdout) if p.returncode == 0 else None


def request(url):
    with urllib.request.build_opener(urllib.request.ProxyHandler({})).open(url, timeout=5) as r:
        return r.status, r.read(1000000), r.headers.get('Content-Type', '')


def healthy(service, name, commit, tries=90):
    for _ in range(tries):
        info = inspect(name)
        if not info or not info['running']:
            return False
        try:
            if service == 'analysis-worker':
                # Passive queue inspection never consumes or publishes production messages.
                probe = b"import os,pika\nc=pika.BlockingConnection(pika.ConnectionParameters(host=os.environ['RABBITMQ_HOST'],virtual_host='/',credentials=pika.PlainCredentials('wonday',os.environ['RABBITMQ_PASSWORD']),socket_timeout=5,stack_timeout=10))\nq=c.channel().queue_declare(queue='wonday.weather.assessment.request.v1',passive=True)\nassert q.method.consumer_count>=1\nc.close()\n"
                log = subprocess.run(['docker', 'logs', '--tail', '80', name], capture_output=True, timeout=10)
                if b'Weather scoring worker ready;' in log.stdout + log.stderr:
                    p = subprocess.run(['docker', 'exec', '-i', name, 'python', '-'], input=probe, capture_output=True, timeout=20)
                    if p.returncode == 0:
                        return True
            elif service == 'web':
                status, raw, _ = request('http://127.0.0.1/__wonday/version.json')
                if status == 200 and json.loads(raw)['commit'] == commit:
                    a = request('http://127.0.0.1/')[0]
                    b = request('http://127.0.0.1/admin/')[0]
                    if a == b == 200:
                        return True
            else:
                status, raw, content = request('http://127.0.0.1:' + str(SERVICES[service][1]) + '/api/auth/csrf')
                if status == 200 and 'json' in content and json.loads(raw).get('token'):
                    return True
        except (OSError, ValueError, http.client.HTTPException, subprocess.TimeoutExpired):
            pass
        time.sleep(2)
    return False


def options(service, name, image):
    common = ['docker', 'run', '-d', '--name', name, '--restart', 'unless-stopped',
              '--security-opt', 'no-new-privileges:true', '--log-opt', 'max-size=10m', '--log-opt', 'max-file=3']
    if service == 'web':
        return common + ['--memory', '128m', '--read-only', '--tmpfs', '/var/cache/nginx:rw,noexec,nosuid,size=32m',
                         '--tmpfs', '/var/run:rw,noexec,nosuid,size=1m', '-p', '80:80',
                         '--entrypoint', 'nginx', image, '-g', 'daemon off;']
    base = Path('/opt/wonday') / service
    env = base / 'app.env'
    st = env.lstat()
    need(stat.S_ISREG(st.st_mode) and st.st_uid == 0 and stat.S_IMODE(st.st_mode) == 0o600, 'ENV_PERMISSIONS_INVALID')
    if service == 'analysis-worker':
        return common + ['--memory', '512m', '--memory-swap', '512m', '--cpus', '1', '--cap-drop', 'ALL',
                         '--pids-limit', '128', '--read-only', '--tmpfs', '/tmp:rw,noexec,nosuid,size=32m',
                         '--network', 'container:wonday-rabbitmq', '--env-file', str(env),
                         '--mount', 'type=bind,src=' + str(base / 'state') + ',dst=/state', image]
    port = str(SERVICES[service][1])
    store = base / 'rds-truststore.p12'
    need(store.is_file() and not store.is_symlink(), 'TLS_TRUSTSTORE_MISSING')
    return common + ['--memory', '1g', '--env-file', str(env), '-v', str(store) + ':/run/rds-truststore.p12:ro',
                     '-p', port + ':' + port, image]


def main():
    need(os.geteuid() == 0, 'ROOT_REQUIRED')
    data = json.loads((ROOT / 'release.json').read_text())
    service, image, commit = data['service'], data['image'], data['commit']
    need(service in SERVICES and re.fullmatch(r'[0-9a-f]{40}', commit), 'INVALID_RELEASE')
    match = re.fullmatch(r'([0-9]{12})\.dkr\.ecr\.ap-northeast-2\.amazonaws\.com/wonday/' + re.escape(service) + r'@sha256:[0-9a-f]{64}', image)
    need(match is not None, 'INVALID_ECR_DIGEST')
    need(os.environ.get('APPLICATION_NAME') == 'wonday-dev-docker' and
         os.environ.get('DEPLOYMENT_GROUP_NAME') == 'wonday-dev-' + service, 'WRONG_DEPLOYMENT_GROUP')
    op = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    token = op.open(urllib.request.Request('http://169.254.169.254/latest/api/token', method='PUT',
                   headers={'X-aws-ec2-metadata-token-ttl-seconds': '60'}), timeout=5).read().decode()
    def imds(path):
        return op.open(urllib.request.Request('http://169.254.169.254/latest/' + path,
                       headers={'X-aws-ec2-metadata-token': token}), timeout=5).read().decode().strip()
    identity = json.loads(imds('dynamic/instance-identity/document'))
    role = 'analysis' if service == 'analysis-worker' else service
    need(identity['accountId'] == match[1] and identity['region'] == 'ap-northeast-2' and
         imds('meta-data/security-groups') == 'wonday-dev-sg-' + role, 'WRONG_INSTANCE_IDENTITY')
    name, _ = SERVICES[service]
    old = inspect(name)
    need(old is not None, 'EXPECTED_EXISTING_CONTAINER')
    # Validate files and persistent state without printing their contents.
    argv = options(service, name, image)
    if service == 'analysis-worker':
        need(inspect('wonday-rabbitmq')['running'] and
             (Path('/opt/wonday/analysis-worker/state/responses.sqlite3')).is_file(), 'WORKER_DEPENDENCIES_MISSING')
    lock = open(LOCK_DIR / ('wonday-deploy-' + service + '.lock'), 'w')
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    event = os.environ['LIFECYCLE_EVENT']
    if event == 'BeforeInstall':
        registry = image.split('/')[0]
        with tempfile.TemporaryDirectory(prefix='wonday-ecr-') as temporary:
            password = run(['aws', 'ecr', 'get-login-password', '--region', 'ap-northeast-2'])
            run(['docker', '--config', temporary, 'login', '--username', 'AWS', '--password-stdin', registry], data=password)
            del password
            run(['docker', '--config', temporary, 'pull', image], timeout=600)
        label = run(['docker', 'image', 'inspect', '--format', '{{index .Config.Labels "org.opencontainers.image.revision"}}', image]).decode().strip()
        need(label == commit, 'IMAGE_REVISION_MISMATCH')
        print('ECR_IMAGE_VERIFIED:', service)
        return
    if event == 'ValidateService':
        desired = run(['docker', 'image', 'inspect', '--format', '{{.Id}}', image]).decode().strip()
        need(old['image'] == desired and healthy(service, name, commit), 'RELEASE_VALIDATION_FAILED')
        print('RELEASE_VALIDATED:', service)
        return
    need(event == 'ApplicationStart', 'UNKNOWN_LIFECYCLE_EVENT')
    state_dir = STATE_DIR
    state_dir.mkdir(mode=0o700, exist_ok=True)
    os.chmod(state_dir, 0o700)
    state_path = state_dir / (service + '.json')
    backup = name + '-before-codedeploy'
    previous = inspect(backup)
    if previous:
        state = json.loads(state_path.read_text()) if state_path.is_file() else {}
        need(not previous['running'] and previous['id'] == state.get('backup_id'), 'UNOWNED_BACKUP_PRESERVED')
        run(['docker', 'rm', backup])
    need(old['running'], 'EXISTING_APP_NOT_RUNNING')
    run(['docker', 'stop', '--time', '60', name], timeout=90)
    run(['docker', 'rename', name, backup])
    try:
        run(argv)
        need(healthy(service, name, commit), 'NEW_CONTAINER_NOT_READY')
    except Exception:
        new = inspect(name)
        if new:
            run(['docker', 'rm', '-f', name])
        run(['docker', 'rename', backup, name])
        run(['docker', 'start', name])
        print('PREVIOUS_CONTAINER_RESTORED:', service)
        raise
    metadata = {'commit': commit, 'image': image, 'backup_id': old['id']}
    fd, temporary = tempfile.mkstemp(prefix='.release-', dir=state_dir)
    with os.fdopen(fd, 'w') as f:
        json.dump(metadata, f)
    os.chmod(temporary, 0o600)
    os.replace(temporary, state_path)
    print('CONTAINER_ROLLOUT_COMPLETE:', service)


if __name__ == '__main__':
    try:
        main()
    except Exception as error:
        print('STOP: RELEASE_FAILED; ' + (str(error) if isinstance(error, RuntimeError) else type(error).__name__))
        raise SystemExit(1)
