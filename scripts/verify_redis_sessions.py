#!/usr/bin/env python3
"""CI/local regression using real production JARs, isolated MySQL schemas and Redis.

Never points at non-loopback databases, reads project .env files, or prints credentials,
session cookies, CSRF tokens or cryptographic keys. No financial/external API jobs run.
"""
import argparse
import base64
import hashlib
import http.cookiejar
from http.client import HTTPException
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import threading
import time
import zipfile
from urllib.error import HTTPError
from urllib.request import Request, build_opener, HTTPCookieProcessor

SERVICES = ('insurance', 'farm', 'wonbank')
COOKIES = {'insurance': 'INSURANCESESSION', 'farm': 'FARMSESSION', 'wonbank': 'WONBANKSESSION'}
NAMESPACES = {service: 'wonday:session:' + service for service in SERVICES}
ROOT = Path(__file__).resolve().parents[1]


def drain_sse(response, ended, errors, max_duration=8):
    """Only the reader owns and closes the response; only remote EOF counts as closure."""
    deadline = time.monotonic() + max_duration
    try:
        while time.monotonic() < deadline:
            if not response.readline():
                ended.set()
                return
    except (OSError, HTTPException) as error:
        errors.append(type(error).__name__)
    finally:
        response.close()


class Client:
    def __init__(self):
        self.cookies = http.cookiejar.CookieJar()
        self.opener = build_opener(HTTPCookieProcessor(self.cookies))

    def request(self, port, path, method='GET', body=None, headers=None):
        request_headers = {'Accept': 'application/json'} | (headers or {})
        if isinstance(body, dict):
            body = json.dumps(body).encode()
            request_headers['Content-Type'] = 'application/json'
        request = Request(f'http://127.0.0.1:{port}' + path, data=body, headers=request_headers, method=method)
        try:
            response = self.opener.open(request, timeout=20)
        except HTTPError as error:
            response = error
        with response:
            raw = response.read()
            data = json.loads(raw) if raw and 'application/json' in response.headers.get('Content-Type', '') else None
            return response.status, data

    def csrf(self, port):
        code, data = self.request(port, '/api/auth/csrf')
        if code != 200:
            raise RuntimeError('CSRF endpoint unavailable')
        return {data['headerName']: data['token']}

    def cookie(self, service):
        return next(cookie.value for cookie in self.cookies if cookie.name == COOKIES[service])


class Verification:
    def __init__(self, args):
        self.args = args
        self.output = args.output.resolve()
        self.output.mkdir(parents=True, exist_ok=True)
        self.processes = {}
        self.keys = [base64.b64encode(secrets.token_bytes(32)).decode() for _ in range(8)]
        self.password = secrets.token_urlsafe(24)
        self.login_id = 'rci' + secrets.token_hex(4)  # wonbank signup allows at most 12 characters
        self.schema_prefix = 'redis_session_' + secrets.token_hex(6) + '_'
        self.ports = {kind: (args.base_port + i * 2, args.base_port + i * 2 + 1) for i, kind in enumerate(SERVICES)}
        self.jars = {}
        for service in SERVICES:
            if args.artifact_root:
                jar = args.artifact_root.resolve() / (service + '-api') / (service + '.jar')
            else:
                jars = list((ROOT / (service + '-api') / 'build/libs').glob('*.jar'))
                jars = [path for path in jars if not path.name.endswith('-plain.jar')]
                if len(jars) != 1:
                    raise RuntimeError('Build exactly one executable JAR for ' + service)
                jar = jars[0]
            if not jar.is_file():
                raise RuntimeError('Missing executable JAR for ' + service)
            self.jars[service] = jar
        self.result = {'status': 'running', 'real_http': True, 'real_mysql': True, 'real_redis': True,
                       'production_jars_without_test_resources': True, 'checks': [],
                       'jar_sha256': {kind: hashlib.sha256(path.read_bytes()).hexdigest() for kind, path in self.jars.items()},
                       'source_revision': os.environ.get('GITHUB_SHA', 'local-uncommitted'),
                       'namespaces': NAMESPACES, 'cookies': COOKIES}

    def prepare_probe(self):
        probe = self.output / 'probe'
        libraries = probe / 'lib'
        classes = probe / 'classes'
        libraries.mkdir(parents=True, exist_ok=True)
        classes.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(self.jars['insurance']) as archive:
            for name in archive.namelist():
                if name.startswith('BOOT-INF/lib/') and name.endswith('.jar'):
                    (libraries / Path(name).name).write_bytes(archive.read(name))
        javac = shutil.which('javac')
        if not javac:
            raise RuntimeError('JDK 21 javac required for verification-only save gate')
        completed = subprocess.run([javac, '-encoding', 'UTF-8', '-cp', str(libraries / '*'),
                                    '-d', str(classes),
                                    str(ROOT / 'scripts/redis-session-probe/SessionRaceInitializer.java')],
                                   capture_output=True, text=True)
        # These dependency copies are only needed by javac; keep CI artifacts small.
        for library in libraries.glob('*.jar'):
            library.unlink()
        if completed.returncode:
            (probe / 'compile.log').write_text(completed.stdout + completed.stderr, encoding='utf-8')
            raise RuntimeError('Verification-only save gate compilation failed')
        metadata = classes / 'META-INF'
        metadata.mkdir(exist_ok=True)
        (metadata / 'spring.factories').write_text(
            'org.springframework.context.ApplicationContextInitializer='
            'com.wonday.verification.SessionRaceInitializer\n', encoding='utf-8')
        self.probe_classes = classes

    def save(self):
        (self.output / 'result.json').write_text(json.dumps(self.result, ensure_ascii=False, indent=2), encoding='utf-8')

    def check(self, kind, label, condition):
        if not condition:
            raise RuntimeError(kind + ': ' + label)
        self.result['checks'].append({'service': kind, 'check': label, 'passed': True})
        self.save()

    def redis(self, *args):
        def read(stream):
            prefix, line = stream.read(1), stream.readline().rstrip(b'\r\n')
            if prefix == b'+': return line
            if prefix == b'-': raise RuntimeError('Redis command rejected')
            if prefix == b':': return int(line)
            if prefix == b'$':
                length = int(line)
                if length < 0: return None
                value = stream.read(length)
                stream.read(2)
                return value
            if prefix == b'*': return [read(stream) for _ in range(int(line))]
            raise RuntimeError('Invalid Redis response')

        def send(sock, command):
            parts = [str(value).encode() for value in command]
            sock.sendall(b'*' + str(len(parts)).encode() + b'\r\n' + b''.join(
                b'$' + str(len(part)).encode() + b'\r\n' + part + b'\r\n' for part in parts))

        with socket.create_connection(('127.0.0.1', self.args.redis_port), timeout=3) as sock:
            with sock.makefile('rb') as stream:
                if os.environ.get('REDIS_PASSWORD'):
                    send(sock, ('AUTH', os.environ['REDIS_PASSWORD']))
                    read(stream)
                send(sock, args)
                return read(stream)

    def environment(self, kind, port):
        env = {key: value for key, value in os.environ.items()
               if not key.startswith(('SPRING_SESSION_', 'SERVER_SERVLET_SESSION_', 'SPRING_DATA_REDIS_'))
               and key not in ('SPRING_AUTOCONFIGURE_EXCLUDE', 'SPRING_PROFILES_ACTIVE', 'SPRING_CONFIG_NAME',
                               'SPRING_CONFIG_LOCATION', 'SPRING_CONFIG_ADDITIONAL_LOCATION')}
        env.update({
            'SPRING_CONFIG_IMPORT': 'optional:file:' + str(self.output / 'unused-environment.properties'),
            'SERVER_ADDRESS': '127.0.0.1', 'SERVER_PORT': str(port), 'SESSION_TIMEOUT': '120s',
            'SPRING_DATASOURCE_URL': f'jdbc:mysql://127.0.0.1:{self.args.mysql_port}/{self.schema_prefix}{kind}?createDatabaseIfNotExist=true',
            'SPRING_DATASOURCE_USERNAME': os.environ.get('MYSQL_TEST_USER', 'root'),
            'SPRING_DATASOURCE_PASSWORD': os.environ['MYSQL_TEST_PASSWORD'],
            'MYSQL_PASSWORD': os.environ['MYSQL_TEST_PASSWORD'], 'SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE': '3',
            'REDIS_HOST': '127.0.0.1', 'REDIS_PORT': str(self.args.redis_port),
            'REDIS_PASSWORD': os.environ.get('REDIS_PASSWORD', ''),
            'INSURANCE_IDENTITY_ENCRYPTION_KEY': self.keys[0],
            'FARM_IDENTITY_ENCRYPTION_KEY': self.keys[1], 'FARM_IDENTITY_HMAC_KEY': self.keys[2],
            'FARM_SALARY_ACCOUNT_ENCRYPTION_KEY': self.keys[3], 'FARM_IDENTITY_LOOKUP_MODE': 'ENCRYPTED',
            'WONBANK_ACCOUNT_ENCRYPTION_KEY': self.keys[0], 'WONBANK_ACCOUNT_HMAC_KEY': self.keys[1],
            'WONBANK_IDENTITY_ENCRYPTION_KEY': self.keys[2], 'WONBANK_IDENTITY_HMAC_KEY': self.keys[3],
            'WONBANK_ONE_WON_CODE_HMAC_KEY': self.keys[4],
            'FARM_API_SERVICE_TOKEN': secrets.token_urlsafe(24), 'FARM_TO_INSURANCE_SERVICE_TOKEN': secrets.token_urlsafe(24),
            'FARM_WORK_POLLING_ENABLED': 'false', 'CLAIM_INTAKE_ENABLED': 'false',
            'WEATHER_SCHEDULE_ENABLED': 'false', 'WEATHER_NORMALIZATION_ENABLED': 'false',
            'INSURANCE_ASSESSMENT_ENABLED': 'false', 'INSURANCE_WONBANK_ENABLED': 'false',
            'INSURANCE_PREMIUM_AUTO_PAYMENT_ENABLED': 'false', 'INSURANCE_PREMIUM_CONFIRMATION_ENABLED': 'false',
            'INSURANCE_WONBANK_CALLBACK_PROCESSING_ENABLED': 'false', 'INSURANCE_PAYOUT_RECOVERY_ENABLED': 'false',
            'INSURANCE_ADMIN_PUBLIC_ENABLED': 'false', 'INSURANCE_ADMIN_DEMO_ENABLED': 'false',
            'WONBANK_OUTBOX_ENABLED': 'false', 'WEATHER_API_SERVICE_KEY': '',
            'WONBANK_NOTIFICATION_SSE_HEARTBEAT_ENABLED': 'true',
            'WONBANK_NOTIFICATION_SSE_HEARTBEAT_INTERVAL_MILLIS': '400',
            'RABBITMQ_PASSWORD': secrets.token_urlsafe(24), 'SPRING_RABBITMQ_LISTENER_SIMPLE_AUTO_STARTUP': 'false',
            'SPRING_RABBITMQ_LISTENER_DIRECT_AUTO_STARTUP': 'false', 'SPRING_TASK_SCHEDULING_POOL_SIZE': '1',
        })
        if self.args.default_repository:
            package = {'farm': 'com.wonday.farm', 'insurance': 'com.wonday.insurance', 'wonbank': 'com.wonday.wonbankapi'}[kind]
            env['SPRING_AUTOCONFIGURE_EXCLUDE'] = package + '.session.AtomicRedisSessionAutoConfiguration'
        return env

    def start(self, kind, peer):
        port = self.ports[kind][peer]
        with socket.socket() as sock:
            if sock.connect_ex(('127.0.0.1', port)) == 0:
                raise RuntimeError('Verification port occupied; existing process retained')
        log = (self.output / f'{kind}-{peer}.log').open('a', encoding='utf-8')
        java = shutil.which('java')
        if not java:
            raise RuntimeError('Java 21 executable required')
        self.processes[kind, peer] = subprocess.Popen(
            [java, '-Xms64m', '-Xmx256m', '-XX:ActiveProcessorCount=2', '-Dfile.encoding=UTF-8',
             '-Dloader.path=' + str(self.probe_classes),
             '-cp', str(self.jars[kind]), 'org.springframework.boot.loader.launch.PropertiesLauncher'],
            env=self.environment(kind, port), cwd=self.output, stdout=log, stderr=subprocess.STDOUT,
            stdin=subprocess.DEVNULL, creationflags=subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0)
        log.close()
        deadline = time.monotonic() + self.args.startup_timeout
        while time.monotonic() < deadline:
            if self.processes[kind, peer].poll() is not None:
                raise RuntimeError('Application startup failed; inspect ' + kind + ' log')
            try:
                if Client().request(port, '/api/auth/csrf')[0] == 200:
                    return
            except (OSError, RuntimeError):
                pass
            time.sleep(.7)
        raise RuntimeError('Application startup timed out; inspect ' + kind + ' log')

    def stop(self, kind, peer):
        process = self.processes.get((kind, peer))
        if process and process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=20)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)

    def login(self, client, kind, port):
        code, _ = client.request(port, '/api/auth/login', 'POST',
                                 {'loginId': self.login_id, 'password': self.password}, client.csrf(port))
        if code != 204:
            raise RuntimeError(kind + ': synthetic login failed')
        return client.cookie(kind)

    def key(self, kind, cookie):
        return NAMESPACES[kind] + ':sessions:' + base64.b64decode(cookie).decode()

    def service(self, kind):
        a, b = self.ports[kind]
        self.start(kind, 0)
        self.start(kind, 1)
        client = Client()
        body = {'loginId': self.login_id, 'password': self.password, 'name': 'Redis CI synthetic'}
        if kind != 'insurance':
            body.update(phone='01000000000', nationalityType='DOMESTIC', identityNumber='9001011234568')
        if kind == 'farm': body['role'] = 'WORKER'
        code, _ = client.request(a, '/api/auth/signup', 'POST', body, client.csrf(a))
        if code != 201:
            raise RuntimeError(kind + ': synthetic signup failed')
        if self.args.race_only:
            self.save_races(kind)
            self.corrupt_session(kind)
            self.stop(kind, 0)
            return
        before = client.cookie(kind)
        old_csrf = client.csrf(a)
        code, _ = client.request(a, '/api/auth/login', 'POST', {'loginId': self.login_id, 'password': self.password})
        self.check(kind, 'login without CSRF rejected', code == 403)
        code, _ = client.request(a, '/api/auth/login', 'POST', {'loginId': self.login_id, 'password': 'wrong'}, old_csrf)
        self.check(kind, 'incorrect credentials unauthenticated on peer', code == 401 and client.request(b, '/api/auth/me')[0] == 401)
        cookie = self.login(client, kind, a)
        self.check(kind, 'login rotates session ID', cookie != before)
        code_a, me_a = client.request(a, '/api/auth/me')
        code_b, me_b = client.request(b, '/api/auth/me')
        self.check(kind, 'A login authenticated on B', code_a == code_b == 200 and me_a == me_b)
        key = self.key(kind, cookie)
        self.check(kind, 'stored in configured service namespace', self.redis('EXISTS', key) == 1)
        self.check(kind, 'configured session TTL', 0 < self.redis('TTL', key) <= 120)
        self.check(kind, 'old anonymous cookie rejected', Client().request(b, '/api/auth/me', headers={'Cookie': COOKIES[kind] + '=' + before})[0] == 401)
        code, _ = client.request(b, '/api/auth/logout', 'POST', headers=old_csrf)
        self.check(kind, 'old CSRF rejected after login', code == 403 and client.request(a, '/api/auth/me')[0] == 200)
        self.stop(kind, 0)
        self.check(kind, 'authentication survives A stop', client.request(b, '/api/auth/me')[0] == 200)
        self.start(kind, 0)
        self.check(kind, 'authentication survives A restart', client.request(a, '/api/auth/me')[0] == 200)
        code, _ = client.request(b, '/api/auth/logout', 'POST', headers=client.csrf(b))
        self.check(kind, 'B logout invalidates A and B', code == 204 and client.request(a, '/api/auth/me')[0] == client.request(b, '/api/auth/me')[0] == 401)
        self.check(kind, 'logout deletes stored session', self.redis('EXISTS', key) == 0)
        expiring = Client()
        expiring_key = self.key(kind, self.login(expiring, kind, a))
        self.redis('EXPIRE', expiring_key, 1)
        time.sleep(1.2)
        self.check(kind, 'expired Redis session rejected by A and B', expiring.request(a, '/api/auth/me')[0] == expiring.request(b, '/api/auth/me')[0] == 401)
        self.save_races(kind)
        self.corrupt_session(kind)
        self.stop(kind, 0)
        print(kind + ': Redis HTTP session checks passed', flush=True)

    def save_races(self, kind):
        a, b = self.ports[kind]
        for mode in ('logout', 'expiry'):
            client = Client()
            cookie = self.login(client, kind, b)
            key = self.key(kind, cookie)
            csrf = client.csrf(b)
            race_id = kind + '-' + mode + '-' + secrets.token_hex(6)
            prefix = 'wonday:verification:save-race:' + race_id
            result = {}
            headers = {'Cookie': COOKIES[kind] + '=' + cookie, 'X-Redis-Save-Race': race_id}
            def in_flight():
                try:
                    result['status'] = Client().request(a, '/api/auth/me', headers=headers)[0]
                except Exception as error:
                    result['error_type'] = type(error).__name__
            request = threading.Thread(target=in_flight, daemon=True)
            request.start()
            try:
                deadline = time.monotonic() + 12
                while self.redis('EXISTS', prefix + ':paused') == 0 and time.monotonic() < deadline:
                    time.sleep(.02)
                self.check(kind, mode + ' race reaches controlled session-save boundary',
                           self.redis('EXISTS', prefix + ':paused') == 1)
                if mode == 'logout':
                    self.check(kind, 'concurrent logout accepted',
                               client.request(b, '/api/auth/logout', 'POST', headers=csrf)[0] == 204)
                else:
                    self.redis('PEXPIRE', key, 80)
                    deadline = time.monotonic() + 3
                    while self.redis('EXISTS', key) and time.monotonic() < deadline:
                        time.sleep(.02)
                self.check(kind, mode + ' removes session before paused save resumes', self.redis('EXISTS', key) == 0)
            finally:
                self.redis('SETEX', prefix + ':release', 40, '1')
                request.join(timeout=18)
                self.redis('DEL', prefix + ':paused', prefix + ':release')
            self.check(kind, mode + ' in-flight request finishes without server error',
                       not request.is_alive() and result.get('status') in (200, 401))
            self.check(kind, mode + ' late save leaves no partial or resurrected hash', self.redis('EXISTS', key) == 0)
            for peer, port in (('A', a), ('B', b)):
                status, _ = Client().request(port, '/api/auth/me', headers={'Cookie': COOKIES[kind] + '=' + cookie})
                self.check(kind, mode + ' old cookie returns 401 on ' + peer, status == 401)

    def corrupt_session(self, kind):
        a, b = self.ports[kind]
        for missing in ('creationTime', 'lastAccessedTime', 'maxInactiveInterval'):
            client = Client()
            cookie = self.login(client, kind, b)
            key = self.key(kind, cookie)
            self.redis('HDEL', key, missing)
            status, _ = Client().request(a, '/api/auth/me', headers={'Cookie': COOKIES[kind] + '=' + cookie})
            self.check(kind, 'missing ' + missing + ' maps to 401 and removes corrupt hash',
                       status == 401 and self.redis('EXISTS', key) == 0)
            self.check(kind, 'corrupt-session old cookie also returns 401 on peer',
                       Client().request(b, '/api/auth/me', headers={'Cookie': COOKIES[kind] + '=' + cookie})[0] == 401)

    def cross_services(self):
        client = Client()
        for kind in SERVICES: self.login(client, kind, self.ports[kind][1])
        self.check('all', 'one browser holds three distinct cookies', all(client.cookie(kind) for kind in SERVICES))
        for kind in SERVICES:
            self.check(kind, 'independent logins coexist', client.request(self.ports[kind][1], '/api/auth/me')[0] == 200)
        for source, target in (('farm', 'insurance'), ('insurance', 'wonbank'), ('wonbank', 'farm')):
            code, _ = Client().request(self.ports[target][1], '/api/auth/me', headers={'Cookie': COOKIES[target] + '=' + client.cookie(source)})
            self.check('all', source + ' cookie cannot authenticate as ' + target, code == 401)
        code, _ = client.request(self.ports['insurance'][1], '/api/auth/logout', 'POST', headers=client.csrf(self.ports['insurance'][1]))
        self.check('all', 'insurance logout preserves farm and wonbank logins', code == 204 and client.request(self.ports['insurance'][1], '/api/auth/me')[0] == 401 and all(client.request(self.ports[kind][1], '/api/auth/me')[0] == 200 for kind in ('farm', 'wonbank')))

    def sse(self):
        self.start('wonbank', 0)
        a, b = self.ports['wonbank']
        for mode in ('peer logout', 'Redis expiry'):
            client = Client()
            cookie = self.login(client, 'wonbank', b)
            request = Request(f'http://127.0.0.1:{a}/api/notifications/stream', headers={'Accept': 'text/event-stream'})
            response = client.opener.open(request, timeout=8)
            ready = False
            for _ in range(12):
                line = response.readline()
                if line.startswith(b'event:ready'): ready = True
                if ready and line in (b'\n', b'\r\n'): break
            self.check('wonbank', 'SSE ready before ' + mode, ready)
            ended = threading.Event()

            errors = []
            reader = threading.Thread(target=drain_sse, args=(response, ended, errors), daemon=True)
            reader.start()
            try:
                if mode == 'peer logout':
                    code, _ = client.request(b, '/api/auth/logout', 'POST', headers=client.csrf(b))
                    self.check('wonbank', 'peer SSE logout accepted', code == 204)
                else:
                    key = self.key('wonbank', cookie)
                    self.redis('EXPIRE', key, 1)
                    deadline = time.monotonic() + 3
                    while self.redis('EXISTS', key) and time.monotonic() < deadline:
                        time.sleep(.02)
                    self.check('wonbank', 'SSE session key actually expires in Redis', self.redis('EXISTS', key) == 0)
                closed = ended.wait(6)
            finally:
                # Never close a response concurrently with HTTPResponse.readline().
                reader.join(timeout=3)
                if errors:
                    self.result.setdefault('sse_reader_errors', []).append({'mode': mode, 'types': errors})
            self.check('wonbank', 'SSE closes after ' + mode, closed)
            self.check('wonbank', 'SSE cleanup does not restore authentication after ' + mode, client.request(b, '/api/auth/me')[0] == 401)

    def run(self):
        try:
            if self.redis('PING') != b'PONG': raise RuntimeError('Redis unavailable')
            self.prepare_probe()
            for kind in SERVICES: self.service(kind)
            if not self.args.race_only:
                self.cross_services()
                self.sse()
            self.result['status'] = 'passed'
        except Exception as error:
            self.result['status'] = 'failed'
            self.result['error_type'] = type(error).__name__
            # Assertions contain check names only, never HTTP bodies or auth values.
            self.result['failed_check'] = str(error) if isinstance(error, RuntimeError) else 'Inspect local application logs'
            raise
        finally:
            for kind, peer in list(self.processes): self.stop(kind, peer)
            self.save()
        print(json.dumps({'status': self.result['status'], 'passed_checks': len(self.result['checks'])}), flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--artifact-root', type=Path)
    parser.add_argument('--default-repository', action='store_true', help='Reproduce the original default-repository race; expected to fail')
    parser.add_argument('--race-only', action='store_true', help='Focused race reproduction; full CI omits this flag')
    parser.add_argument('--startup-timeout', type=int, default=150)
    parser.add_argument('--output', type=Path, default=ROOT / 'output/redis-session-verification')
    parser.add_argument('--mysql-port', type=int, default=int(os.environ.get('MYSQL_PORT', '3306')))
    parser.add_argument('--redis-port', type=int, default=int(os.environ.get('REDIS_PORT', '6379')))
    parser.add_argument('--base-port', type=int, default=18230)
    args = parser.parse_args()
    if not os.environ.get('MYSQL_TEST_PASSWORD'):
        parser.error('Set MYSQL_TEST_PASSWORD for an isolated local MySQL with CREATE DATABASE permission')
    Verification(args).run()


if __name__ == '__main__':
    main()
