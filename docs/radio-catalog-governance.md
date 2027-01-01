# 电台目录数据治理（P1–P5）

本文件记录 `assets/radio/catalog_seed.json`（桌面与 Android 共享种子）和在线补全/探测管线的数据规则、脚本入口、变更边界与来源许可要求。

## 数据流

```
采集（android/scripts/radio-catalog-seed.ps1）
  → P1 清洗（scripts/radio_cleanup.py）
  → 离线分类/中文标签（android/scripts/radio-classify.py）
  → P2 去重合并与 ID 迁移（scripts/radio_dedupe.py；生成 assets/radio/id_migrations.json）
  → 提交共享种子（assets/radio/catalog_seed.json + assets/radio/taxonomy.json）
  → CI 只读校验（scripts/radio_validate.py + scripts/test_radio_*.py，不自动提交种子）
  → 每周在线补全/增量包（scripts/radio_enrich.py → scripts/radio_catalog_delta.py）
  → GitHub Pages 发布（full / delta / update / taxonomy / enrichment report）
  → 客户端拉取（桌面 src/feed/radio.rs；Android RadioRepository.kt）
```

P3 流探测（`scripts/radio_probe.py`）是旁路只读观测，结果写 `out/radio-probe-report.json`，不写种子、不自动删除电台；CI 只允许手动 `workflow_dispatch` 传 `probe_sample` 运行并上传 artifact。`tools/trigger-radio-probe.ps1` 通过 GitHub PAT（`GITHUB_PAT`/`GH_TOKEN`，或本机 `git credential`；需 `repo` + `workflow` 权限）调用 API 触发并可选等待下载报告。

## P1 清洗与 schema

- `url_resolved` / `alt_urls` / `favicon` / `homepage`：只解码带分号的 HTML 实体（避免把 `&par=1` 误当实体）、去掉 `#fragment`，**不自动改 http/https**。
- `homepage`：命中图片/台标 CDN host、图片后缀，或与 `favicon` 完全相同时置空，原文存 `homepage_raw`（清理后 `homepage_raw` 约 5,207 条）；存在 `homepage_raw` 时在线补全与客户端 enrichment 不再回填 `homepage`。
- 新增可选字段：
  - `country_code`：保守别名表 `scripts/radio_country_iso2.json` 映射 ISO 3166-1 alpha-2；无法映射（如把城市误填成国家）保持缺失，不写空键。
  - `language`：Radio Browser 的 `language`（缺失时退 `languagecodes`）规范为小写逗号分隔、最多 4 项；当前种子约 48,921 条，缺失留空，后续每周 `radio_enrich.py` 继续补。
  - `legacy_ids`：P2 合并后 survivor 上保留的旧 `stationuuid` 列表。
- `codec`：空或 `UNKNOWN` 按 URL 后缀推断（`.m3u8`→HLS、`.m4a`→AAC 等）；`bitrate` 只接受 0..1024，越界归零。
- `taxonomy.json` 的 `seed_sha256` / `seed_count` / `seed_bytes` 随种子清理/合并更新，由 `radio_validate.py` 校验。
- 采集脚本加固：`-Refresh` 清缓存、默认 24h 缓存 TTL、Radio Browser 全量分页抓取（先取 `/json/stats` 的 `stations` 总数，再按 `stationuuid` 稳定排序以 `limit≤1000`、`hidebroken=true` 逐页抓取，任一页失败即中止写盘）、分来源数量阈值（cooltv≥1000 / rb≥10000 / deroverda≥60 / iprd≥10000，deroverda 阈值下调是因为全量 Radio Browser 已覆盖其多数流，保留去重后的增量来源校验）、HTML 实体/fragment 归一化去重键、Python 清洗+分类串联。
- `scripts/radio_enrich.py` 修复旧分页 offset 复抓前 80 条的问题（`page_index * 1000`），增加 de1/de2 镜像回退，并补全 `language` / `country_code` / `homepage` 安全回填。

## P2 去重与 ID 迁移

- 自动合并：
  1. 软 URL 相同（忽略 scheme、`www.`、默认端口、尾斜杠、query 顺序）的主线路同流记录；
  2. `alt_urls` 命中他台主线路，且台名根词集合互相包含（差异 ≤2 词）、国家代码不冲突的记录。
- Survivor 优先级：`cooltv` > `radio-browser` > `iprd` > `deroverda`，同来源按 HTTPS/元数据完整度/名称长度/ID 稳定排序；仅补 loser 的空缺字段，不覆盖已有值。
- **不自动合并**：仅同名同国、仅同名+码率后缀的多流（可能是不同镜像台），只写入 `out/radio-duplicate-review.csv` 供人工复核。
- 当前结果：80,907 → 79,070（软 URL 合并移除 1,837 条），`assets/radio/id_migrations.json` 2,003 条映射；`radio_dedupe.py --dry-run` 幂等 `changed=false`。
- 客户端兼容：
  - 桌面 `Station.legacy_ids`，`station_by_id()` 按旧 ID 查 survivor，`radio_validate` 禁止 `legacy_ids` 与在用 ID 冲突。
  - Android `RadioStation.legacyIds`，`RadioController` 目录加载后迁移本地收藏 ID 并重写 `radioFavoritesJson`，收藏判断/取消收藏兼容旧 ID；二进制缓存 `BIN_VERSION=2`、`CACHE_SCHEMA=6` 使旧缓存自然失效重建。
- 映射保留历史链：旧映射指向的 survivor 再次被合并时映射改指最终 survivor。

## P3 流探测

- 脚本：`python scripts/radio_probe.py --sample 30 --concurrency 4 --timeout 6 --out out/radio-probe-report.json`
- 分层抽样（cooltv/rb/iprd/deroverda 轮询）、仅读取响应头 + 首包（默认 ≤32KB），探测 DNS/TCP/TLS、HTTP/ICY 状态与重定向、Content-Type/ICY 头、MP3/AAC/OGG/OPUS/FLAC/WAV/MP4/HLS 签名、声明 codec 匹配。
- 首轮 30 条样本：`ok=20/30 (66.67%)`，失败阶段 `status=7, connect=2, tls=1`，识别 `MP3=16, HLS=2, AAC=2`。失败只记录，不据此删库。
- 放量策略：先累积多次报告、按来源/错误阶段/签名统计后再决定健康字段与隐藏策略；任何自动隐藏/删除都需要单独评审。

## P4 客户端规模体验

- 桌面取消 480 条硬上限：`fetch_radio_url` 返回完整过滤结果；UI 仍按 `radio_show` 每次 +48 只 clone/渲染可见卡片；`FeedService.radio_has_cache()` 避免每帧 clone 79k 目录。
- 「全部」默认排序改为确定性质量分（hq、官网/EPG/台标/语言/HTTPS/码率等），分类/搜索保留种子顺序。
- 桌面 `country_code`/`language` 进入搜索与 ISO2 国家过滤；`RADIO_TABS` 与 `assets/radio/taxonomy.json` 由单测 `desktop_tabs_match_shared_taxonomy` 锁定，CI 发布 `data/radio-taxonomy.json`。
- Android 解析/缓存/补全 `country_code`、`language`、`legacy_ids`、`homepage_raw`；分类继续使用种子一级/二级分类。

## P5 来源治理与许可

- 现有来源：COOL Radio、Radio Browser、deroverda、IPRD（生成器按此顺序收集并去重）。
- 候选来源（如 breezeradio.com.cn 的约 7.6 万条目录）**当前不接入**：仅确认匿名 API 可分页返回，未核实目录许可、转载/署名/商用条款与批量抓取限制。禁止在许可未核实前整库复制或写入种子。
- 接入新来源前必须补齐：来源条款与许可记录、允许缓存/再分发范围、署名要求、更新频率、稳定性/限速、抽样流有效性、与现有去重键的冲突评估。
- 监控：CI 每次运行 `radio_validate.py` 硬门禁（结构/schema/重复 URL/异常 homepage/taxonomy 元数据/分类合法性）；发布 `radio-enrichment-report.json` 与 `radio-taxonomy.json`；探测通过手动 workflow 输入按需运行。
- 禁止自动提交种子：CI 只读校验，种子变更走人工 PR/提交并附 `out/radio-cleanup-report.json`、`out/radio-dedupe-report.json` 与探测报告结论。

## 本地验收命令

```powershell
python scripts/test_radio_quality.py
python scripts/test_radio_dedupe.py
python scripts/test_radio_probe.py
python scripts/radio_validate.py
python scripts/radio_dedupe.py --dry-run --report out/radio-dedupe-idempotence.json
pwsh -File tools/trigger-radio-probe.ps1 -Sample 30 -WaitSeconds 600
$env:CARGO_TARGET_DIR='D:\gpui-target'; cargo test --lib radio
cd android; .\gradlew.bat :app:testDebugUnitTest --offline --tests "com.myt.cover.RadioParsingTest" --tests "com.myt.cover.feature.radio.RadioControllerTest"
```
