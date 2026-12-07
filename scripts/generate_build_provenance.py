#!/usr/bin/env python3
"""
Modula Mobile — Build Provenance & Asset Integrity Generator
Generates and verifies cryptographic build provenance records for release APKs.
Distinguishes artifact integrity (file SHA-256) from publisher authenticity (certificate fingerprint),
source commit identity, build environment, and release authorization state.
"""

import sys
import os
import json
import hashlib
import argparse
from datetime import datetime, timezone
from typing import Dict, Any, Tuple, Optional, List

# Add scripts directory to path to reuse publish_distribution
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(REPO_ROOT, "scripts"))

from publish_distribution import (
    inspect_apk,
    compute_sha256,
    validate_fingerprint,
    APPROVED_PRODUCTION_FINGERPRINTS,
    BANNED_SIGNING_FINGERPRINTS
)


def create_build_provenance(
    apk_path: str,
    release_tag: str,
    commit_sha: str,
    workflow_ref: str = "refs/heads/main",
    environment_name: str = "production-release",
    builder_id: str = "github-actions/build-and-verify"
) -> Dict[str, Any]:
    """Generates a complete build provenance record for a built APK."""
    if not os.path.exists(apk_path):
        raise FileNotFoundError(f"Target APK not found: {apk_path}")

    apk_info = inspect_apk(apk_path)
    cert = apk_info.get("certificate")
    file_sha256 = apk_info.get("sha256", compute_sha256(apk_path))

    cert_sha256 = cert.get("sha256", "") if cert else ""
    is_compromised = cert.get("isCompromised", False) if cert else False
    is_approved = bool(cert_sha256 and cert_sha256 in APPROVED_PRODUCTION_FINGERPRINTS)

    provenance = {
        "schema_version": "1.0.0",
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "release_metadata": {
            "release_tag": release_tag,
            "target_commit_sha": commit_sha,
            "workflow_ref": workflow_ref,
            "target_environment": environment_name,
            "builder_id": builder_id
        },
        "artifact_integrity": {
            "file_name": os.path.basename(apk_path),
            "file_size_bytes": apk_info.get("size_bytes", os.path.getsize(apk_path)),
            "sha256": file_sha256,
            "abis": apk_info.get("abis", [])
        },
        "signing_identity": {
            "has_certificate": cert is not None,
            "subject_dn": cert.get("subjectDn") if cert else None,
            "cert_sha256": cert_sha256,
            "cert_sha1": cert.get("sha1", "") if cert else "",
            "key_algorithm": cert.get("keyAlgorithm") if cert else None,
            "schemes": cert.get("schemes", {}) if cert else {},
            "is_compromised_legacy": is_compromised,
            "is_approved_production": is_approved
        },
        "package_identity": {
            "is_debuggable": apk_info.get("is_debuggable", False),
            "has_migration_test": apk_info.get("has_migration_test", False)
        },
        "governance_status": {
            "allowlist_populated": len(APPROVED_PRODUCTION_FINGERPRINTS) > 0,
            "production_gate_verdict": "APPROVED" if (is_approved and not is_compromised) else "BLOCKED",
            "block_reason": (
                "Signing certificate is not in APPROVED_PRODUCTION_FINGERPRINTS (empty allowlist)"
                if not is_approved else (
                    "Signing certificate is on the quarantined BANNED_SIGNING_FINGERPRINTS list"
                    if is_compromised else None
                )
            )
        }
    }

    return provenance


def verify_build_provenance(
    provenance_path: str,
    apk_path: str,
    expected_commit_sha: Optional[str] = None
) -> Tuple[bool, List[str]]:
    """Verifies that an existing provenance file accurately reflects the APK and git commit."""
    errors = []
    if not os.path.exists(provenance_path):
        return False, [f"Provenance file not found: {provenance_path}"]
    if not os.path.exists(apk_path):
        return False, [f"Target APK not found: {apk_path}"]

    try:
        with open(provenance_path, "r", encoding="utf-8") as f:
            prov = json.load(f)
    except Exception as e:
        return False, [f"Failed to parse provenance JSON: {e}"]

    # 1. Verify artifact SHA-256
    actual_apk_sha = compute_sha256(apk_path)
    recorded_apk_sha = prov.get("artifact_integrity", {}).get("sha256")
    if actual_apk_sha != recorded_apk_sha:
        errors.append(f"Artifact SHA-256 mismatch: recorded '{recorded_apk_sha}', actual '{actual_apk_sha}'")

    # 2. Verify file size
    actual_size = os.path.getsize(apk_path)
    recorded_size = prov.get("artifact_integrity", {}).get("file_size_bytes")
    if actual_size != recorded_size:
        errors.append(f"Artifact size mismatch: recorded '{recorded_size}', actual '{actual_size}'")

    # 3. Verify signing certificate
    apk_info = inspect_apk(apk_path)
    cert = apk_info.get("certificate")
    actual_cert_sha = cert.get("sha256", "") if cert else ""
    recorded_cert_sha = prov.get("signing_identity", {}).get("cert_sha256", "")
    if actual_cert_sha != recorded_cert_sha:
        errors.append(f"Certificate SHA-256 mismatch: recorded '{recorded_cert_sha}', actual '{actual_cert_sha}'")

    # 4. Verify commit SHA if specified
    if expected_commit_sha:
        recorded_commit = prov.get("release_metadata", {}).get("target_commit_sha")
        if recorded_commit and recorded_commit != expected_commit_sha:
            errors.append(f"Commit SHA mismatch: recorded '{recorded_commit}', expected '{expected_commit_sha}'")

    return len(errors) == 0, errors


def main():
    parser = argparse.ArgumentParser(description="Modula Mobile Build Provenance Generator & Verifier")
    parser.add_argument("--apk", required=True, help="Path to the target APK")
    parser.add_argument("--tag", default="v1.0.26", help="Release tag name")
    parser.add_argument("--commit", default="HEAD", help="Commit SHA of candidate")
    parser.add_argument("--output", default="build_provenance.json", help="Path to output provenance JSON")
    parser.add_argument("--verify", action="store_true", help="Verify existing provenance file against APK")

    args = parser.parse_args()

    if args.verify:
        valid, errors = verify_build_provenance(args.output, args.apk, expected_commit_sha=args.commit if args.commit != "HEAD" else None)
        if valid:
            print(f"SUCCESS: Build provenance '{args.output}' matches APK '{args.apk}' perfectly.")
            sys.exit(0)
        else:
            print(f"ERROR: Build provenance verification failed:", file=sys.stderr)
            for err in errors:
                print(f"  - {err}", file=sys.stderr)
            sys.exit(1)
    else:
        prov = create_build_provenance(
            apk_path=args.apk,
            release_tag=args.tag,
            commit_sha=args.commit
        )
        with open(args.output, "w", encoding="utf-8") as f:
            json.dump(prov, f, indent=2)
        print(f"SUCCESS: Build provenance saved to '{args.output}'.")
        print(f"  APK SHA-256:     {prov['artifact_integrity']['sha256']}")
        print(f"  Certificate DN:  {prov['signing_identity']['subject_dn']}")
        print(f"  Cert SHA-256:    {prov['signing_identity']['cert_sha256']}")
        print(f"  Release Verdict: {prov['governance_status']['production_gate_verdict']}")
        sys.exit(0)


if __name__ == "__main__":
    main()
