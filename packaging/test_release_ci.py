import base64
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import release_ci as ci


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.jar = self.root / "NerveGear-Launcher-0.1.6.jar"
        with ZipFile(self.jar, "w") as archive:
            archive.writestr("assets/hmcl.properties", "hmcl.version=0.1.6\n")
            archive.writestr("META-INF/MANIFEST.MF", "Implementation-Version: 0.1.6\r\n")
            for asset in ci.ASSETS:
                archive.writestr("assets/sao-launcher/" + asset, b"ok")
            archive.writestr("assets/sao-launcher/unknown.jar", b"ignored")
        self.previous = self.root / "version.json"
        self.old = {"launcher": {"latest": "0.1.5", "min": "0.1.0"}, "sequence": 24,
                    "pack": {"version": "0.8.5"}, "updates": [{"from": "0.8.3"}]}
        self.previous.write_text(json.dumps(self.old))
        self.signature = self.root / "version.json.sig"
        self.signature.write_bytes(b"")

    def test_real_signature_and_changed_bytes(self):
        key = self.root / "test.pem"
        subprocess.run(["openssl", "genpkey", "-algorithm", "ED25519", "-out", key], check=True)
        pub = subprocess.check_output(["openssl", "pkey", "-in", key, "-pubout", "-outform", "DER"])
        sig = subprocess.check_output(["openssl", "pkeyutl", "-sign", "-rawin", "-inkey", key,
                                       "-in", self.previous])
        args = (self.previous, base64.b64encode(sig), base64.b64encode(pub))
        ci.verify(*args)
        self.previous.write_bytes(self.previous.read_bytes() + b" ")
        with self.assertRaises(subprocess.CalledProcessError):
            ci.verify(*args)

    def test_reject_bad_previous_signature(self):
        with self.assertRaises(ValueError):
            ci.policy(self.previous, self.jar)

    @patch("release_ci.verify")
    def test_only_launcher_and_sequence_change(self, verify):
        updated = json.loads(ci.policy(self.previous, self.jar))
        verify.assert_called_once()
        launcher = updated.pop("launcher")
        self.assertEqual(launcher["sha256"], ci.digest(self.jar))
        self.assertEqual(launcher["latest"], "0.1.6")
        self.assertEqual(launcher["min"], "0.1.0")
        self.old.pop("launcher")
        self.old["sequence"] += 1
        self.assertEqual(updated, self.old)

    @patch("release_ci.verify")
    def test_no_replay_or_downgrade(self, _):
        for version in ("0.1.6", "0.1.10"):
            self.old["launcher"]["latest"] = version
            self.previous.write_text(json.dumps(self.old))
            with self.assertRaises(ValueError):
                ci.policy(self.previous, self.jar)

    def test_only_pinned_assets(self):
        dest = self.root / "assets"
        with self.assertRaises(ValueError):
            ci.restore(self.jar, dest)
        self.assertFalse(dest.exists())
        with patch.object(ci, "BASELINE", ci.digest(self.jar)):
            ci.restore(self.jar, dest)
            ci.restore(self.jar, dest)
            self.assertFalse((dest / "unknown.jar").exists())
            (dest / "logo.png").write_bytes(b"local")
            with self.assertRaises(ValueError):
                ci.restore(self.jar, dest)
            self.assertEqual((dest / "logo.png").read_bytes(), b"local")
