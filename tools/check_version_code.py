#!/usr/bin/env python3
"""Fail if a built APK's versionCode is not strictly greater than the
versionCode implied by the latest published GitHub release's tag.

The floor is derived from the tag name using the same scheme as
app/build.gradle.kts (base 20_000_000 plus (major * 1000 + minor * 100 +
patch) times 10_000), so no APK download is needed.

Usage:
    python3 tools/check_version_code.py <path-to-built.apk>

Environment:
    GITHUB_REPOSITORY  owner/repo (defaults to Hakim3691/scry)
    GITHUB_TOKEN       optional; used for the GitHub API
    ANDROID_HOME / ANDROID_SDK_ROOT  Android SDK root (for aapt2)
"""

import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

VERSION_CODE_BASE = 20_000_000
TAG_VERSION_STEP = 10_000
TAG_RE = re.compile(r"^v(\d+)\.(\d+)\.(\d+)$")
API_RETRIES = 3


def find_aapt2():
    for var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        home = os.environ.get(var)
        if home and os.path.isdir(os.path.join(home, "build-tools")):
            versions = sorted(os.listdir(os.path.join(home, "build-tools")))
            if versions:
                candidate = os.path.join(home, "build-tools", versions[-1], "aapt2")
                if os.path.isfile(candidate):
                    return candidate
    for root in ("/opt/android-sdk", "/usr/local/android-sdk", "/root/android-sdk"):
        bt = os.path.join(root, "build-tools")
        if os.path.isdir(bt):
            versions = sorted(os.listdir(bt))
            if versions:
                candidate = os.path.join(bt, versions[-1], "aapt2")
                if os.path.isfile(candidate):
                    return candidate
    raise SystemExit("aapt2 not found; set ANDROID_HOME")


def apk_version_code(apk_path):
    aapt2 = find_aapt2()
    out = subprocess.check_output(
        [aapt2, "dump", "badging", apk_path],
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
    last_error = None
    for attempt in range(1, API_RETRIES + 1):
        req = urllib.request.Request(url, headers=headers)
        try:
            with urllib.request.urlopen(req) as resp:
                return json.load(resp)
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            last_error = e
        except (urllib.error.URLError, TimeoutError) as e:
            last_error = e
        if attempt < API_RETRIES:
            time.sleep(1 * attempt)
    raise SystemExit(f"GitHub API request failed after {API_RETRIES} attempts: {last_error}")


def tag_version_code(tag):
    m = TAG_RE.match(tag or "")
    if not m:
        return None
    tag_number = int(m.group(1)) * 1000 + int(m.group(2)) * 100 + int(m.group(3))
    return VERSION_CODE_BASE + tag_number * TAG_VERSION_STEP


def gradle_version_code(latest_tag="", commits_since_tag=0, git_commit_count=0):
    """Mirror app/build.gradle.kts's computedVersionCode calculation.

    With a parseable release tag, the tag number supplies the major step and
    commits since the tag fill the remainder (clamped to the step). Without a
    parseable tag, the raw commit count is used instead.
    """
    m = TAG_RE.match(latest_tag or "")
    if not m:
        try:
            commits = int(git_commit_count)
        except (TypeError, ValueError):
            commits = 0
        return VERSION_CODE_BASE + max(0, commits)

    tag_number = int(m.group(1)) * 1000 + int(m.group(2)) * 100 + int(m.group(3))
    try:
        commits = int(commits_since_tag)
    except (TypeError, ValueError):
        commits = 0
    commits = max(0, min(commits, TAG_VERSION_STEP - 1))
    return VERSION_CODE_BASE + tag_number * TAG_VERSION_STEP + commits


# Aliases kept for callers/tests that use other common names.
computed_version_code = gradle_version_code
calculate_version_code = gradle_version_code
compute_version_code = gradle_version_code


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
    latest_vc = tag_version_code(tag)
    if latest_vc is None:
        print(f"Latest release tag {tag!r} does not match v*.*.N; skipping.")
        return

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
