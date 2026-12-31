#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 gen_theme_gallery.py 生成的目录/预览图/样式包/主题包推送到 GitHub 公开仓库。

令牌从本机 git credential（protocol=https host=github.com）读取，不写入脚本或日志。
只通过 GitHub REST API 的 Git Data 接口提交（不依赖 git push，规避本机 https 直连被重置）。
"""
from __future__ import annotations

import argparse
import base64
import json
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

API = "https://api.github.com"


def github_token() -> str:
    proc = subprocess.run(
        ["git", "credential", "fill"],
        input="protocol=https\nhost=github.com\n\n",
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="ignore",
        cwd=r"D:\gpui-probe",
    )
    for line in proc.stdout.splitlines():
        if line.startswith("password="):
            return line.split("=", 1)[1].strip()
    raise SystemExit("未找到 GitHub 凭据（git credential fill 无 password）")


def api(method: str, url: str, token: str, payload: dict | None = None, allow_404: bool = False):
    data = None if payload is None else json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    req.add_header("User-Agent", "MyTranscript-Gallery-Publisher")
    if data is not None:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            body = resp.read().decode("utf-8")
            return resp.status, (json.loads(body) if body.strip() else None)
    except urllib.error.HTTPError as e:
        if allow_404 and e.code in (404, 409):
            return e.code, None
        detail = ""
        try:
            detail = e.read().decode("utf-8", errors="ignore")[:600]
        except Exception:
            pass
        raise SystemExit(f"GitHub API {method} {url} 失败：HTTP {e.code} {detail}")


def list_files(root: Path) -> list[Path]:
    files = []
    for p in sorted(root.rglob("*")):
        if p.is_file() and p.name != "README.md":
            files.append(p)
    return files


def publish(owner: str, repo: str, src: Path, description: str | None = None) -> None:
    token = github_token()
    _, user = api("GET", f"{API}/user", token)
    login = user["login"]
    if login.lower() != owner.lower():
        raise SystemExit(f"凭据用户 {login} 与目标 owner {owner} 不一致")

    status, _ = api("GET", f"{API}/repos/{owner}/{repo}", token, allow_404=True)
    if status == 404:
        print(f"create repo {owner}/{repo}")
        api("POST", f"{API}/user/repos", token, {
            "name": repo,
            "description": description or "MyTranscript online gallery: player styles, lyric styles and themes (catalog + previews + packages).",
            "private": False,
            "has_issues": True,
            "has_wiki": False,
            "auto_init": False,
        })
    else:
        print(f"repo exists {owner}/{repo}")

    ref_status, ref = api("GET", f"{API}/repos/{owner}/{repo}/git/ref/heads/main", token, allow_404=True)
    if ref_status != 200 or not (ref and ref.get("object")):
        # GitHub 空仓不接受 Git Data API（409）；先用 Contents API 写入 README 初始化 main 分支。
        readme = f"# {repo}\n\nMyTranscript 在线仓库：`catalog.json`、`previews/`、`packages/`。\n"
        api("PUT", f"{API}/repos/{owner}/{repo}/contents/README.md", token, {
            "message": "chore: initialize gallery repository",
            "content": base64.b64encode(readme.encode("utf-8")).decode("ascii"),
            "branch": "main",
        })
        ref_status, ref = api("GET", f"{API}/repos/{owner}/{repo}/git/ref/heads/main", token, allow_404=True)
    parent_sha = None
    base_tree = None
    if ref_status == 200 and ref and ref.get("object"):
        parent_sha = ref["object"]["sha"]
        _, commit = api("GET", f"{API}/repos/{owner}/{repo}/git/commits/{parent_sha}", token)
        base_tree = commit["tree"]["sha"]

    files = list_files(src)
    tree_entries = []
    for path in files:
        data = path.read_bytes()
        _, blob = api("POST", f"{API}/repos/{owner}/{repo}/git/blobs", token, {
            "content": base64.b64encode(data).decode("ascii"),
            "encoding": "base64",
        })
        tree_entries.append({
            "path": path.relative_to(src).as_posix(),
            "mode": "100644",
            "type": "blob",
            "sha": blob["sha"],
        })
        print(f"blob {path.relative_to(src).as_posix()} {len(data)}B")

    new_paths = {p.relative_to(src).as_posix() for p in files}
    if base_tree:
        _, cur = api("GET", f"{API}/repos/{owner}/{repo}/git/trees/{base_tree}?recursive=1", token)
        for entry in (cur or {}).get("tree", []) or []:
            path = entry.get("path", "")
            if entry.get("type") == "blob" and path not in new_paths and path != "README.md":
                tree_entries.append({"path": path, "mode": "100644", "type": "blob", "sha": None})
                print(f"delete {path}")

    tree_payload = {"tree": tree_entries}
    if base_tree:
        tree_payload["base_tree"] = base_tree
    _, tree = api("POST", f"{API}/repos/{owner}/{repo}/git/trees", token, tree_payload)

    commit_payload = {
        "message": "chore: publish MyTranscript online gallery",
        "tree": tree["sha"],
    }
    if parent_sha:
        commit_payload["parents"] = [parent_sha]
    _, commit = api("POST", f"{API}/repos/{owner}/{repo}/git/commits", token, commit_payload)

    if parent_sha:
        api("PATCH", f"{API}/repos/{owner}/{repo}/git/refs/heads/main", token, {"sha": commit["sha"], "force": False})
    else:
        api("POST", f"{API}/repos/{owner}/{repo}/git/refs", token, {"ref": "refs/heads/main", "sha": commit["sha"]})

    _, repo_info = api("GET", f"{API}/repos/{owner}/{repo}", token)
    print("published commit", commit["sha"])
    print("html", repo_info.get("html_url"))
    print("raw catalog", f"https://raw.githubusercontent.com/{owner}/{repo}/main/catalog.json")
    print("jsdelivr catalog", f"https://cdn.jsdelivr.net/gh/{owner}/{repo}@main/catalog.json")
    purge_jsdelivr(owner, repo, sorted(new_paths))


def purge_jsdelivr(owner: str, repo: str, paths: list[str]) -> None:
    """jsDelivr 对 `@main` 分支引用与文件都有缓存（catalog.json 不主动清会最多陈旧 12 小时），
    发布后逐个调用官方 purge 接口，让 App 立刻拿到新目录与新资源。失败不影响发布结果。"""
    from concurrent.futures import ThreadPoolExecutor

    def purge_one(path: str) -> bool:
        url = f"https://purge.jsdelivr.net/gh/{owner}/{repo}@main/{path}"
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "MyTranscript-Gallery-Publisher"})
            with urllib.request.urlopen(req, timeout=15) as resp:
                return resp.status == 200
        except Exception:
            return False

    with ThreadPoolExecutor(max_workers=6) as ex:
        results = list(ex.map(purge_one, paths))
    ok = sum(1 for r in results if r)
    print(f"jsdelivr purge {ok}/{len(paths)} paths")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--owner", default="lzoreal")
    parser.add_argument("--repo", default="MyTranscript-Themes")
    parser.add_argument("--src", default=str(Path(__file__).resolve().parents[1] / "build" / "theme-gallery"))
    args = parser.parse_args()
    publish(args.owner, args.repo, Path(args.src))


if __name__ == "__main__":
    main()
