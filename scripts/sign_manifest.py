#!/usr/bin/env python3
"""
Modula Mobile — Ed25519 Release Manifest Signer & Verifier

Signs and verifies the exact bytes of `release.json` and `patches.json` using
detached Ed25519 signature envelopes (`*.sig`), matching Android's
`ManifestSignatureVerifier`.
"""

import argparse
import base64
import hashlib
import json
import os
import sys
from typing import Tuple

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import (
    Ed25519PrivateKey,
    Ed25519PublicKey,
)

SCHEMA_VERSION = 1
ALGORITHM = "Ed25519"
SIGNATURE_DOMAIN_PREFIX = "MODULA-OTA-MANIFEST-V1"
VALID_TARGETS = {"release.json", "patches.json"}


def build_signed_message(target: str, manifest_bytes: bytes) -> bytes:
    header = f"{SIGNATURE_DOMAIN_PREFIX}\n{target}\n".encode("utf-8")
    return header + manifest_bytes


def sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def load_private_key(raw_or_pem: str) -> Ed25519PrivateKey:
    text = raw_or_pem.strip()
    if not text:
        raise ValueError("Ed25519 private key input is empty.")
    if "BEGIN PRIVATE KEY" in text:
        key = serialization.load_pem_private_key(text.encode("utf-8"), password=None)
        if not isinstance(key, Ed25519PrivateKey):
            raise ValueError("PEM private key is not an Ed25519 key.")
        return key

    raw = base64.b64decode(text)
    if len(raw) == 32:
        return Ed25519PrivateKey.from_private_bytes(raw)
    if len(raw) == 64:
        # Support 64-byte seed+public representation by taking the 32-byte seed.
        return Ed25519PrivateKey.from_private_bytes(raw[:32])
    raise ValueError(f"Expected 32-byte raw Ed25519 seed or PEM PKCS8 key, got {len(raw)} bytes.")


def load_public_key(raw_or_pem: str) -> Ed25519PublicKey:
    text = raw_or_pem.strip()
    if not text:
        raise ValueError("Ed25519 public key input is empty.")
    if "BEGIN PUBLIC KEY" in text:
        key = serialization.load_pem_public_key(text.encode("utf-8"))
        if not isinstance(key, Ed25519PublicKey):
            raise ValueError("PEM public key is not an Ed25519 key.")
        return key

    raw = base64.b64decode(text)
    if len(raw) != 32:
        raise ValueError(f"Expected 32-byte raw Ed25519 public key, got {len(raw)} bytes.")
    return Ed25519PublicKey.from_public_bytes(raw)


def sign_manifest_bytes(
    manifest_bytes: bytes,
    target: str,
    key_id: str,
    private_key: Ed25519PrivateKey,
) -> dict:
    if not manifest_bytes:
        raise ValueError("Cannot sign empty manifest bytes.")
    if target not in VALID_TARGETS:
        raise ValueError(f"Unsupported manifest target '{target}'. Expected one of {sorted(VALID_TARGETS)}.")
    if not key_id or not key_id.strip():
        raise ValueError("key_id must not be blank.")

    signature = private_key.sign(build_signed_message(target, manifest_bytes))
    return {
        "schemaVersion": SCHEMA_VERSION,
        "algorithm": ALGORITHM,
        "keyId": key_id.strip(),
        "target": target,
        "sha256": sha256_hex(manifest_bytes),
        "signature": base64.b64encode(signature).decode("ascii"),
    }


def verify_manifest_bytes(
    manifest_bytes: bytes,
    envelope: dict,
    expected_target: str,
    public_key: Ed25519PublicKey,
    expected_key_id: str = "",
) -> Tuple[bool, str]:
    if not manifest_bytes:
        return False, "Manifest payload is empty."
    if envelope.get("schemaVersion") != SCHEMA_VERSION:
        return False, f"Unsupported schemaVersion: {envelope.get('schemaVersion')}"
    if envelope.get("algorithm") != ALGORITHM:
        return False, f"Unsupported algorithm: {envelope.get('algorithm')}"
    if envelope.get("target") != expected_target:
        return False, f"Target mismatch: got '{envelope.get('target')}', expected '{expected_target}'"
    if expected_key_id and envelope.get("keyId") != expected_key_id:
        return False, f"keyId mismatch: got '{envelope.get('keyId')}', expected '{expected_key_id}'"

    actual_sha = sha256_hex(manifest_bytes)
    if str(envelope.get("sha256", "")).lower() != actual_sha:
        return False, "SHA-256 mismatch between manifest bytes and signature envelope."

    try:
        sig_bytes = base64.b64decode(envelope.get("signature", ""))
    except Exception as e:
        return False, f"Invalid base64 signature: {e}"

    if len(sig_bytes) != 64:
        return False, f"Invalid Ed25519 signature length: {len(sig_bytes)}"

    try:
        public_key.verify(sig_bytes, build_signed_message(expected_target, manifest_bytes))
    except InvalidSignature:
        return False, "Ed25519 cryptographic signature verification failed."

    return True, f"Verified {expected_target} (keyId={envelope.get('keyId')}, sha256={actual_sha})"


def generate_keypair(private_out: str, key_id: str) -> None:
    if os.path.exists(private_out):
        raise FileExistsError(f"Refusing to overwrite existing private key file: {private_out}")
    private_key = Ed25519PrivateKey.generate()
    public_key = private_key.public_key()

    priv_b64 = base64.b64encode(
        private_key.private_bytes(
            encoding=serialization.Encoding.Raw,
            format=serialization.PrivateFormat.Raw,
            encryption_algorithm=serialization.NoEncryption(),
        )
    ).decode("ascii")
    pub_b64 = base64.b64encode(
        public_key.public_bytes(
            encoding=serialization.Encoding.Raw,
            format=serialization.PublicFormat.Raw,
        )
    ).decode("ascii")

    os.makedirs(os.path.dirname(os.path.abspath(private_out)), exist_ok=True)
    with open(private_out, "w", encoding="utf-8") as f:
        f.write(priv_b64 + "\n")
    try:
        os.chmod(private_out, 0o600)
    except OSError:
        pass

    print(f"Private key (32-byte raw Base64) saved outside repo to: {private_out}")
    print(f"Store this value ONLY in GitHub Secret MODULA_MANIFEST_ED25519_PRIVATE_KEY.")
    print(f"Set GitHub Secret/var MODULA_MANIFEST_KEY_ID={key_id}")
    print("\nPin this public key entry in ManifestTrustPolicy.PINNED_KEYS:")
    print(f'  "{key_id}" to PinnedManifestKey(keyId = "{key_id}", publicKeyBase64 = "{pub_b64}")')


def main() -> int:
    parser = argparse.ArgumentParser(description="Sign or verify Ed25519 OTA manifest signatures")
    sub = parser.add_subparsers(dest="command", required=True)

    gen = sub.add_parser("generate", help="Generate a new Ed25519 keypair")
    gen.add_argument("--key-id", required=True, help="Key identifier (e.g. modula-ota-2026-k1)")
    gen.add_argument("--private-out", required=True, help="Output file path for private key (outside git repo)")

    sign = sub.add_parser("sign", help="Sign a manifest file")
    sign.add_argument("--input", required=True, help="Path to manifest JSON (exact bytes are signed)")
    sign.add_argument("--target", required=True, choices=sorted(VALID_TARGETS), help="Expected manifest filename")
    sign.add_argument("--key-id", required=True, help="Key ID matching ManifestTrustPolicy.PINNED_KEYS")
    sign.add_argument("--output", required=True, help="Output .sig file path")

    ver = sub.add_parser("verify", help="Verify a manifest file against its .sig envelope")
    ver.add_argument("--input", required=True, help="Path to manifest JSON")
    ver.add_argument("--sig", required=True, help="Path to .sig JSON envelope")
    ver.add_argument("--target", required=True, choices=sorted(VALID_TARGETS), help="Expected manifest filename")
    ver.add_argument("--public-key", required=True, help="Base64 32-byte raw or PEM Ed25519 public key")
    ver.add_argument("--key-id", default="", help="Optional expected keyId")

    args = parser.parse_args()

    if args.command == "generate":
        generate_keypair(args.private_out, args.key_id)
        return 0

    if args.command == "sign":
        raw_key = os.environ.get("MODULA_MANIFEST_ED25519_PRIVATE_KEY", "")
        if not raw_key:
            print("ERROR: MODULA_MANIFEST_ED25519_PRIVATE_KEY environment variable is not set.", file=sys.stderr)
            return 1
        private_key = load_private_key(raw_key)
        with open(args.input, "rb") as f:
            manifest_bytes = f.read()
        envelope = sign_manifest_bytes(manifest_bytes, args.target, args.key_id, private_key)
        tmp_path = args.output + ".tmp"
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(envelope, f, indent=2)
            f.write("\n")
        os.replace(tmp_path, args.output)
        print(f"Signed {args.input} -> {args.output} (keyId={args.key_id}, sha256={envelope['sha256']})")
        return 0

    if args.command == "verify":
        public_key = load_public_key(args.public_key)
        with open(args.input, "rb") as f:
            manifest_bytes = f.read()
        with open(args.sig, "r", encoding="utf-8") as f:
            envelope = json.load(f)
        ok, msg = verify_manifest_bytes(manifest_bytes, envelope, args.target, public_key, args.key_id)
        if not ok:
            print(f"ERROR: {msg}", file=sys.stderr)
            return 1
        print(msg)
        return 0

    return 1


if __name__ == "__main__":
    sys.exit(main())
