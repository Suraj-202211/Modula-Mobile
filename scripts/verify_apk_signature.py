#!/usr/bin/env python3
"""
Modula Mobile — Authoritative APK Signature Verification & Security Gate
Invoked during release CI to verify APK signatures, inspect signing schemes (v1, v2, v3),
and enforce that no APK signed with compromised or unapproved keys can ever be published.
"""

import sys
import os
import re
import argparse
from typing import Optional

# Add repo root to python path to import authoritative distribution security gate
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(REPO_ROOT, "scripts"))

from publish_distribution import (
    inspect_apk,
    find_apksigner,
    validate_release_eligibility,
    BANNED_SIGNING_FINGERPRINTS,
    APPROVED_PRODUCTION_FINGERPRINTS
)


def infer_version_from_path(apk_path: str) -> str:
    """Attempts to infer semantic version string from APK filename (e.g. launcher-v1.0.27.apk)."""
    base = os.path.basename(apk_path)
    m = re.search(r"v?(\d+\.\d+\.\d+)", base)
    if m:
        return m.group(1)
    return "1.0.26"


def check_apk_signature(
    apk_path: str,
    is_production_gate: bool = True,
    version_name: Optional[str] = None,
    version_code: Optional[int] = None,
    require_apksigner: bool = False
) -> bool:
    """
    Verifies that the target APK:
    1. Contains valid v1/v2/v3 signing structures.
    2. Has a cryptographically extractable X.509 certificate.
    3. Is NOT signed with any banned / compromised key (e.g. CN=MovTery / 8adad0d5...).
    4. When in production gate mode, is signed with a key in APPROVED_PRODUCTION_FINGERPRINTS.
    5. Fails closed if require_apksigner is True and apksigner is missing.
    """
    if not os.path.exists(apk_path):
        print(f"ERROR: File not found: {apk_path}", file=sys.stderr)
        return False

    if require_apksigner:
        apksigner_path = find_apksigner()
        if not apksigner_path:
            print(
                "SECURITY BLOCK: Official Android apksigner tool is required for production signature "
                "verification but was not found in the environment.",
                file=sys.stderr
            )
            return False

    try:
        apk_info = inspect_apk(apk_path)
    except Exception as e:
        print(f"ERROR: Failed to inspect APK archive: {e}", file=sys.stderr)
        return False

    cert = apk_info.get("certificate")
    schemes = cert.get("schemes", {}) if cert else {}

    print(f"==================================================")
    print(f"Authoritative APK Signature Audit for: {os.path.basename(apk_path)}")
    print(f"==================================================")
    print(f"  v1 JAR signature files present: {schemes.get('v1', False)}")
    print(f"  v2 APK Signature Scheme verified:{schemes.get('v2', False)}")
    print(f"  v3 APK Signature Scheme verified:{schemes.get('v3', False)}")

    if not cert:
        print("ERROR: Target APK is unsigned or certificate could not be extracted!", file=sys.stderr)
        return False

    print(f"  Publisher Identity (Subject DN): {cert.get('subjectDn')}")
    print(f"  Key Algorithm:                   {cert.get('keyAlgorithm')}")
    print(f"  Certificate SHA-256 Fingerprint: {cert.get('sha256')}")
    print(f"  Certificate SHA-1 Fingerprint:   {cert.get('sha1')}")

    if cert.get("isCompromised"):
        print(
            f"\nSECURITY BLOCK: Target APK is signed with compromised legacy identity ({cert.get('subjectDn')}).\n"
            f"Automated release publishing is permanently blocked for this signing key!",
            file=sys.stderr
        )
        return False

    v_name = version_name or infer_version_from_path(apk_path)
    v_code = version_code or 26

    if is_production_gate:
        eligible, reason = validate_release_eligibility(
            apk_info=apk_info,
            version_name=v_name,
            version_code=v_code,
            is_staging=False
        )
        if not eligible:
            print(f"\nSECURITY BLOCK: Production eligibility gate failed: {reason}", file=sys.stderr)
            return False

    print("\nSUCCESS: Target APK signature verified and eligible for release.")
    return True


def main():
    parser = argparse.ArgumentParser(description="Modula Mobile Authoritative APK Signature Gate")
    parser.add_argument("apk_path", help="Path to target APK file")
    parser.add_argument("--staging", action="store_true", help="Run in staging mode (relaxes production allowlist)")
    parser.add_argument("--version-name", default=None, help="Expected version name (e.g. 1.0.27)")
    parser.add_argument("--version-code", type=int, default=None, help="Expected version code")
    parser.add_argument("--require-apksigner", action="store_true", help="Fail closed if official apksigner CLI is not found")

    args = parser.parse_args()

    is_prod = not args.staging

    passed = check_apk_signature(
        apk_path=args.apk_path,
        is_production_gate=is_prod,
        version_name=args.version_name,
        version_code=args.version_code,
        require_apksigner=args.require_apksigner
    )

    sys.exit(0 if passed else 1)


if __name__ == "__main__":
    main()
