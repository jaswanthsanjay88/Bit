#!/usr/bin/env python3
"""Print a commit-pinned URL, sha256, and sizeBytes for one Hugging Face file URL."""

from __future__ import annotations

import json
import re
import sys
import urllib.parse
import urllib.request

HF_FILE_URL_RE = re.compile(
    r"^https://huggingface\.co/([^/]+/[^/]+)/(?:resolve|blob)/([^/]+)/(.+?)(?:\?.*)?$"
)


def fetch_json(url: str) -> object:
    req = urllib.request.Request(url, headers={"User-Agent": "BIT-Model-Store-Pin"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        return json.loads(resp.read().decode("utf-8"))


def pin_huggingface_url(raw_url: str) -> tuple[str, str, int]:
    match = HF_FILE_URL_RE.match(raw_url.strip())
    if not match:
        raise ValueError(
            "Expected https://huggingface.co/<owner>/<repo>/resolve/<rev>/<path>"
        )

    repo, rev_encoded, path_encoded = match.group(1), match.group(2), match.group(3)
    rev = urllib.parse.unquote(rev_encoded)
    file_path = urllib.parse.unquote(path_encoded)

    rev_info = fetch_json(
        f"https://huggingface.co/api/models/{repo}/revision/{urllib.parse.quote(rev, safe='')}"
    )
    commit_sha = rev_info.get("sha") if isinstance(rev_info, dict) else None
    if not commit_sha:
        raise RuntimeError(f"No commit SHA found for {repo}@{rev}")

    tree = fetch_json(
        f"https://huggingface.co/api/models/{repo}/tree/{urllib.parse.quote(commit_sha, safe='')}?recursive=true"
    )
    if not isinstance(tree, list):
        raise RuntimeError(f"Unexpected tree response for {repo}@{commit_sha}")

    entry = next((item for item in tree if isinstance(item, dict) and item.get("path") == file_path), None)
    if entry is None:
        raise RuntimeError(f"File {file_path!r} not found in {repo}@{commit_sha}")

    lfs = entry.get("lfs")
    if not isinstance(lfs, dict) or not lfs.get("oid"):
        raise RuntimeError(f"File {file_path!r} has no lfs.oid (not an LFS object)")

    pinned_url = f"https://huggingface.co/{repo}/resolve/{commit_sha}/{path_encoded}"
    sha256 = str(lfs["oid"]).lower()
    size_bytes = int(lfs["size"])
    return pinned_url, sha256, size_bytes


def main(argv: list[str]) -> int:
    if len(argv) != 2 or argv[1] in ("-h", "--help"):
        print(f"Usage: {argv[0]} <huggingface-file-url>", file=sys.stderr)
        return 1 if len(argv) != 2 else 0

    try:
        pinned_url, sha256, size_bytes = pin_huggingface_url(argv[1])
    except Exception as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1

    print(f"url: {pinned_url}")
    print(f"sha256: {sha256}")
    print(f"sizeBytes: {size_bytes}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
