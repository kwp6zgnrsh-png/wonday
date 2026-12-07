#!/usr/bin/env python3
"""Check legacy and Redis Compose interpolation without reading developer .env."""
import json
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def main():
    # An explicit --env-file and clean interpolation environment isolate this check.
    env = {key: value for key, value in os.environ.items()
           if not key.startswith(('REDIS_', 'MYSQL_', 'RABBITMQ_'))}
    docker = shutil.which('docker')
    if not docker:
        raise RuntimeError('Docker Compose v2 is required')
    with tempfile.TemporaryDirectory(prefix='wonday-compose-check-') as temporary:
        legacy = Path(temporary) / 'legacy.env'
        updated = Path(temporary) / 'updated.env'
        settings = 'MYSQL_ROOT_PASSWORD=local-check\nMYSQL_PASSWORD=local-check\nRABBITMQ_PASSWORD=local-check\n'
        legacy.write_text(settings, encoding='utf-8')
        updated.write_text(settings + 'REDIS_PASSWORD=' + secrets.token_hex(32) + '\n', encoding='utf-8')

        def config(file, overlay=False, required=True):
            command = [docker, 'compose', '--env-file', str(file), '-f', str(ROOT / 'compose.yaml')]
            if overlay:
                command += ['-f', str(ROOT / 'compose.local.yaml')]
            result = subprocess.run(command + ['config', '--format', 'json'], cwd=ROOT, env=env,
                                    capture_output=True, text=True, timeout=45)
            # Config output includes generated credentials; do not echo stdout/stderr.
            if not required:
                assert result.returncode != 0, 'Redis overlay must require REDIS_PASSWORD'
                return
            if result.returncode:
                raise RuntimeError('Compose interpolation failed')
            return json.loads(result.stdout)

        assert set(config(legacy)['services']) == {'mysql', 'rabbitmq'}
        config(legacy, overlay=True, required=False)
        full = config(updated, overlay=True)
        assert set(full['services']) == {'mysql', 'rabbitmq', 'redis'}
        assert full['services']['redis']['healthcheck']
    print('Compose: legacy env accepted; Redis password required only for full overlay; full config valid')


if __name__ == '__main__':
    main()
