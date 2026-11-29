"""Network resilience must not rerun a failing compiler or test suite."""

from io import StringIO
import sys
import unittest
from unittest.mock import Mock, patch

from gradle_retry import BACKOFF_SECONDS, ROOT, rate_limited_dependency, run_gradle, run_once


RATE_LIMIT = """A problem occurred configuring project ':app'.
Could not resolve all artifacts for configuration 'classpath'.
Could not HEAD 'https://repo.maven.apache.org/maven2/example'.
Received status code 429 from server: Too Many Requests
BUILD FAILED in 12s
"""


class GradleRetryTest(unittest.TestCase):
    def run_commands(self, responses):
        execute, sleep = Mock(side_effect=responses), Mock()
        with patch("sys.stdout", new_callable=StringIO):
            code = run_gradle([":app:assembleDebug", "--no-daemon"], execute, sleep)
        return code, execute, sleep

    def test_success_is_run_once_with_original_arguments(self):
        code, execute, sleep = self.run_commands([(0, "BUILD SUCCESSFUL")])
        self.assertEqual(code, 0)
        wrapper = "gradlew.bat" if sys.platform == "win32" else "gradlew"
        execute.assert_called_once_with([str(ROOT / wrapper), ":app:assembleDebug", "--no-daemon"])
        sleep.assert_not_called()

    def test_dependency_429_retries_identical_command_after_backoff(self):
        code, execute, sleep = self.run_commands([(1, RATE_LIMIT), (0, "BUILD SUCCESSFUL")])
        self.assertEqual(code, 0)
        self.assertEqual(execute.call_count, 2)
        self.assertEqual(execute.call_args_list[0], execute.call_args_list[1])
        sleep.assert_called_once_with(20)

    def test_repeated_429_is_bounded_and_preserves_failure_exit_code(self):
        code, execute, sleep = self.run_commands([(7, RATE_LIMIT)] * 3)
        self.assertEqual(code, 7)
        self.assertEqual(execute.call_count, 3)
        self.assertEqual([call.args[0] for call in sleep.call_args_list], list(BACKOFF_SECONDS))

    def test_real_test_failure_is_not_retried_even_if_output_mentions_429(self):
        code, execute, sleep = self.run_commands([(1, RATE_LIMIT + "\nThere were failing tests")])
        self.assertEqual(code, 1)
        self.assertEqual(execute.call_count, 1)
        sleep.assert_not_called()

    def test_compile_errors_are_not_retried(self):
        for error in ("e: file:///Example.kt:3: Type mismatch", "Compilation failed"):
            with self.subTest(error=error):
                self.assertFalse(rate_limited_dependency(RATE_LIMIT + "\n" + error))

    def test_unrelated_failures_and_test_output_are_not_classified_as_dependency_429(self):
        for output in ("HTTP 429", "Could not GET file: Received status code 404",
                       "Could not resolve dependency: checksum mismatch", "Coverage below 70%"):
            with self.subTest(output=output):
                self.assertFalse(rate_limited_dependency(output))

    def test_a_nontransient_second_failure_stops_immediately(self):
        code, execute, sleep = self.run_commands([(1, RATE_LIMIT), (2, "Compilation failed")])
        self.assertEqual(code, 2)
        self.assertEqual(execute.call_count, 2)
        sleep.assert_called_once_with(20)

    def test_subprocess_streams_combined_output_and_keeps_exit_code(self):
        process = Mock(stdout=StringIO("first\nsecond\n"))
        process.wait.return_value = 9
        with patch("gradle_retry.subprocess.Popen", return_value=process) as popen:
            with patch("sys.stdout", new_callable=StringIO) as output:
                self.assertEqual(run_once(["gradlew", "help"]), (9, "first\nsecond\n"))
                self.assertEqual(output.getvalue(), "first\nsecond\n")
        self.assertEqual(popen.call_args.kwargs["cwd"], ROOT)
