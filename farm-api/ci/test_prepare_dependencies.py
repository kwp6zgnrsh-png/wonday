"""429 재시도 정책만 대역으로 검증한다. Gradle/네트워크/DB는 실행하지 않는다."""
import importlib.util
from pathlib import Path
import unittest
from unittest.mock import Mock

spec = importlib.util.spec_from_file_location('prepare_dependencies', Path(__file__).with_name('prepare_dependencies.py'))
preflight = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preflight)


class DependencyRetryTest(unittest.TestCase):
    def exercise(self, responses):
        run, sleep, report = Mock(side_effect=responses), Mock(), Mock()
        code = preflight.prepare(run=run, sleep=sleep, jitter=lambda lower, upper: 0, report=report)
        return code, run, sleep, report

    def test_success_runs_once_without_wait(self):
        code, run, sleep, _ = self.exercise([(0, False)])
        self.assertEqual(code, 0)
        self.assertEqual(run.call_count, 1)
        sleep.assert_not_called()

    def test_429_then_success_waits_before_second_attempt(self):
        code, run, sleep, _ = self.exercise([(1, True), (0, False)])
        self.assertEqual((code, run.call_count), (0, 2))
        sleep.assert_called_once_with(60)

    def test_success_on_third_attempt_uses_increasing_backoff(self):
        code, run, sleep, _ = self.exercise([(1, True), (1, True), (0, False)])
        self.assertEqual((code, run.call_count), (0, 3))
        self.assertEqual([call.args[0] for call in sleep.call_args_list], [60, 120])

    def test_exhausted_429_returns_failure_after_three_attempts(self):
        code, run, sleep, report = self.exercise([(1, True), (1, True), (2, True)])
        self.assertEqual((code, run.call_count), (2, 3))
        self.assertEqual(sleep.call_count, 2)
        self.assertEqual(report.call_args.args[0]['waitSeconds'], 0)

    def test_non_429_failure_is_not_retried(self):
        code, run, sleep, _ = self.exercise([(1, False)])
        self.assertEqual((code, run.call_count), (1, 1))
        sleep.assert_not_called()

    def test_non_429_after_429_stops_immediately(self):
        code, run, sleep, _ = self.exercise([(1, True), (42, False)])
        self.assertEqual((code, run.call_count), (42, 2))
        self.assertEqual(sleep.call_count, 1)

    def test_cancellation_is_not_retried_even_after_429_line(self):
        for code in (130, 137, 143):
            with self.subTest(code=code):
                actual, run, sleep, _ = self.exercise([(code, True)])
                self.assertEqual((actual, run.call_count), (code, 1))
                sleep.assert_not_called()
        run, sleep = Mock(side_effect=KeyboardInterrupt), Mock()
        with self.assertRaises(KeyboardInterrupt):
            preflight.prepare(run=run, sleep=sleep)
        self.assertEqual(run.call_count, 1)
        sleep.assert_not_called()

    def test_gradle_429_diagnostics_are_recognized(self):
        for line in ('Received status code 429 from server: Too Many Requests', 'HTTP/1.1 429', 'HTTP 429', '429 Too Many Requests'):
            with self.subTest(line=line):
                self.assertIsNotNone(preflight.RATE_LIMIT.search(line))

    def test_other_failures_and_test_counts_are_not_rate_limits(self):
        for line in ('Received status code 503', '429 tests completed, 1 failed', 'BUILD FAILED', 'assertion failed', 'timeout'):
            with self.subTest(line=line):
                self.assertIsNone(preflight.RATE_LIMIT.search(line))

    def test_only_dependency_preparation_can_be_invoked(self):
        command = preflight.gradle_command()
        self.assertEqual(command[1:], ['--no-daemon', '--console=plain', 'ciResolveDependencies'])
        self.assertTrue(Path(command[0]).name in ('gradlew', 'gradlew.bat'))


if __name__ == '__main__':
    unittest.main()
