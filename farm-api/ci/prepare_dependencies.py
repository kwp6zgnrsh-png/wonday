"""Gradle 의존성만 준비한다. HTTP 429에 한해 제한적으로 재시도한다."""
import json
import os
from pathlib import Path
import random
import re
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
MAX_ATTEMPTS = 3
RATE_LIMIT = re.compile(r'\bstatus\s+(?:code\s+)?429\b|\bHTTP(?:/\d(?:\.\d)?)?\s+429\b|\b429\s+(?:from\s+server|too\s+many\s+requests)\b', re.IGNORECASE)


def gradle_command():
    wrapper = ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    # 임의 태스크/사용자 인수를 받지 않는다. 테스트/컴파일/집계는 재시도하지 않는다.
    return [str(wrapper), '--no-daemon', '--console=plain', 'ciResolveDependencies']


def run_gradle():
    limited = False
    try:
        with subprocess.Popen(gradle_command(), cwd=ROOT, stdout=subprocess.PIPE,
                              stderr=subprocess.STDOUT, text=True, encoding='utf-8', errors='replace') as process:
            for line in process.stdout:
                print(line, end='', flush=True)
                limited = limited or bool(RATE_LIMIT.search(line))
            code = process.wait()
    except OSError as error:
        print('Cannot start Gradle dependency preparation: ' + str(error), flush=True)
        return 127, False
    return (128 - code if code < 0 else code), limited


def prepare(run=run_gradle, sleep=time.sleep, jitter=random.randint, report=None):
    report = report or (lambda event: print(json.dumps(event), flush=True))
    for attempt in range(1, MAX_ATTEMPTS + 1):
        code, limited = run()
        # 중단 신호나 일반 오류를 재시도해 숨기지 않는다.
        retry = code not in (0, 130, 137, 143) and limited and attempt < MAX_ATTEMPTS
        delay = 60 * attempt + jitter(0, 15) if retry else 0
        report({'attempt': attempt, 'exitCode': code, 'http429': limited, 'waitSeconds': delay})
        if not retry:
            return code
        sleep(delay)
    raise AssertionError('Unreachable retry state')


def main():
    if len(sys.argv) != 1:
        raise SystemExit('This helper accepts no arguments and only prepares dependencies')
    target = ROOT / 'build/ci-dependencies/attempts.json'
    target.parent.mkdir(parents=True, exist_ok=True)
    state = {'phase': 'dependencies-only', 'maxAttempts': MAX_ATTEMPTS, 'events': [], 'state': 'RUNNING'}

    def record(event):
        state['events'].append(event)
        target.write_text(json.dumps(state, indent=2) + '\n', encoding='utf-8')
        print('Dependency preparation: ' + json.dumps(event), flush=True)

    code = prepare(report=record)
    state.update(state='SUCCESS' if code == 0 else 'FAILED', exitCode=code)
    target.write_text(json.dumps(state, indent=2) + '\n', encoding='utf-8')
    return code


if __name__ == '__main__':
    raise SystemExit(main())
