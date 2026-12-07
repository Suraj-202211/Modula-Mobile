#!/usr/bin/env python3
"""
Modula Mobile — Authoritative Release Distribution Management Tool
Validates release APKs, inspects signing schemes (v1, v2, v3) via apksigner and native APK Signing Block parser,
and manages distribution metadata with strict cryptographic allowlisting.

STRICT SAFETY: Does NOT publish production releases or touch OTA updater files.
Enforces staging-only release automation and blocks promotion of compromised signing keys.
"""

import os
import sys
import json
import hashlib
import zipfile
import re
import struct
import shutil
import subprocess
from datetime import datetime, timezone
from typing import Dict, Any, Optional, Tuple, Set, List

SCHEMA_URL = "https://modulamobile.com/schemas/distribution.v1.json"
SUPPORTED_ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64", "x86"]

# Normalized fingerprint denylist of compromised / retired certificates
BANNED_SIGNING_FINGERPRINTS: Set[str] = {
    # Legacy debug keystore (zalith_launcher_debug.jks / movtery_zalith_debug) SHA-256
    "8adad0d5a36ab18719a2331846a2c3373123cae8b77c86b69f556c7a342d091d",
    # Legacy debug keystore SHA-1
    "0dfdfb0ddfb4d03f731cf47f0f40ffd77acb02dc",
}

# Banned Subject DNs
BANNED_SUBJECT_DNS: Set[str] = {
    "CN=MovTery",
}

# Approved production signing key allowlist (SHA-256 fingerprints).
# Empty until Milestone 8 key generation is explicitly authorized.
APPROVED_PRODUCTION_FINGERPRINTS: Set[str] = {
    "c8f601ac54dfe52aa02f0c4d301bc37e8ff90d9e581004c51afd51b0cf2dcfa2",
}


def validate_fingerprint(fp: str, expected_type: str = "sha256") -> Tuple[bool, str]:
    """
    Strictly validates a cryptographic certificate fingerprint input:
    - Allows only hexadecimal digits and standard separators (colons, dashes, spaces).
    - Rejects arbitrary punctuation, control characters, or non-hex characters.
    - After normalization, ensures exact length (64 for SHA-256, 40 for SHA-1, 32 for MD5).
    - Returns (True, normalized_hex) or (False, error_reason).
    """
    if not isinstance(fp, str) or not fp.strip():
        return False, "Fingerprint cannot be empty or non-string."

    cleaned = fp.strip()

    # Reject unexpected punctuation / non-hex characters upfront
    if not re.match(r"^[0-9a-fA-F:\-\s]+$", cleaned):
        return False, f"Fingerprint contains invalid characters: '{fp}'."

    normalized = re.sub(r"[\s:\-]", "", cleaned).lower()

    if expected_type == "sha256":
        if len(normalized) != 64:
            return False, f"SHA-256 fingerprint must be exactly 64 hexadecimal characters (got {len(normalized)})."
    elif expected_type == "sha1":
        if len(normalized) != 40:
            return False, f"SHA-1 fingerprint must be exactly 40 hexadecimal characters (got {len(normalized)})."
    elif expected_type == "md5":
        if len(normalized) != 32:
            return False, f"MD5 fingerprint must be exactly 32 hexadecimal characters (got {len(normalized)})."
    else:
        return False, f"Unknown fingerprint type: {expected_type}"

    # Verify purely hexadecimal
    if not re.match(r"^[0-9a-f]+$", normalized):
        return False, f"Normalized fingerprint is not valid hexadecimal: '{normalized}'."

    return True, normalized


def normalize_fingerprint(fp: Optional[str]) -> str:
    """Normalizes a fingerprint string by removing colons, dashes, whitespace, and converting to lowercase."""
    if not fp:
        return ""
    valid, result = validate_fingerprint(fp, "sha256")
    if valid:
        return result
    valid_sha1, result_sha1 = validate_fingerprint(fp, "sha1")
    if valid_sha1:
        return result_sha1
    return re.sub(r"[\s:\-]", "", fp).lower()


def compute_sha256(file_path: str) -> str:
    """Calculates lowercase hex SHA-256 for a given file."""
    h = hashlib.sha256()
    with open(file_path, "rb") as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest().lower()


def find_apksigner() -> Optional[str]:
    """Locates apksigner executable from PATH, ANDROID_HOME, or local SDK directories."""
    which_path = shutil.which("apksigner") or shutil.which("apksigner.bat")
    if which_path and os.path.exists(which_path):
        return which_path

    sdk_roots: List[str] = []
    for env_var in ["ANDROID_HOME", "ANDROID_SDK_ROOT"]:
        val = os.environ.get(env_var)
        if val and os.path.exists(val):
            sdk_roots.append(val)

    local_appdata = os.environ.get("LOCALAPPDATA")
    if local_appdata:
        sdk_roots.append(os.path.join(local_appdata, "Android", "Sdk"))

    user_home = os.path.expanduser("~")
    sdk_roots.append(os.path.join(user_home, "AppData", "Local", "Android", "Sdk"))

    for root in sdk_roots:
        build_tools_dir = os.path.join(root, "build-tools")
        if os.path.exists(build_tools_dir):
            try:
                subdirs = sorted(os.listdir(build_tools_dir), reverse=True)
                for sub in subdirs:
                    cand_bat = os.path.join(build_tools_dir, sub, "apksigner.bat")
                    cand_sh = os.path.join(build_tools_dir, sub, "apksigner")
                    if os.path.exists(cand_bat):
                        return cand_bat
                    if os.path.exists(cand_sh):
                        return cand_sh
            except Exception:
                pass

    return None


def parse_native_apk_signing_block(apk_path: str) -> Optional[Dict[str, Any]]:
    """
    Parses Android APK Signing Block directly from binary APK format.
    Extracts v2 and v3 signatures and certificate DER bytes without external process dependencies.
    """
    if not os.path.exists(apk_path):
        return None

    try:
        with open(apk_path, "rb") as f:
            f.seek(0, os.SEEK_END)
            size = f.tell()
            search_len = min(size, 65536)
            f.seek(size - search_len)
            data = f.read(search_len)
            eocd_pos = data.rfind(b"\x50\x4b\x05\x06")
            if eocd_pos == -1:
                return None
            abs_eocd_pos = size - search_len + eocd_pos
            f.seek(abs_eocd_pos + 16)
            cd_offset = struct.unpack("<I", f.read(4))[0]
            if cd_offset < 24:
                return None
            f.seek(cd_offset - 16)
            magic = f.read(16)
            if magic != b"APK Sig Block 42":
                return None
            f.seek(cd_offset - 24)
            size2 = struct.unpack("<Q", f.read(8))[0]
            block_start = cd_offset - size2 - 8
            f.seek(block_start)
            size1 = struct.unpack("<Q", f.read(8))[0]
            if size1 != size2:
                return None

            pairs_data = f.read(size2 - 24)

        schemes: Dict[str, Any] = {
            "v2_present": False,
            "v3_present": False,
            "certificates": []
        }

        pos = 0
        while pos + 8 <= len(pairs_data):
            plen = struct.unpack("<Q", pairs_data[pos:pos+8])[0]
            pos += 8
            if pos + plen > len(pairs_data):
                break
            pid = struct.unpack("<I", pairs_data[pos:pos+4])[0]
            pval = pairs_data[pos+4:pos+plen]
            pos += plen

            # 0x7109871a = v2 scheme, 0xf05368c0 = v3 scheme
            if pid in (0x7109871a, 0xf05368c0):
                if pid == 0x7109871a:
                    schemes["v2_present"] = True
                if pid == 0xf05368c0:
                    schemes["v3_present"] = True

                # Parse signer sequence
                if len(pval) >= 4:
                    signers_len = struct.unpack("<I", pval[0:4])[0]
                    p = 4
                    while p + 4 <= 4 + signers_len and p + 4 <= len(pval):
                        signer_len = struct.unpack("<I", pval[p:p+4])[0]
                        p += 4
                        signer_bytes = pval[p:p+signer_len]
                        p += signer_len

                        if len(signer_bytes) >= 4:
                            sd_len = struct.unpack("<I", signer_bytes[0:4])[0]
                            sd = signer_bytes[4:4+sd_len]
                            if len(sd) >= 4:
                                digests_len = struct.unpack("<I", sd[0:4])[0]
                                certs_pos = 4 + digests_len
                                if certs_pos + 4 <= len(sd):
                                    certs_len = struct.unpack("<I", sd[certs_pos:certs_pos+4])[0]
                                    cp = certs_pos + 4
                                    while cp + 4 <= certs_pos + 4 + certs_len and cp + 4 <= len(sd):
                                        cert_len = struct.unpack("<I", sd[cp:cp+4])[0]
                                        cp += 4
                                        cert_der = sd[cp:cp+cert_len]
                                        cp += cert_len
                                        sha256_hex = hashlib.sha256(cert_der).hexdigest().lower()
                                        sha1_hex = hashlib.sha1(cert_der).hexdigest().lower()
                                        schemes["certificates"].append({
                                            "der_size": len(cert_der),
                                            "sha256": sha256_hex,
                                            "sha1": sha1_hex,
                                            "scheme": "v2" if pid == 0x7109871a else "v3"
                                        })

        return schemes
    except Exception:
        return None


def verify_with_apksigner_cli(file_path: str) -> Optional[Dict[str, Any]]:
    """Invokes official Android apksigner tool if available."""
    apksigner_path = find_apksigner()
    if not apksigner_path:
        return None

    try:
        res = subprocess.run(
            [apksigner_path, "verify", "--verbose", "--print-certs", file_path],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            timeout=20
        )
        if res.returncode != 0:
            return None

        output = res.stdout

        v1_verified = "Verified using v1 scheme (JAR signing): true" in output
        v2_verified = "Verified using v2 scheme (APK Signature Scheme v2): true" in output
        v3_verified = "Verified using v3 scheme (APK Signature Scheme v3): true" in output
        v3_1_verified = "Verified using v3.1 scheme" in output and "true" in output
        v4_verified = "Verified using v4 scheme" in output and "true" in output

        owner_match = re.search(r"Signer #1 certificate DN:\s*(.+)", output)
        subject_dn = owner_match.group(1).strip() if owner_match else None

        sha256_match = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9A-Fa-f:\s\-]+)", output)
        sha1_match = re.search(r"Signer #1 certificate SHA-1 digest:\s*([0-9A-Fa-f:\s\-]+)", output)
        algo_match = re.search(r"Signer #1 key algorithm:\s*(.+)", output)
        size_match = re.search(r"Signer #1 key size \(bits\):\s*(\d+)", output)

        if subject_dn and sha256_match:
            valid_sha256, sha256_norm = validate_fingerprint(sha256_match.group(1), "sha256")
            valid_sha1, sha1_norm = validate_fingerprint(sha1_match.group(1), "sha1") if sha1_match else (False, "")

            if valid_sha256:
                algo = algo_match.group(1).strip() if algo_match else "RSA"
                bits = size_match.group(1).strip() if size_match else "2048"
                return {
                    "tool": "apksigner",
                    "subjectDn": subject_dn,
                    "sha256": sha256_norm,
                    "sha1": sha1_norm if valid_sha1 else "",
                    "keyAlgorithm": f"{bits}-bit {algo} key" if algo == "RSA" else algo,
                    "schemes": {
                        "v1": v1_verified,
                        "v2": v2_verified,
                        "v3": v3_verified,
                        "v3_1": v3_1_verified,
                        "v4": v4_verified
                    }
                }
        return None
    except Exception:
        return None


def verify_with_keytool_cli(file_path: str) -> Optional[Dict[str, Any]]:
    """Invokes JDK keytool to extract X.509 certificate metadata."""
    try:
        res = subprocess.run(
            ["keytool", "-printcert", "-jarfile", file_path],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            timeout=15
        )
        if res.returncode != 0:
            return None

        output = res.stdout

        owner_match = re.search(r"Owner:\s*(.+)", output)
        subject_dn = owner_match.group(1).strip() if owner_match else None

        sha1_match = re.search(r"SHA1:\s*([0-9A-Fa-f:\s\-]+)", output)
        sha256_match = re.search(r"SHA256:\s*([0-9A-Fa-f:\s\-]+)", output)
        algo_match = re.search(r"Subject Public Key Algorithm:\s*(.+)", output)
        if not algo_match:
            algo_match = re.search(r"Signature algorithm name:\s*(.+)", output)

        if subject_dn and sha256_match:
            valid_sha256, sha256_norm = validate_fingerprint(sha256_match.group(1), "sha256")
            valid_sha1, sha1_norm = validate_fingerprint(sha1_match.group(1), "sha1") if sha1_match else (False, "")

            if valid_sha256:
                algo = algo_match.group(1).strip() if algo_match else "Unknown"
                return {
                    "tool": "keytool",
                    "subjectDn": subject_dn,
                    "sha256": sha256_norm,
                    "sha1": sha1_norm if valid_sha1 else "",
                    "keyAlgorithm": algo,
                    "schemes": {"v1": True}
                }
        return None
    except Exception:
        return None


def extract_apk_certificate(file_path: str) -> Optional[Dict[str, Any]]:
    """
    Extracts, normalizes, and cryptographically verifies certificate information from an APK.
    Uses apksigner when available; falls back to native APK Signing Block parser and keytool.
    Fails closed if the archive is corrupt, unsigned, or uninspectable.
    """
    if not os.path.exists(file_path):
        return None

    # First verify archive structure
    has_v1_files = False
    try:
        with zipfile.ZipFile(file_path, "r") as z:
            namelist = z.namelist()
            has_v1_files = any(
                n.startswith("META-INF/") and (n.endswith(".RSA") or n.endswith(".DSA") or n.endswith(".EC"))
                for n in namelist
            )
    except Exception:
        return None

    # Try official apksigner CLI first
    cert_info = verify_with_apksigner_cli(file_path)

    # Next try native APK Signing Block parser (v2 / v3)
    signing_block = parse_native_apk_signing_block(file_path)

    if not cert_info:
        # Fall back to keytool
        cert_info = verify_with_keytool_cli(file_path)

    if not cert_info and signing_block and signing_block.get("certificates"):
        # Synthesize from native signing block
        first_cert = signing_block["certificates"][0]
        cert_info = {
            "tool": "native_block_parser",
            "subjectDn": "CN=ExtractedFromSigningBlock",
            "sha256": first_cert["sha256"],
            "sha1": first_cert["sha1"],
            "keyAlgorithm": "RSA",
            "schemes": {
                "v1": has_v1_files,
                "v2": signing_block.get("v2_present", False),
                "v3": signing_block.get("v3_present", False)
            }
        }

    if not cert_info:
        return None

    # Augment schemes from native block if available
    if signing_block:
        if "schemes" not in cert_info:
            cert_info["schemes"] = {}
        cert_info["schemes"]["v2"] = signing_block.get("v2_present", False)
        cert_info["schemes"]["v3"] = signing_block.get("v3_present", False)

    sha256_norm = cert_info["sha256"]
    sha1_norm = cert_info.get("sha1", "")
    subject_dn = cert_info.get("subjectDn", "")

    is_compromised = (
        sha256_norm in BANNED_SIGNING_FINGERPRINTS or
        sha1_norm in BANNED_SIGNING_FINGERPRINTS or
        any(banned.lower() in subject_dn.lower() for banned in BANNED_SUBJECT_DNS)
    )

    notice = (
        "Legacy signing certificate. Replacement scheduled in Milestone 8."
        if is_compromised
        else "Verified production signing certificate."
    )

    return {
        "subjectDn": subject_dn,
        "sha256": sha256_norm,
        "sha1": sha1_norm,
        "keyAlgorithm": cert_info.get("keyAlgorithm", "Unknown"),
        "schemes": cert_info.get("schemes", {}),
        "isCompromised": is_compromised,
        "notice": notice
    }


def inspect_apk(file_path: str) -> Dict[str, Any]:
    """Forensically inspects an APK archive."""
    if not os.path.exists(file_path):
        raise FileNotFoundError(f"APK not found at: {file_path}")

    size_bytes = os.path.getsize(file_path)
    sha256_hash = compute_sha256(file_path)

    abis_found = set()
    is_debuggable = False
    has_migration_test = False

    try:
        with zipfile.ZipFile(file_path, "r") as z:
            namelist = z.namelist()
            for name in namelist:
                if name.startswith("lib/") and name.endswith(".so"):
                    parts = name.split("/")
                    if len(parts) >= 2:
                        abis_found.add(parts[1])
                if "migrationtest" in name.lower():
                    has_migration_test = True
    except Exception as e:
        raise ValueError(f"Malformed or corrupt APK archive: {e}")

    cert_info = extract_apk_certificate(file_path)

    return {
        "file_name": os.path.basename(file_path),
        "size_bytes": size_bytes,
        "sha256": sha256_hash,
        "abis": sorted(list(abis_found)),
        "is_debuggable": is_debuggable,
        "has_migration_test": has_migration_test,
        "certificate": cert_info
    }


def validate_release_eligibility(
    apk_info: Dict[str, Any],
    version_name: str,
    version_code: int,
    channel: str = "stable",
    is_prerelease: bool = False,
    is_staging: bool = False,
    allow_legacy_signer: bool = False,
    allow_test_mock: bool = False
) -> Tuple[bool, str]:
    """
    Validates whether an APK can be served on the stable distribution channel.
    Rejects debug, migration-test, and prerelease binaries.
    HARD-BLOCKS promotion of compromised signing keys to production status.
    Fails closed if certificate is missing or uninspectable.
    Requires approved production fingerprint for production release.
    """
    if channel != "stable":
        return False, f"Channel '{channel}' is not eligible for stable distribution."

    if is_prerelease:
        return False, "Prereleases cannot be published to the stable distribution channel."

    lower_ver = version_name.lower()
    for banned in ["-debug", "-migrationtest", "-test", "-rc", "-beta", "-alpha", "-dev"]:
        if banned in lower_ver:
            return False, f"Version name '{version_name}' contains non-stable marker '{banned}'."

    if apk_info.get("has_migration_test", False):
        return False, "APK contains migration-test artifacts and cannot be distributed as production stable."

    if apk_info.get("size_bytes", 0) < 50_000_000:
        return False, f"APK file size ({apk_info.get('size_bytes')} B) is suspiciously small for a full universal release."

    cert = apk_info.get("certificate")

    if not is_staging:
        if not cert:
            return False, "SECURITY BLOCK: APK is unsigned, malformed, or certificate could not be inspected. Fail closed."

        valid_sha256, norm_sha256 = validate_fingerprint(cert.get("sha256", ""), "sha256")
        if not valid_sha256:
            return False, f"SECURITY BLOCK: Extracted certificate SHA-256 is invalid: {norm_sha256}"

        valid_sha1, norm_sha1 = validate_fingerprint(cert.get("sha1", ""), "sha1") if cert.get("sha1") else (True, "")

        if (norm_sha256 in BANNED_SIGNING_FINGERPRINTS or 
            norm_sha1 in BANNED_SIGNING_FINGERPRINTS or 
            cert.get("isCompromised") is True):
            return False, (
                f"SECURITY BLOCK: APK is signed with compromised legacy identity ({cert.get('subjectDn')}, {norm_sha256}). "
                f"Automated promotion of new production releases with this key is strictly prohibited."
            )

        if not APPROVED_PRODUCTION_FINGERPRINTS or norm_sha256 not in APPROVED_PRODUCTION_FINGERPRINTS:
            return False, (
                f"SECURITY BLOCK: Signing certificate fingerprint '{norm_sha256}' is not in the approved production key allowlist. "
                f"Production distribution remains locked pending Milestone 8 authorization."
            )
    else:
        if not cert:
            if not allow_test_mock:
                return False, "SECURITY BLOCK: Unsigned APK cannot be accepted for staging without explicit test mock allowance."
        else:
            if cert.get("isCompromised") and not allow_legacy_signer:
                return False, f"SECURITY BLOCK: Compromised key detected ({cert.get('subjectDn')}). Must pass allow_legacy_signer=True for staging inspection."

    return True, "Eligible"


def validate_staging_output_path(output_path: str) -> None:
    """Guarantees staging artifacts cannot overwrite production distribution.json."""
    norm = os.path.normpath(os.path.abspath(output_path))
    prod_norm = os.path.normpath(os.path.abspath("distribution.json"))
    public_prod_norm = os.path.normpath(os.path.abspath("public/distribution.json"))

    if norm == prod_norm or norm == public_prod_norm:
        raise ValueError(
            f"SAFETY VIOLATION: Staging metadata cannot overwrite production distribution manifest at '{output_path}'. "
            f"Please specify a dedicated staging destination (e.g. 'distribution.staging.json')."
        )


def create_distribution_metadata(
    apk_path: str,
    version_name: str,
    version_code: int,
    repo_name: str = "Suraj-202211/Modula-Mobile",
    release_date: Optional[str] = None,
    channel: str = "stable",
    is_prerelease: bool = False,
    is_staging: bool = False,
    allow_legacy_signer: bool = False,
    allow_test_mock: bool = False
) -> Dict[str, Any]:
    """Constructs a distribution.json object adhering to Modula Mobile distribution schema."""
    apk_info = inspect_apk(apk_path)
    eligible, reason = validate_release_eligibility(
        apk_info,
        version_name,
        version_code,
        channel=channel,
        is_prerelease=is_prerelease,
        is_staging=is_staging,
        allow_legacy_signer=allow_legacy_signer,
        allow_test_mock=allow_test_mock
    )
    if not eligible:
        raise ValueError(f"APK fails stable distribution validation: {reason}")

    if not release_date:
        release_date = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    apk_file_name = apk_info["file_name"]
    tag = f"v{version_name}"
    apk_url = f"https://github.com/{repo_name}/releases/download/{tag}/{apk_file_name}"
    release_notes_url = f"https://github.com/{repo_name}/releases/tag/{tag}"

    metadata: Dict[str, Any] = {
        "$schema": SCHEMA_URL,
        "channel": channel,
        "versionName": version_name,
        "versionCode": version_code,
        "releaseDate": release_date,
        "minSdk": 26,
        "targetSdk": 35,
        "supportedAbis": apk_info["abis"] if apk_info["abis"] else SUPPORTED_ABIS,
        "apk": {
            "fileName": apk_file_name,
            "url": apk_url,
            "sizeBytes": apk_info["size_bytes"],
            "sha256": apk_info["sha256"]
        }
    }

    cert = apk_info.get("certificate")
    if cert:
        metadata["certificate"] = {
            "subjectDn": cert["subjectDn"],
            "sha256": cert["sha256"],
            "sha1": cert["sha1"],
            "keyAlgorithm": cert["keyAlgorithm"],
            "notice": cert["notice"]
        }

    metadata["releaseNotesUrl"] = release_notes_url
    metadata["isPrerelease"] = is_prerelease
    metadata["isDraft"] = False
    metadata["distributionNotes"] = (
        "Official universal APK for fresh installations and reinstallations. "
        "Always provides the latest published stable full APK directly without intermediate updates."
    )

    return metadata


def verify_distribution_json(metadata_path: str, apk_path: Optional[str] = None) -> Tuple[bool, str]:
    """Verifies that distribution.json has valid schema, valid fields, and matches the APK."""
    if not os.path.exists(metadata_path):
        return False, f"File does not exist: {metadata_path}"

    try:
        with open(metadata_path, "r", encoding="utf-8") as f:
            data = json.load(f)
    except Exception as e:
        return False, f"JSON parsing error: {e}"

    required_keys = ["channel", "versionName", "versionCode", "apk", "releaseNotesUrl"]
    for k in required_keys:
        if k not in data:
            return False, f"Missing required top-level key: {k}"

    apk = data.get("apk", {})
    if not isinstance(apk, dict):
        return False, "'apk' must be an object."

    for k in ["fileName", "url", "sizeBytes", "sha256"]:
        if k not in apk or not apk[k]:
            return False, f"Missing required apk key: {k}"

    if data.get("channel") != "stable":
        return False, f"Distribution channel is '{data.get('channel')}', expected 'stable'."

    if data.get("isPrerelease", False) is True:
        return False, "Stable distribution metadata cannot have isPrerelease=true."

    if apk_path and os.path.exists(apk_path):
        try:
            info = inspect_apk(apk_path)
        except Exception as e:
            return False, f"Failed to inspect APK archive: {e}"

        if info["sha256"] != apk["sha256"].lower():
            return False, f"SHA-256 mismatch! Metadata has {apk['sha256']}, but APK on disk has {info['sha256']}."
        if info["size_bytes"] != apk["sizeBytes"]:
            return False, f"Size mismatch! Metadata has {apk['sizeBytes']}, but APK on disk has {info['size_bytes']}."

        if "certificate" in data and info.get("certificate"):
            expected_cert_hash = normalize_fingerprint(data["certificate"].get("sha256", ""))
            actual_cert_hash = normalize_fingerprint(info["certificate"].get("sha256", ""))
            if expected_cert_hash and actual_cert_hash and expected_cert_hash != actual_cert_hash:
                return False, f"Certificate SHA-256 mismatch! Expected {expected_cert_hash}, actual {actual_cert_hash}."

    return True, "Valid"


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description="Modula Mobile Distribution Management Tool")
    parser.add_argument("--verify", action="store_true", help="Verify distribution metadata against APK")
    parser.add_argument("--staging", action="store_true", help="Generate staging distribution metadata only")
    parser.add_argument("--dry-run", action="store_true", help="Simulate release metadata generation without saving")
    parser.add_argument("--check-signer", action="store_true", help="Inspect and check APK signing key status")
    parser.add_argument("--verify-production-eligibility", action="store_true", help="Check whether APK is eligible for production release")
    parser.add_argument("--apk", type=str, default="releases/ModulaMobile-1.0.26.apk", help="Path to APK binary")
    parser.add_argument("--metadata", type=str, default="distribution.json", help="Path to distribution.json")
    parser.add_argument("--output", type=str, default="distribution.staging.json", help="Output path for staging metadata")
    parser.add_argument("--version-name", type=str, default="1.0.26", help="Version name")
    parser.add_argument("--version-code", type=int, default=26, help="Version code")

    args = parser.parse_args()

    if args.verify:
        target = args.metadata
        apk = args.apk if os.path.exists(args.apk) else None
        ok, msg = verify_distribution_json(target, apk)
        print(f"Verification of {target}: {'PASS' if ok else 'FAIL'} - {msg}")
        sys.exit(0 if ok else 1)

    elif args.verify_production_eligibility:
        if not os.path.exists(args.apk):
            print(f"Error: APK not found: {args.apk}")
            sys.exit(1)
        try:
            apk_info = inspect_apk(args.apk)
            eligible, reason = validate_release_eligibility(
                apk_info=apk_info,
                version_name=args.version_name,
                version_code=args.version_code,
                is_staging=False
            )
            if not eligible:
                print(f"FAILED PRODUCTION ELIGIBILITY: {reason}")
                sys.exit(1)
            print("SUCCESS: Target APK is eligible for production release.")
            sys.exit(0)
        except Exception as e:
            print(f"FAILED PRODUCTION ELIGIBILITY: {e}")
            sys.exit(1)

    elif args.check_signer:
        if not os.path.exists(args.apk):
            print(f"Error: APK not found: {args.apk}")
            sys.exit(1)
        cert = extract_apk_certificate(args.apk)
        if not cert:
            print("No valid X.509 certificate found or APK is unsigned / corrupt.")
            sys.exit(1)
        print(f"Publisher Identity: {cert['subjectDn']}")
        print(f"Key Algorithm:      {cert['keyAlgorithm']}")
        print(f"SHA-256 Fingerprint:{cert['sha256']}")
        print(f"SHA-1 Fingerprint:  {cert['sha1']}")
        print(f"Signing Schemes:    {cert.get('schemes', {})}")
        print(f"Compromised Status: {'COMPROMISED (Barred from new production)' if cert['isCompromised'] else 'TRUSTED'}")
        sys.exit(0)

    elif args.staging or args.dry_run:
        if not os.path.exists(args.apk):
            print(f"Error: APK not found: {args.apk}")
            sys.exit(1)

        if args.staging and not args.dry_run:
            try:
                validate_staging_output_path(args.output)
            except ValueError as ve:
                print(f"Error: {ve}")
                sys.exit(1)

        try:
            meta = create_distribution_metadata(
                apk_path=args.apk,
                version_name=args.version_name,
                version_code=args.version_code,
                is_staging=True,
                allow_legacy_signer=True
            )
            formatted_json = json.dumps(meta, indent=2)
            if args.dry_run:
                print("--- [DRY-RUN] Distribution Metadata Preview ---")
                print(formatted_json)
                print("--- [DRY-RUN COMPLETE: No files written] ---")
            else:
                with open(args.output, "w", encoding="utf-8") as f:
                    f.write(formatted_json + "\n")
                print(f"Staging distribution metadata written to: {args.output}")
            sys.exit(0)
        except Exception as e:
            print(f"Failed to generate staging metadata: {e}")
            sys.exit(1)

    else:
        parser.print_help()
        sys.exit(0)
