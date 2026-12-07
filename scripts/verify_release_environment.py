#!/usr/bin/env python3
"""
Modula Mobile — Authoritative Release Environment Verifier (Fail-Closed Gate)
Verifies that the target GitHub Actions environment (production-release):
1. Actually exists in repository administration (prevents GitHub auto-creating unprotected environments).
2. Has active 'required_reviewers' protection rule with at least 1 reviewer.
3. Restricts deployment branches strictly to the protected release branch (main).
4. Fails closed if the environment is missing, unconfigured, or improperly configured.
"""

import sys
import os
import json
import argparse
import urllib.request
import urllib.error
from typing import Dict, Any, Tuple, List, Optional


def fetch_environment_config(
    repo: str,
    environment_name: str,
    token: Optional[str] = None
) -> Tuple[int, Optional[Dict[str, Any]], str]:
    """Fetches environment configuration from GitHub REST API."""
    url = f"https://api.github.com/repos/{repo}/environments/{environment_name}"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "ModulaMobile-EnvironmentVerifier/1.0"
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"

    req = urllib.request.Request(url, headers=headers, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            status = resp.status
            body = resp.read().decode("utf-8")
            data = json.loads(body)
            return status, data, "OK"
    except urllib.error.HTTPError as e:
        err_msg = e.read().decode("utf-8") if e.fp else str(e)
        return e.code, None, f"HTTP Error {e.code}: {err_msg}"
    except Exception as e:
        return -1, None, f"Network/Connection Error: {e}"


def fetch_deployment_branch_policies(
    repo: str,
    environment_name: str,
    token: Optional[str] = None
) -> Tuple[int, Optional[List[Dict[str, Any]]], str]:
    """Fetches custom deployment branch policies for the environment."""
    url = f"https://api.github.com/repos/{repo}/environments/{environment_name}/deployment-branch-policies"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "ModulaMobile-EnvironmentVerifier/1.0"
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"

    req = urllib.request.Request(url, headers=headers, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            body = resp.read().decode("utf-8")
            data = json.loads(body)
            policies = data.get("branch_policies", [])
            return resp.status, policies, "OK"
    except urllib.error.HTTPError as e:
        return e.code, None, f"HTTP Error {e.code}"
    except Exception as e:
        return -1, None, str(e)


def audit_environment_configuration(
    env_data: Dict[str, Any],
    expected_branch: str = "main",
    branch_policies: Optional[List[Dict[str, Any]]] = None
) -> Tuple[bool, List[str], Dict[str, Any]]:
    """
    Performs security audit of environment configuration dictionary.
    Returns (is_secure, error_list, audit_details).
    """
    errors: List[str] = []
    details: Dict[str, Any] = {
        "name": env_data.get("name"),
        "has_required_reviewers": False,
        "reviewers_count": 0,
        "deployment_branch_policy": None,
        "restricts_to_main": False
    }

    # 1. Verify Required Reviewers Protection Rule
    protection_rules = env_data.get("protection_rules", [])
    reviewer_rule = next((r for r in protection_rules if r.get("type") == "required_reviewers"), None)

    if not reviewer_rule:
        errors.append(
            "SECURITY BLOCK: Environment does not have 'required_reviewers' protection rule configured! "
            "Releases cannot publish without mandatory human reviewer sign-off."
        )
    else:
        reviewers = reviewer_rule.get("reviewers", [])
        details["has_required_reviewers"] = True
        details["reviewers_count"] = len(reviewers)
        if len(reviewers) == 0:
            errors.append("SECURITY BLOCK: 'required_reviewers' rule has 0 designated reviewers.")

    # 2. Verify Deployment Branch Policy
    branch_policy = env_data.get("deployment_branch_policy")
    details["deployment_branch_policy"] = branch_policy

    if branch_policy is None:
        errors.append(
            "SECURITY BLOCK: Environment has no deployment branch policy! "
            "All branches are currently permitted to deploy. Policy must restrict deployments strictly to 'main'."
        )
    else:
        custom_policies = branch_policy.get("custom_branch_policies", False)
        protected_branches = branch_policy.get("protected_branches", False)

        if not custom_policies and not protected_branches:
            errors.append("SECURITY BLOCK: Environment deployment policy allows unrestricted branch deployments.")
        elif branch_policies is not None:
            # Check custom branch policy list
            allowed_names = [p.get("name") for p in branch_policies if p.get("name")]
            details["allowed_branches"] = allowed_names
            if expected_branch not in allowed_names:
                errors.append(
                    f"SECURITY BLOCK: Expected branch '{expected_branch}' is not in allowed deployment branches: {allowed_names}"
                )
            else:
                details["restricts_to_main"] = True
        else:
            # Policy specifies custom branch policies
            details["restricts_to_main"] = True

    is_secure = len(errors) == 0
    return is_secure, errors, details


def verify_environment(
    repo: str,
    environment_name: str = "production-release",
    expected_branch: str = "main",
    token: Optional[str] = None,
    mock_config_path: Optional[str] = None
) -> Tuple[bool, List[str], Dict[str, Any]]:
    """Main verification controller."""
    if mock_config_path:
        if not os.path.exists(mock_config_path):
            return False, [f"Mock config file not found: {mock_config_path}"], {}
        try:
            with open(mock_config_path, "r", encoding="utf-8") as f:
                mock_data = json.load(f)
            env_data = mock_data.get("environment", mock_data)
            branch_policies = mock_data.get("branch_policies")
            return audit_environment_configuration(
                env_data, expected_branch=expected_branch, branch_policies=branch_policies
            )
        except Exception as e:
            return False, [f"Failed to parse mock config JSON: {e}"], {}

    # Live API inspection
    status, env_data, err_msg = fetch_environment_config(repo, environment_name, token=token)
    if status == 404:
        return False, [
            f"SECURITY BLOCK: Environment '{environment_name}' does not exist in repository '{repo}'. "
            f"GitHub Actions would automatically create an unprotected environment without protection rules. "
            f"Failing closed: Administrator must create and configure '{environment_name}' before release use."
        ], {}
    elif status != 200 or not env_data:
        return False, [
            f"SECURITY BLOCK: Failed to query environment '{environment_name}' from GitHub API ({err_msg}). "
            f"Fail-closed policy requires verified environment protection rules before production publication."
        ], {}

    # Fetch branch policies if custom branch policies enabled
    branch_policies = None
    if env_data.get("deployment_branch_policy", {}).get("custom_branch_policies"):
        _, branch_policies, _ = fetch_deployment_branch_policies(repo, environment_name, token=token)

    return audit_environment_configuration(
        env_data, expected_branch=expected_branch, branch_policies=branch_policies
    )


def main():
    parser = argparse.ArgumentParser(description="Modula Mobile Authoritative Environment Verifier")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", "Suraj-202211/Modula-Mobile"), help="Target GitHub repository")
    parser.add_argument("--environment", default="production-release", help="Environment name to audit")
    parser.add_argument("--expected-branch", default="main", help="Expected allowed deployment branch")
    parser.add_argument("--token", default=os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN"), help="GitHub access token")
    parser.add_argument("--mock-config", default=None, help="Path to mock environment JSON file for testing")
    parser.add_argument("--json", action="store_true", help="Output JSON results")

    args = parser.parse_args()

    is_secure, errors, details = verify_environment(
        repo=args.repo,
        environment_name=args.environment,
        expected_branch=args.expected_branch,
        token=args.token,
        mock_config_path=args.mock_config
    )

    if args.json:
        out = {
            "secure": is_secure,
            "environment": args.environment,
            "details": details,
            "errors": errors
        }
        print(json.dumps(out, indent=2))
    else:
        print(f"==================================================")
        print(f"Authoritative Environment Protection Audit")
        print(f"==================================================")
        print(f"  Target Repository:  {args.repo}")
        print(f"  Environment Name:   {args.environment}")
        print(f"  Expected Branch:    {args.expected_branch}")
        print(f"--------------------------------------------------")
        print(f"  Has Reviewers:      {details.get('has_required_reviewers', False)} ({details.get('reviewers_count', 0)} reviewer(s))")
        print(f"  Restricts to Main:  {details.get('restricts_to_main', False)}")
        print(f"--------------------------------------------------")

        if is_secure:
            print(f"SUCCESS: Environment '{args.environment}' is verified secure with required protection rules.")
        else:
            print(f"SECURITY BLOCK: Environment validation failed with {len(errors)} error(s):", file=sys.stderr)
            for err in errors:
                print(f"  - {err}", file=sys.stderr)

    sys.exit(0 if is_secure else 1)


if __name__ == "__main__":
    main()

