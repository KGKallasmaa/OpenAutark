"""Offline test of the one-time setup helper: nothing is written without --apply or when the check fails.
Run: python3 apps/ios/Tools/test_set_repo_secrets.py"""
import io
import os
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

import set_repo_secrets as s
from testflight_material import REQUIRED, InvalidMaterial


class Setup(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.argv = []
        for option in s.FILES:
            path = Path(folder.name, option)
            path.write_bytes(b"canary-file-" + option.encode())
            self.argv += ["--" + option.replace("_", "-"), str(path)]
        environment = mock.patch.dict(os.environ, {"APPLE_TEAM_ID": "ABCDEFGHIJ", "ASC_KEY_ID": "1234567890",
                                                   "ASC_ISSUER_ID": "issuer", s.PASSWORD: "canary-password"})
        environment.start()
        self.addCleanup(environment.stop)

    def run_main(self, extra=(), validate=lambda values: None):
        out = io.StringIO()
        with mock.patch.object(s, "call") as call, mock.patch.object(s, "token", return_value="canary-token"), \
                mock.patch.object(s, "seal", return_value="sealed"), redirect_stdout(out):
            call.return_value = {"key": "k", "key_id": "1"}
            code = s.main([*self.argv, *extra], validate=validate)
        return code, call, out.getvalue()

    def test_the_names_are_exactly_what_the_workflow_reads(self):
        self.assertEqual(sorted([*s.FILES.values(), *s.FROM_ENV, s.PASSWORD]), sorted(REQUIRED))

    def test_without_apply_nothing_is_written(self):
        code, call, out = self.run_main()
        self.assertEqual((code, call.call_count), (0, 0))
        self.assertNotIn("canary", out)

    def test_apply_writes_each_secret_once(self):
        code, call, out = self.run_main(["--apply"])
        self.assertEqual(code, 0)
        written = [c.args[1].rsplit("/", 1)[1] for c in call.call_args_list if c.args[0] == "PUT"]
        self.assertEqual(sorted(written), sorted(REQUIRED))
        self.assertNotIn("canary", out)

    def test_failed_check_writes_nothing(self):
        def refuse(values):
            raise InvalidMaterial("static reason")
        with mock.patch.object(s, "call") as call, self.assertRaisesRegex(SystemExit, "not written: static reason"):
            s.main([*self.argv, "--apply"], validate=refuse)
        call.assert_not_called()


if __name__ == "__main__":
    unittest.main()
