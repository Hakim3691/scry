#!/usr/bin/env python3
"""Fail if a built APK's versionCode is not strictly greater than the
versionCode of the latest published GitHub release APK.

Usage:
    python3 tools/check_version_code.py <path-to-built.apk>

Environment:
    GITHUB_REPOSITORY  owner/repo (defaults to Hakim3691/scry)
    GITHUB_TOKEN       optional; used for the GitHub API and asset download
    ANDROID_HOME / ANDROID_SDK_ROOT  Android SDK root (for aapt2)
"""

import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request


def find_aapt2():
    for var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        home = os.environ.get(var)
        if home and os.path.isdir(os.path.join(home, "build-tools")):
            versions = sorted(os.listdir(os.path.join(home, "build-tools")))
            if versions:
                candidate = os.path.join(home, "build-tools", versions[-1], "aapt2")
                if os.path.isfile(candidate):
                    return candidate
    # Fall back to a common runner location.
    for root in ("/opt/android-sdk", "/usr/local/android-sdk", "/root/android-sdk"):
        bt = os.path.join(root, "build-tools")
        if os.path.isdir(bt):
            versions = sorted(os.listdir(bt))
            if versions:
                candidate = os.path.join(bt, versions[-1], "aapt2")
                if os.path.isfile(candidate):
                    return candidate
    raise SystemExit("aapt2 not found; set ANDROID_HOME")


AAPT2 = find_aapt2()


def apk_version_code(apk_path):
    out = subprocess.check_output(
        [AAPT2, "dump", "badging", apk_path],
        stderr=subprocess.DEVNULL,
        text=True,
    )
    for line in out.splitlines():
        if "versionCode=" in line:
            m = re.search(r"versionCode='(\d+)'", line)
            if m:
                return int(m.group(1))
    raise SystemExit(f"could not read versionCode from {apk_path}")


def github_get(path, token):
    url = f"https://api.github.com{path}"
    headers = {"Accept": "application/vnd.github+json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req) as resp:
            return json.load(resp)
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None
        raise


def main():
    if len(sys.argv) != 2:
        print("usage: check_version_code.py <built.apk>", file=sys.stderr)
        sys.exit(2)

    built_apk = sys.argv[1]
    repo = os.environ.get("GITHUB_REPOSITORY", "Hakim3691/scry")
    token = os.environ.get("GITHUB_TOKEN", "")

    current_vc = apk_version_code(built_apk)
    print(f"Current versionCode: {current_vc}")

    release = github_get(f"/repos/{repo}/releases/latest", token)
    if release is None:
        print("No published release found; skipping versionCode check.")
        return

    tag = release.get("tag_name", "")
    asset_url = None
    for asset in release.get("assets", []):
        if asset.get("name", "").endswith(".apk"):
            asset_url = asset.get("browser_download_url")
            break

    if not asset_url:
        print(f"Latest release {tag} has no APK asset; skipping.")
        return

    fd, tmp_path = tempfile.mkstemp(suffix=".apk")
    os.close(fd)
    try:
        curl_cmd = ["curl", "-sL", "-o", tmp_path]
        if token:
            curl_cmd += ["-H", f"Authorization: Bearer {token}"]
        curl_cmd.append(asset_url)
        subprocess.check_call(curl_cmd)
        latest_vc = apk_version_code(tmp_path)
    finally:
        try:
            os.remove(tmp_path)
        except OSError:
            pass

    print(f"Latest published release: {tag} (versionCode {latest_vc})")

    if current_vc <= latest_vc:
        print(
            f"::error::versionCode {current_vc} is not strictly greater than "
            f"the latest published versionCode {latest_vc}",
            file=sys.stderr,
        )
        sys.exit(1)

    print("OK: versionCode rises above the latest published release.")


if __name__ == "__main__":
    main()
