"""입력 감사·개별 테스트 ID의 실패 차단 검증. 실제 Gradle/DB는 실행하지 않는다."""
from contextlib import redirect_stdout
import copy
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location('farm_ci', Path(__file__).with_name('farm_ci.py'))
audit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(audit)


class ArtifactAuditTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.build = Path(self.temp.name)
        self.patch = patch.object(audit, 'BUILD', self.build)
        self.patch.start()
        self.addCleanup(self.patch.stop)
        env = patch.dict(os.environ, {'GITHUB_SHA': 'fixture-only'})
        env.start()
        self.addCleanup(env.stop)
        traces = {g: self.trace(g, c, ['scenario', 'signupRace'] if g == 'integration-1' else ['scenario'])
                  for g, c in [('unit', 'tests.Unit'), ('integration-1', 'tests.A$Nested'), ('integration-2', 'tests.B')]}
        self.plan = {'schema': 2, 'shards': 2,
                     'classes': {'tests/A.class': 1, 'tests/A$Nested.class': 1, 'tests/B.class': 2, 'tests/Unit.class': 1},
                     'owners': {'tests.A': 1, 'tests.B': 2, 'tests.Unit': 1}, 'integrationOwners': ['tests.A', 'tests.B'],
                     'discovery': {'unit': copy.deepcopy(traces['unit']['nodes']),
                                   'integration': copy.deepcopy(traces['integration-1']['nodes'] + traces['integration-2']['nodes'])}}
        main = {'Product.class': hashlib.sha256(b'fixture-class').hexdigest()}
        tests = {k: hashlib.sha256(k.encode()).hexdigest() for k in self.plan['classes']}
        for group, trace in traces.items():
            directory = self.directory(group)
            (directory / 'test-results').mkdir(parents=True)
            (directory / 'jacoco.exec').write_bytes(b'fixture-exec-not-real-jacoco')
            self.save_trace(group, trace)
            self.rows(group, [(n['classname'], n['name']) for n in trace['nodes'] if n['test']])
            if group == 'unit':
                (directory / 'classes').mkdir()
                (directory / 'classes/Product.class').write_bytes(b'fixture-class')
                (directory / 'farm.jar').write_bytes(b'fixture-jar')
            record = {'schema': 2, 'revision': 'fixture-only', 'group': group, 'plan': self.plan,
                      'main': main, 'tests': tests, 'caseCount': trace['testCount'], 'files': audit.hashes(directory)}
            self.save(group, record)

    @staticmethod
    def trace(group, classname, names):
        owner = classname.split('$')[0]
        root = '[engine:junit-jupiter]/[class:' + classname + ']'
        def node(identity, parent, name, test):
            return {'id': identity, 'parent': parent, 'owner': owner, 'classname': classname,
                    'name': name, 'legacyName': name, 'test': test, 'container': not test,
                    'requiresChildren': False, 'dynamic': False, 'started': 1, 'finished': 1,
                    'status': 'SUCCESSFUL', 'skipped': False}
        nodes = [node(root, '[engine:junit-jupiter]', classname, False)]
        nodes += [node(root + '/[method:' + n + '()]', root, n, True) for n in names]
        return {'schema': 2, 'group': group, 'complete': True, 'initialIds': [n['id'] for n in nodes],
                'nodes': nodes, 'testCount': len(names), 'dynamicRegisteredCount': 0}

    def directory(self, group):
        return self.build / 'ci-input' / group

    def load(self, group):
        return json.loads((self.directory(group) / 'manifest.json').read_text())

    def save(self, group, record):
        (self.directory(group) / 'manifest.json').write_text(json.dumps(record), encoding='utf-8')

    def save_trace(self, group, trace):
        (self.directory(group) / 'execution.json').write_text(json.dumps(trace), encoding='utf-8')

    def load_trace(self, group):
        return json.loads((self.directory(group) / 'execution.json').read_text())

    def refresh(self, group):
        record = self.load(group)
        files = audit.hashes(self.directory(group))
        files.pop('manifest.json', None)
        record['files'] = files
        record['caseCount'] = sum(len(list(ET.parse(p).getroot().iter('testcase'))) for p in (self.directory(group) / 'test-results').glob('TEST-*.xml'))
        self.save(group, record)

    @staticmethod
    def xml(directory, classname, skipped=False):
        body = '<skipped/>' if skipped else ''
        (directory / 'test-results/TEST-fixture.xml').write_text(
            '<testsuite failures="0" errors="0"><testcase classname="' + classname + '" name="scenario">' + body + '</testcase></testsuite>', encoding='utf-8')

    def rows(self, group, pairs):
        root = ET.Element('testsuite', failures='0', errors='0')
        for classname, name in pairs:
            ET.SubElement(root, 'testcase', classname=classname, name=name)
        ET.ElementTree(root).write(self.directory(group) / 'test-results/TEST-fixture.xml', encoding='utf-8')

    def parameterized(self):
        trace = self.load_trace('integration-1')
        template = trace['nodes'][-1]
        template.update(test=False, container=True, requiresChildren=True)
        for index in (1, 2):
            call = copy.deepcopy(template)
            call.update(id=template['id'] + '/[test-template-invocation:#' + str(index) + ']', parent=template['id'],
                        name='same display name', legacyName='same display name', test=True, container=False,
                        requiresChildren=False, dynamic=True)
            trace['nodes'].append(call)
        trace.update(testCount=3, dynamicRegisteredCount=2)
        self.plan['discovery']['integration'] = [copy.deepcopy(n) for n in trace['nodes'] if not n['dynamic']] + self.plan['discovery']['integration'][-2:]
        for group in audit.GROUPS:
            record = self.load(group)
            record['plan'] = self.plan
            self.save(group, record)
        self.save_trace('integration-1', trace)
        self.rows('integration-1', [(n['classname'], n['name']) for n in trace['nodes'] if n['test']])
        self.refresh('integration-1')
        return trace

    def verify(self):
        with redirect_stdout(io.StringIO()):
            audit.verify()

    def test_complete_nested_partition_is_accepted(self):
        self.verify()
        self.assertEqual(json.loads((self.build / 'ci-input/AUDIT.json').read_text())['status'], 'PASS')

    def test_missing_bundle_is_rejected(self):
        (self.directory('integration-2') / 'manifest.json').unlink()
        with self.assertRaises(FileNotFoundError):
            self.verify()

    def test_modified_execution_is_rejected(self):
        (self.directory('integration-1') / 'jacoco.exec').write_bytes(b'changed')
        with self.assertRaisesRegex(RuntimeError, 'integrity'):
            self.verify()

    def test_old_revision_is_rejected(self):
        record = self.load('unit')
        record['revision'] = 'old'
        self.save('unit', record)
        with self.assertRaisesRegex(RuntimeError, 'revision'):
            self.verify()

    def test_different_bytecode_is_rejected(self):
        record = self.load('integration-1')
        record['main']['Product.class'] = 'changed'
        self.save('integration-1', record)
        with self.assertRaisesRegex(RuntimeError, 'compiled'):
            self.verify()

    def test_wrong_shard_is_rejected(self):
        self.xml(self.directory('integration-1'), 'tests.B')
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'wrong shard'):
            self.verify()

    def test_discovered_class_without_execution_is_rejected(self):
        for group in audit.GROUPS:
            record = self.load(group)
            record['plan']['integrationOwners'].append('tests.Missing')
            self.save(group, record)
        with self.assertRaisesRegex(RuntimeError, 'discovered'):
            self.verify()

    def test_unit_integration_duplicate_is_rejected(self):
        self.xml(self.directory('unit'), 'tests.B')
        self.refresh('unit')
        with self.assertRaisesRegex(RuntimeError, 'duplicated'):
            self.verify()

    def test_skipped_case_is_rejected(self):
        self.xml(self.directory('integration-1'), 'tests.A$Nested', skipped=True)
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'skip'):
            self.verify()

    def test_nested_class_assigned_elsewhere_is_rejected(self):
        for group in audit.GROUPS:
            record = self.load(group)
            record['plan']['classes']['tests/A$Nested.class'] = 2
            self.save(group, record)
        with self.assertRaisesRegex(RuntimeError, 'Nested'):
            self.verify()

    def test_one_xml_case_missing_from_same_class_is_rejected(self):
        self.rows('integration-1', [('tests.A$Nested', 'scenario')])
        self.refresh('integration-1')  # 잘못된 caseCount까지 재계산해도 독립 실행 ID와 다르다.
        with self.assertRaisesRegex(RuntimeError, 'Individual XML'):
            self.verify()

    def test_missing_static_case_in_trace_and_xml_is_rejected(self):
        trace = self.load_trace('integration-1')
        trace['nodes'].pop()
        trace['initialIds'].pop()
        trace['testCount'] = 1
        self.save_trace('integration-1', trace)
        self.rows('integration-1', [('tests.A$Nested', 'scenario')])
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'individual test/container missing'):
            self.verify()

    def test_parameterized_invocations_with_duplicate_names_are_accepted(self):
        self.parameterized()
        self.verify()

    def test_one_duplicate_display_name_xml_call_missing_is_rejected(self):
        self.parameterized()
        self.rows('integration-1', [('tests.A$Nested', 'scenario'), ('tests.A$Nested', 'same display name')])
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'Individual XML'):
            self.verify()

    def test_registered_dynamic_invocation_missing_from_trace_is_rejected(self):
        trace = self.parameterized()
        trace['nodes'].pop()
        trace['testCount'] = 2
        self.save_trace('integration-1', trace)
        self.rows('integration-1', [('tests.A$Nested', 'scenario'), ('tests.A$Nested', 'same display name')])
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'dynamically registered'):
            self.verify()

    def test_template_without_successful_completion_is_rejected(self):
        trace = self.parameterized()
        trace['nodes'][2].update(finished=0, status='PENDING')
        self.save_trace('integration-1', trace)
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'Unfinished'):
            self.verify()

    def test_aborted_invocation_is_rejected_even_with_successful_container(self):
        trace = self.parameterized()
        trace['nodes'][-1]['status'] = 'ABORTED'
        self.save_trace('integration-1', trace)
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'Unfinished or failed'):
            self.verify()

    def test_missing_test_plan_completion_is_rejected(self):
        trace = self.load_trace('integration-1')
        trace['complete'] = False
        self.save_trace('integration-1', trace)
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'incomplete execution'):
            self.verify()

    def test_missing_listener_evidence_is_rejected(self):
        (self.directory('integration-1') / 'execution.json').unlink()
        self.refresh('integration-1')
        with self.assertRaises(FileNotFoundError):
            self.verify()

    def test_template_with_no_invocations_is_rejected(self):
        trace = self.parameterized()
        trace['nodes'] = [n for n in trace['nodes'] if not n['dynamic']]
        trace.update(testCount=1, dynamicRegisteredCount=0)
        self.save_trace('integration-1', trace)
        self.rows('integration-1', [('tests.A$Nested', 'scenario')])
        self.refresh('integration-1')
        with self.assertRaisesRegex(RuntimeError, 'produced no invocations'):
            self.verify()


if __name__ == '__main__':
    unittest.main()
