"""CI artifact integrity and partition audit; Python standard library only (no DB access)."""
from collections import Counter
import hashlib
import json
import os
from pathlib import Path
import shutil
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / 'build'
GROUPS = ('unit', 'integration-1', 'integration-2')


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def hashes(root):
    return {p.relative_to(root).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
            for p in sorted(root.rglob('*')) if p.is_file()}


def results(root):
    files = sorted(root.glob('TEST-*.xml'))
    require(files, 'Missing JUnit XML: ' + str(root))
    cases = []
    for path in files:
        suite = ET.parse(path).getroot()
        require(int(suite.attrib.get('failures', 0)) == 0 and int(suite.attrib.get('errors', 0)) == 0,
                'Failing JUnit report: ' + path.name)
        for case in suite.iter('testcase'):
            require(case.find('failure') is None and case.find('error') is None, 'Failed test case')
            require(case.find('skipped') is None, 'CI must not silently skip tests: ' + str(case.attrib))
            cases.append((case.attrib['classname'], case.attrib['name']))
    require(cases, 'No executed tests: ' + str(root))
    return cases


def execution_audit(path, group, plan, cases):
    """독립 발견 ID → 완료된 정적/동적 실행 ID → XML 다중집합을 순서대로 대조한다."""
    trace = json.loads(path.read_text(encoding='utf-8'))
    require(trace.get('schema') == 2 and trace.get('group') == group and trace.get('complete') is True,
            'Missing or incomplete execution audit: ' + group)
    require(plan.get('schema') == 2, 'Unsupported test discovery schema')
    mode = 'unit' if group == 'unit' else 'integration'
    discovered = plan['discovery'][mode]
    require(all(n['owner'] in plan['owners'] for n in discovered), 'Discovered owner outside compiled test partition')
    expected = {n['id']: n for n in discovered if group == 'unit' or plan['owners'].get(n['owner']) == int(group[-1])}
    require(expected, 'Empty discovered test partition')
    require(len({n['id'] for n in discovered}) == len(discovered), 'Duplicated discovery identifiers')
    nodes = {n['id']: n for n in trace['nodes']}
    require(len(nodes) == len(trace['nodes']), 'Duplicated runtime identifiers')
    initial = {n['id'] for n in nodes.values() if not n['dynamic']}
    require(set(trace['initialIds']) == initial and len(trace['initialIds']) == len(initial), 'Invalid initial identifiers')
    actual_static = {key for key in initial if nodes[key]['owner']}
    require(actual_static == set(expected), 'Discovered individual test/container missing from execution')
    for key, original in expected.items():
        for field in ('parent', 'owner', 'classname', 'test', 'container', 'requiresChildren'):
            require(nodes[key][field] == original[field], 'Changed discovery identifier metadata: ' + key)
    dynamic = [n for n in nodes.values() if n['dynamic']]
    require(len(dynamic) == trace['dynamicRegisteredCount'], 'Missing dynamically registered invocation')
    require(sum(bool(n['test']) for n in nodes.values()) == trace['testCount'], 'Missing runtime test identifiers')
    def under(child, ancestor):
        parent = child['parent']
        visited = set()
        while parent in nodes and parent not in visited:
            if parent == ancestor:
                return True
            visited.add(parent)
            parent = nodes[parent]['parent']
        return False

    leaves = []
    for key, node in nodes.items():
        require(node['started'] == 1 and node['finished'] == 1 and node['status'] == 'SUCCESSFUL' and not node['skipped'],
                'Unfinished or failed individual test/container: ' + key)
        if not node['owner']:
            continue
        if node['dynamic']:
            parent = node['parent']
            visited = {key}
            while parent not in expected:
                require(parent in nodes and parent not in visited and nodes[parent]['dynamic'] and nodes[parent]['container'], 'Invalid dynamic invocation ancestry')
                visited.add(parent)
                parent = nodes[parent]['parent']
            require(expected[parent]['container'], 'Dynamic invocation without a discovered container')
            require(node['owner'] == expected[parent]['owner'] and node['classname'] == expected[parent]['classname'], 'Dynamic invocation changed class ownership')
        if node['test']:
            leaves.append(node)
        if node['requiresChildren']:
            require(any(child['test'] and under(child, key) for child in nodes.values()), 'Dynamic/template container produced no invocations')
    require(leaves, 'No completed test identifiers')
    actual_cases = Counter(cases)
    # Gradle 표시 이름과 legacy reporting 이름을 다중집합으로 비교해 중복 이름도 보존한다.
    display = Counter((n['classname'], n['name']) for n in leaves)
    legacy = Counter((n['classname'], n['legacyName']) for n in leaves)
    require(actual_cases == display or actual_cases == legacy, 'Individual XML results differ from completed execution identifiers')
    return {n['id'] for n in leaves}


def bundle(group):
    require(group in GROUPS, 'Invalid bundle group')
    task = 'ciUnitTest' if group == 'unit' else 'ciIntegrationTest'
    destination = BUILD / 'ci-bundle' / group
    require(not destination.exists(), 'Refusing to reuse a previous bundle; remove only build/ci-bundle before rerunning')
    destination.mkdir(parents=True)
    plan = json.loads((BUILD / 'ci/partition.json').read_text(encoding='utf-8'))
    main = hashes(BUILD / 'classes/java/main')
    tests = hashes(BUILD / 'classes/java/test')
    require(main and tests and set(plan['classes']) == set(tests), 'Incomplete partition/class manifest')
    require(set(plan['classes'].values()) == {1, 2}, 'Both partitions must be present')
    cases = results(BUILD / 'test-results' / task)
    trace = BUILD / 'ci-execution' / (group + '.json')
    execution_audit(trace, group, plan, cases)
    execution = BUILD / 'jacoco' / (task + '.exec')
    require(execution.is_file() and execution.stat().st_size > 0, 'Missing JaCoCo execution data')
    shutil.copy2(execution, destination / 'jacoco.exec')
    shutil.copy2(trace, destination / 'execution.json')
    shutil.copytree(BUILD / 'test-results' / task, destination / 'test-results')
    # 집계는 단위 작업의 바이트코드만 사용하며 모든 작업의 해시를 대조한다.
    if group == 'unit':
        shutil.copytree(BUILD / 'classes/java/main', destination / 'classes')
        jars = list((BUILD / 'libs').glob('*.jar'))
        jars = [p for p in jars if not p.name.endswith('-plain.jar')]
        require(len(jars) == 1, 'Expected exactly one bootJar')
        shutil.copy2(jars[0], destination / 'farm.jar')
    record = {'schema': 2, 'revision': os.environ['GITHUB_SHA'], 'group': group,
              'plan': plan, 'main': main, 'tests': tests, 'caseCount': len(cases),
              'files': hashes(destination)}
    (destination / 'manifest.json').write_text(json.dumps(record, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    print(group + ': ' + str(len(cases)) + ' tests bundled')


def verify():
    records = {}
    all_cases = {}
    for group in GROUPS:
        directory = BUILD / 'ci-input' / group
        record = json.loads((directory / 'manifest.json').read_text(encoding='utf-8'))
        require(record['schema'] == 2 and record['group'] == group, 'Wrong bundle identity')
        require(record['revision'] == os.environ['GITHUB_SHA'], 'Bundle from a different revision')
        actual = hashes(directory)
        actual.pop('manifest.json', None)
        require(actual == record['files'], 'Bundle integrity mismatch: ' + group)
        cases = results(directory / 'test-results')
        require(len(cases) == record['caseCount'], 'Case count mismatch')
        records[group] = record
        all_cases[group] = cases
    canonical = records['unit']
    for group, record in records.items():
        for key in ('main', 'tests', 'plan'):
            require(record[key] == canonical[key], 'Different compiled inputs/partition: ' + group + '/' + key)
    require(hashes(BUILD / 'ci-input/unit/classes') == canonical['main'], 'Canonical class mismatch')
    plan = canonical['plan']
    require(plan['shards'] == 2 and set(plan['classes']) == set(canonical['tests']), 'Non-exhaustive partition')
    require(set(plan['classes'].values()) == {1, 2}, 'Invalid partition groups')
    observed = [set(), set()]
    for index in (1, 2):
        for classname, _ in all_cases['integration-' + str(index)]:
            owner = classname.split('$', 1)[0]
            require(plan['owners'].get(owner) == index, 'Test executed in wrong shard: ' + classname)
            observed[index - 1].add(classname)
    require(not observed[0].intersection(observed[1]), 'Integration test classes duplicated between shards')
    observed_owners = {name.split('$', 1)[0] for group in observed for name in group}
    require(observed_owners == set(plan['integrationOwners']),
            'JUnit-discovered integration classes missing or unexpected in executed XML')
    for path, shard in plan['classes'].items():
        owner = path[:-6].split('$', 1)[0].replace('/', '.')
        require(plan['owners'].get(owner) == shard, 'Nested class partition mismatch: ' + path)
    # 태그 분리에도 같은 테스트가 실행된 사고를 추가로 검사한다.
    unit_cases = set(all_cases['unit'])
    combined = set(all_cases['integration-1'] + all_cases['integration-2'])
    require(not unit_cases.intersection(combined), 'Tests duplicated between unit and integration')
    ids = {group: execution_audit(BUILD / 'ci-input' / group / 'execution.json', group, plan, all_cases[group]) for group in GROUPS}
    require(not ids['integration-1'].intersection(ids['integration-2']), 'Invocation identifiers duplicated between shards')
    require(not ids['unit'].intersection(ids['integration-1'] | ids['integration-2']), 'Invocation identifiers duplicated between unit/integration')
    output = {'revision': os.environ['GITHUB_SHA'], 'status': 'PASS',
              'counts': {g: len(v) for g, v in all_cases.items()},
              'partitionedClassFiles': len(plan['classes'])}
    (BUILD / 'ci-input/AUDIT.json').write_text(json.dumps(output, indent=2) + '\n', encoding='utf-8')
    print(json.dumps(output))


if __name__ == '__main__':
    if sys.argv[1:] == ['verify']:
        verify()
    elif len(sys.argv) == 3 and sys.argv[1] == 'bundle':
        bundle(sys.argv[2])
    else:
        raise SystemExit('Usage: farm_ci.py bundle {unit|integration-1|integration-2} | verify')
