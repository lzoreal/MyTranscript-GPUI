// 存档 schema 体检：
// 1) `Saved` 的每个字段都必须带 `#[serde(default...)]` —— 给老档读不出的字段兜底；
// 2) `impl Default for Saved` 必须显式初始化每个字段 —— 新增字段不能漏默认值；
// 3) 新增字段（不在 LEGACY_FIELDS 冻结基线内）必须在 `store::tests` 里用
//    `assert_old_docs_default("<字段名>", ...)` 同时验证 v1 与 v2 两代老档缺省 —— 消融实验里
//    「只测一个老档版本」是反复出现的失分模式，用机械检查兜住。
// 用法：`node tools/schema-audit.mjs`，非零退出即失败。
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const file = path.join(root, 'crates', 'mt-core', 'src', 'store', 'mod.rs');
const src = fs.readFileSync(file, 'utf8');

function structBody(name) {
  const at = src.indexOf(`pub struct ${name} {`);
  if (at < 0) throw new Error(`找不到 pub struct ${name}`);
  const start = src.indexOf('\n', at) + 1;
  const end = src.indexOf('\n}', start);
  return src.slice(start, end);
}

const body = structBody('Saved');
const lines = body.split('\n');
let attrs = [];
const fields = [];
const missingDefault = [];
for (const raw of lines) {
  const line = raw.trim();
  if (!line) continue;
  if (line.startsWith('//')) continue;
  if (line.startsWith('#[')) {
    attrs.push(line);
    continue;
  }
  if (line.startsWith('pub ')) {
    const m = line.match(/^pub\s+([A-Za-z_][A-Za-z0-9_]*)\s*:/);
    if (m) {
      const name = m[1];
      fields.push(name);
      if (!attrs.some((a) => a.includes('serde(default'))) missingDefault.push(name);
    }
    attrs = [];
    continue;
  }
  attrs = [];
}

const defAt = src.indexOf('impl Default for Saved {');
if (defAt < 0) throw new Error('找不到 impl Default for Saved');
const defStart = src.indexOf('{', defAt);
let depth = 0;
let defEnd = -1;
for (let i = defStart; i < src.length; i++) {
  if (src[i] === '{') depth++;
  else if (src[i] === '}') {
    depth--;
    if (depth === 0) {
      defEnd = i;
      break;
    }
  }
}
const defBody = src.slice(defStart, defEnd);
const missingDefaultFn = fields.filter((f) => !new RegExp(`\\b${f}\\s*:`).test(defBody));

// 冻结基线（2026-12-24 消融实验后）：这些字段在此前已存在，不追溯补双老档测试；
// 新增字段必须同时在 `crates/mt-core/src/store/tests.rs` 调用
// `assert_old_docs_default("<字段名>", |s| ...)`，一次覆盖 v1 与 v2。
const LEGACY_FIELDS = new Set([
  'v', 'favorites', 'inbox', 'bookmarks', 'excerpts', 'bites', 'videos', 'video_pos',
  'subscribed', 'show_prefs', 'downloaded', 'queue', 'playlists', 'progress', 'notes',
  'cue_favs', 'kind', 'pack', 'page', 'speed', 'sleep_min', 'font_size', 'bilingual',
  'word_mode', 'study_lang', 'translate_auto', 'tr_engine', 'tr_target', 'tr_endpoint',
  'tr_key', 'tr_region', 'tr_model', 'asr_model', 'subtitles_on', 'sidebar',
  'reduced_motion', 'global_hotkeys', 'preserve_pitch', 'ad_edits', 'speaker_names',
  'radio_label', 'radio_segs', 'mode', 'station', 'auto_next', 'remember', 'lang',
  'queue_order', 'vol_cap', 'skip_ads', 'advance_secs', 'cont_mode', 'sleep_episode',
  'sleep_chapter', 'radio_favs', 'my_stations', 'intensive', 'intensive_collapsed',
  'single_stream', 'skip_level', 'skip_chapter_ads', 'skip_silence', 'loudness',
  'off_modules', 'nav_hidden', 'sidebar_order', 'auto_refresh_h', 'auto_download',
  'auto_download_count', 'auto_delete_played', 'auto_delete_not_in_queue',
  'auto_keep_favorites', 'auto_cap_mb', 'auto_notify', 'last_refresh_at', 'reader_scale',
  'reader_lh', 'reader_w', 'reader_gap', 'reader_pending', 'reader_ls', 'rd_segment',
  'ai_key', 'ai_base', 'ai_model', 'ai_provider', 'proxy', 'css_override', 'theme_name',
  'theme_mobile', 'skeleton', 'html_override', 'region_json', 'listen_log', 'custom',
  'study', 'last_id', 'last_pos', 'local_files', 'rules', 'show_groups',
]);
const testsFile = path.join(root, 'crates', 'mt-core', 'src', 'store', 'tests.rs');
const testsSrc = fs.readFileSync(testsFile, 'utf8');
const newFields = fields.filter((f) => !LEGACY_FIELDS.has(f));
const missingOldDocTest = newFields.filter(
  (f) => !new RegExp(`assert_old_docs_default\\(\\s*"${f}"`).test(testsSrc),
);

if (missingDefault.length || missingDefaultFn.length || missingOldDocTest.length) {
  if (missingDefault.length) {
    console.error(`缺少 #[serde(default)] 的 Saved 字段（老档会整档读不出）：${missingDefault.join(', ')}`);
  }
  if (missingDefaultFn.length) {
    console.error(`Default for Saved 漏初始化的字段：${missingDefaultFn.join(', ')}`);
  }
  if (missingOldDocTest.length) {
    console.error(
      `新增 Saved 字段缺 v1+v2 双老档缺省测试：${missingOldDocTest.join(', ')}` +
        `\n  修法：在 crates/mt-core/src/store/tests.rs 加 assert_old_docs_default("<字段名>", |s| ...)`,
    );
  }
  process.exit(1);
}
console.log(
  `OK    Saved ${fields.length} 个字段全部带 serde(default)，且 Default 全部显式初始化` +
    `（新增字段 ${newFields.length} 个均已有 v1+v2 双老档测试）`,
);