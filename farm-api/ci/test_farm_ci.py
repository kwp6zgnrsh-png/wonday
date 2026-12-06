"""입력 감사의 실패 차단 검증. 실제 Gradle/JaCoCo/DB를 실행하지 않는다."""
from contextlib import redirect_stdout
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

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
        self.plan = {'schema': 1, 'shards': 2,
                     'classes': {'tests/A.class': 1, 'tests/A$Nested.class': 1, 'tests/B.class': 2},
                     'owners': {'tests.A': 1, 'tests.B': 2}, 'integrationOwners': ['tests.A', 'tests.B']}
        main = {'Product.class': hashlib.sha256(b'fixture-class').hexdigest()}
        tests = {k: hashlib.sha256(k.encode()).hexdigest() for k in self.plan['classes']}
        for group, classname in [('unit', 'tests.Unit'), ('integration-1', 'tests.A$Nested'), ('integration-2', 'tests.B')]:
            directory = self.build / 'ci-input' / group
            (directory / 'test-results').mkdir(parents=True)
            (directory / 'jacoco.exec').write_bytes(b'fixture-exec-not-real-jacoco')
            self.xml(directory, classname)
            if group == 'unit':
                (directory / 'classes').mkdir()
                (directory / 'classes/Product.class').write_bytes(b'fixture-class')
                (directory / 'farm.jar').write_bytes(b'fixture-jar')
            record = {'schema': 1, 'revision': 'fixture-only', 'group': group, 'plan': self.plan,
                      'main': main, 'tests': tests, 'caseCount': 1, 'files': audit.hashes(directory)}
            self.save(group, record)

    def directory(self, group):
        return self.build / 'ci-input' / group

    def load(self, group):
        return json.loads((self.directory(group) / 'manifest.json').read_text())

    def save(self, group, record):
        (self.directory(group) / 'manifest.json').write_text(json.dumps(record), encoding='utf-8')

    def refresh(self, group):
        record = self.load(group)
        files = audit.hashes(self.directory(group))
        files.pop('manifest.json', None)
        record['files'] = files
        self.save(group, record)

    @staticmethod
    def xml(directory, classname, skipped=False):
        body = '<skipped/>' if skipped else ''
        (directory / 'test-results/TEST-fixture.xml').write_text(
            '<testsuite failures="0" errors="0"><testcase classname="' + classname + '" name="scenario">' + body + '</testcase></testsuite>', encoding='utf-8')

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


if __name__ == '__main__':
    unittest.main()
