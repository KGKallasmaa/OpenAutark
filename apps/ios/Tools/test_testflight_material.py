import base64
from datetime import datetime, timedelta, timezone
import os
from pathlib import Path
import subprocess
import sys
import unittest

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

from testflight_material import InvalidMaterial, PROFILES, REQUIRED, validate_inputs


class MaterialTest(unittest.TestCase):
    def setUp(self):
        key = ec.generate_private_key(ec.SECP256R1())
        now = datetime.now(timezone.utc)
        name = x509.Name([
            x509.NameAttribute(NameOID.COMMON_NAME, "Apple Distribution: Synthetic"),
            x509.NameAttribute(NameOID.ORGANIZATIONAL_UNIT_NAME, "ABCDEFGHIJ"),
        ])
        cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
                .public_key(key.public_key()).serial_number(1)
                .not_valid_before(now - timedelta(days=1)).not_valid_after(now + timedelta(days=1))
                .sign(key, hashes.SHA256()))
        self.cert = cert
        b64 = lambda data: base64.b64encode(data).decode("ascii")
        self.password = "synthetic-canary-47AD"
        self.wrong = "sensitive-test-canary-14FF"
        pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())
        self.env = {
            "APPLE_TEAM_ID": "ABCDEFGHIJ",
            "ASC_KEY_ID": "1234567890",
            "ASC_ISSUER_ID": "00000000-0000-0000-0000-111111111111",
            "ASC_KEY_P8_BASE64": b64(pem),
            "IOS_DISTRIBUTION_P12_PASSWORD": self.password,
            "IOS_DISTRIBUTION_P12_BASE64": b64(pkcs12.serialize_key_and_certificates(
                None, key, cert, None, serialization.BestAvailableEncryption(self.password.encode()))),
            **{name: b64(b"synthetic profile, not authenticated") for name in PROFILES},
        }

    def test_matches_identity(self):
        self.assertEqual(validate_inputs(self.env), self.cert.public_bytes(serialization.Encoding.DER))

    def test_every_missing_secret_names_only_the_input(self):
        for name in REQUIRED:
            with self.subTest(name=name), self.assertRaisesRegex(InvalidMaterial, f"^Missing Actions secrets: {name}$"):
                validate_inputs({k: v for k, v in self.env.items() if k != name})

    def test_team_mismatch(self):
        with self.assertRaisesRegex(InvalidMaterial, "does not match the configured team"):
            validate_inputs(self.env | {"APPLE_TEAM_ID": "9876543210"})

    def test_expired_certificate(self):
        future = datetime.now(timezone.utc) + timedelta(days=2)
        with self.assertRaisesRegex(InvalidMaterial, "outside its validity period"):
            validate_inputs(self.env, future)

    def test_cli_failure_does_not_echo_secrets(self):
        result = subprocess.run(
            [sys.executable, str(Path(__file__).with_name("testflight_material.py"))],
            env=os.environ | self.env | {"IOS_DISTRIBUTION_P12_PASSWORD": self.wrong},
            capture_output=True, text=True, check=False,
        )
        self.assertEqual(result.returncode, 1)
        self.assertIn("Cannot open distribution p12", result.stdout)
        self.assertEqual(result.stderr, "")
        for value in (self.password, self.wrong, self.env["IOS_DISTRIBUTION_P12_BASE64"], self.env["ASC_KEY_P8_BASE64"]):
            self.assertNotIn(value, result.stdout + result.stderr)
