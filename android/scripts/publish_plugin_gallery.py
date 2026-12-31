#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 gen_plugin_gallery.py 生成的插件目录/插件包推送到 GitHub 公开仓库（默认 lzoreal/MyTranscript-Plugins）。"""
from __future__ import annotations

import argparse
from pathlib import Path

from publish_theme_gallery import publish


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--owner", default="lzoreal")
    parser.add_argument("--repo", default="MyTranscript-Plugins")
    parser.add_argument("--src", default=str(Path(__file__).resolve().parents[1] / "build" / "plugin-gallery"))
    args = parser.parse_args()
    publish(
        args.owner,
        args.repo,
        Path(args.src),
        description="MyTranscript plugin repository: catalog + plugin packages.",
    )


if __name__ == "__main__":
    main()
