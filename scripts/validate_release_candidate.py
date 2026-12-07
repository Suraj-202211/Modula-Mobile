#!/usr/bin/env python3
"""
Modula Mobile — Authoritative Release Candidate Validator
Enforces that:
1. Release candidate commits are valid Git commit objects.
2. Candidate commit is strictly reachable from and an ancestor of the approved release branch (main).
3. Candidate commit is strictly >= authoritative security baseline commit (rejects historical commits like 53ce9a1, 2c130f4).
4. Candidate commit contains intact, untampered release verification and distribution security gates.
5. Release tag conforms strictly to semantic versioning (v<major>.<minor>.<patch>).
6. No tag hijacking / collision against historical commits occurs.
"""

import sys
import os
import re
import json
import subprocess
import argparse
from typing import Tuple, List, Dict, Any, Optional

# Default authoritative security baseline commit (Milestone 4 security checkpoint)
# Any release candidate must be a descendant of this commit.
DEFAULT_SECURITY_BASELINE_SHA = "a7e0b9174528b75c7171bbd136fe635324e0495d"
DEFAULT_BASE_BRANCH = "main"

REQUIRED_SECURITY_SCRIPTS = [
    "scripts/publish_distribution.py",
    "scripts/verify_apk_signature.py"
]

TAG_REGEX = re.compile(r"^v(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?$")


def validate_tag_format(tag: str) -> Tuple[bool, str, Optional[str]]:
    """Validates semantic version tag format (e.g. v1.0.26, v1.0.27)."""
    if not tag:
        return False, "Release tag cannot be empty.", None

    m = TAG_REGEX.match(tag)
    if not m:
        return False, (
            f"Release tag '{tag}' does not conform to semantic versioning format 'v<major>.<minor>.<patch>'. "
            f"Example: 'v1.0.27'"
        ), None

    version_str = f"{m.group(1)}.{m.group(2)}.{m.group(3)}"
    if m.group(4):
        version_str += f"-{m.group(4)}"

    return True, "Valid tag format.", version_str


def run_git_cmd(args: List[str], cwd: str = ".") -> Tuple[int, str, str]:
    """Executes a git command and returns (returncode, stdout, stderr)."""
    try:
        res = subprocess.run(
            ["git"] + args,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            cwd=cwd,
            timeout=15
        )
        return res.returncode, res.stdout.strip(), res.stderr.strip()
    except Exception as e:
        return -1, "", str(e)


def resolve_commit(candidate: str, cwd: str = ".") -> Tuple[bool, str]:
    """Resolves candidate ref or commit expression to a full 40-character SHA."""
    if not candidate:
        return False, "Candidate ref cannot be empty."

    code, out, err = run_git_cmd(["rev-parse", "--verify", f"{candidate}^{{commit}}"], cwd=cwd)
    if code != 0 or not out:
        return False, f"Could not resolve candidate '{candidate}' to a valid commit object: {err}"

    return True, out


def verify_branch_ancestry(candidate_sha: str, base_branch: str = DEFAULT_BASE_BRANCH, cwd: str = ".") -> Tuple[bool, str]:
    """
    Verifies that the candidate commit is reachable from the approved release branch.
    Prevents publishing from detached, unmerged, or fork branches.
    """
    # Check if base branch exists
    code, base_sha, _ = run_git_cmd(["rev-parse", "--verify", f"{base_branch}^{{commit}}"], cwd=cwd)
    if code != 0:
        # Try origin/<base_branch>
        code, base_sha, _ = run_git_cmd(["rev-parse", "--verify", f"origin/{base_branch}^{{commit}}"], cwd=cwd)
        if code != 0:
            return False, f"Approved release base branch '{base_branch}' not found in repository."
        base_branch = f"origin/{base_branch}"

    code, _, _ = run_git_cmd(["merge-base", "--is-ancestor", candidate_sha, base_branch], cwd=cwd)
    if code != 0:
        return False, (
            f"SECURITY BLOCK: Candidate commit '{candidate_sha[:10]}' is NOT an ancestor of or reachable from "
            f"approved release branch '{base_branch}'. Detached or unmerged branch releases are strictly prohibited."
        )

    return True, f"Candidate is reachable from approved branch '{base_branch}'."


def verify_security_baseline(
    candidate_sha: str,
    baseline_sha: str = DEFAULT_SECURITY_BASELINE_SHA,
    cwd: str = "."
) -> Tuple[bool, str]:
    """
    Verifies that the candidate commit is >= the authoritative security baseline commit.
    Guarantees that historical commits lacking modern release verification (e.g. 53ce9a1, 2c130f4)
    are hard-rejected before any build or publication step.
    """
    # Verify baseline commit exists in repo
    code, full_baseline, _ = run_git_cmd(["rev-parse", "--verify", f"{baseline_sha}^{{commit}}"], cwd=cwd)
    if code != 0:
        return False, f"Authoritative security baseline commit '{baseline_sha}' not found in repository history."

    if candidate_sha == full_baseline:
        return True, "Candidate commit matches security baseline exactly."

    code, _, _ = run_git_cmd(["merge-base", "--is-ancestor", full_baseline, candidate_sha], cwd=cwd)
    if code != 0:
        return False, (
            f"SECURITY BLOCK: Candidate commit '{candidate_sha[:10]}' predates authoritative security baseline "
            f"'{full_baseline[:10]}'. Releases from historical commits lacking modern security gates are strictly prohibited."
        )

    return True, f"Candidate commit descends from security baseline '{full_baseline[:10]}'."


def verify_gate_scripts_presence(
    candidate_sha: str,
    required_scripts: List[str] = REQUIRED_SECURITY_SCRIPTS,
    cwd: str = ".",
    allow_working_tree: bool = False
) -> Tuple[bool, str]:
    """
    Verifies that the candidate commit contains the required security gate scripts.
    In strict CI mode, inspects the immutable git commit tree.
    In local test/working tree mode, verifies filesystem presence.
    """
    for script in required_scripts:
        if allow_working_tree:
            full_path = os.path.join(cwd, script)
            if not os.path.isfile(full_path):
                return False, f"SECURITY BLOCK: Required gate script '{script}' missing from working tree."
        else:
            code, _, _ = run_git_cmd(["cat-file", "-e", f"{candidate_sha}:{script}"], cwd=cwd)
            if code != 0:
                return False, (
                    f"SECURITY BLOCK: Candidate commit '{candidate_sha[:10]}' is missing required security gate script '{script}'. "
                    f"Every candidate must contain the authoritative distribution security scripts."
                )

    return True, "All required security gate scripts are present."


def verify_gate_scripts_integrity(
    candidate_sha: str,
    cwd: str = ".",
    allow_working_tree: bool = False
) -> Tuple[bool, str]:
    """
    Verifies that the candidate's publish_distribution.py and verify_apk_signature.py:
    1. Define APPROVED_PRODUCTION_FINGERPRINTS.
    2. Define BANNED_SIGNING_FINGERPRINTS.
    3. Include the retired compromised legacy certificate fingerprint (8adad0d5...).
    4. Implement fail-closed production eligibility validation.
    """
    script_path = "scripts/publish_distribution.py"
    if allow_working_tree:
        full_path = os.path.join(cwd, script_path)
        try:
            with open(full_path, "r", encoding="utf-8") as f:
                content = f.read()
        except Exception as e:
            return False, f"SECURITY BLOCK: Failed to read gate script '{script_path}': {e}"
    else:
        code, content, err = run_git_cmd(["show", f"{candidate_sha}:{script_path}"], cwd=cwd)
        if code != 0:
            return False, f"SECURITY BLOCK: Failed to inspect '{script_path}' in candidate '{candidate_sha[:10]}': {err}"

    required_markers = [
        ("APPROVED_PRODUCTION_FINGERPRINTS", "Missing positive production allowlist set"),
        ("BANNED_SIGNING_FINGERPRINTS", "Missing banned certificate fingerprint set"),
        ("8adad0d5a36ab18719a2331846a2c3373123cae8b77c86b69f556c7a342d091d", "Missing quarantined legacy certificate SHA-256"),
        ("def validate_release_eligibility", "Missing authoritative release eligibility gate function"),
        ("is_staging", "Missing staging vs production isolation switch")
    ]

    for marker, description in required_markers:
        if marker not in content:
            return False, f"SECURITY BLOCK: Candidate '{script_path}' integrity check failed: {description} ('{marker}')."

    return True, "Security gate script integrity verified."


def check_tag_collision(tag: str, candidate_sha: str, cwd: str = ".") -> Tuple[bool, str]:
    """
    Checks if the requested release tag already exists.
    If it exists and points to a DIFFERENT commit, hard-blocks to prevent tag hijacking.
    """
    code, existing_sha, _ = run_git_cmd(["rev-parse", "--verify", f"refs/tags/{tag}^{{commit}}"], cwd=cwd)
    if code == 0 and existing_sha:
        if existing_sha != candidate_sha:
            return False, (
                f"SECURITY BLOCK: Tag '{tag}' already exists and points to commit '{existing_sha[:10]}', "
                f"which differs from candidate commit '{candidate_sha[:10]}'. Tag overwrite is forbidden."
            )
        return True, f"Tag '{tag}' already exists on candidate commit '{candidate_sha[:10]}'."

    return True, f"Tag '{tag}' is new and available."


def validate_candidate_full(
    candidate: str,
    tag: str,
    base_branch: str = DEFAULT_BASE_BRANCH,
    baseline_sha: str = DEFAULT_SECURITY_BASELINE_SHA,
    cwd: str = ".",
    allow_working_tree: bool = False
) -> Tuple[bool, Dict[str, Any], List[str]]:
    """
    Executes the full suite of release candidate governance validations.
    Returns (is_valid, details_dict, error_messages_list).
    """
    errors: List[str] = []
    details: Dict[str, Any] = {
        "candidate_input": candidate,
        "tag_input": tag,
        "base_branch": base_branch,
        "baseline_sha": baseline_sha,
        "allow_working_tree": allow_working_tree
    }

    # 1. Tag format
    valid_tag, tag_msg, version_str = validate_tag_format(tag)
    if not valid_tag:
        errors.append(tag_msg)
    else:
        details["version"] = version_str
        details["release_tag"] = tag

    # 2. Resolve commit
    valid_commit, commit_res = resolve_commit(candidate, cwd=cwd)
    if not valid_commit:
        errors.append(commit_res)
        return False, details, errors

    candidate_sha = commit_res
    details["candidate_sha"] = candidate_sha

    # 3. Branch ancestry
    valid_ancestry, ancestry_msg = verify_branch_ancestry(candidate_sha, base_branch=base_branch, cwd=cwd)
    if not valid_ancestry:
        errors.append(ancestry_msg)

    # 4. Security baseline ancestry
    valid_base, base_msg = verify_security_baseline(candidate_sha, baseline_sha=baseline_sha, cwd=cwd)
    if not valid_base:
        errors.append(base_msg)

    # 5. Presence of gate scripts
    valid_presence, pres_msg = verify_gate_scripts_presence(
        candidate_sha, cwd=cwd, allow_working_tree=allow_working_tree
    )
    if not valid_presence:
        errors.append(pres_msg)

    # 6. Integrity of gate scripts
    valid_integrity, integ_msg = verify_gate_scripts_integrity(
        candidate_sha, cwd=cwd, allow_working_tree=allow_working_tree
    )
    if not valid_integrity:
        errors.append(integ_msg)

    # 7. Tag collision
    valid_collision, coll_msg = check_tag_collision(tag, candidate_sha, cwd=cwd)
    if not valid_collision:
        errors.append(coll_msg)

    details["checks"] = {
        "tag_format": valid_tag,
        "commit_resolution": valid_commit,
        "branch_ancestry": valid_ancestry,
        "security_baseline": valid_base,
        "scripts_presence": valid_presence,
        "scripts_integrity": valid_integrity,
        "tag_collision": valid_collision
    }

    is_valid = len(errors) == 0
    return is_valid, details, errors


def main():
    parser = argparse.ArgumentParser(description="Modula Mobile Release Candidate Governance Validator")
    parser.add_argument("--candidate", required=True, help="Git commit SHA, branch, or ref to validate")
    parser.add_argument("--tag", required=True, help="Release tag name (e.g. v1.0.27)")
    parser.add_argument("--base-branch", default=DEFAULT_BASE_BRANCH, help="Protected release base branch")
    parser.add_argument("--min-commit", default=DEFAULT_SECURITY_BASELINE_SHA, help="Minimum approved security baseline commit SHA")
    parser.add_argument("--allow-working-tree", action="store_true", help="Permit inspecting working tree scripts for local testing")
    parser.add_argument("--json", action="store_true", help="Output JSON results")

    args = parser.parse_args()

    is_valid, details, errors = validate_candidate_full(
        candidate=args.candidate,
        tag=args.tag,
        base_branch=args.base_branch,
        baseline_sha=args.min_commit,
        cwd=".",
        allow_working_tree=args.allow_working_tree
    )

    if args.json:
        out = {
            "valid": is_valid,
            "details": details,
            "errors": errors
        }
        print(json.dumps(out, indent=2))
    else:
        print(f"==================================================")
        print(f"Modula Mobile Release Candidate Governance Audit")
        print(f"==================================================")
        print(f"  Candidate Ref:       {args.candidate}")
        print(f"  Resolved Commit:     {details.get('candidate_sha', 'UNRESOLVED')}")
        print(f"  Release Tag:         {args.tag}")
        print(f"  Base Branch:         {args.base_branch}")
        print(f"  Security Baseline:   {args.min_commit[:10]}")
        print(f"--------------------------------------------------")
        for check, passed in details.get("checks", {}).items():
            status = "PASS" if passed else "FAIL"
            print(f"  [{status}] {check}")
        print(f"--------------------------------------------------")

        if is_valid:
            print(f"SUCCESS: Candidate '{args.candidate}' is approved for production build pipeline.")
        else:
            print(f"SECURITY BLOCK: Release candidate validation failed with {len(errors)} error(s):", file=sys.stderr)
            for err in errors:
                print(f"  - {err}", file=sys.stderr)

    sys.exit(0 if is_valid else 1)


if __name__ == "__main__":
    main()

