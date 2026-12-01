#!/usr/bin/env python3
"""One-time setup helper, run by a person, never by a workflow: checks the existing signing material offline and, only with
--apply, writes the nine secrets of testflight.yml into the GitHub environment ios-release through the GitHub API – no value
goes through a clipboard or a shell history and none is printed. It never talks to Apple.

The secrets live in the environment, not in the repository: an environment whose deployment branches are limited to main
gives them to workflow runs on main only, while repository secrets reach a workflow on any branch someone with write access
pushes. With --apply the helper first makes sure the environment exists with exactly that branch rule (main only, no
reviewer – the workflow starts by hand anyway), then writes the secrets.

Needs `cryptography` and OpenSSL 3 ($OPENSSL_BIN, else openssl); for --apply also `pynacl` and a token that may administer
environments and write their secrets ($GITHUB_TOKEN, else `git credential fill` for github.com; fine-grained: Administration
and Secrets, both write).

usage:  APPLE_TEAM_ID=... ASC_KEY_ID=... ASC_ISSUER_ID=... python3 set_repo_secrets.py --p8 AuthKey_XXXX.p8 \\
            --p12 distribution.p12 --app-profile app.mobileprovision --widget-profile widgets.mobileprovision \\
            --share-profile share.mobileprovision [--apply] [--repo teydra/OpenAutark] [--environment ios-release]
        The password of the .p12 comes from $IOS_DISTRIBUTION_P12_PASSWORD, else it is asked for without echo.
        python3 set_repo_secrets.py --selftest      (encrypts and decrypts with a throw-away key, touches nothing)
"""
from __future__ import annotations

import argparse
import base64
import getpass
import json
import os
import re
import subprocess
import sys
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

FILES = {  # option -> secret
    "p8": "ASC_KEY_P8_BASE64",
    "p12": "IOS_DISTRIBUTION_P12_BASE64",
    "app_profile": "IOS_APP_PROFILE_BASE64",
    "widget_profile": "IOS_WIDGET_PROFILE_BASE64",
    "share_profile": "IOS_SHARE_PROFILE_BASE64",
}
FROM_ENV = ("APPLE_TEAM_ID", "ASC_KEY_ID", "ASC_ISSUER_ID")
PASSWORD = "IOS_DISTRIBUTION_P12_PASSWORD"


def seal(public_key_b64: str, value: str) -> str:
    from nacl import public
    box = public.SealedBox(public.PublicKey(base64.b64decode(public_key_b64)))
    return base64.b64encode(box.encrypt(value.encode())).decode()


def token() -> str:
    if os.environ.get("GITHUB_TOKEN"):
        return os.environ["GITHUB_TOKEN"]
    out = subprocess.run(["git", "credential", "fill"], input="protocol=https\nhost=github.com\n\n", capture_output=True, text=True).stdout
    match = re.search(r"^password=(.*)$", out, re.M)
    if not match:
        raise SystemExit("no GitHub token (set GITHUB_TOKEN or sign in with git)")
    return match.group(1)


def call(method: str, url: str, tok: str, body: dict | None = None) -> dict:
    request = urllib.request.Request(url, method=method, data=json.dumps(body).encode() if body is not None else None, headers={
        "Authorization": "Bearer " + tok, "Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"})
    with urllib.request.urlopen(request, timeout=30) as response:
        raw = response.read()
        return json.loads(raw) if raw else {}


def ensure_environment(repo: str, environment: str, tok: str) -> None:
    """The environment exists and only the branch main may deploy to it (custom branch policy "main")."""
    env_url = f"https://api.github.com/repos/{repo}/environments/{environment}"
    call("PUT", env_url, tok, {"deployment_branch_policy": {"protected_branches": False, "custom_branch_policies": True}})
    policies = call("GET", env_url + "/deployment-branch-policies", tok).get("branch_policies", [])
    names = {(p.get("name"), p.get("type", "branch")) for p in policies}
    if ("main", "branch") not in names:
        call("POST", env_url + "/deployment-branch-policies", tok, {"name": "main", "type": "branch"})
    extra = sorted(name for name, _ in names if name != "main")
    if extra:
        raise SystemExit(f"not written: environment {environment} also allows {', '.join(extra)} – remove that first")
    print(f"environment {environment}: deployments from main only")


def selftest() -> int:
    from nacl import public
    private = public.PrivateKey.generate()
    sealed = seal(base64.b64encode(bytes(private.public_key)).decode(), "secret value")
    assert public.SealedBox(private).decrypt(base64.b64decode(sealed)).decode() == "secret value"
    print("selftest ok")
    return 0


def collect(args, environ, ask=getpass.getpass) -> dict[str, str]:
    values = {name: environ.get(name, "") for name in FROM_ENV}
    for option, secret in FILES.items():
        with open(getattr(args, option), "rb") as handle:
            values[secret] = base64.b64encode(handle.read()).decode()
    values[PASSWORD] = environ.get(PASSWORD) or ask("Password of the .p12: ")
    return values


def main(argv: list[str], validate=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--repo", default="teydra/OpenAutark")
    parser.add_argument("--environment", default="ios-release")
    for option in FILES:
        parser.add_argument("--" + option.replace("_", "-"))
    parser.add_argument("--apply", action="store_true", help="write the secrets (without it: check only)")
    parser.add_argument("--selftest", action="store_true")
    args = parser.parse_args(argv)
    if args.selftest:
        return selftest()
    missing = ["--" + option.replace("_", "-") for option in FILES if not getattr(args, option)]
    if missing:
        parser.error("required: " + " ".join(missing))
    values = collect(args, os.environ)
    from testflight_material import InvalidMaterial, validate_all
    try:
        (validate or validate_all)(values)
    except InvalidMaterial as error:
        raise SystemExit(f"not written: {error}") from None
    print("checked: the nine values fit together")
    if not args.apply:
        print(f"nothing written (add --apply to set the secrets of the environment {args.environment})")
        return 0
    tok = token()
    ensure_environment(args.repo, args.environment, tok)
    base = f"https://api.github.com/repos/{args.repo}/environments/{args.environment}/secrets"
    key = call("GET", base + "/public-key", tok)
    for name, value in values.items():
        call("PUT", f"{base}/{name}", tok, {"encrypted_value": seal(key["key"], value), "key_id": key["key_id"]})
        print(f"{name}: set")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
