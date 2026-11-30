"""Offline input checks only; no files written and no secret values printed."""
import base64
import os
import re
from datetime import datetime, timezone

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

P12 = "IOS_DISTRIBUTION_P12_BASE64"
PASSWORD = "IOS_DISTRIBUTION_P12_PASSWORD"
P8 = "ASC_KEY_P8_BASE64"
PROFILES = ("IOS_APP_PROFILE_BASE64", "IOS_WIDGET_PROFILE_BASE64", "IOS_SHARE_PROFILE_BASE64")
REQUIRED = ("APPLE_TEAM_ID", "ASC_KEY_ID", "ASC_ISSUER_ID", P8, P12, PASSWORD, *PROFILES)


class InvalidMaterial(ValueError):
    """Contains static diagnostic text, never user-provided values."""


def validate_inputs(env, now=None):
    missing = [name for name in REQUIRED if not env.get(name)]
    if missing:
        raise InvalidMaterial("Missing Actions secrets: " + ", ".join(missing))
    for name, pattern in (
        ("APPLE_TEAM_ID", r"[A-Z0-9]{10}"),
        ("ASC_KEY_ID", r"[A-Z0-9]{10}"),
        ("ASC_ISSUER_ID", r"[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"),
    ):
        if not re.fullmatch(pattern, env[name]):
            raise InvalidMaterial("Invalid format: " + name)

    def decoded(name):
        try:
            data = base64.b64decode(env[name], validate=True)
        except ValueError:
            raise InvalidMaterial("Invalid base64: " + name) from None
        if not data:
            raise InvalidMaterial("Empty decoded input: " + name)
        return data

    for name in PROFILES:
        decoded(name)
    pem = decoded(P8)
    try:
        upload_key = serialization.load_pem_private_key(pem, password=None)
    except (TypeError, ValueError):
        raise InvalidMaterial("ASC key is not an unencrypted PEM private key") from None
    if not isinstance(upload_key, ec.EllipticCurvePrivateKey) or not isinstance(upload_key.curve, ec.SECP256R1):
        raise InvalidMaterial("ASC key must be P-256")

    p12 = decoded(P12)
    if any(c in env[PASSWORD] for c in "\0\r\n"):
        raise InvalidMaterial("Invalid p12 password format")
    try:
        key, cert, _ = pkcs12.load_key_and_certificates(p12, env[PASSWORD].encode())
    except (TypeError, ValueError):
        raise InvalidMaterial("Cannot open distribution p12 with the supplied password") from None
    if key is None or cert is None:
        raise InvalidMaterial("Distribution p12 needs both certificate and private key")
    cn = cert.subject.get_attributes_for_oid(NameOID.COMMON_NAME)
    ou = cert.subject.get_attributes_for_oid(NameOID.ORGANIZATIONAL_UNIT_NAME)
    now = now or datetime.now(timezone.utc)
    if len(cn) != 1 or not cn[0].value.startswith("Apple Distribution:"):
        raise InvalidMaterial("Signing certificate is not Apple Distribution")
    if len(ou) != 1 or ou[0].value != env["APPLE_TEAM_ID"]:
        raise InvalidMaterial("Signing certificate does not match the configured team")
    if not cert.not_valid_before_utc <= now < cert.not_valid_after_utc:
        raise InvalidMaterial("Signing certificate is outside its validity period")
    der = serialization.Encoding.DER
    fmt = serialization.PublicFormat.SubjectPublicKeyInfo
    if key.public_key().public_bytes(der, fmt) != cert.public_key().public_bytes(der, fmt):
        raise InvalidMaterial("Private key does not match the signing certificate")
    return cert.public_bytes(der)


def main():
    try:
        validate_inputs(os.environ)
    except InvalidMaterial as exc:
        print(f"::error::{exc}")
        return 1
    except Exception:
        print("::error::Signing input validation failed")
        return 1
    print("Signing input syntax and certificate consistency checks passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
