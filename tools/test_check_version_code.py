import importlib.util
import io
import os
import sys
import unittest
from unittest import mock

SCRIPT = os.path.join(os.path.dirname(__file__), "check_version_code.py")
spec = importlib.util.spec_from_file_location("check_version_code", SCRIPT)
cvc = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cvc)


class TagVersionCodeTests(unittest.TestCase):
    def test_base_tag_v1_0_0(self):
        # 1 * 1000 + 0 * 100 + 0 = 1000
        self.assertEqual(cvc.tag_version_code("v1.0.0"), cvc.VERSION_CODE_BASE + 1000 * 10_000)

    def test_v1_0_16(self):
        # 1 * 1000 + 0 * 100 + 16 = 1016
        self.assertEqual(cvc.tag_version_code("v1.0.16"), 20_000_000 + 1016 * 10_000)

    def test_v1_0_100(self):
        # 1 * 1000 + 0 * 100 + 100 = 1100
        self.assertEqual(cvc.tag_version_code("v1.0.100"), 20_000_000 + 1100 * 10_000)

    def test_different_minor(self):
        # 2 * 1000 + 3 * 100 + 7 = 2307
        self.assertEqual(cvc.tag_version_code("v2.3.7"), 20_000_000 + 2307 * 10_000)

    def test_none_for_empty(self):
        self.assertIsNone(cvc.tag_version_code(""))

    def test_none_for_no_v(self):
        self.assertIsNone(cvc.tag_version_code("1.0.16"))

    def test_none_for_missing_patch(self):
        self.assertIsNone(cvc.tag_version_code("v1.0"))

    def test_none_for_extra_segments(self):
        self.assertIsNone(cvc.tag_version_code("v1.0.16.1"))

    def test_none_for_non_numeric(self):
        self.assertIsNone(cvc.tag_version_code("v1.0.x"))

    def test_deterministic_repeat(self):
        # Same input must always yield the same output.
        results = {cvc.tag_version_code("v1.0.16") for _ in range(1000)}
        self.assertEqual(len(results), 1)


class ConstantsTests(unittest.TestCase):
    def test_base_and_step(self):
        self.assertEqual(cvc.VERSION_CODE_BASE, 20_000_000)
        self.assertEqual(cvc.TAG_VERSION_STEP, 10_000)
        self.assertEqual(cvc.API_RETRIES, 3)


class MainFlowTests(unittest.TestCase):
    def _run_main(self, argv, env=None):
        env = env or {}
        old_argv = sys.argv
        old_env = dict(os.environ)
        sys.argv = argv
        os.environ.update(env)
        # remove keys not provided
        for k in ("GITHUB_REPOSITORY", "GITHUB_TOKEN"):
            if k not in env and k in os.environ:
                del os.environ[k]
        buf = io.StringIO()
        with mock.patch("sys.stdout", buf), mock.patch("sys.stderr", buf):
            try:
                cvc.main()
                code = 0
            except SystemExit as e:
                code = e.code if isinstance(e.code, int) else 1
        sys.argv = old_argv
        os.environ.clear()
        os.environ.update(old_env)
        return code, buf.getvalue()

    def test_missing_arg_exits_2(self):
        code, _ = self._run_main(["check_version_code.py"])
        self.assertEqual(code, 2)

    def test_no_release_skips(self):
        with mock.patch.object(cvc, "apk_version_code", return_value=123), \
             mock.patch.object(cvc, "github_get", return_value=None):
            code, out = self._run_main(
                ["check_version_code.py", "x.apk"],
                env={"GITHUB_REPOSITORY": "o/r"},
            )
        self.assertEqual(code, 0)
        self.assertIn("skipping", out)

    def test_unparseable_tag_skips(self):
        with mock.patch.object(cvc, "apk_version_code", return_value=123), \
             mock.patch.object(cvc, "github_get", return_value={"tag_name": "nightly"}):
            code, out = self._run_main(
                ["check_version_code.py", "x.apk"],
                env={"GITHUB_REPOSITORY": "o/r"},
            )
        self.assertEqual(code, 0)
        self.assertIn("does not match", out)

    def test_equal_fails(self):
        with mock.patch.object(cvc, "apk_version_code", return_value=30_160_000), \
             mock.patch.object(cvc, "github_get", return_value={"tag_name": "v1.0.16"}):
            code, _ = self._run_main(
                ["check_version_code.py", "x.apk"],
                env={"GITHUB_REPOSITORY": "o/r"},
            )
        self.assertEqual(code, 1)

    def test_lower_fails(self):
        with mock.patch.object(cvc, "apk_version_code", return_value=30_150_000), \
             mock.patch.object(cvc, "github_get", return_value={"tag_name": "v1.0.16"}):
            code, _ = self._run_main(
                ["check_version_code.py", "x.apk"],
                env={"GITHUB_REPOSITORY": "o/r"},
            )
        self.assertEqual(code, 1)

    def test_higher_passes(self):
        with mock.patch.object(cvc, "apk_version_code", return_value=30_170_000), \
             mock.patch.object(cvc, "github_get", return_value={"tag_name": "v1.0.16"}):
            code, out = self._run_main(
                ["check_version_code.py", "x.apk"],
                env={"GITHUB_REPOSITORY": "o/r"},
            )
        self.assertEqual(code, 0)
        self.assertIn("OK", out)


class GradleVersionCodeTests(unittest.TestCase):
    def test_no_tag_uses_commit_count(self):
        self.assertEqual(cvc.gradle_version_code("", 0, 5), 20_000_005)

    def test_no_tag_missing_commit_count(self):
        # None commit count is treated as zero.
        self.assertEqual(cvc.gradle_version_code("", 0, None), 20_000_000)

    def test_tag_with_commits(self):
        self.assertEqual(cvc.gradle_version_code("v1.0.16", 3, 999), 30_160_003)

    def test_commits_clamped_to_step(self):
        self.assertEqual(cvc.gradle_version_code("v1.0.16", 9999, 999), 30_169_999)

    def test_negative_commits_clamped_to_zero(self):
        self.assertEqual(cvc.gradle_version_code("v1.0.16", -5, 999), 30_160_000)

    def test_unparseable_tag_uses_commit_count(self):
        self.assertEqual(cvc.gradle_version_code("nightly", 3, 7), 20_000_007)

    def test_aliases_match(self):
        for fn in (cvc.computed_version_code, cvc.calculate_version_code, cvc.compute_version_code):
            self.assertEqual(fn("v1.0.16", 2, 1), cvc.gradle_version_code("v1.0.16", 2, 1))

    def test_deterministic_repeat(self):
        results = {cvc.gradle_version_code("v1.0.16", 4, 10) for _ in range(1000)}
        self.assertEqual(len(results), 1)


if __name__ == "__main__":
    unittest.main()
