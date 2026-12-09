"""Release replacement failure must restore the previous running container."""
import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tempfile
from unittest.mock import patch
ROOT = Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('hook',ROOT/'hook.py')
hook=importlib.util.module_from_spec(spec);spec.loader.exec_module(hook)
PINNED='4974c01a2c897d3490bcf97f52cdcd437e33e2b0'
with tempfile.TemporaryDirectory() as folder:
    temp=Path(folder)
    runtime=temp/'runtime';runtime.mkdir()
    image='123456789012.dkr.ecr.ap-northeast-2.amazonaws.com/wonday/web@sha256:'+'a'*64
    (runtime/'release.json').write_text(json.dumps({'service':'web','image':image,'commit':PINNED}))
    class Response:
        def __init__(self, raw):
            self.raw = raw
        def read(self):
            return self.raw

    class Opener:
        def open(self, request, timeout):
            url = request.full_url
            if url.endswith('/api/token'):
                return Response(b'test-token')
            if url.endswith('/security-groups'):
                return Response(b'wonday-dev-sg-web')
            return Response(json.dumps({'accountId': '123456789012', 'region': 'ap-northeast-2'}).encode())

    for success in [False, True]:
        containers = {'wonday-nginx': {'id': 'original', 'image': 'old-image', 'running': True}}
        def inspect(name):
            return containers.get(name)
        def run(args, timeout=120, data=None):
            if args[:2] == ['docker', 'stop']:
                containers[args[-1]]['running'] = False
            elif args[:2] == ['docker', 'rename']:
                containers[args[-1]] = containers.pop(args[-2])
            elif args[:2] == ['docker', 'run']:
                containers['wonday-nginx'] = {'id': 'new', 'image': 'new-image', 'running': True}
            elif args[:2] == ['docker', 'rm']:
                containers.pop(args[-1])
            elif args[:2] == ['docker', 'start']:
                containers[args[-1]]['running'] = True
            return b''
        state = temp / ('state-' + str(success))
        with patch.object(hook, 'ROOT', runtime), patch.object(hook, 'STATE_DIR', state), \
             patch.object(hook, 'LOCK_DIR', temp), patch.object(hook.os, 'geteuid', return_value=0, create=True), \
             patch.object(hook.urllib.request, 'build_opener', return_value=Opener()), \
             patch.object(hook, 'inspect', side_effect=inspect), patch.object(hook, 'run', side_effect=run), \
             patch.object(hook, 'healthy', return_value=success), \
             patch.object(hook, 'options', return_value=['docker', 'run', 'new-image']), \
             patch.dict(os.environ, {'APPLICATION_NAME': 'wonday-dev-docker', 'DEPLOYMENT_GROUP_NAME': 'wonday-dev-web',
                                    'LIFECYCLE_EVENT': 'ApplicationStart'}), contextlib.redirect_stdout(io.StringIO()):
            try:
                hook.main()
            except RuntimeError as e:
                assert not success and str(e) == 'NEW_CONTAINER_NOT_READY'
            else:
                assert success
        if not success:
            assert containers['wonday-nginx']['id'] == 'original' and containers['wonday-nginx']['running']
            assert not (state / 'web.json').exists()
        else:
            assert containers['wonday-nginx']['id'] == 'new'
            assert json.loads((state / 'web.json').read_text())['backup_id'] == 'original'
print('PASS: failed health restores previous container; successful rollout records backup')
