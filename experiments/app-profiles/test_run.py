import contextlib
import io
from pathlib import Path
import sys
import tempfile
import unittest

from run import command


class CommandOutputTests(unittest.TestCase):
    def test_long_failure_preserves_the_original_error_in_progress_and_log(self):
        with tempfile.TemporaryDirectory() as temporary:
            log = Path(temporary) / "generate.log"
            child = (
                "print('ORIGINAL_FAILURE', flush=True); "
                "print('stack frame\\n' * 2500); raise SystemExit(7)"
            )
            with contextlib.redirect_stdout(io.StringIO()) as progress:
                with self.assertRaisesRegex(RuntimeError, "exit code 7"):
                    command([sys.executable, "-c", child], log)
            # The old 12 KB tail hid the actual error behind Gradle's stack trace.
            self.assertIn("\nORIGINAL_FAILURE\n", progress.getvalue())
            self.assertTrue(log.read_text(encoding="utf-8").startswith("ORIGINAL_FAILURE\n"))
            self.assertGreater(log.stat().st_size, 12_000)

    def test_successful_output_and_stderr_are_retained(self):
        with tempfile.TemporaryDirectory() as temporary:
            log = Path(temporary) / "command.log"
            child = "import sys; print('output', flush=True); print('diagnostic', file=sys.stderr)"
            with contextlib.redirect_stdout(io.StringIO()):
                result = command([sys.executable, "-c", child], log)
            self.assertEqual(result, "output\ndiagnostic\n")
            self.assertEqual(log.read_text(encoding="utf-8"), result)


if __name__ == "__main__":
    unittest.main()
