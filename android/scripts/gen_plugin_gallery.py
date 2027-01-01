#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成 MyTranscript 插件仓库内容（catalog.json + packages/<id>.zip）。

默认扫描 `assets/plugin-samples` 下包含 `manifest.json` 的插件目录（`lx/` 这类裸脚本目录会跳过），
输出到 `android/build/plugin-gallery`，可由 publish_plugin_gallery.py 推送到
`lzoreal/MyTranscript-Plugins`。

目录格式（schema=1）：
  catalog.json
  packages/<id>.zip       含根目录 manifest.json（及 entry 指向的脚本）
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import zipfile
from datetime import datetime, timezone
from pathlib import Path

ID_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,63}$")
ROOT = Path(__file__).resolve().parents[2]


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def build_zip(plugin_dir: Path, out_zip: Path) -> None:
    files = [p for p in sorted(plugin_dir.rglob("*")) if p.is_file()]
    out_zip.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for path in files:
            # 固定时间戳，保证同一份源目录生成稳定哈希。
            info = zipfile.ZipInfo(path.relative_to(plugin_dir).as_posix(), date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            zf.writestr(info, path.read_bytes())


def collect_plugin_dirs(src_dirs: list[Path]) -> list[Path]:
    seen: dict[str, Path] = {}
    for src in src_dirs:
        if not src.exists():
            print(f"skip missing source: {src}", file=sys.stderr)
            continue
        direct = src if (src / "manifest.json").is_file() else None
        candidates = [direct] if direct else [p.parent for p in sorted(src.rglob("manifest.json"))]
        for plugin_dir in candidates:
            manifest_path = plugin_dir / "manifest.json"
            try:
                manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
            except Exception as exc:  # noqa: BLE001 - 单条脏清单跳过
                print(f"skip invalid manifest {manifest_path}: {exc}", file=sys.stderr)
                continue
            pid = str(manifest.get("id", "")).strip()
            if not ID_RE.match(pid):
                print(f"skip invalid id in {manifest_path}: {pid!r}", file=sys.stderr)
                continue
            if pid in seen:
                print(f"skip duplicate id {pid}: {manifest_path}", file=sys.stderr)
                continue
            seen[pid] = plugin_dir
    return [seen[k] for k in sorted(seen)]


def generate(src_dirs: list[Path], out_dir: Path) -> dict:
    if out_dir.exists():
        for child in out_dir.iterdir():
            if child.is_file() or child.is_symlink():
                child.unlink()
    out_dir.mkdir(parents=True, exist_ok=True)
    packages_dir = out_dir / "packages"
    packages_dir.mkdir(parents=True, exist_ok=True)

    items = []
    for plugin_dir in collect_plugin_dirs(src_dirs):
        manifest = json.loads((plugin_dir / "manifest.json").read_text(encoding="utf-8"))
        pid = str(manifest["id"]).strip()
        runtime = str(manifest.get("runtime", "quickjs")).strip()
        entry = str(manifest.get("entry", "")).strip()
        if runtime == "quickjs":
            if not entry:
                raise SystemExit(f"{pid}: runtime=quickjs 需要 entry")
            entry_path = (plugin_dir / entry).resolve()
            if not entry_path.is_file() or plugin_dir.resolve() not in entry_path.parents:
                raise SystemExit(f"{pid}: entry 文件不存在或越界：{entry}")
        out_zip = packages_dir / f"{pid}.zip"
        build_zip(plugin_dir, out_zip)
        data = out_zip.read_bytes()
        items.append({
            "id": pid,
            "name": str(manifest.get("name") or pid).strip(),
            "version": str(manifest.get("version") or "0.1.0").strip(),
            "author": str(manifest.get("author") or "").strip(),
            "description": str(manifest.get("description") or "").strip(),
            "download": f"packages/{pid}.zip",
            "preview": "",
            "size": len(data),
            "sha256": sha256_bytes(data),
        })
        print(f"package {pid}: {len(data)}B {items[-1]['sha256'][:12]}…")

    catalog = {
        "schema": 1,
        "updated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "items": items,
    }
    (out_dir / "catalog.json").write_text(
        json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(f"wrote {out_dir / 'catalog.json'} ({len(items)} plugins)")
    return catalog


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--src",
        action="append",
        default=None,
        help="插件目录（含 manifest.json）或其父目录；可重复，默认 assets/plugin-samples",
    )
    parser.add_argument(
        "--out",
        default=str(ROOT / "android" / "build" / "plugin-gallery"),
        help="输出目录",
    )
    args = parser.parse_args()
    if args.src:
        srcs = [Path(s).resolve() for s in args.src]
    else:
        srcs = [ROOT / "assets" / "plugin-samples"]
    generate(srcs, Path(args.out))


if __name__ == "__main__":
    main()
