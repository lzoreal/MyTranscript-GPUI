import { http, credentials, storage, providers } from "mytranscript";

// ---- 内置落雪（LX）音源取链内核：随音乐首页插件一起打包，不再单独安装音源插件 ----
const __mytLxSources = (() => {
/*!
 * @name 仓库音源整合
 * @description 把本仓库可用的多个音源合成一个，装一个就行，不用再装一堆音源逐个试。
 * 整合音源自身不提供音源，只负责在播放时向多个可用来源寻找播放链接：哪个来源先给出能正常播放的链接就用哪个，某个来源不行会自动换下一个。
 * 当本仓库收录的来源失效、恢复或新增时，仓库音源整合会同步更新，重新导入最新链接即可用上新版。
 * @version v1.0.0
 * @author pdone
 * @homepage https://github.com/pdone/lx-music-source
 * @preserve
 */
(function () {
  'use strict';
  var __modules = {};
  var __cache = {};
  function __load(id) {
    if (__cache[id]) return __cache[id].exports;
    var module = { exports: {} };
    __cache[id] = module;
    var fn = __modules[id];
    if (typeof fn !== 'function') throw new Error('模块不存在: ' + id);
    fn(module, module.exports);
    return module.exports;
  }
  __modules["constants"] = function (module, exports) {
'use strict';

var SUPPORTED_PLATFORMS = ['wy', 'tx', 'kw', 'kg', 'mg'];
var HOST_QUALITY_ORDER = ['128k', '320k', 'flac', 'flac24bit'];
var PLATFORM_NAMES = {
  wy: '网易云音乐',
  tx: 'QQ音乐',
  kw: '酷我音乐',
  kg: '酷狗音乐',
  mg: '咪咕音乐'
};
var QUALITY_MIN_KBPS = {
  '128k': 80,
  '320k': 180,
  flac: 400,
  flac24bit: 600
};
var DEFAULTS = {
  totalTimeoutMs: 8000,
  providerTimeoutMs: 4500,
  hedgeDelayMs: 1500,
  maxConcurrentProviders: 2,
  cacheTtlMs: 75000,
  cacheRecheckMs: 20000,
  cacheMaxEntries: 100,
  healthFailThreshold: 2,
  cooldownMs: 60000,
  validateHeadTimeoutMs: 3500,
  validateRangeTimeoutMs: 3500
};
var USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36';

module.exports = {
  SUPPORTED_PLATFORMS: SUPPORTED_PLATFORMS,
  HOST_QUALITY_ORDER: HOST_QUALITY_ORDER,
  PLATFORM_NAMES: PLATFORM_NAMES,
  QUALITY_MIN_KBPS: QUALITY_MIN_KBPS,
  DEFAULTS: DEFAULTS,
  USER_AGENT: USER_AGENT
};

  };
  __modules["entry"] = function (module, exports) {
'use strict';

var registry = __load("providers/index");
var schedulerModule = __load("scheduler");

var lx = globalThis.lx;
if (!lx || typeof lx.request !== 'function' || typeof lx.on !== 'function' || typeof lx.send !== 'function') {
  throw new Error('播放器未提供 LX 音源接口');
}

var scheduler = schedulerModule.createScheduler({
  providers: registry.providers,
  lx: lx
});

lx.on(lx.EVENT_NAMES.request, function (event) {
  if (!event || event.action !== 'musicUrl') {
    return Promise.reject(new Error('仅支持歌曲播放取链'));
  }
  var source = event.source;
  var info = event.info || {};
  var musicInfo = info.musicInfo || {};
  var quality = info.type || '128k';
  return scheduler.resolve(source, quality, musicInfo);
});

lx.send(lx.EVENT_NAMES.inited, {
  status: true,
  sources: registry.getDeclaredSources()
});

  };
  __modules["http"] = function (module, exports) {
'use strict';

var util = __load("util");

function statusError(statusCode) {
  if (statusCode === 403 || statusCode === 429) {
    return util.makeError('接口限流或拒绝访问', 'limited');
  }
  if (statusCode >= 500) return util.makeError('上游服务异常', 'network');
  return util.makeError('接口请求失败', 'business');
}

function requestOnce(lxRequest, url, options, abortSink) {
  var opts = options || {};
  var method = String(opts.method || 'GET').toUpperCase();
  var headers = {};
  Object.keys(opts.headers || {}).forEach(function (key) {
    headers[key] = opts.headers[key];
  });
  var body;
  if (opts.body !== undefined && opts.body !== null) {
    if (typeof opts.body === 'string') {
      body = opts.body;
    } else {
      body = JSON.stringify(opts.body);
      if (!util.getHeader(headers, 'content-type')) headers['Content-Type'] = 'application/json';
    }
  } else if (opts.form && typeof opts.form === 'object') {
    body = Object.keys(opts.form).map(function (key) {
      return encodeURIComponent(key) + '=' + encodeURIComponent(opts.form[key]);
    }).join('&');
    if (!util.getHeader(headers, 'content-type')) headers['Content-Type'] = 'application/x-www-form-urlencoded';
  }
  var timeoutMs = Number(opts.timeout) > 0 ? Number(opts.timeout) : 30000;
  return new Promise(function (resolve, reject) {
    var settled = false;
    var abortHandle = null;
    var timer = setTimeout(function () {
      if (settled) return;
      settled = true;
      if (typeof abortHandle === 'function') {
        try { abortHandle(); } catch (e) {}
      }
      reject(util.makeError('请求超时', 'timeout'));
    }, timeoutMs);
    function finish(err, response) {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      if (err) reject(err);
      else resolve(response);
    }
    try {
      abortHandle = lxRequest(url, {
        method: method,
        headers: headers,
        body: body,
        timeout: timeoutMs
      }, function (err, resp, respBody) {
        if (err) {
          var msg = String((err && err.message) || err || '');
          var kind = /timeout|abort|超时|已取消/i.test(msg) ? 'timeout' : 'network';
          finish(util.makeError('网络请求失败', kind));
          return;
        }
        resp = resp || {};
        var raw = resp.raw;
        var parsed = resp.body;
        if (parsed === undefined || parsed === null) parsed = respBody;
        if (typeof parsed === 'string') {
          raw = raw === undefined ? parsed : raw;
          var trimmed = parsed.trim();
          if (trimmed && (trimmed.charAt(0) === '{' || trimmed.charAt(0) === '[' || trimmed.charAt(0) === '"')) {
            try { parsed = JSON.parse(trimmed); } catch (e) {}
          }
        } else if (raw === undefined && typeof parsed === 'object') {
          try { raw = JSON.stringify(parsed); } catch (e) {}
        }
        finish(null, {
          statusCode: Number(resp.statusCode) || 0,
          statusMessage: resp.statusMessage || '',
          headers: resp.headers || {},
          bytes: typeof resp.bytes === 'number' ? resp.bytes : (raw ? raw.length : 0),
          raw: raw,
          body: parsed
        });
      });
      if (settled && typeof abortHandle === 'function') {
        try { abortHandle(); } catch (e) {}
      }
      if (typeof abortHandle === 'function' && Array.isArray(abortSink)) {
        abortSink.push(abortHandle);
      }
    } catch (e) {
      finish(util.makeError('宿主请求异常', 'network'));
    }
  });
}

function shouldDropSensitiveHeader(name) {
  return /cookie|authorization|x-card-key|x-token|x-api-key|x-license|token|apikey/i.test(String(name || ''));
}

function stripHeaders(headers, originA, originB) {
  var out = {};
  var sameOrigin = originA === originB;
  Object.keys(headers || {}).forEach(function (key) {
    if (!sameOrigin && shouldDropSensitiveHeader(key)) return;
    out[key] = headers[key];
  });
  return out;
}

function originOf(url) {
  var parsed = util.parseUrl(url);
  return parsed ? parsed.origin : '';
}

async function requestFollow(lxRequest, url, options, maxRedirects, abortSink) {
  var opts = options || {};
  var hops = typeof maxRedirects === 'number' ? maxRedirects : 3;
  var currentUrl = url;
  var currentOpts = {
    method: opts.method || 'GET',
    headers: Object.assign({}, opts.headers || {}),
    body: opts.body,
    form: opts.form,
    timeout: opts.timeout
  };
  for (var i = 0; i <= hops; i++) {
    var resp = await requestOnce(lxRequest, currentUrl, currentOpts, abortSink);
    resp.url = currentUrl;
    if (resp.statusCode >= 300 && resp.statusCode < 400) {
      var location = util.getHeader(resp.headers, 'location');
      if (!location) return resp;
      if (i >= hops) throw util.makeError('重定向次数过多', 'media');
      var nextUrl = util.resolveUrl(location, currentUrl);
      if (!nextUrl) return resp;
      var sameOrigin = originOf(currentUrl) === originOf(nextUrl);
      var nextHeaders = sameOrigin ? Object.assign({}, currentOpts.headers) : stripHeaders(currentOpts.headers, originOf(currentUrl), originOf(nextUrl));
      var nextMethod = currentOpts.method;
      var nextBody = currentOpts.body;
      var nextForm = currentOpts.form;
      if (currentOpts.method !== 'HEAD' && (resp.statusCode === 301 || resp.statusCode === 302 || resp.statusCode === 303)) {
        nextMethod = 'GET';
        nextBody = undefined;
        nextForm = undefined;
        delete nextHeaders['Content-Type'];
        delete nextHeaders['content-type'];
      }
      currentUrl = nextUrl;
      currentOpts = {
        method: nextMethod,
        headers: nextHeaders,
        body: nextBody,
        form: nextForm,
        timeout: currentOpts.timeout
      };
      continue;
    }
    return resp;
  }
  throw util.makeError('重定向次数过多', 'media');
}

function assertResponseOk(resp) {
  if (resp.statusCode >= 400) throw statusError(resp.statusCode);
  return resp;
}

module.exports = {
  statusError: statusError,
  requestOnce: requestOnce,
  requestFollow: requestFollow,
  assertResponseOk: assertResponseOk,
  originOf: originOf,
  stripHeaders: stripHeaders
};

  };
  __modules["providers/hyw"] = function (module, exports) {
'use strict';

var constants = __load("constants");
var util = __load("util");

var CARD_KEY = '6C1F-53W0-GRKI-EVFG';

async function resolveHywNode(ctx, input) {
  var id;
  if (input.source === 'kg') {
    id = input.ids.hash || input.ids.songmid;
  } else {
    id = input.ids.songmid || input.ids.strMediaMid || input.ids.songId;
  }
  if (!id) throw util.makeError('缺少歌曲 ID', 'business');
  var url = 'http://103.79.184.97/api/music/url?source=' + encodeURIComponent(input.source) +
    '&songId=' + encodeURIComponent(id) +
    '&quality=' + encodeURIComponent(input.quality) +
    '&key=' + encodeURIComponent(CARD_KEY);
  var resp = await ctx.request(url, {
    method: 'GET',
    headers: {
      'User-Agent': constants.USER_AGENT,
      'X-Card-Key': CARD_KEY,
      Accept: 'application/json'
    },
    timeout: 4500
  });
  var body = util.parseJsonBody(resp, '共享节点接口');
  var resultUrl = util.pickUrl(body, [['url'], ['data', 'url']]);
  if (!resultUrl) throw util.makeError('共享节点接口无可用链接', 'business');
  return util.ensureHttpUrl(resultUrl, '共享节点接口');
}

var providers = [
  {
    id: 'hyw-node',
    upstream: 'hyw-node',
    requiresCredential: true,
    secrets: [CARD_KEY],
    platforms: {
      tx: {
        qualities: ['128k', '320k', 'flac'],
        priority: 4,
        timeoutMs: 4500,
        resolve: resolveHywNode
      },
      kg: {
        qualities: ['128k', '320k', 'flac'],
        priority: 2,
        timeoutMs: 4500,
        resolve: resolveHywNode
      }
    }
  }
];

module.exports = {
  providers: providers,
  resolveHywNode: resolveHywNode,
  CARD_KEY: CARD_KEY
};

  };
  __modules["providers/index"] = function (module, exports) {
'use strict';

var constants = __load("constants");
var wy = __load("providers/wy");
var xinghai = __load("providers/xinghai");
var kuwo = __load("providers/kuwo");
var tx = __load("providers/tx");
var hyw = __load("providers/hyw");

var providers = [].concat(
  wy.providers,
  xinghai.providers,
  kuwo.providers,
  tx.providers,
  hyw.providers
);

function getPlatformQualities() {
  var result = {};
  constants.SUPPORTED_PLATFORMS.forEach(function (platform) {
    var set = {};
    providers.forEach(function (provider) {
      var spec = provider.platforms && provider.platforms[platform];
      if (!spec || !Array.isArray(spec.qualities)) return;
      spec.qualities.forEach(function (q) {
        set[q] = true;
      });
    });
    result[platform] = constants.HOST_QUALITY_ORDER.filter(function (q) {
      return set[q];
    });
  });
  return result;
}

function getDeclaredSources() {
  var qualities = getPlatformQualities();
  var sources = {};
  constants.SUPPORTED_PLATFORMS.forEach(function (platform) {
    var list = qualities[platform] || [];
    if (!list.length) return;
    sources[platform] = {
      name: constants.PLATFORM_NAMES[platform],
      type: 'music',
      actions: ['musicUrl'],
      qualitys: list
    };
  });
  return sources;
}

module.exports = {
  providers: providers,
  getPlatformQualities: getPlatformQualities,
  getDeclaredSources: getDeclaredSources
};

  };
  __modules["providers/kuwo"] = function (module, exports) {
'use strict';

var constants = __load("constants");
var util = __load("util");

var KUWO_BR = {
  '128k': '128kmp3',
  '320k': '320kmp3'
};

function buildKuwoQuery(rid, br) {
  return 'f=web&user=0&source=kwplayerhd_ar_1.1.4.5_tianbao_T1A_qirui.apk&type=convert_url_with_sign&rid=' +
    encodeURIComponent(rid) + '&br=' + encodeURIComponent(br);
}

async function resolveKuwoMobile(ctx, input) {
  var rid = input.ids.rid || input.ids.songmid;
  if (!rid) throw util.makeError('缺少酷我歌曲 ID', 'business');
  var br = KUWO_BR[input.quality];
  if (!br) throw util.makeError('酷我手机直连不支持请求音质', 'business');
  var query = buildKuwoQuery(rid, br);
  var hosts = ['http://nmobi.kuwo.cn/mobi.s?' + query, 'http://mobi.kuwo.cn/mobi.s?' + query];
  var lastError = null;
  for (var i = 0; i < hosts.length; i++) {
    try {
      var resp = await ctx.request(hosts[i], {
        method: 'GET',
        headers: {
          'User-Agent': 'Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36'
        },
        timeout: 3500
      });
      var body = util.parseJsonBody(resp, '酷我手机接口');
      if (body.code != null && Number(body.code) !== 200) {
        throw util.makeError('酷我手机接口无可用链接', 'business');
      }
      var url = util.pickUrl(body, [['data', 'url'], ['url'], ['data', 'surl']]);
      if (url) return util.ensureHttpUrl(url, '酷我手机接口');
      throw util.makeError('酷我手机接口无可用链接', 'business');
    } catch (e) {
      lastError = e;
    }
  }
  throw lastError || util.makeError('酷我手机接口解析失败', 'network');
}

async function resolveOiapiKuwo(ctx, input) {
  var keyword = ((input.name || '') + ' ' + (input.singer || '')).replace(/\s+/g, ' ').trim();
  if (!keyword) throw util.makeError('缺少歌名，无法通过酷我搜索取链', 'business');
  var br = input.quality === 'flac' ? 1 : (input.quality === '320k' ? 5 : 7);
  var url = 'https://oiapi.net/api/Kuwo?msg=' + encodeURIComponent(keyword) + '&n=1&br=' + br;
  var resp = await ctx.request(url, {
    method: 'GET',
    headers: {
      'User-Agent': constants.USER_AGENT,
      Accept: 'application/json'
    },
    timeout: 4500
  });
  var body = util.parseJsonBody(resp, '酷我搜索接口');
  var data = (body && body.data) || body || {};
  var resultUrl = data.url || '';
  if (!resultUrl && body && typeof body.message === 'string') {
    var match = body.message.match(/音乐链接[：:]\s*(\S+)/);
    if (match) resultUrl = match[1];
  }
  if (!resultUrl) throw util.makeError('酷我搜索接口无可用链接', 'business');
  var gotSong = data.song || body.song || '';
  var gotSinger = data.singer || body.singer || '';
  if (input.name && gotSong && !util.looseMatch(input.name, gotSong)) {
    throw util.makeError('酷我搜索结果曲目信息不匹配', 'business');
  }
  if (input.singer && gotSinger && !util.looseMatch(input.singer, gotSinger)) {
    throw util.makeError('酷我搜索结果歌手信息不匹配', 'business');
  }
  return util.ensureHttpUrl(resultUrl, '酷我搜索接口');
}

var providers = [
  {
    id: 'kuwo-mobile',
    upstream: 'kuwo-mobile',
    requiresCredential: false,
    secrets: [],
    platforms: {
      kw: {
        qualities: ['128k', '320k'],
        priority: 1,
        timeoutMs: 4000,
        resolve: resolveKuwoMobile
      }
    }
  },
  {
    id: 'oiapi-kuwo',
    upstream: 'oiapi-kuwo',
    requiresCredential: false,
    secrets: [],
    platforms: {
      kw: {
        qualities: ['128k', '320k', 'flac'],
        priority: 4,
        timeoutMs: 4500,
        resolve: resolveOiapiKuwo
      }
    }
  }
];

module.exports = {
  providers: providers,
  resolveKuwoMobile: resolveKuwoMobile,
  resolveOiapiKuwo: resolveOiapiKuwo
};

  };
  __modules["providers/tx"] = function (module, exports) {
'use strict';

var constants = __load("constants");
var util = __load("util");

var CYAPI_KEY = '1ffdf5733f5d538760e63d7e46ba17438d9f7b9dfc18c51be1109386fd74c3a1';
var YUAFENG_KEY = '3ff23523e47465224a3f48579acf41f241540ce04b6cc0b94164f37a5b6299d5';
var YUAFENG_LEVELS = {
  '128k': '标准',
  '320k': 'HQ',
  flac: 'SQ'
};
var VKEYS_LEVELS = {
  '128k': 6,
  '320k': 8,
  flac: 10
};

async function resolveCyapi(ctx, input) {
  var mid = input.ids.songmid || input.ids.strMediaMid;
  if (!mid) throw util.makeError('缺少 QQ 歌曲 mid', 'business');
  var url = 'https://cyapi.top/API/qq_music.php?apikey=' + CYAPI_KEY +
    '&type=json&mid=' + encodeURIComponent(mid);
  var resp = await ctx.request(url, {
    method: 'GET',
    headers: {
      'User-Agent': constants.USER_AGENT,
      Accept: 'application/json'
    },
    timeout: 4500
  });
  var body = util.parseJsonBody(resp, 'cyapi 接口');
  var resultUrl = util.pickUrl(body, [['url'], ['data', 'url'], ['data', 'music']]);
  if (!resultUrl) throw util.makeError('cyapi 接口无可用链接', 'business');
  return util.ensureHttpUrl(resultUrl, 'cyapi 接口');
}

async function resolveYuafeng(ctx, input) {
  var mid = input.ids.songmid || input.ids.strMediaMid;
  if (!mid) throw util.makeError('缺少 QQ 歌曲 mid', 'business');
  var level = YUAFENG_LEVELS[input.quality];
  if (!level) throw util.makeError('yuafeng 接口不支持请求音质', 'business');
  var url = 'https://api-v2.yuafeng.cn/API/qqmusic.php?type=' + encodeURIComponent(level) +
    '&mid=' + encodeURIComponent(mid) + '&apikey=' + YUAFENG_KEY;
  var resp = await ctx.request(url, {
    method: 'GET',
    headers: {
      'User-Agent': constants.USER_AGENT,
      Accept: 'application/json'
    },
    timeout: 4500
  });
  var body = util.parseJsonBody(resp, 'yuafeng 接口');
  var resultUrl = util.pickUrl(body, [['data', 'music'], ['music'], ['url'], ['data', 'url']]);
  if (!resultUrl) throw util.makeError('yuafeng 接口无可用链接', 'business');
  return util.ensureHttpUrl(resultUrl, 'yuafeng 接口');
}

async function resolveVkeys(ctx, input) {
  var mid = input.ids.songmid || input.ids.strMediaMid || input.ids.songId;
  if (!mid) throw util.makeError('缺少 QQ 歌曲 mid', 'business');
  var quality = VKEYS_LEVELS[input.quality];
  if (!quality) throw util.makeError('vkeys 接口不支持请求音质', 'business');
  var urls = [
    'https://api.vkeys.cn/v2/music/tencent/geturl?mid=' + encodeURIComponent(mid) + '&quality=' + quality,
    'https://api.vkeys.cn/music/tencent/song/link?mid=' + encodeURIComponent(mid) + '&quality=' + quality
  ];
  var lastError = null;
  for (var i = 0; i < urls.length; i++) {
    try {
      var resp = await ctx.request(urls[i], {
        method: 'GET',
        headers: {
          'User-Agent': constants.USER_AGENT,
          Accept: 'application/json'
        },
        timeout: 4500
      });
      var body = util.parseJsonBody(resp, 'vkeys 接口');
      var data = body.data;
      var resultUrl = '';
      if (data && typeof data === 'object' && typeof data.url === 'string') resultUrl = data.url;
      else if (typeof data === 'string' && /^https?:\/\//i.test(data.trim())) resultUrl = data.trim();
      else if (typeof body.url === 'string') resultUrl = body.url;
      if (resultUrl) return util.ensureHttpUrl(resultUrl, 'vkeys 接口');
      lastError = util.makeError('vkeys 接口无可用链接', 'business');
    } catch (e) {
      lastError = e;
    }
  }
  throw lastError || util.makeError('vkeys 接口解析失败', 'network');
}

var providers = [
  {
    id: 'qq-cyapi',
    upstream: 'cyapi',
    requiresCredential: true,
    secrets: [CYAPI_KEY],
    platforms: {
      tx: {
        qualities: ['128k', '320k'],
        priority: 2,
        timeoutMs: 4500,
        resolve: resolveCyapi
      }
    }
  },
  {
    id: 'qq-yuafeng',
    upstream: 'yuafeng',
    requiresCredential: true,
    secrets: [YUAFENG_KEY],
    platforms: {
      tx: {
        qualities: ['128k', '320k', 'flac'],
        priority: 3,
        timeoutMs: 4500,
        resolve: resolveYuafeng
      }
    }
  },
  {
    id: 'qq-vkeys',
    upstream: 'vkeys',
    requiresCredential: false,
    secrets: [],
    platforms: {
      tx: {
        qualities: ['128k', '320k', 'flac'],
        priority: 1,
        timeoutMs: 5000,
        resolve: resolveVkeys
      }
    }
  }
];

module.exports = {
  providers: providers,
  resolveCyapi: resolveCyapi,
  resolveYuafeng: resolveYuafeng,
  resolveVkeys: resolveVkeys,
  CYAPI_KEY: CYAPI_KEY,
  YUAFENG_KEY: YUAFENG_KEY
};

  };
  __modules["providers/wy"] = function (module, exports) {
'use strict';

var constants = __load("constants");
var util = __load("util");

var WY_LEVELS = {
  '128k': 'standard',
  '320k': 'exhigh',
  flac: 'lossless',
  flac24bit: 'lossless'
};

function buildWyEapi(params, ctx) {
  var path = '/api/song/enhance/player/url/v1';
  var key = 'e82ckenh8dichen8';
  var text = JSON.stringify(params);
  var digest = ctx.utils.crypto.md5('nobody' + path + 'use' + text + 'md5forencrypt');
  var raw = path + '-36cd479b6b5-' + text + '-36cd479b6b5-' + digest;
  var encrypted = ctx.utils.crypto.aesEncrypt(raw, 'aes-128-ecb', key, '');
  var hex;
  if (ctx.utils.buffer && typeof ctx.utils.buffer.bufToString === 'function') {
    hex = ctx.utils.buffer.bufToString(encrypted, 'hex');
  } else {
    hex = Array.prototype.map.call(new Uint8Array(encrypted), function (b) {
      return ('0' + b.toString(16)).slice(-2);
    }).join('');
  }
  return 'params=' + String(hex).toUpperCase();
}

function pickWyUrl(body) {
  if (!body) return '';
  if (Array.isArray(body.data) && body.data[0] && typeof body.data[0].url === 'string') {
    return body.data[0].url;
  }
  if (body.data && typeof body.data.url === 'string') return body.data.url;
  if (typeof body.url === 'string') return body.url;
  return '';
}

function findWyCode(body) {
  if (!body) return 0;
  if (Array.isArray(body.data) && body.data[0] && body.data[0].code != null) return Number(body.data[0].code);
  if (body.code != null) return Number(body.code);
  return 0;
}

var providers = [
  {
    id: 'wy-official-eapi',
    upstream: 'netease-official',
    requiresCredential: false,
    secrets: [],
    platforms: {
      wy: {
        qualities: ['128k', '320k'],
        priority: 1,
        timeoutMs: 4000,
        resolve: async function (ctx, input) {
          var id = input.ids.songmid;
          if (!id) throw util.makeError('缺少网易云歌曲 ID', 'business');
          var payload = {
            ids: '[' + String(id) + ']',
            level: WY_LEVELS[input.quality] || 'standard',
            encodeType: 'flac'
          };
          var form = buildWyEapi(payload, ctx);
          var resp = await ctx.request('https://interface3.music.163.com/eapi/song/enhance/player/url/v1', {
            method: 'POST',
            headers: {
              'Content-Type': 'application/x-www-form-urlencoded',
              'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.164 NeteaseMusicDesktop/2.10.2.200154',
              Referer: 'https://music.163.com/',
              Cookie: 'os=pc; appver=2.10.2.200154; osver=; deviceId=pyncm!'
            },
            body: form,
            timeout: 4000
          });
          var body = util.parseJsonBody(resp, '网易云接口');
          var url = pickWyUrl(body);
          if (url) return util.ensureHttpUrl(url, '网易云接口');
          var code = findWyCode(body);
          if (code === 403 || code === 429) throw util.makeError('网易云接口限流或拒绝访问', 'limited');
          throw util.makeError('网易云接口无可用链接', 'business');
        }
      }
    }
  },
  {
    id: 'wy-qjqq',
    upstream: 'qjqq',
    requiresCredential: false,
    secrets: [],
    platforms: {
      wy: {
        qualities: ['128k', '320k'],
        priority: 3,
        timeoutMs: 4000,
        resolve: async function (ctx, input) {
          var id = input.ids.songmid;
          if (!id) throw util.makeError('缺少网易云歌曲 ID', 'business');
          var resp = await ctx.request('https://metings.qjqq.cn/Song_V1', {
            method: 'POST',
            headers: {
              'User-Agent': constants.USER_AGENT,
              Accept: 'application/json'
            },
            form: {
              url: id,
              level: WY_LEVELS[input.quality] || 'standard',
              type: 'json'
            },
            timeout: 4000
          });
          var body = util.parseJsonBody(resp, 'qjqq 接口');
          if (body.code != null && [401, 403, 429].indexOf(Number(body.code)) >= 0) {
            throw util.makeError('qjqq 接口限流或拒绝访问', 'limited');
          }
          var url = util.pickUrl(body, [['data', 'url'], ['url']]);
          if (url) return util.ensureHttpUrl(url, 'qjqq 接口');
          throw util.makeError('qjqq 接口无可用链接', 'business');
        }
      }
    }
  }
];

module.exports = {
  providers: providers,
  buildWyEapi: buildWyEapi
};

  };
  __modules["providers/xinghai"] = function (module, exports) {
'use strict';

var constants = __load("constants");
var util = __load("util");

var HOSTS = ['https://yy.kxwa.top/lx/api/', 'https://yy.zddyr.top/lx/api/'];
var deviceId = '';
var tokenCache = {};

function getDeviceId() {
  if (!deviceId) {
    deviceId = 'lx-agg-' + Math.random().toString(36).slice(2, 8) + Date.now().toString(36).slice(-4);
  }
  return deviceId;
}

async function fetchToken(ctx, base) {
  var now = Date.now();
  if (tokenCache[base] && tokenCache[base].expiresAt > now) return tokenCache[base].token;
  if (!ctx.utils || !ctx.utils.buffer) return '';
  var resp = await ctx.request(base + 'token.php?device_id=' + encodeURIComponent(getDeviceId()), {
    method: 'GET',
    headers: {
      'User-Agent': 'lx-music',
      'X-Client': 'LX-Music-Mobile'
    },
    timeout: 3000
  });
  var body = util.parseJsonBody(resp, '星海令牌接口');
  var token = body && body.data && typeof body.data.token === 'string' ? body.data.token : '';
  if (token) {
    var expires = Number(body.data.expires_in) > 0 ? Number(body.data.expires_in) : 240;
    tokenCache[base] = {
      token: token,
      expiresAt: now + Math.max(60, expires - 30) * 1000
    };
  }
  return token;
}

function buildQuery(params) {
  return Object.keys(params).map(function (key) {
    return encodeURIComponent(key) + '=' + encodeURIComponent(params[key] == null ? '' : String(params[key]));
  }).join('&');
}

async function requestHost(ctx, base, params, useToken) {
  var headers = {
    'User-Agent': constants.USER_AGENT,
    Accept: 'application/json'
  };
  if (useToken) {
    var token = await fetchToken(ctx, base);
    if (!token) throw util.makeError('星海接口令牌获取失败', 'limited');
    headers['X-Token'] = token;
    headers['X-Client'] = 'LX-Music-Mobile';
  }
  var resp = await ctx.request(base + '?' + buildQuery(params), {
    method: 'GET',
    headers: headers,
    timeout: 5000
  });
  var body = util.parseJsonBody(resp, '星海接口');
  var code = Number(body.code);
  if (code !== 200) {
    if (code === 401 || code === 403 || body.auth) {
      throw util.makeError('星海接口需要刷新令牌', 'limited');
    }
    throw util.makeError('星海接口无可用链接', 'business');
  }
  var url = body.url || (body.data && body.data.url) || '';
  if (url) return util.ensureHttpUrl(url, '星海接口');
  if (body.auth && (body.auth.tk_mismatch || body.auth.device_id === 'untrusted-token' || body.auth.tk_error)) {
    throw util.makeError('星海接口需要刷新令牌', 'limited');
  }
  throw util.makeError('星海接口未返回播放链接', 'business');
}

function rewriteMiguUrl(rawUrl, quality) {
  if (quality === '128k') return rawUrl;
  if (quality !== '320k') throw util.makeError('咪咕接口不支持请求音质', 'business');
  var rewritten = String(rawUrl).replace('MP3_128_16', 'MP3_320_16');
  if (rewritten === rawUrl) throw util.makeError('咪咕链接未命中音质路径', 'business');
  return rewritten;
}

async function resolveXinghai(ctx, input) {
  var ids = input.ids;
  var platform = input.source;
  var quality = input.quality;
  var params;
  if (platform === 'wy') {
    if (!ids.songmid) throw util.makeError('缺少网易云歌曲 ID', 'business');
    params = { source: 'netease', songmid: ids.songmid, quality: quality };
  } else if (platform === 'kw') {
    if (!(ids.songmid || ids.rid)) throw util.makeError('缺少酷我歌曲 ID', 'business');
    params = {
      source: 'kw',
      name: input.name || '',
      singer: input.singer || '',
      songmid: ids.songmid || ids.rid,
      interval: input.interval || '',
      albumName: input.albumName || '',
      quality: quality
    };
  } else if (platform === 'kg') {
    var hash = ids.hash || ids.songmid;
    if (!hash) throw util.makeError('缺少酷狗歌曲 hash', 'business');
    var qualityHash = (ids.qualityHashes && ids.qualityHashes[quality]) || hash;
    params = {
      source: 'kg',
      quality: quality,
      songmid: ids.songmid || ids.hash,
      albumId: ids.albumId || '',
      mainHash: hash,
      hash: qualityHash
    };
  } else if (platform === 'mg') {
    var rid = ids.songmid || ids.copyrightId;
    if (!rid) throw util.makeError('缺少咪咕歌曲 ID', 'business');
    params = { source: 'migu', songmid: rid, quality: quality };
  } else {
    throw util.makeError('星海接口不支持该平台', 'business');
  }
  function finalize(url) {
    return platform === 'mg' ? rewriteMiguUrl(url, quality) : url;
  }
  var lastError = null;
  for (var i = 0; i < HOSTS.length; i++) {
    var base = HOSTS[i];
    try {
      return finalize(await requestHost(ctx, base, params, false));
    } catch (e1) {
      lastError = e1;
      if (e1 && e1.kind === 'limited') {
        try {
          return finalize(await requestHost(ctx, base, params, true));
        } catch (e2) {
          lastError = e2;
        }
      }
    }
  }
  throw lastError || util.makeError('星海接口解析失败', 'network');
}

var platforms = {};
['wy', 'kw', 'kg', 'mg'].forEach(function (platform) {
  platforms[platform] = {
    qualities: platform === 'mg' ? ['128k', '320k'] : ['128k', '320k', 'flac'],
    priority: platform === 'wy' || platform === 'kw' ? 2 : 1,
    timeoutMs: 5000,
    resolve: resolveXinghai
  };
});

var providers = [
  {
    id: 'xinghai-api',
    upstream: 'xinghai-api',
    requiresCredential: false,
    secrets: [],
    platforms: platforms
  }
];

module.exports = {
  providers: providers,
  resolveXinghai: resolveXinghai
};

  };
  __modules["scheduler"] = function (module, exports) {
'use strict';

var constants = __load("constants");
var http = __load("http");
var util = __load("util");
var validate = __load("validate");

function providerSupports(provider, source, quality) {
  if (!provider || !provider.platforms) return false;
  var spec = provider.platforms[source];
  if (!spec) return false;
  return Array.isArray(spec.qualities) && spec.qualities.indexOf(quality) >= 0;
}

function createScheduler(options) {
  var opts = options || {};
  var providers = opts.providers || [];
  var lx = opts.lx;
  var config = Object.assign({}, constants.DEFAULTS, opts.config || {});
  if (!lx || typeof lx.request !== 'function') throw new Error('缺少 LX request 接口');
  var lxRequestBody = lx.request;
  function rawRequest(url, requestOptions, callback) {
    return lxRequestBody.call(lx, url, requestOptions, callback);
  }
  var validator = validate.createValidator(rawRequest, config);
  var health = {};
  var cache = new Map();
  var pending = new Map();
  var secretList = [];
  providers.forEach(function (p) {
    if (Array.isArray(p.secrets)) secretList = secretList.concat(p.secrets);
  });

  function healthState(id) {
    if (!health[id]) health[id] = { failures: 0, cooldownUntil: 0 };
    return health[id];
  }

  function noteSuccess(id) {
    health[id] = { failures: 0, cooldownUntil: 0 };
  }

  function noteFailure(id, err) {
    var kind = err && err.kind;
    if (!kind || kind === 'business') return;
    var state = healthState(id);
    state.failures += 1;
    if (kind === 'limited' || state.failures >= config.healthFailThreshold) {
      state.cooldownUntil = Date.now() + config.cooldownMs;
      state.failures = 0;
    }
  }

  function candidatesFor(source, quality) {
    var all = [];
    providers.forEach(function (provider, order) {
      if (!providerSupports(provider, source, quality)) return;
      var spec = provider.platforms[source];
      var priority = typeof spec.priority === 'number' ? spec.priority : 100;
      all.push({ provider: provider, spec: spec, priority: priority, order: order });
    });
    all.sort(function (a, b) {
      if (a.priority !== b.priority) return a.priority - b.priority;
      return a.order - b.order;
    });
    var now = Date.now();
    var available = all.filter(function (item) {
      return healthState(item.provider.id).cooldownUntil <= now;
    });
    return { all: all, available: available };
  }

  function makeAttemptContext(provider, spec, abortSink) {
    var timeoutMs = typeof spec.timeoutMs === 'number' && spec.timeoutMs > 0
      ? Math.min(spec.timeoutMs, config.providerTimeoutMs)
      : config.providerTimeoutMs;
    var deadline = Date.now() + timeoutMs;
    var aborted = false;
    var ctx = {
      timeoutMs: timeoutMs,
      utils: lx.utils,
      abort: function () {
        if (aborted) return;
        aborted = true;
        (abortSink || []).forEach(function (abort) {
          if (typeof abort === 'function') {
            try { abort(); } catch (e) {}
          }
        });
        abortSink.length = 0;
      },
      request: function (url, requestOptions) {
        if (aborted) return Promise.reject(util.makeError('请求已取消', 'cancel'));
        var remain = deadline - Date.now();
        if (remain <= 0) return Promise.reject(util.makeError('请求超时', 'timeout'));
        var opts2 = Object.assign({}, requestOptions || {});
        var wanted = Number(opts2.timeout) > 0 ? Number(opts2.timeout) : remain;
        opts2.timeout = Math.max(50, Math.min(wanted, remain));
        opts2.headers = Object.assign({ 'User-Agent': constants.USER_AGENT }, opts2.headers || {});
        return http.requestFollow(rawRequest, url, opts2, 3, abortSink).then(http.assertResponseOk);
      }
    };
    return { ctx: ctx, timeoutMs: timeoutMs };
  }

  async function attemptProvider(candidate, input, quality) {
    var abortSink = [];
    var built = makeAttemptContext(candidate.provider, candidate.spec, abortSink);
    var timer = null;
    try {
      var work = Promise.resolve().then(function () {
        return candidate.spec.resolve(built.ctx, input);
      });
      var timeoutPromise = new Promise(function (_, reject) {
        timer = setTimeout(function () {
          reject(util.makeError('线路解析超时', 'timeout'));
          built.ctx.abort();
        }, built.timeoutMs);
      });
      var rawUrl = await Promise.race([work, timeoutPromise]);
      clearTimeout(timer);
      timer = null;
      var checkedUrl = util.ensureHttpUrl(rawUrl, candidate.provider.id);
      var validation = await validator.validateUrl(checkedUrl, input, quality, abortSink);
      if (!validation.ok) {
        throw util.makeError(validation.error || '链接校验失败', validation.kind || 'media');
      }
      return validation.url;
    } finally {
      if (timer) clearTimeout(timer);
      built.ctx.abort();
    }
  }

  function cacheSet(key, url) {
    cache.delete(key);
    cache.set(key, { url: url, at: Date.now() });
    while (cache.size > config.cacheMaxEntries) {
      var firstKey = cache.keys().next().value;
      cache.delete(firstKey);
    }
  }

  async function resolveUncached(source, quality, ids, rawMusicInfo) {
    var byQuality = candidatesFor(source, quality);
    if (!byQuality.all.length) {
      throw util.makeError('当前音质没有可用线路', 'business');
    }
    if (!byQuality.available.length) {
      throw util.makeError('所有可用线路均在冷却中，请稍后再试', 'limited');
    }
    var candidates = byQuality.available;
    var input = {
      source: source,
      quality: quality,
      ids: ids,
      name: ids.name,
      singer: ids.singer,
      interval: ids.interval,
      albumName: ids.albumName,
      musicInfo: rawMusicInfo
    };
    var errors = [];
    var nextIndex = 0;
    var active = 0;
    var finished = false;
    var hedgeTimer = null;
    var totalTimer = null;

    return new Promise(function (resolve, reject) {
      function finish(err, url) {
        if (finished) return;
        finished = true;
        clearTimeout(totalTimer);
        if (hedgeTimer) clearTimeout(hedgeTimer);
        if (err) reject(err);
        else resolve(url);
      }

      function allFailed() {
        var summary = errors.map(function (item) {
          return item.id + ': ' + item.message;
        }).join('；');
        finish(util.makeError('未找到可播放链接：' + util.redactText(summary, secretList), 'business'));
      }

      function maybeDone() {
        if (finished) return;
        if (active === 0 && nextIndex >= candidates.length) allFailed();
      }

      function launchOne() {
        if (finished) return false;
        if (active >= config.maxConcurrentProviders) return false;
        if (nextIndex >= candidates.length) return false;
        var candidate = candidates[nextIndex++];
        active += 1;
        attemptProvider(candidate, input, quality).then(function (url) {
          if (finished) return;
          active -= 1;
          noteSuccess(candidate.provider.id);
          finish(null, url);
        }, function (err) {
          if (finished) return;
          active -= 1;
          noteFailure(candidate.provider.id, err);
          errors.push({
            id: candidate.provider.id,
            message: util.redactText((err && err.message) || '解析失败', secretList)
          });
          if (nextIndex < candidates.length && active < config.maxConcurrentProviders) {
            launchOne();
          }
          scheduleHedge();
          maybeDone();
        });
        return true;
      }

      function scheduleHedge() {
        if (finished) return;
        if (hedgeTimer) clearTimeout(hedgeTimer);
        hedgeTimer = null;
        if (nextIndex < candidates.length && active < config.maxConcurrentProviders) {
          hedgeTimer = setTimeout(function () {
            hedgeTimer = null;
            if (finished) return;
            launchOne();
            scheduleHedge();
          }, config.hedgeDelayMs);
        }
      }

      totalTimer = setTimeout(function () {
        finish(util.makeError('解析超时，请稍后重试', 'timeout'));
      }, config.totalTimeoutMs);

      if (!launchOne()) return maybeDone();
      scheduleHedge();
    });
  }

  async function resolve(source, quality, musicInfo) {
    var src = String(source || '').toLowerCase();
    if (constants.SUPPORTED_PLATFORMS.indexOf(src) < 0) {
      throw util.makeError('不支持的平台', 'business');
    }
    var q = util.normalizeQuality(quality);
    var ids = util.normalizeMusicInfo(src, musicInfo);
    var songKey = util.primarySongKey(ids);
    if (!songKey) throw util.makeError('歌曲缺少平台标识', 'business');
    var key = src + '|' + songKey + '|' + q;
    if (pending.has(key)) return pending.get(key);

    var work = (async function () {
      var cached = cache.get(key);
      if (cached && Date.now() - cached.at <= config.cacheTtlMs) {
        var cachedCheck = await validator.validateUrl(cached.url, ids, q);
        if (cachedCheck.ok) return cachedCheck.url;
        cache.delete(key);
      } else if (cached) {
        cache.delete(key);
      }
      var url = await resolveUncached(src, q, ids, musicInfo);
      cacheSet(key, url);
      return url;
    })();

    pending.set(key, work);
    try {
      return await work;
    } finally {
      pending.delete(key);
    }
  }

  function getHealthSnapshot() {
    var snapshot = {};
    Object.keys(health).forEach(function (id) {
      snapshot[id] = {
        failures: health[id].failures,
        cooldownUntil: health[id].cooldownUntil
      };
    });
    return snapshot;
  }

  return {
    resolve: resolve,
    getHealthSnapshot: getHealthSnapshot,
    _clearCaches: function () {
      cache.clear();
      pending.clear();
      health = {};
    }
  };
}

module.exports = {
  createScheduler: createScheduler,
  providerSupports: providerSupports
};

  };
  __modules["util"] = function (module, exports) {
'use strict';

function makeError(message, kind) {
  var err = new Error(message);
  err.kind = kind || 'network';
  return err;
}

function isObject(value) {
  return value !== null && typeof value === 'object';
}

function firstText(info, fields) {
  var i, value;
  for (i = 0; i < fields.length; i++) {
    value = info[fields[i]];
    if ((typeof value === 'string' || typeof value === 'number') && String(value).trim()) {
      return String(value).trim();
    }
    if (isObject(info.meta)) {
      value = info.meta[fields[i]];
      if ((typeof value === 'string' || typeof value === 'number') && String(value).trim()) {
        return String(value).trim();
      }
    }
  }
  return '';
}

function stripSourcePrefix(value, source) {
  var s = String(value || '').trim();
  if (s.toLowerCase().indexOf(source + '_') === 0) s = s.slice(source.length + 1);
  return s;
}

function normalizeQuality(raw) {
  var q = String(raw || '128k').toLowerCase();
  if (q === '128' || q === 'standard') return '128k';
  if (q === '320') return '320k';
  if (q === 'lossless') return 'flac';
  return q;
}

function parseDuration(info) {
  var raw = info && (info.interval || info.duration || info.DURATION);
  if (typeof raw === 'number' && isFinite(raw) && raw > 0) {
    return raw > 10000 ? raw / 1000 : raw;
  }
  if (typeof raw === 'string') {
    var s = raw.trim();
    if (!s) return 0;
    if (s.indexOf(':') >= 0) {
      var parts = s.split(':');
      var seconds = 0;
      for (var i = 0; i < parts.length; i++) seconds = seconds * 60 + (Number(parts[i]) || 0);
      return seconds;
    }
    var n = Number(s);
    if (n > 0) return n > 10000 ? n / 1000 : n;
  }
  return 0;
}

function normalizeMusicInfo(source, musicInfo) {
  var info = isObject(musicInfo) ? musicInfo : {};
  var meta = isObject(info.meta) ? info.meta : {};
  var qualityHashes = {};
  var rawTypes = info._types || meta._qualitys || {};
  if (isObject(rawTypes)) {
    Object.keys(rawTypes).forEach(function (q) {
      var entry = rawTypes[q];
      if (isObject(entry) && entry.hash) qualityHashes[q] = String(entry.hash);
    });
  }
  var songmid = firstText(info, ['songmid', 'songId', 'songid', 'mid', 'id']);
  var ids = {
    source: source,
    name: info.name || info.songName || meta.name || '',
    singer: info.singer || info.artist || meta.singer || '',
    interval: info.interval || info.duration || meta.interval || '',
    albumName: info.albumName || info.album || meta.albumName || meta.album || '',
    albumId: firstText(info, ['albumId', 'albumid', 'album_id']),
    songmid: stripSourcePrefix(songmid, source),
    strMediaMid: stripSourcePrefix(firstText(info, ['strMediaMid', 'mediaMid', 'mediaId']), source),
    songId: firstText(info, ['songId', 'songid']),
    hash: firstText(info, ['hash']),
    rid: stripSourcePrefix(firstText(info, ['rid', 'songmid', 'id']), source).replace(/^MUSIC_/i, ''),
    copyrightId: firstText(info, ['copyrightId', 'copyrightid']),
    qualityHashes: qualityHashes
  };
  if (source === 'wy' && !ids.songmid) ids.songmid = stripSourcePrefix(firstText(info, ['id']), source);
  if (source === 'kw' && !ids.rid) ids.rid = stripSourcePrefix(firstText(info, ['songmid', 'id']), source).replace(/^MUSIC_/i, '');
  if (source === 'kg' && !ids.hash) ids.hash = firstText(info, ['songmid', 'id']);
  if (source === 'mg' && !ids.copyrightId) ids.copyrightId = firstText(info, ['songmid', 'id']);
  return ids;
}

function primarySongKey(ids) {
  if (!ids) return '';
  if (ids.source === 'kg') return ids.hash || ids.songmid || '';
  if (ids.source === 'mg') return ids.copyrightId || ids.songmid || '';
  if (ids.source === 'kw') return ids.rid || ids.songmid || '';
  if (ids.source === 'tx') return ids.songmid || ids.strMediaMid || ids.songId || '';
  return ids.songmid || '';
}

function getHeader(headers, name) {
  if (!isObject(headers)) return '';
  var target = String(name || '').toLowerCase();
  var keys = Object.keys(headers);
  for (var i = 0; i < keys.length; i++) {
    if (keys[i].toLowerCase() === target) {
      var value = headers[keys[i]];
      return Array.isArray(value) ? value.join(', ') : String(value == null ? '' : value);
    }
  }
  return '';
}

function parseUrl(url) {
  try {
    return new URL(url);
  } catch (e) {
    return null;
  }
}

function resolveUrl(location, base) {
  if (!location) return '';
  try {
    return new URL(location, base).href;
  } catch (e) {
    return '';
  }
}

function normalizeText(value) {
  return String(value || '')
    .toLowerCase()
    .replace(/&nbsp;/gi, '')
    .replace(/[\s\u3000`'"“”‘’·.,，。!！?？、/\\|_\-—–()（）\[\]【】]/g, '');
}

function sharedChars(a, b) {
  var na = normalizeText(a);
  var nb = normalizeText(b);
  if (!na || !nb) return 0;
  if (na.indexOf(nb) >= 0 || nb.indexOf(na) >= 0) return Math.min(na.length, nb.length);
  var set = {};
  var i;
  for (i = 0; i < nb.length; i++) set[nb.charAt(i)] = true;
  var common = 0;
  var seen = {};
  for (i = 0; i < na.length; i++) {
    var ch = na.charAt(i);
    if (!seen[ch] && set[ch]) {
      common++;
      seen[ch] = true;
    }
  }
  return common;
}

function looseMatch(want, got) {
  if (!want || !got) return true;
  var normWant = normalizeText(want);
  var normGot = normalizeText(got);
  if (!normWant || !normGot) return true;
  if (normWant.indexOf(normGot) >= 0 || normGot.indexOf(normWant) >= 0) return true;
  return sharedChars(want, got) > 0;
}

function redactText(text, secrets) {
  var out = String(text || '');
  var i;
  for (i = 0; i < (secrets || []).length; i++) {
    var secret = secrets[i];
    if (secret && String(secret).length >= 6) {
      out = out.split(String(secret)).join('***');
    }
  }
  out = out.replace(/https?:\/\/[^\s"'<>]+/g, function (u) {
    var parsed = parseUrl(u);
    if (!parsed) return '***';
    return parsed.origin + parsed.pathname + (parsed.search ? '?***' : '');
  });
  out = out.replace(/[A-Za-z0-9_\-]{24,}/g, '***');
  if (out.length > 300) out = out.slice(0, 300) + '...';
  return out;
}

function ensureHttpUrl(url, label) {
  if (typeof url !== 'string') throw makeError((label || '接口') + '未返回链接', 'business');
  var u = url.trim();
  if (!/^https?:\/\//i.test(u)) throw makeError((label || '接口') + '返回的链接无效', 'business');
  return u;
}

function parseJsonBody(resp, label) {
  var body = resp && resp.body;
  if (typeof body === 'string') {
    var text = body.trim();
    if (!text) throw makeError((label || '接口') + '返回空响应', 'business');
    try {
      body = JSON.parse(text);
    } catch (e) {
      throw makeError((label || '接口') + '返回的数据格式异常', 'business');
    }
  }
  if (!isObject(body) && !Array.isArray(body)) {
    throw makeError((label || '接口') + '返回的数据格式异常', 'business');
  }
  return body;
}

function pickUrl(body, paths) {
  function walk(obj, parts) {
    var cur = obj;
    for (var i = 0; i < parts.length; i++) {
      if (cur == null) return '';
      cur = cur[parts[i]];
    }
    if (Array.isArray(cur)) cur = cur[0];
    if (typeof cur === 'string' && /^https?:\/\//i.test(cur.trim())) return cur.trim();
    if (typeof cur === 'string' && cur.trim().indexOf('//') === 0) return 'https:' + cur.trim();
    return '';
  }
  for (var i = 0; i < paths.length; i++) {
    var value = walk(body, paths[i]);
    if (value) return value;
  }
  return '';
}

module.exports = {
  makeError: makeError,
  firstText: firstText,
  stripSourcePrefix: stripSourcePrefix,
  normalizeQuality: normalizeQuality,
  parseDuration: parseDuration,
  normalizeMusicInfo: normalizeMusicInfo,
  primarySongKey: primarySongKey,
  getHeader: getHeader,
  parseUrl: parseUrl,
  resolveUrl: resolveUrl,
  normalizeText: normalizeText,
  sharedChars: sharedChars,
  looseMatch: looseMatch,
  redactText: redactText,
  ensureHttpUrl: ensureHttpUrl,
  parseJsonBody: parseJsonBody,
  pickUrl: pickUrl
};

  };
  __modules["validate"] = function (module, exports) {
'use strict';

var constants = __load("constants");
var http = __load("http");
var util = __load("util");

function isAudioContentType(value) {
  var ct = String(value || '').toLowerCase();
  if (!ct) return false;
  if (/html|json|xml|text\//.test(ct)) return false;
  return /^(audio\/|application\/ogg|application\/octet-stream|binary\/octet-stream|video\/)/.test(ct);
}

function totalBytesFrom(headers, statusCode) {
  var range = util.getHeader(headers, 'content-range');
  if (range) {
    var m = /bytes\s+[^/]+\/(\d+)/i.exec(range);
    if (m) return Number(m[1]) || 0;
  }
  if (statusCode === 200 || statusCode === 206) {
    var len = Number(util.getHeader(headers, 'content-length')) || 0;
    if (len > 0) return len;
  }
  return 0;
}

function bodyLooksLikeHtml(resp) {
  var sample = '';
  if (typeof resp.raw === 'string') sample = resp.raw.slice(0, 128);
  else if (typeof resp.body === 'string') sample = resp.body.slice(0, 128);
  return /^\s*(<!doctype|<html|<head|<\?xml|<script)/i.test(sample);
}

function createValidator(lxRequest, config) {
  var cfg = Object.assign({}, constants.DEFAULTS, config || {});

  async function validateUrl(url, info, quality, abortSink) {
    var originalUrl = String(url || '').trim();
    var result = {
      ok: false,
      kind: 'media',
      error: '',
      url: '',
      finalUrl: '',
      statusCode: 0,
      contentType: '',
      totalBytes: 0,
      bitrateKbps: 0,
      method: ''
    };
    if (!/^https?:\/\//i.test(originalUrl) || originalUrl.length > 2048) {
      result.error = '播放链接格式无效';
      return result;
    }
    var duration = util.parseDuration(info || {});
    var minKbps = constants.QUALITY_MIN_KBPS[quality] || constants.QUALITY_MIN_KBPS['128k'];
    var headersBase = { 'User-Agent': constants.USER_AGENT };
    try {
      var headResp = null;
      var rangeResp = null;
      var method = 'HEAD';
      try {
        headResp = await http.requestFollow(lxRequest, originalUrl, {
          method: 'HEAD',
          headers: headersBase,
          timeout: cfg.validateHeadTimeoutMs
        }, 3, abortSink);
      } catch (e) {
        if (e && e.kind === 'timeout') throw e;
        headResp = null;
      }
      var headStatus = headResp ? headResp.statusCode : 0;
      var headType = headResp ? util.getHeader(headResp.headers, 'content-type') : '';
      var headUsable = !!(headResp && (headStatus === 200 || headStatus === 206) && isAudioContentType(headType));
      if (headUsable && headResp.bytes > 0 && !bodyLooksLikeHtml(headResp)) {
        // HEAD 不应有 body，若内容疑似 HTML 则继续走 Range GET 复核
        headUsable = false;
      }
      if (!headUsable) {
        var retryOnStatus = headStatus === 0 || headStatus === 400 || headStatus === 403 || headStatus === 405 || headStatus === 501;
        if (!retryOnStatus && headResp) {
          throw util.makeError('音频链接不可用（状态 ' + headStatus + '）', 'media');
        }
        method = 'GET-Range';
        rangeResp = await http.requestFollow(lxRequest, originalUrl, {
          method: 'GET',
          headers: Object.assign({ Range: 'bytes=0-2047' }, headersBase),
          timeout: cfg.validateRangeTimeoutMs
        }, 3, abortSink);
        if (!(rangeResp.statusCode === 200 || rangeResp.statusCode === 206)) {
          throw util.makeError('音频链接不可用（状态 ' + rangeResp.statusCode + '）', 'media');
        }
        var rangeType = util.getHeader(rangeResp.headers, 'content-type');
        if (!isAudioContentType(rangeType)) {
          throw util.makeError('返回的不是音频内容', 'media');
        }
        if (bodyLooksLikeHtml(rangeResp)) {
          throw util.makeError('返回的是网页内容', 'media');
        }
        var rangeBytes = typeof rangeResp.bytes === 'number' && rangeResp.bytes > 0
          ? rangeResp.bytes
          : (typeof rangeResp.raw === 'string' ? rangeResp.raw.length : 0);
        if (rangeBytes <= 0) {
          throw util.makeError('音频响应为空', 'media');
        }
        var totalRange = totalBytesFrom(rangeResp.headers, rangeResp.statusCode);
        var bitrateRange = duration > 0 && totalRange > 0 ? (totalRange * 8) / duration / 1000 : 0;
        if (duration > 0 && totalRange > 0 && bitrateRange < minKbps) {
          throw util.makeError('音频时长或码率明显低于请求音质', 'media');
        }
        if (totalRange > 0 && totalRange < 64 * 1024 && duration > 15) {
          throw util.makeError('音频文件过短，疑似试听片段', 'media');
        }
        result.ok = true;
        result.kind = '';
        result.method = method;
        result.statusCode = rangeResp.statusCode;
        result.contentType = rangeType;
        result.totalBytes = totalRange;
        result.bitrateKbps = bitrateRange;
        result.finalUrl = rangeResp.url || originalUrl;
        result.url = result.finalUrl.length <= 2048 ? result.finalUrl : originalUrl;
        return result;
      }
      var totalBytes = totalBytesFrom(headResp.headers, headStatus);
      var bitrate = duration > 0 && totalBytes > 0 ? (totalBytes * 8) / duration / 1000 : 0;
      if (duration > 0 && totalBytes > 0 && bitrate < minKbps) {
        throw util.makeError('音频时长或码率明显低于请求音质', 'media');
      }
      if (totalBytes > 0 && totalBytes < 64 * 1024 && duration > 15) {
        throw util.makeError('音频文件过短，疑似试听片段', 'media');
      }
      result.ok = true;
      result.kind = '';
      result.method = 'HEAD';
      result.statusCode = headStatus;
      result.contentType = headType;
      result.totalBytes = totalBytes;
      result.bitrateKbps = bitrate;
      result.finalUrl = headResp.url || originalUrl;
      result.url = result.finalUrl.length <= 2048 ? result.finalUrl : originalUrl;
      return result;
    } catch (e) {
      result.ok = false;
      result.kind = (e && e.kind) || 'media';
      result.error = util.redactText((e && e.message) || '链接校验失败', []);
      return result;
    }
  }

  return { validateUrl: validateUrl };
}

module.exports = {
  createValidator: createValidator,
  isAudioContentType: isAudioContentType,
  totalBytesFrom: totalBytesFrom,
  bodyLooksLikeHtml: bodyLooksLikeHtml
};

  };
  __load('entry');
})();

  return globalThis.__myt_lx_export().sources;
})();

const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";
const PROVIDERS = ["netease", "qq"];

function req(method, url, opts = {}) {
  const headers = Object.assign({ "User-Agent": UA }, opts.headers || {});
  return http.request({
    method,
    url,
    headers,
    body: opts.body,
    timeoutMs: opts.timeoutMs || 12000,
    followRedirects: opts.followRedirects !== false,
    responseEncoding: opts.responseEncoding,
  });
}

function jsonBody(res) {
  const raw = typeof res.body === "string" ? res.body : JSON.stringify(res.body || {});
  try { return JSON.parse(raw); } catch (_) { throw new Error("服务返回不是 JSON"); }
}

function parseCookies(header, jar) {
  const map = jar || {};
  if (!header) return map;
  const parts = String(header).split(/\n|,(?=\s*[a-zA-Z_]+=)/);
  for (const part of parts) {
    const pair = part.split(";")[0].trim();
    const i = pair.indexOf("=");
    if (i <= 0) continue;
    const name = pair.slice(0, i).trim();
    const value = pair.slice(i + 1).trim();
    if (name && value) map[name] = value;
  }
  return map;
}

function jarFromCookieHeader(header) {
  const jar = {};
  const text = String(header || "");
  const parts = text.split(";");
  for (let i = 0; i < parts.length; i++) {
    const pair = parts[i].trim();
    const pos = pair.indexOf("=");
    if (pos <= 0) continue;
    const name = pair.slice(0, pos).trim();
    const value = pair.slice(pos + 1).trim();
    if (name && value) jar[name] = value;
  }
  return jar;
}

function cookieString(jar) {
  return Object.keys(jar || {}).map((k) => k + "=" + jar[k]).join("; ");
}

function getAuth(provider) {
  try {
    const raw = credentials.get("auth." + provider);
    if (!raw) return null;
    const obj = typeof raw === "string" ? JSON.parse(raw) : raw;
    if (!obj || !obj.cookie) return null;
    return obj;
  } catch (_) { return null; }
}

function setAuth(provider, value) {
  credentials.set("auth." + provider, JSON.stringify(value));
}

function clearAuth(provider) {
  credentials.delete("auth." + provider);
}

function hash33(text) {
  let h = 0;
  for (let i = 0; i < text.length; i++) h += (h << 5) + text.charCodeAt(i);
  return h & 0x7fffffff;
}

function gtkFromKey(pSkey) {
  let hash = 5381;
  for (let i = 0; i < pSkey.length; i++) hash += (hash << 5) + pSkey.charCodeAt(i);
  return hash & 0x7fffffff;
}

function guid() {
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  }).toUpperCase();
}

function randomBase62(length) {
  const alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
  let out = "";
  for (let i = 0; i < length; i++) out += alphabet.charAt(Math.floor(Math.random() * alphabet.length));
  return out;
}

function utf8Bytes(text) {
  if (typeof TextEncoder !== "undefined") return new TextEncoder().encode(String(text));
  const out = [];
  const str = String(text);
  for (let i = 0; i < str.length; i++) {
    let c = str.charCodeAt(i);
    if (c < 0x80) out.push(c);
    else if (c < 0x800) { out.push(0xc0 | (c >> 6), 0x80 | (c & 0x3f)); }
    else if (c >= 0xd800 && c <= 0xdbff && i + 1 < str.length) {
      const c2 = str.charCodeAt(++i);
      const cp = 0x10000 + ((c - 0xd800) << 10) + (c2 - 0xdc00);
      out.push(0xf0 | (cp >> 18), 0x80 | ((cp >> 12) & 0x3f), 0x80 | ((cp >> 6) & 0x3f), 0x80 | (cp & 0x3f));
    } else {
      out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f));
    }
  }
  return new Uint8Array(out);
}

function base64FromBytes(bytes) {
  const table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  let out = "";
  for (let i = 0; i < bytes.length; i += 3) {
    const b0 = bytes[i];
    const has1 = i + 1 < bytes.length;
    const has2 = i + 2 < bytes.length;
    const b1 = has1 ? bytes[i + 1] : 0;
    const b2 = has2 ? bytes[i + 2] : 0;
    out += table.charAt(b0 >> 2);
    out += table.charAt(((b0 & 3) << 4) | (b1 >> 4));
    out += has1 ? table.charAt(((b1 & 15) << 2) | (b2 >> 6)) : "=";
    out += has2 ? table.charAt(b2 & 63) : "=";
  }
  return out;
}

let aesSboxCache = null;
function aesSbox() {
  if (aesSboxCache) return aesSboxCache;
  const mul = (a, b) => {
    let p = 0;
    for (let i = 0; i < 8; i++) {
      if (b & 1) p ^= a;
      const hi = a & 0x80;
      a = (a << 1) & 0xff;
      if (hi) a ^= 0x1b;
      b >>= 1;
    }
    return p;
  };
  const box = new Uint8Array(256);
  for (let x = 0; x < 256; x++) {
    let inv = 0;
    if (x) {
      for (let y = 1; y < 256; y++) {
        if (mul(x, y) === 1) { inv = y; break; }
      }
    }
    const rot = (n) => (((inv << n) | (inv >>> (8 - n))) & 0xff);
    box[x] = (inv ^ rot(1) ^ rot(2) ^ rot(3) ^ rot(4) ^ 0x63) & 0xff;
  }
  aesSboxCache = box;
  return box;
}

function aes128ExpandKey(key) {
  const sbox = aesSbox();
  const w = new Uint8Array(176);
  w.set(key);
  let rcon = 1;
  for (let i = 16; i < 176; i += 4) {
    let t0 = w[i - 4], t1 = w[i - 3], t2 = w[i - 2], t3 = w[i - 1];
    if (i % 16 === 0) {
      const tmp = t0;
      t0 = sbox[t1] ^ rcon;
      t1 = sbox[t2];
      t2 = sbox[t3];
      t3 = sbox[tmp];
      rcon = ((rcon << 1) ^ ((rcon & 0x80) ? 0x1b : 0)) & 0xff;
    }
    w[i] = w[i - 16] ^ t0;
    w[i + 1] = w[i - 15] ^ t1;
    w[i + 2] = w[i - 14] ^ t2;
    w[i + 3] = w[i - 13] ^ t3;
  }
  return w;
}

function aes128EncryptBlock(input, w, sbox) {
  const s = new Uint8Array(16);
  const tmp = new Uint8Array(16);
  for (let i = 0; i < 16; i++) s[i] = input[i] ^ w[i];
  const xtime = (v) => ((v << 1) ^ ((v & 0x80) ? 0x1b : 0)) & 0xff;
  for (let round = 1; round <= 10; round++) {
    for (let i = 0; i < 16; i++) s[i] = sbox[s[i]];
    for (let r = 1; r < 4; r++) {
      for (let c = 0; c < 4; c++) tmp[r + 4 * c] = s[r + 4 * ((c + r) % 4)];
    }
    for (let c = 0; c < 4; c++) tmp[4 * c] = s[4 * c];
    s.set(tmp);
    if (round < 10) {
      for (let c = 0; c < 4; c++) {
        const i = 4 * c;
        const a0 = s[i], a1 = s[i + 1], a2 = s[i + 2], a3 = s[i + 3];
        const t = a0 ^ a1 ^ a2 ^ a3;
        tmp[i] = a0 ^ t ^ xtime(a0 ^ a1);
        tmp[i + 1] = a1 ^ t ^ xtime(a1 ^ a2);
        tmp[i + 2] = a2 ^ t ^ xtime(a2 ^ a3);
        tmp[i + 3] = a3 ^ t ^ xtime(a3 ^ a0);
      }
      s.set(tmp);
    }
    for (let i = 0; i < 16; i++) s[i] ^= w[round * 16 + i];
  }
  return s;
}

function aesCbcPkcs7(plainBytes, keyBytes, ivBytes) {
  const pad = 16 - (plainBytes.length % 16);
  const padded = new Uint8Array(plainBytes.length + pad);
  padded.set(plainBytes);
  for (let i = plainBytes.length; i < padded.length; i++) padded[i] = pad;
  const sbox = aesSbox();
  const roundKeys = aes128ExpandKey(keyBytes);
  const out = new Uint8Array(padded.length);
  let prev = ivBytes;
  for (let off = 0; off < padded.length; off += 16) {
    const block = new Uint8Array(16);
    for (let i = 0; i < 16; i++) block[i] = padded[off + i] ^ prev[i];
    const enc = aes128EncryptBlock(block, roundKeys, sbox);
    out.set(enc, off);
    prev = enc;
  }
  return out;
}

function aesEcbPkcs7(plainBytes, keyBytes) {
  const pad = 16 - (plainBytes.length % 16);
  const padded = new Uint8Array(plainBytes.length + pad);
  padded.set(plainBytes);
  for (let i = plainBytes.length; i < padded.length; i++) padded[i] = pad;
  const sbox = aesSbox();
  const roundKeys = aes128ExpandKey(keyBytes);
  const out = new Uint8Array(padded.length);
  for (let off = 0; off < padded.length; off += 16) {
    const block = new Uint8Array(16);
    for (let i = 0; i < 16; i++) block[i] = padded[off + i];
    out.set(aes128EncryptBlock(block, roundKeys, sbox), off);
  }
  return out;
}

function bytesToHexUpper(bytes) {
  let out = "";
  for (let i = 0; i < bytes.length; i++) {
    out += (bytes[i] < 16 ? "0" : "") + bytes[i].toString(16).toUpperCase();
  }
  return out;
}

const MD5_SHIFTS = [
  7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
  5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
  4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
  6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
];
let md5KCache = null;
function md5K() {
  if (md5KCache) return md5KCache;
  const k = new Uint32Array(64);
  for (let i = 0; i < 64; i++) k[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 4294967296) >>> 0;
  md5KCache = k;
  return k;
}

function md5Hex(text) {
  const bytes = utf8Bytes(text);
  const len = bytes.length;
  const paddedLen = (((len + 8) >>> 6) + 1) << 6;
  const data = new Uint8Array(paddedLen);
  data.set(bytes);
  data[len] = 0x80;
  const bitLo = (len << 3) >>> 0;
  const bitHi = Math.floor(len / 0x20000000) >>> 0;
  for (let i = 0; i < 4; i++) {
    data[paddedLen - 8 + i] = (bitLo >>> (8 * i)) & 0xff;
    data[paddedLen - 4 + i] = (bitHi >>> (8 * i)) & 0xff;
  }
  let a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476;
  const k = md5K();
  const m = new Uint32Array(16);
  for (let off = 0; off < paddedLen; off += 64) {
    for (let i = 0; i < 16; i++) {
      const p = off + i * 4;
      m[i] = (data[p] | (data[p + 1] << 8) | (data[p + 2] << 16) | (data[p + 3] << 24)) >>> 0;
    }
    let A = a0, B = b0, C = c0, D = d0;
    for (let i = 0; i < 64; i++) {
      let F, g;
      if (i < 16) { F = (B & C) | (~B & D); g = i; }
      else if (i < 32) { F = (D & B) | (~D & C); g = (5 * i + 1) % 16; }
      else if (i < 48) { F = B ^ C ^ D; g = (3 * i + 5) % 16; }
      else { F = C ^ (B | ~D); g = (7 * i) % 16; }
      F = F >>> 0;
      const sum = (A + F + k[i] + m[g]) >>> 0;
      const s = MD5_SHIFTS[(i >> 4) * 16 + (i % 4)];
      const rot = ((sum << s) | (sum >>> (32 - s))) >>> 0;
      const oldD = D;
      D = C;
      C = B;
      B = (B + rot) >>> 0;
      A = oldD;
    }
    a0 = (a0 + A) >>> 0;
    b0 = (b0 + B) >>> 0;
    c0 = (c0 + C) >>> 0;
    d0 = (d0 + D) >>> 0;
  }
  const out = new Uint8Array(16);
  const words = [a0, b0, c0, d0];
  for (let w = 0; w < 4; w++) {
    for (let i = 0; i < 4; i++) out[w * 4 + i] = (words[w] >>> (8 * i)) & 0xff;
  }
  let hex = "";
  for (let i = 0; i < out.length; i++) hex += (out[i] < 16 ? "0" : "") + out[i].toString(16);
  return hex;
}

const WEAPI_PRESET_KEY = utf8Bytes("0CoJUm6Qyw8W8jud");
const WEAPI_IV = utf8Bytes("0102030405060708");
const EAPI_KEY = utf8Bytes("e82ckenh8dichen8");
const NETEASE_APP_VER = "3.1.17.204416";
const NETEASE_APP_OSVER = "Microsoft-Windows-10-Professional-build-19045-64bit";
const NETEASE_APP_UA = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/" + NETEASE_APP_VER;
// 插件宿主单次调用有 10 秒 JS 预算、15 秒桥接上限；网易云登录的每一步都必须远低于这个预算。
const NETEASE_QR_TIMEOUT_MS = 3500;
const NETEASE_ACCOUNT_TIMEOUT_MS = 2500;
const NETEASE_QR_MAX_GLITCHES = 8;
const NETEASE_DEVICE_COOKIE_KEYS = {
  os: true,
  appver: true,
  osver: true,
  channel: true,
  deviceId: true,
  versioncode: true,
  resolution: true,
};

function eapiEncrypt(path, payload) {
  const data = JSON.stringify(payload || {});
  const apiPath = String(path).replace("/eapi", "/api");
  const digest = md5Hex("nobody" + apiPath + "use" + data + "md5forencrypt");
  const message = apiPath + "-36cd479b6b5-" + data + "-36cd479b6b5-" + digest;
  return bytesToHexUpper(aesEcbPkcs7(utf8Bytes(message), EAPI_KEY));
}

function randomDeviceId() {
  const alphabet = "0123456789ABCDEF";
  let out = "";
  for (let i = 0; i < 52; i++) out += alphabet.charAt(Math.floor(Math.random() * 16));
  return out;
}

function neteaseEapiHeader(jar, deviceId) {
  const snapshot = cleanJar(jar);
  const id = String(deviceId || snapshot.deviceId || randomDeviceId());
  const now = Date.now();
  // 与 NeriPlayer 的 NeteaseQrAppDevice 一致：设备字段是固定常量，不能被服务端下发的同名 Cookie 改写。
  return {
    os: "pc",
    appver: NETEASE_APP_VER,
    osver: NETEASE_APP_OSVER,
    channel: "netease",
    deviceId: id,
    versioncode: "140",
    resolution: "1920x1080",
    mobilename: "",
    buildver: String(Math.floor(now / 1000)),
    __csrf: "",
    requestId: now + "_" + String(now % 1000).padStart(4, "0"),
  };
}

function stripNeteaseDeviceCookies(jar) {
  const out = {};
  Object.keys(jar || {}).forEach((key) => {
    if (!NETEASE_DEVICE_COOKIE_KEYS[key]) out[key] = jar[key];
  });
  return cleanJar(out);
}
const WEAPI_RSA_MODULUS = BigInt("0x00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7");
const WEAPI_RSA_EXPONENT = 65537n;

function modPow(base, exp, mod) {
  let result = 1n;
  let b = base % mod;
  let e = exp;
  while (e > 0n) {
    if ((e & 1n) === 1n) result = (result * b) % mod;
    b = (b * b) % mod;
    e >>= 1n;
  }
  return result;
}

function weapiRsaEncrypt(secretKey) {
  const reversed = secretKey.split("").reverse().join("");
  const bytes = utf8Bytes(reversed);
  let hex = "";
  for (let i = 0; i < bytes.length; i++) hex += bytes[i].toString(16).padStart(2, "0");
  const value = BigInt("0x" + hex);
  return modPow(value, WEAPI_RSA_EXPONENT, WEAPI_RSA_MODULUS).toString(16).padStart(256, "0");
}

function weapiEncrypt(payload) {
  const text = JSON.stringify(payload);
  const secretKey = randomBase62(16);
  const first = base64FromBytes(aesCbcPkcs7(utf8Bytes(text), WEAPI_PRESET_KEY, WEAPI_IV));
  const encText = base64FromBytes(aesCbcPkcs7(utf8Bytes(first), utf8Bytes(secretKey), WEAPI_IV));
  return { params: encText, encSecKey: weapiRsaEncrypt(secretKey) };
}

function headerValue(res, name) {
  const headers = (res && res.headers) || {};
  const target = String(name || "").toLowerCase();
  const keys = Object.keys(headers);
  for (let i = 0; i < keys.length; i++) {
    if (keys[i].toLowerCase() === target) return String(headers[keys[i]] || "");
  }
  return "";
}

function mergeResponseCookies(res, jar) {
  const raw = headerValue(res, "set-cookie");
  if (raw) parseCookies(raw, jar);
  return jar;
}

function cleanJar(jar) {
  const out = {};
  Object.keys(jar || {}).forEach((key) => {
    const name = String(key || "").trim();
    const value = jar[key] === undefined || jar[key] === null ? "" : String(jar[key]).trim();
    if (!name || !value) return;
    if (!/^[A-Za-z0-9_.-]+$/.test(name)) return;
    out[name] = value;
  });
  return out;
}

function neteaseCookieHeader(jar, extras) {
  const merged = Object.assign({}, cleanJar(jar));
  const extra = extras || {};
  Object.keys(extra).forEach((k) => { if (extra[k]) merged[k] = extra[k]; });
  return cookieString(merged);
}

function neteaseWeapiPost(path, params, jar, extraHeaders, timeoutMs) {
  const encrypted = weapiEncrypt(params || {});
  const body = "params=" + encodeURIComponent(encrypted.params) + "&encSecKey=" + encodeURIComponent(encrypted.encSecKey);
  const csrf = (jar && jar.__csrf) || "";
  const sep = path.indexOf("?") >= 0 ? "&" : "?";
  // 对齐 NeriPlayer：WEAPI 请求无论是否登录都带 csrf_token 查询参数（无凭据时为空）。
  const query = "csrf_token=" + encodeURIComponent(csrf) + "&_=" + Date.now();
  const url = "https://music.163.com" + path + sep + query;
  const headers = Object.assign({
    Referer: "https://music.163.com/",
    "Content-Type": "application/x-www-form-urlencoded",
    Cookie: neteaseCookieHeader(jar, { os: "pc", appver: "8.10.35" }),
  }, extraHeaders || {});
  return req("POST", url, { headers, body, timeoutMs: timeoutMs || 12000 });
}

function neteaseEapiPost(path, payload, jar, timeoutMs) {
  const encrypted = eapiEncrypt(path, payload);
  const body = "params=" + encodeURIComponent(encrypted);
  // 对齐 NeriPlayer 的 executeEApiPost：桌面客户端 UA + Referer，不额外伪造 Origin。
  const headers = {
    Accept: "*/*",
    "Accept-Language": "zh-CN,zh-Hans;q=0.9",
    Referer: "https://music.163.com/",
    "Content-Type": "application/x-www-form-urlencoded",
    "User-Agent": NETEASE_APP_UA,
    Cookie: cookieString(cleanJar(jar)),
  };
  return req("POST", "https://interface.music.163.com" + path, { headers, body, timeoutMs: timeoutMs || NETEASE_QR_TIMEOUT_MS });
}

function neteaseApiGet(path, jar, extraHeaders) {
  const headers = Object.assign({
    Referer: "https://music.163.com/",
    Cookie: neteaseCookieHeader(jar, { os: "pc" }),
  }, extraHeaders || {});
  return req("GET", "https://music.163.com" + path + (path.indexOf("?") >= 0 ? "&" : "?") + "_=" + Date.now(), { headers });
}

function safeDurationSeconds(v) {
  const n = Number(v);
  if (!isFinite(n) || n <= 0) return 0;
  return n > 10000 ? Math.round(n / 1000) : Math.round(n);
}

function neteaseTrack(s) {
  const id = String((s && s.id) || "");
  if (!id) return null;
  const artistList = Array.isArray(s.ar) ? s.ar : (Array.isArray(s.artists) ? s.artists : (Array.isArray(s.singer) ? s.singer : []));
  let singer = artistList.map((a) => (typeof a === "string" ? a : ((a && (a.name || a.nickname)) || ""))).filter(Boolean).join(" / ");
  if (!singer) singer = String(s.singer || s.singername || s.singerName || s.artist || s.artistName || "");
  const albumObj = (s.al && typeof s.al === "object") ? s.al : ((s.album && typeof s.album === "object") ? s.album : {});
  const album = albumObj.name || (typeof s.album === "string" ? s.album : "") || s.albumName || s.albumname || "";
  const coverRaw = albumObj.picUrl || albumObj.picurl || albumObj.coverUrl || albumObj.cover ||
    albumObj.imgUrl || s.picUrl || s.coverUrl || s.cover || s.albumPic || s.albumPicUrl || "";
  const cover = neteaseCover(coverRaw, 800);
  const duration = safeDurationSeconds(s.dt || s.duration || s.interval);
  const name = s.name || s.songname || s.title || "";
  const albumId = String(albumObj.id || s.albumId || s.album_id || "");
  return {
    id: "wy:" + id,
    source: "wy",
    provider: "netease",
    info: { id, songmid: id, name, singer, albumName: album, albumId, interval: String(duration) },
    title: name,
    artist: singer,
    album,
    coverUrl: cover,
    duration,
  };
}

function qqTrack(s) {
  const mid = String(s.mid || s.songmid || s.smid || "");
  if (!mid) return null;
  const singers = Array.isArray(s.singer) ? s.singer : (Array.isArray(s.singers) ? s.singers : []);
  let singer = singers.map((a) => (a && (a.name || a.title || "")) || "").filter(Boolean).join(" / ");
  if (!singer) singer = String(s.singer || s.singername || s.singerName || s.singer_name || "");
  const albumObj = s.album && typeof s.album === "object" ? s.album : {};
  const album = albumObj.name || albumObj.title || s.albumname || s.albumName || "";
  const albumMid = String(albumObj.mid || albumObj.albummid || albumObj.albumMid || s.albummid || s.albumMid || s.albumMID || "");
  const name = s.name || s.title || s.songname || s.songName || "";
  const duration = safeDurationSeconds(s.interval);
  // 对齐 Folia：优先用上游给的专辑封面地址，没有才按 albummid 拼；统一升级到 800 档（Folia covers@1 规则）。
  const rawCover = albumObj.coverUrl || albumObj.picUrl || s.albumPic || s.albumPicUrl || s.picUrl || s.pic || "";
  const cover = rawCover
    ? qqSizedCover(rawCover, 800)
    : (albumMid ? qqSizedCover("https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg?max_age=2592000", 800) : "");
  return {
    id: "tx:" + mid,
    source: "tx",
    provider: "qq",
    info: { songmid: mid, mid, strMediaMid: mid, name, singer, albumName: album, albumMid, interval: String(duration) },
    title: name,
    artist: singer,
    album,
    coverUrl: cover,
    duration,
  };
}

function accountFromNeteasePayload(data) {
  if (!data || !data.account || !data.account.id) throw new Error("网易云登录状态已失效");
  const profile = data.profile || {};
  return {
    provider: "netease",
    loggedIn: true,
    uid: String(data.account.id),
    nickname: profile.nickname || ("用户 " + data.account.id),
    avatarUrl: profile.avatarUrl || "",
  };
}

async function fetchNeteaseAccount(jar) {
  const workJar = cleanJar(jar);
  // 对齐 NeriPlayer：/weapi/w/nuser/account/get + noCheckToken + csrf_token（有则带 query）。
  const params = { noCheckToken: true };
  if (workJar.__csrf) params.csrf_token = workJar.__csrf;
  const res = await neteaseWeapiPost("/weapi/w/nuser/account/get", params, workJar, {}, NETEASE_ACCOUNT_TIMEOUT_MS);
  if (res.status < 200 || res.status >= 300) throw new Error("网易云账号接口返回 " + res.status);
  mergeResponseCookies(res, workJar);
  return { account: accountFromNeteasePayload(jsonBody(res)), jar: cleanJar(workJar) };
}

function qqUinFromCookie(jar) {
  let uin = jar.uin || jar.p_uin || jar.loginUin || "";
  return String(uin).replace(/^o/, "");
}

async function neteaseQrApp() {
  const deviceId = randomDeviceId();
  const jar = {
    os: "pc",
    appver: NETEASE_APP_VER,
    osver: NETEASE_APP_OSVER,
    channel: "netease",
    deviceId,
    versioncode: "140",
    resolution: "1920x1080",
  };
  const res = await neteaseEapiPost(
    "/eapi/login/qrcode/unikey",
    { type: 3, header: neteaseEapiHeader(jar, deviceId) },
    jar,
    NETEASE_QR_TIMEOUT_MS,
  );
  if (res.status < 200 || res.status >= 300) throw new Error("网易云二维码接口返回 " + res.status);
  const data = jsonBody(res);
  const key = String(data.unikey || "");
  if (!key) throw new Error(String(data.message || data.msg || "网易云没有返回二维码 key"));
  mergeResponseCookies(res, jar);
  return { key, jar: cleanJar(jar), channel: "app", deviceId };
}

async function neteaseQrWeapi() {
  const jar = {};
  const res = await neteaseWeapiPost("/weapi/login/qrcode/unikey", { type: 1, noCheckToken: true }, jar, { "x-loginmethod": "QrCode" });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云二维码接口返回 " + res.status);
  const data = jsonBody(res);
  const key = String(data.unikey || "");
  if (!key) throw new Error("网易云没有返回二维码 key");
  mergeResponseCookies(res, jar);
  return { key, jar: cleanJar(jar), channel: "weapi" };
}

async function neteaseQrApi() {
  const jar = {};
  const res = await neteaseApiGet("/api/login/qrcode/unikey?type=1", jar, { "Content-Type": "application/x-www-form-urlencoded" });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云二维码接口返回 " + res.status);
  const data = jsonBody(res);
  const key = String(data.unikey || "");
  if (!key) throw new Error("网易云没有返回二维码 key");
  mergeResponseCookies(res, jar);
  return { key, jar: cleanJar(jar), channel: "api" };
}

async function neteaseLoginQr() {
  let created;
  let firstError = null;
  try {
    // 客户端（EAPI）通道不需要易盾设备令牌，扫码后状态回报最稳定，优先使用。
    created = await neteaseQrApp();
  } catch (err) {
    firstError = err;
    try {
      created = await neteaseQrWeapi();
    } catch (weapiError) {
      try {
        created = await neteaseQrApi();
      } catch (apiError) {
        throw apiError || weapiError || firstError;
      }
    }
  }
  const jar = cleanJar(created.jar);
  const pending = {
    key: created.key,
    jar,
    cookie: cookieString(jar),
    channel: created.channel,
    deviceId: created.deviceId || jar.deviceId || "",
    chainId: created.channel === "weapi" ? "v1_" + randomBase62(16) + "_web_login_" + Date.now() : "",
    createdAt: Date.now(),
    glitches: 0,
    confirmed: 0,
  };
  storage.set("login.netease", pending);
  const qrUrl = "https://music.163.com/login?codekey=" + encodeURIComponent(created.key);
  return {
    provider: "netease",
    kind: "url",
    imageUrl: "https://api.qrserver.com/v1/create-qr-code/?size=240x240&data=" + encodeURIComponent(qrUrl),
    url: qrUrl,
    key: created.key,
    tip: "使用网易云音乐 App 扫码登录",
  };
}

function loadNeteasePending(payload) {
  let raw = null;
  try { raw = storage.get("login.netease"); } catch (_) { return null; }
  if (!raw) return null;
  let pending;
  try { pending = typeof raw === "string" ? JSON.parse(raw) : raw; } catch (_) { return null; }
  if (!pending || !pending.key) return null;
  if (!pending.jar) pending.jar = jarFromCookieHeader(pending.cookie || "");
  pending.jar = cleanJar(pending.jar);
  if (!pending.channel) pending.channel = "api";
  if (!pending.deviceId) pending.deviceId = pending.jar.deviceId || "";
  pending.glitches = Number(pending.glitches) || 0;
  pending.confirmed = Number(pending.confirmed) || 0;
  const requestKey = String((payload && payload.key) || "");
  if (requestKey && requestKey !== String(pending.key)) return { stale: true };
  return pending;
}

function neteaseAccountFromAuth(auth) {
  const item = auth || {};
  return {
    provider: "netease",
    label: "网易云音乐",
    loggedIn: true,
    uid: item.uid || "",
    nickname: item.nickname || "网易云音乐用户",
    avatarUrl: item.avatarUrl || "",
  };
}

// 只做本地落盘，不在 loginPoll 里再发第二个网络请求：803 后立刻把 803 的凭据返回给宿主，
// 账号资料由 music.accounts 单独补全。否则“轮询 + 账号校验”两次 HTTP 很容易超过插件桥接超时，
// 导致已经确认成功的登录结果被宿主丢弃、二维码随后被刷新。
function buildNeteaseAuth(jar) {
  const clean = stripNeteaseDeviceCookies(cleanJar(jar));
  const cookie = cookieString(clean) + (Object.keys(clean).length ? "; os=pc; appver=8.10.35" : "os=pc; appver=8.10.35");
  const auth = {
    cookie,
    jar: clean,
    uid: "",
    nickname: "网易云音乐用户",
    avatarUrl: "",
    profileChecked: false,
  };
  setAuth("netease", auth);
  return { auth, account: neteaseAccountFromAuth(auth), warning: "" };
}

async function hydrateNeteaseProfile(auth) {
  if (!auth || auth.profileChecked) return auth;
  let next = auth;
  try {
    // 对齐 NeriPlayer.verifyConfirmedLogin：用已保存凭据校验账号，成功时采用接口回写的 Cookie。
    const verified = await fetchNeteaseAccount(auth.jar);
    const merged = Object.assign({}, auth.jar, verified.jar);
    const jar = stripNeteaseDeviceCookies(cleanJar(merged));
    const cookie = cookieString(jar) + (Object.keys(jar).length ? "; os=pc; appver=8.10.35" : "os=pc; appver=8.10.35");
    next = Object.assign({}, auth, {
      jar,
      cookie,
      uid: verified.account.uid || "",
      nickname: verified.account.nickname || "网易云音乐用户",
      avatarUrl: verified.account.avatarUrl || "",
      profileChecked: true,
    });
  } catch (_) {
    next = Object.assign({}, auth, { profileChecked: true });
  }
  setAuth("netease", next);
  return next;
}

async function pollNetease(payload) {
  const pending = loadNeteasePending(payload);
  if (!pending) {
    // 上一次 803 可能已经成功落盘，只是桥接响应超时丢了；优先用已保存凭据自愈，不能把二维码刷新掉。
    const existing = getAuth("netease");
    if (existing) return { state: "success", account: neteaseAccountFromAuth(existing), message: "" };
    return { state: "expired" };
  }
  if (pending.stale) return { state: "stale" };
  let res;
  let data;
  try {
    if (pending.channel === "app") {
      const header = neteaseEapiHeader(pending.jar, pending.deviceId);
      if (pending.deviceId) pending.jar.deviceId = pending.deviceId;
      res = await neteaseEapiPost(
        "/eapi/login/qrcode/client/login",
        { key: pending.key, type: 3, header },
        pending.jar,
        NETEASE_QR_TIMEOUT_MS,
      );
      if (res.status < 200 || res.status >= 300) throw new Error("网易云登录状态接口返回 " + res.status);
      data = jsonBody(res);
    } else if (pending.channel === "weapi") {
      const weapiHeaders = { "x-loginmethod": "QrCode" };
      if (pending.chainId) weapiHeaders["x-login-chain-id"] = pending.chainId;
      res = await neteaseWeapiPost(
        "/weapi/login/qrcode/client/login",
        { type: 1, noCheckToken: true, key: pending.key },
        pending.jar,
        weapiHeaders,
      );
      if (res.status < 200 || res.status >= 300) throw new Error("网易云登录状态接口返回 " + res.status);
      data = jsonBody(res);
    } else {
      res = await req("GET", "https://music.163.com/api/login/qrcode/client/login?type=1&key=" +
        encodeURIComponent(pending.key) + "&_=" + Date.now(), {
        headers: {
          Referer: "https://music.163.com/",
          Cookie: neteaseCookieHeader(pending.jar, { os: "pc" }),
          "Cache-Control": "no-cache, no-store",
          Pragma: "no-cache",
        },
      });
      if (res.status < 200 || res.status >= 300) throw new Error("网易云登录状态接口返回 " + res.status);
      data = jsonBody(res);
    }
    // 对齐 NeriPlayer 的持久 Cookie 罐：每次响应下发的 Cookie 都要写回，不只是 803。
    mergeResponseCookies(res, pending.jar);
    pending.jar = cleanJar(pending.jar);
    pending.cookie = cookieString(pending.jar);
  } catch (err) {
    pending.glitches += 1;
    if (pending.glitches <= NETEASE_QR_MAX_GLITCHES) {
      storage.set("login.netease", pending);
      return { state: "retry", message: "网络波动，正在重试…" };
    }
    storage.set("login.netease", null);
    return { state: "error", message: String((err && err.message) || err || "网易云登录状态查询失败") };
  }
  const code = Number(data.code || 0);
  if (code === 800) {
    storage.set("login.netease", null);
    return { state: "expired", message: "code=800 " + String(data.message || data.msg || "") };
  }
  if (code === 801) {
    pending.glitches = 0;
    pending.confirmed = 0;
    storage.set("login.netease", pending);
    return { state: "waiting", message: "code=801 " + String(data.message || data.msg || "") };
  }
  if (code === 802) {
    pending.glitches = 0;
    storage.set("login.netease", pending);
    return { state: "scanned", message: "已扫码，请在手机上确认（code=802 " + String(data.message || data.msg || "") + "）" };
  }
  if (code === -462 || code === -460 || code === 8810 || code === 8821) {
    storage.set("login.netease", null);
    return { state: "error", message: "网易云拒绝了本次登录请求（" + code + "），请稍后重新扫码" };
  }
  if (code !== 803) {
    pending.glitches += 1;
    if (pending.glitches <= NETEASE_QR_MAX_GLITCHES) {
      storage.set("login.netease", pending);
      return { state: "retry", message: "登录状态同步中，正在重试…" };
    }
    storage.set("login.netease", null);
    return { state: "error", message: "网易云登录状态异常（" + (code || "未知") + "）：" + String(data.message || data.msg || "") };
  }
  const jar = Object.assign({}, pending.jar);
  mergeResponseCookies(res, jar);
  const refreshToken = headerValue(res, "x-refresh-token") || String(data.refreshToken || data.refresh_token || "");
  if (!jar.MUSIC_U && refreshToken) jar.MUSIC_U = refreshToken;
  if (!jar.MUSIC_U) {
    pending.confirmed += 1;
    pending.jar = cleanJar(jar);
    pending.cookie = cookieString(pending.jar);
    if (pending.confirmed < NETEASE_QR_MAX_GLITCHES) {
      storage.set("login.netease", pending);
      return { state: "scanned", message: "已确认登录，正在获取登录凭据…" };
    }
    storage.set("login.netease", null);
    return { state: "error", message: "登录已确认，但没有拿到网易云登录凭据，请重新扫码" };
  }
  const built = await buildNeteaseAuth(jar);
  storage.set("login.netease", null);
  return { state: "success", account: built.account, warning: built.warning || undefined };
}

const QQ_PTLOGIN_HOST = "https://xui.ptlogin2.qq.com";
const QQ_LOGIN_JUMP = "https://graph.qq.com/oauth2.0/login_jump";
const QQ_APP_ID = "716027609";
const QQ_DAID = "383";
const QQ_CLIENT_ID = "100497308";
const QQ_AUTHORIZE_SCOPE = "get_user_info,get_app_friends";
const QQ_AUTHORIZE_REDIRECT = "https://y.qq.com/portal/wx_redirect.html";

function randomHex(byteCount) {
  let out = "";
  for (let i = 0; i < byteCount; i++) {
    const v = Math.floor(Math.random() * 256);
    out += (v < 16 ? "0" : "") + v.toString(16);
  }
  return out;
}

function randomUuid() {
  return guid().toLowerCase();
}

function encodeForm(fields) {
  return Object.keys(fields).map((k) => encodeURIComponent(k) + "=" + encodeURIComponent(fields[k])).join("&");
}

async function qqLoginQr() {
  // 对齐 Folia / @yakult-green-tea/qq-music-api 的纯 HTTP QQ 互联网页扫码：
  // ptqrshow 出码 → ptqrlogin 查状态 → check_sig → login_jump → authorize → QQLogin。
  const url = QQ_PTLOGIN_HOST + "/ssl/ptqrshow?appid=" + QQ_APP_ID + "&e=2&l=M&s=3&d=72&v=4&t=" +
    encodeURIComponent(String(Math.random())) + "&daid=" + QQ_DAID + "&pt_3rd_aid=" + QQ_CLIENT_ID +
    "&u1=" + encodeURIComponent(QQ_LOGIN_JUMP);
  const res = await req("GET", url, {
    headers: { Referer: QQ_PTLOGIN_HOST + "/" },
    responseEncoding: "base64",
  });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐二维码接口返回 " + res.status);
  const jar = {};
  mergeResponseCookies(res, jar);
  const qrsig = jar.qrsig || "";
  if (!qrsig) throw new Error("QQ 音乐没有返回 qrsig");
  const b64 = res.bodyBase64 || "";
  if (!b64) throw new Error("QQ 音乐二维码图片为空");
  const ptqrtoken = hash33(qrsig);
  storage.set("login.qq", { qrsig, ptqrtoken, createdAt: Date.now(), glitches: 0 });
  return {
    provider: "qq",
    kind: "image",
    imageData: "data:image/png;base64," + b64,
    key: String(ptqrtoken),
    tip: "使用手机 QQ 扫码登录",
  };
}

/** 解析 ptuiCB('a','b',...)；与上游 STRING_ARGUMENT 一样只接受单引号字符串参数。 */
function parsePtuiCb(text) {
  const outer = /^\s*ptuiCB\(([\s\S]*)\);?\s*$/.exec(String(text || ""));
  if (!outer) return null;
  let rest = outer[1].trim();
  const values = [];
  const argRe = /^'((?:[^'\\\r\n]|\\(?:['\\nrt]|x[0-9a-fA-F]{2}|u[0-9a-fA-F]{4}))*)'\s*/;
  while (rest) {
    const match = argRe.exec(rest);
    if (!match) return null;
    values.push(match[1].replace(/\\(x[0-9a-fA-F]{2}|u[0-9a-fA-F]{4}|['\\nrt])/g, function (_, esc) {
      if (esc.charAt(0) === "x" || esc.charAt(0) === "u") return String.fromCharCode(parseInt(esc.slice(1), 16));
      if (esc === "n") return "\n";
      if (esc === "r") return "\r";
      if (esc === "t") return "\t";
      return esc;
    }));
    rest = rest.slice(match[0].length);
    if (!rest) break;
    if (rest.charAt(0) !== "," || values.length >= 7) return null;
    rest = rest.slice(1).trim();
    if (!rest) return null;
  }
  if (values.length < 6 || values.length > 7 || !/^\d{1,9}$/.test(values[0])) return null;
  return { code: values[0], code2: values[1], url: values[2], code4: values[3], message: values[4], nickname: values[5] || "" };
}

/** 只接受 https、指定主机与路径的网址，拒绝端口、账号密码和片段。 */
function qqTrustedUrl(raw, host, pathname) {
  const match = /^https:\/\/([^\/?#]+)(\/[^?#]*)(\?[^#]*)?$/.exec(String(raw || ""));
  if (!match || match[1] !== host || match[2] !== pathname) return null;
  return { url: String(raw), query: match[3] ? match[3].slice(1) : "" };
}

function parseQueryValues(query, name) {
  const out = [];
  const parts = String(query || "").split("&");
  for (let i = 0; i < parts.length; i++) {
    const part = parts[i];
    if (!part) continue;
    const eq = part.indexOf("=");
    const rawKey = eq < 0 ? part : part.slice(0, eq);
    const rawValue = eq < 0 ? "" : part.slice(eq + 1);
    let key;
    let value;
    try {
      key = decodeURIComponent(rawKey.replace(/\+/g, " "));
      value = decodeURIComponent(rawValue.replace(/\+/g, " "));
    } catch (_) { continue; }
    if (key === name) out.push(value);
  }
  return out;
}

function findValueDeep(value, names) {
  if (!value || typeof value !== "object") return "";
  for (let i = 0; i < names.length; i++) {
    const found = value[names[i]];
    if (typeof found === "string" && found) return found;
    if (typeof found === "number" && isFinite(found)) return found;
  }
  const keys = Object.keys(value);
  for (let i = 0; i < keys.length; i++) {
    const found = findValueDeep(value[keys[i]], names);
    if (found !== "") return found;
  }
  return "";
}

function qqExpiryFromCredential(credential) {
  const createdAt = Number(credential && credential.musickeyCreateTime) || 0;
  const lifetime = Number(credential && credential.keyExpiresIn) || 0;
  const now = Date.now();
  if (createdAt > 0 && lifetime > 0) {
    const expiresAt = createdAt > 100000000000 ? createdAt + lifetime * 1000 : createdAt * 1000 + lifetime * 1000;
    if (expiresAt > now + 60 * 60 * 1000 && expiresAt <= now + 7 * 24 * 60 * 60 * 1000) return expiresAt;
  }
  return now + 24 * 60 * 60 * 1000;
}

function loadQqPending(payload) {
  let raw = null;
  try { raw = storage.get("login.qq"); } catch (_) { return null; }
  if (!raw) return null;
  let pending;
  try { pending = typeof raw === "string" ? JSON.parse(raw) : raw; } catch (_) { return null; }
  if (!pending || !pending.qrsig) return null;
  if (pending.ptqrtoken === undefined || pending.ptqrtoken === null || pending.ptqrtoken === "") {
    pending.ptqrtoken = hash33(pending.qrsig);
  }
  pending.glitches = Number(pending.glitches) || 0;
  const requestKey = String((payload && payload.key) || "");
  if (requestKey && requestKey !== String(pending.ptqrtoken)) return { stale: true };
  return pending;
}

/**
 * 手机上确认后按上游 ptlogin.ts 换凭证：
 * check_sig(302 + graph 三枚 Cookie) → login_jump → authorize(随机 state) → QQLogin。
 * QQ 全局 Cookie 只用于 authorize，不写入插件凭据。
 */
async function exchangeQqPtlogin(checkSigUrl) {
  const sig = qqTrustedUrl(checkSigUrl, "ssl.ptlogin2.graph.qq.com", "/check_sig");
  if (!sig) throw new Error("QQ 登录检查地址异常");
  const checked = await req("GET", sig.url, {
    headers: { Referer: QQ_PTLOGIN_HOST + "/" },
    followRedirects: false,
  });
  if (checked.status !== 302) throw new Error("QQ check_sig 未跳转（HTTP " + checked.status + "）");
  const jump = qqTrustedUrl(headerValue(checked, "location"), "graph.qq.com", "/oauth2.0/login_jump");
  if (!jump) throw new Error("QQ check_sig 跳转地址异常");
  const graph = {};
  mergeResponseCookies(checked, graph);
  const pUin = graph.p_uin || "";
  const pSkey = graph.p_skey || "";
  const ptOauthToken = graph.pt_oauth_token || "";
  if (!pUin || !pSkey || !ptOauthToken) {
    const missing = [];
    if (!pUin) missing.push("p_uin");
    if (!pSkey) missing.push("p_skey");
    if (!ptOauthToken) missing.push("pt_oauth_token");
    throw new Error("QQ 授权凭据不完整（缺少 " + missing.join("、") + "）");
  }
  const jumped = await req("GET", jump.url, { headers: { Referer: QQ_PTLOGIN_HOST + "/" } });
  if (jumped.status < 200 || jumped.status >= 300) throw new Error("QQ 登录跳转返回 " + jumped.status);

  const state = randomHex(16);
  const ui = randomUuid();
  const redirectUri = QQ_AUTHORIZE_REDIRECT + "?login_type=1&surl=" + encodeURIComponent("https://y.qq.com/");
  const fields = {
    response_type: "code",
    client_id: QQ_CLIENT_ID,
    redirect_uri: redirectUri,
    scope: QQ_AUTHORIZE_SCOPE,
    state,
    switch: "",
    from_ptlogin: "1",
    src: "1",
    update_auth: "1",
    openapi: "1010_1030",
    g_tk: String(gtkFromKey(pSkey)),
    auth_time: String(Date.now()),
    ui,
  };
  const authRes = await req("POST", "https://graph.qq.com/oauth2.0/authorize", {
    headers: {
      Cookie: "p_uin=" + pUin + "; p_skey=" + pSkey + "; pt_oauth_token=" + ptOauthToken,
      "Content-Type": "application/x-www-form-urlencoded",
      Referer: "https://graph.qq.com/",
    },
    body: encodeForm(fields),
    followRedirects: false,
  });
  if (authRes.status !== 302) throw new Error("QQ 授权未跳转（HTTP " + authRes.status + "）");
  mergeResponseCookies(authRes, graph);
  const back = qqTrustedUrl(headerValue(authRes, "location"), "y.qq.com", "/portal/wx_redirect.html");
  if (!back) throw new Error("QQ 授权回跳地址异常");
  const codes = parseQueryValues(back.query, "code");
  const states = parseQueryValues(back.query, "state");
  if (codes.length !== 1 || !/^[0-9A-Fa-f]{32}$/.test(codes[0])) throw new Error("QQ 授权码缺失");
  if (states.length !== 1 || states[0] !== state) throw new Error("QQ 授权 state 不匹配");

  const loginRes = await req("POST", "https://u.y.qq.com/cgi-bin/musicu.fcg", {
    headers: {
      "Content-Type": "application/x-www-form-urlencoded",
      Referer: "https://y.qq.com/",
    },
    body: JSON.stringify({
      comm: { g_tk: 5381, platform: "yqq", ct: 24, cv: 0 },
      req: { module: "QQConnectLogin.LoginServer", method: "QQLogin", param: { code: codes[0] } },
    }),
  });
  if (loginRes.status < 200 || loginRes.status >= 300) throw new Error("QQ 音乐登录接口返回 " + loginRes.status);
  let parsed = null;
  try { parsed = JSON.parse(String(loginRes.body || "")); } catch (_) { throw new Error("QQ 音乐登录返回格式异常"); }
  const globalCode = parsed && typeof parsed.code === "number" ? parsed.code : undefined;
  const requestCode = parsed && parsed.req && typeof parsed.req.code === "number" ? parsed.req.code : undefined;
  if (globalCode !== 0 || requestCode !== 0) {
    throw new Error("QQ 音乐登录被拒绝（" + (requestCode === undefined ? "?" : requestCode) + "/" +
      (globalCode === undefined ? "?" : globalCode) + "）");
  }
  const loginData = parsed.req && parsed.req.data && typeof parsed.req.data === "object" ? parsed.req.data : {};
  const musicid = String(loginData.musicid !== undefined && loginData.musicid !== null
    ? loginData.musicid
    : (loginData.str_musicid || ""));
  const musickey = typeof loginData.musickey === "string" ? loginData.musickey : "";
  const loginType = Number(loginData.loginType);
  if (!/^\d+$/.test(musicid) || Number(musicid) <= 0 || !musickey || loginType !== 2) {
    throw new Error("QQ 音乐登录凭据无效（loginType=" + String(loginData.loginType) + "）");
  }
  const credential = {
    musicid,
    str_musicid: String(loginData.str_musicid || musicid),
    musickey,
    refresh_key: String(findValueDeep(loginData, ["refresh_key", "refreshKey"]) || ""),
    refresh_token: String(findValueDeep(loginData, ["refresh_token", "refreshToken"]) || ""),
    encryptUin: String(findValueDeep(loginData, ["encryptUin", "encrypt_uin", "euin"]) || ""),
    loginType,
    musickeyCreateTime: Number(findValueDeep(loginData, ["musickeyCreateTime"]) || 0),
    keyExpiresIn: Number(findValueDeep(loginData, ["keyExpiresIn"]) || 0),
    openid: String(findValueDeep(loginData, ["openid"]) || ""),
    unionid: String(findValueDeep(loginData, ["unionid"]) || ""),
  };
  const clean = cleanJar({
    uin: musicid,
    qqmusic_uin: musicid,
    qm_keyst: musickey,
    qqmusic_key: musickey,
    euin: credential.encryptUin || "",
  });
  const account = {
    provider: "qq",
    loggedIn: true,
    uid: musicid,
    nickname: "QQ " + musicid,
    avatarUrl: "https://q1.qlogo.cn/g?b=qq&nk=" + encodeURIComponent(musicid) + "&s=100",
  };
  setAuth("qq", {
    cookie: cookieString(clean),
    jar: clean,
    uid: musicid,
    gtk: gtkFromKey(musickey),
    nickname: account.nickname,
    avatarUrl: account.avatarUrl,
    credential,
    expiresAt: qqExpiryFromCredential(credential),
  });
  return { account };
}

async function pollQq(payload) {
  const pending = loadQqPending(payload);
  if (!pending) return { state: "expired" };
  if (pending.stale) return { state: "stale" };
  const url = QQ_PTLOGIN_HOST + "/ssl/ptqrlogin?u1=" + encodeURIComponent(QQ_LOGIN_JUMP) +
    "&from_ui=1&aid=" + QQ_APP_ID + "&daid=" + QQ_DAID + "&pt_3rd_aid=" + QQ_CLIENT_ID +
    "&ptqrtoken=" + pending.ptqrtoken;
  let res;
  let text;
  try {
    res = await req("GET", url, {
      headers: { Referer: QQ_PTLOGIN_HOST + "/", Cookie: "qrsig=" + pending.qrsig },
    });
    if (res.status < 200 || res.status >= 300) throw new Error("QQ 登录状态接口返回 " + res.status);
    text = String(res.body || "");
  } catch (err) {
    pending.glitches += 1;
    if (pending.glitches <= 8) {
      storage.set("login.qq", pending);
      return { state: "retry", message: "网络波动，正在重试…" };
    }
    storage.set("login.qq", null);
    return { state: "error", message: String((err && err.message) || err || "QQ 登录状态查询失败") };
  }
  const cb = parsePtuiCb(text);
  if (!cb) {
    if (text.indexOf("已失效") >= 0) {
      storage.set("login.qq", null);
      return { state: "expired" };
    }
    pending.glitches += 1;
    if (pending.glitches <= 8) {
      storage.set("login.qq", pending);
      return { state: "retry", message: "登录状态同步中，正在重试…" };
    }
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 登录状态接口返回异常" };
  }
  pending.glitches = 0;
  if (cb.code === "66") {
    storage.set("login.qq", pending);
    return { state: "waiting", message: "" };
  }
  if (cb.code === "67") {
    storage.set("login.qq", pending);
    return { state: "scanned", message: "已扫码，请在手机上确认" };
  }
  if (cb.code === "65") {
    storage.set("login.qq", null);
    return { state: "expired" };
  }
  if (cb.code !== "0") {
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 登录失败：" + (cb.message || ("错误码 " + cb.code)) };
  }
  if (!cb.url) {
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 登录缺少检查地址" };
  }
  try {
    const result = await exchangeQqPtlogin(cb.url);
    storage.set("login.qq", null);
    return { state: "success", account: result.account };
  } catch (err) {
    storage.set("login.qq", null);
    return { state: "error", message: String((err && err.message) || err || "QQ 登录失败") };
  }
}

function neteaseAuthJar(auth) {
  if (auth && auth.jar) return cleanJar(auth.jar);
  return jarFromCookieHeader((auth && auth.cookie) || "");
}

function neteaseCookieForJar(jar) {
  return neteaseCookieHeader(jar, { os: "pc", appver: "8.10.35" });
}

function neteaseIsOkCode(data) {
  return Boolean(data) && (data.code === undefined || data.code === null || Number(data.code) === 200);
}

async function neteaseWeapiJson(path, params, jar, extraHeaders, timeoutMs) {
  const res = await neteaseWeapiPost(path, params || {}, cleanJar(jar || {}), extraHeaders, timeoutMs || 12000);
  if (res.status < 200 || res.status >= 300) throw new Error("网易云接口返回 " + res.status);
  const data = jsonBody(res);
  if (!data || typeof data !== "object") throw new Error("网易云返回格式异常");
  if (!neteaseIsOkCode(data)) {
    const err = new Error("网易云接口返回 " + data.code);
    err.neteaseCode = Number(data.code);
    throw err;
  }
  return data;
}

function neteaseCreatorName(p, fallback) {
  const creator = (p && p.creator && typeof p.creator === "object") ? p.creator : {};
  return creator.nickname || creator.nick || creator.name ||
    (p && (p.nickname || p.creatorName || p.userNickname || (p.user && p.user.nickname))) || fallback || "";
}

function neteaseTrackCountOf(p) {
  if (!p) return 0;
  return Number(p.trackCount || p.songCount || p.song_count || p.track_count || p.songNum || p.song_num || p.total || p.trackNum) || 0;
}

function neteasePlaylistCover(p, size) {
  if (!p) return "";
  const raw = p.coverImgUrl || p.coverUrl || p.picUrl || p.picurl || p.cover || p.imgUrl || p.imgurl || p.pic || "";
  return neteaseCover(raw, size || 800);
}

function neteasePlaylistKind(p, auth) {
  const uid = String((auth && auth.uid) || "");
  const creator = (p && p.creator && typeof p.creator === "object") ? p.creator : {};
  const creatorId = String(creator.userId || creator.id || (p && (p.userId || p.creatorId)) || "");
  if (Number(p && p.specialType) === 5) return "favorite";
  if (p && p.subscribed) return "subscribed";
  if (creatorId && uid && creatorId !== uid) return "subscribed";
  return "created";
}

function neteasePlaylistItem(p, auth) {
  const id = (p && p.id !== undefined && p.id !== null) ? String(p.id) : "";
  return {
    id,
    provider: "netease",
    name: (p && p.name) || "未命名歌单",
    coverUrl: neteasePlaylistCover(p, 800),
    trackCount: neteaseTrackCountOf(p),
    creator: neteaseCreatorName(p, ""),
    kind: neteasePlaylistKind(p, auth),
  };
}

function neteaseRecommendedItem(p, fallbackCreator) {
  return {
    id: String((p && p.id) || ""),
    provider: "netease",
    name: (p && p.name) || "推荐歌单",
    coverUrl: neteasePlaylistCover(p, 800),
    trackCount: neteaseTrackCountOf(p),
    creator: neteaseCreatorName(p, fallbackCreator),
  };
}

async function neteaseUserPlaylistPage(jar, uid, offset, limit) {
  let authRejected = false;
  try {
    const data = await neteaseWeapiJson("/weapi/user/playlist", {
      uid: String(uid),
      offset: String(offset),
      limit: String(limit),
      includeVideo: "true",
    }, jar);
    if (Array.isArray(data.playlist)) return data.playlist;
    if (data.data && Array.isArray(data.data.playlist)) return data.data.playlist;
  } catch (err) {
    authRejected = Boolean(err && [301, 401, 403].indexOf(Number(err.neteaseCode)) >= 0);
  }
  const res = await req("GET", "https://music.163.com/api/user/playlist?uid=" + encodeURIComponent(String(uid)) +
    "&limit=" + limit + "&offset=" + offset + "&includeVideo=true&_=" + Date.now(), {
    headers: { Referer: "https://music.163.com/", Cookie: neteaseCookieForJar(jar) },
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云歌单接口返回 " + res.status);
  let data;
  try { data = jsonBody(res); } catch (_) { throw new Error("网易云歌单返回格式异常"); }
  if (!neteaseIsOkCode(data)) throw new Error("网易云歌单接口返回 " + data.code);
  const list = Array.isArray(data.playlist) ? data.playlist : [];
  // 匿名访问用户歌单也会回 code=200 + 空数组；WEAPI 明确拒绝时不能把登录失效伪装成“没有歌单”。
  if (authRejected && !list.length && offset === 0) throw new Error("网易云登录状态已失效，请重新登录");
  return list;
}

async function neteasePlaylists(auth) {
  const jar = neteaseAuthJar(auth);
  const uid = String((auth && auth.uid) || "");
  if (!uid) throw new Error("请先登录网易云音乐");
  const limit = 100;
  const out = [];
  const seen = {};
  for (let page = 0; page < 50; page++) {
    const offset = page * limit;
    let list;
    try {
      // 对齐 NeriPlayer：账号歌单走 WEAPI /weapi/user/playlist；失败时退回明文 /api/user/playlist。
      list = await neteaseUserPlaylistPage(jar, uid, offset, limit);
    } catch (err) {
      if (page === 0) throw err;
      break;
    }
    if (!list.length) break;
    for (let i = 0; i < list.length; i++) {
      const item = neteasePlaylistItem(list[i], auth);
      if (!item.id || seen[item.id]) continue;
      seen[item.id] = true;
      out.push(item);
    }
    if (list.length < limit) break;
  }
  return out;
}

function qqCookieHeader(auth) {
  if (!auth) return "";
  if (auth.cookie) return auth.cookie;
  return cookieString(cleanJar(auth.jar || parseCookies("", {})));
}

function qqAuthJar(auth) {
  const jar = auth && auth.jar ? cleanJar(auth.jar) : jarFromCookieHeader((auth && auth.cookie) || "");
  return jar;
}

function qqPlaylistItem(p, auth, fallbackKind) {
  const dissid = Number(p.dissid || p.disstid || p.dissId || 0);
  const tid = Number(p.tid || 0);
  const dirid = Number(p.dirid || p.dirId || 0);
  let id = "";
  if (dissid > 0) id = String(dissid);
  else if (tid > 0) id = String(tid);
  else if (dirid > 0) id = "profile:dir:" + dirid;
  const dirType = Number(p.dirType || p.dir_type || 0);
  const official = dirType === 2 || dirType === 3;
  let cover = "";
  if (official && p.albumPicUrl) {
    const match = /T002R\d+x\d+M000([0-9A-Za-z]+)\.(?:jpg|jpeg|png|webp)/.exec(String(p.albumPicUrl));
    if (match) cover = qqAlbumCoverByMid(match[1], 800);
  }
  if (!cover) {
    const raw = p.bigpicUrl || p.picUrl || p.picurl || p.logo || p.diss_cover || p.dissCover ||
      p.cover || p.coverUrl || p.dir_pic_url || (p.dirinfo && p.dirinfo.picurl) || "";
    cover = qqSizedCover(raw, 600);
  }
  const creator = p.nick || p.nickname || p.host_nick || p.user_nick || p.hostname ||
    (p.creator && (p.creator.nick || p.creator.name)) || (auth && auth.nickname) || "";
  return {
    id,
    provider: "qq",
    name: p.dissname || p.diss_name || p.dissName || p.dirName || p.dirname || p.name || "未命名歌单",
    coverUrl: cover,
    trackCount: Number(p.songnum || p.song_cnt || p.song_count || p.songNum || p.total_song_num || p.song_num || p.total) || 0,
    creator,
    kind: fallbackKind || (p.dissid ? "subscribed" : "created"),
  };
}

async function qqProfileOrderPlaylists(auth, offset, limit) {
  const uin = String(auth.uid || "");
  const url = "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?format=json&inCharset=utf8&outCharset=utf-8&platform=yqq.json&needNewCode=0" +
    "&loginUin=" + encodeURIComponent(uin) + "&hostUin=0&notice=0&g_tk=5381&ct=20&cid=205360956&userid=" + encodeURIComponent(uin) +
    "&reqtype=3&sin=" + offset + "&ein=" + (offset + limit - 1) + "&source=myMusic&_=" + Date.now();
  const res = await req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: qqCookieHeader(auth) } });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐收藏歌单返回 " + res.status);
  let body;
  try { body = jsonBody(res); } catch (_) { return []; }
  const root = (body && body.data) || body || {};
  const raw = root.cdlist || root.disslist || root.dissList || root.v_playlist || [];
  return (Array.isArray(raw) ? raw : []).map((p) => qqPlaylistItem(p, auth, "subscribed")).filter((p) => p.id);
}

async function qqProfileOrderSongs(auth, offset, limit) {
  const uin = String(auth.uid || "");
  const url = "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?format=json&inCharset=utf8&outCharset=utf-8&platform=yqq.json&needNewCode=0" +
    "&loginUin=" + encodeURIComponent(uin) + "&hostUin=0&notice=0&g_tk=5381&ct=20&cid=205360956&userid=" + encodeURIComponent(uin) +
    "&reqtype=1&sin=" + offset + "&ein=" + (offset + limit - 1) + "&source=myMusic&_=" + Date.now();
  const res = await req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: qqCookieHeader(auth) } });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐喜欢歌曲返回 " + res.status);
  let body;
  try { body = jsonBody(res); } catch (_) { return { total: 0, items: [] }; }
  const root = (body && body.data) || body || {};
  const raw = root.songlist || root.songList || [];
  const items = (Array.isArray(raw) ? raw : []).map((item) => qqTrack(item && item.data ? item.data : item)).filter(Boolean);
  return { total: Number(root.totalsong || root.total_song_num || root.totalSong || 0) || items.length, items };
}

async function qqPlaylists(auth) {
  let current = auth;
  try { current = await qqAuthWithRefresh(auth); } catch (_) { current = auth; }
  const out = [];
  const seen = {};
  const add = (p) => {
    if (!p || !p.id || seen[p.id]) return false;
    seen[p.id] = true;
    out.push(p);
    return true;
  };
  try {
    const fav = await qqProfileOrderSongs(current, 0, 1);
    if (fav.total > 0) {
      add({
        id: "profile:favorites",
        provider: "qq",
        name: "我喜欢的歌曲",
        coverUrl: fav.items[0] ? fav.items[0].coverUrl : "",
        trackCount: fav.total,
        creator: current.nickname || current.uid || "",
        kind: "favorite",
      });
    }
  } catch (_) {}
  const uin = encodeURIComponent(current.uid);
  let offset = 0;
  const pageSize = 100;
  for (let page = 0; page < 10; page++) {
    const url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss?hostuin=" + uin +
      "&sin=" + offset + "&size=" + pageSize + "&g_tk=" + encodeURIComponent(String(current.gtk || 5381)) +
      "&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&_=" + Date.now();
    const res = await req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: qqCookieHeader(current) } });
    if (res.status < 200 || res.status >= 300) {
      if (page === 0) throw new Error("QQ 音乐歌单接口返回 " + res.status);
      break;
    }
    let data;
    try { data = jsonBody(res); } catch (_) { if (page === 0) throw new Error("QQ 音乐歌单返回格式异常"); break; }
    const raw = (data.data && (data.data.disslist || data.data.dissList || data.data.v_playlist)) || data.disslist || [];
    if (!Array.isArray(raw) || !raw.length) break;
    let added = 0;
    for (let i = 0; i < raw.length; i++) {
      if (add(qqPlaylistItem(raw[i], current, "created"))) added++;
    }
    offset += raw.length;
    if (raw.length < pageSize || added === 0) break;
  }
  let favOffset = 0;
  for (let page = 0; page < 5; page++) {
    let collected;
    try { collected = await qqProfileOrderPlaylists(current, favOffset, pageSize); } catch (_) { break; }
    if (!collected.length) break;
    let added = 0;
    for (let i = 0; i < collected.length; i++) { if (add(collected[i])) added++; }
    favOffset += collected.length;
    if (collected.length < pageSize || added === 0) break;
  }
  return out;
}

function coverHttps(value) {
  const text = String(value || "").trim();
  if (text.startsWith("//")) return "https:" + text;
  return text.startsWith("http://") ? "https://" + text.slice(7) : text;
}

/** QQ 封面按 Folia covers@1 规则选档：专辑/歌手图 T001/T002 取 300/800/1200；歌单 qpic 图只有 150/300/600 档。 */
function qqSizedCover(value, size) {
  const text = coverHttps(String(value || "").trim());
  if (!text) return "";
  if (text.indexOf("qpic.y.qq.com/music_cover/") >= 0) {
    const bucket = size <= 150 ? 150 : size <= 300 ? 300 : 600;
    return text.replace(/(\/music_cover\/[^\/]+\/)\d+(?=$|[?#])/, "$1" + bucket);
  }
  if ((text.indexOf("y.gtimg.cn/") >= 0 || text.indexOf("y.qq.com/") >= 0) && /T00[12](?:R\d+x\d+)?M000/.test(text)) {
    const side = size <= 300 ? 300 : size <= 800 ? 800 : 1200;
    return text.replace(/(T00[12])(?:R\d+x\d+)?(M000)/, "$1R" + side + "x" + side + "$2");
  }
  return text;
}

function neteaseCover(value, size) {
  const text = coverHttps(String(value || "").trim());
  if (!text) return "";
  const base = text.split("?")[0];
  if (base.indexOf("music.126.net/") >= 0 || base.indexOf("126.net/") >= 0) {
    const side = size > 0 ? size : 800;
    return base + "?param=" + side + "y" + side;
  }
  return text;
}

function qqAlbumCoverByMid(albumMid, size) {
  const mid = String(albumMid || "").trim();
  if (!mid || !/^[0-9A-Za-z]+$/.test(mid)) return "";
  return qqSizedCover("https://y.gtimg.cn/music/photo_new/T002R300x300M000" + mid + ".jpg?max_age=2592000", size || 800);
}

async function qqMusicuPost(auth, module, method, param) {
  const hasAuth = Boolean(auth && auth.cookie);
  const uin = String((auth && auth.uid) || "0");
  const gtk = Number((auth && auth.gtk) || 5381);
  const comm = hasAuth
    ? {
      g_tk: gtk,
      uin,
      format: "json",
      inCharset: "utf-8",
      outCharset: "utf-8",
      notice: 0,
      platform: "yqq",
      ct: 24,
      cv: 0,
      needNewCode: 1,
    }
    : {
      // 对齐上游 WEB_ANONYMOUS_COMM：公开歌单的匿名兜底只带 ct/cv，不带 Cookie。
      ct: 24,
      cv: 0,
      format: "json",
      inCharset: "utf-8",
      outCharset: "utf-8",
      notice: 0,
      needNewCode: 1,
    };
  const payload = { comm, req: { module, method, param } };
  const headers = {
    Referer: "https://y.qq.com/",
    "Content-Type": "application/json",
  };
  if (hasAuth) headers.Cookie = qqCookieHeader(auth);
  const res = await req("POST", "https://u.y.qq.com/cgi-bin/musicu.fcg", {
    headers,
    body: JSON.stringify(payload),
  });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐接口返回 " + res.status);
  return { res, data: jsonBody(res) };
}

function applyQqCredential(data, previous) {
  const next = Object.assign({}, previous || {});
  if (!data || typeof data !== "object") return next;
  const stringFields = {
    musicid: ["musicid", "str_musicid"],
    str_musicid: ["str_musicid", "musicid"],
    musickey: ["musickey", "musicKey"],
    refresh_key: ["refresh_key", "refreshKey"],
    refresh_token: ["refresh_token", "refreshToken"],
    encryptUin: ["encryptUin", "encrypt_uin", "euin"],
    openid: ["openid"],
    unionid: ["unionid"],
  };
  Object.keys(stringFields).forEach((key) => {
    const value = findValueDeep(data, stringFields[key]);
    if (value !== "") next[key] = String(value);
  });
  const numericFields = {
    loginType: ["loginType"],
    musickeyCreateTime: ["musickeyCreateTime"],
    keyExpiresIn: ["keyExpiresIn"],
  };
  Object.keys(numericFields).forEach((key) => {
    const value = findValueDeep(data, numericFields[key]);
    if (value !== "") next[key] = Number(value);
  });
  return next;
}

async function qqRefreshAuth(auth) {
  const credential = auth.credential || {};
  const param = {
    openid: String(credential.openid || ""),
    refresh_token: String(credential.refresh_token || ""),
    str_musicid: String(credential.str_musicid || credential.musicid || auth.uid || ""),
    musickey: String(credential.musickey || ""),
    unionid: String(credential.unionid || ""),
    refresh_key: String(credential.refresh_key || ""),
    loginMode: 2,
  };
  const result = await qqMusicuPost(auth, "music.login.LoginServer", "Login", param);
  const parsed = result.data || {};
  const node = parsed.req || parsed.req_0 || parsed;
  if (Number(parsed.code || 0) !== 0 || Number(node.code || 0) !== 0) {
    throw new Error("QQ 音乐登录刷新失败（" + (node.code || parsed.code || "未知") + "）");
  }
  const data = node.data || {};
  const nextCredential = applyQqCredential(data, credential);
  if (!nextCredential.musickey) throw new Error("QQ 音乐登录刷新没有返回新的凭证");
  const jar = qqAuthJar(auth);
  mergeResponseCookies(result.res, jar);
  const uin = String(auth.uid || nextCredential.musicid || "");
  const key = String(nextCredential.musickey);
  jar.uin = jar.uin || uin;
  jar.qqmusic_uin = jar.qqmusic_uin || uin;
  jar.qm_keyst = key;
  jar.qqmusic_key = key;
  if (nextCredential.encryptUin) jar.euin = nextCredential.encryptUin;
  const clean = cleanJar(jar);
  const updated = Object.assign({}, auth, {
    cookie: cookieString(clean),
    jar: clean,
    uid: uin,
    gtk: gtkFromKey(key),
    credential: nextCredential,
    expiresAt: qqExpiryFromCredential(nextCredential),
  });
  delete updated.refreshRetryAt;
  setAuth("qq", updated);
  return updated;
}

async function qqAuthWithRefresh(auth) {
  if (!auth) return auth;
  const credential = auth.credential || {};
  const expiresAt = Number(auth.expiresAt || 0);
  const now = Date.now();
  const needsRefresh = Boolean(credential.refresh_key && expiresAt > 0 && now >= expiresAt - 6 * 60 * 60 * 1000);
  if (!needsRefresh) return auth;
  if (auth.refreshRetryAt && now < Number(auth.refreshRetryAt)) return auth;
  try {
    return await qqRefreshAuth(auth);
  } catch (_) {
    const failed = Object.assign({}, auth, { refreshRetryAt: now + 5 * 60 * 1000 });
    try { setAuth("qq", failed); } catch (_) {}
    return failed;
  }
}

async function neteaseRecommended(auth) {
  // 对齐 NeriPlayer：已登录走 WEAPI /v1/discovery/recommend/resource，失败退回公开的 /personalized/playlist。
  const jar = neteaseAuthJar(auth);
  if (auth) {
    try {
      const data = await neteaseWeapiJson("/weapi/v1/discovery/recommend/resource", {}, jar);
      const raw = Array.isArray(data.recommend) ? data.recommend : [];
      if (raw.length) return raw.map((p) => neteaseRecommendedItem(p, "每日推荐")).filter((p) => p.id);
    } catch (_) {}
    try {
      const res = await req("GET", "https://music.163.com/api/v1/discovery/recommend/resource?timestamp=" + Date.now(), {
        headers: { Referer: "https://music.163.com/", Cookie: neteaseCookieForJar(jar) },
      });
      if (res.status >= 200 && res.status < 300) {
        const data = jsonBody(res);
        const raw = Array.isArray(data.recommend) ? data.recommend : [];
        if (raw.length) return raw.map((p) => neteaseRecommendedItem(p, "每日推荐")).filter((p) => p.id);
      }
    } catch (_) {}
  }
  try {
    const data = await neteaseWeapiJson("/weapi/personalized/playlist", { limit: "12" }, jar);
    const raw = Array.isArray(data.result) ? data.result : [];
    if (raw.length) return raw.map((p) => neteaseRecommendedItem(p, "网易云推荐")).filter((p) => p.id);
  } catch (_) {}
  const res = await req("GET", "https://music.163.com/api/personalized/playlist?limit=12&offset=0", {
    headers: { Referer: "https://music.163.com/" },
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云推荐歌单接口返回 " + res.status);
  const data = jsonBody(res);
  if (!neteaseIsOkCode(data)) throw new Error("网易云推荐歌单接口返回 " + data.code);
  const raw = Array.isArray(data.result) ? data.result : [];
  return raw.map((p) => neteaseRecommendedItem(p, "网易云推荐")).filter((p) => p.id);
}

async function qqRecommended(auth) {
  let current = auth;
  if (current) {
    try { current = await qqAuthWithRefresh(current); } catch (_) { current = auth; }
  }
  const payload = {
    comm: { ct: 24 },
    recomPlaylist: {
      method: "get_hot_recommend",
      param: { async: 1, cmd: 2 },
      module: "playlist.HotRecommendServer",
    },
  };
  const url = "https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&data=" +
    encodeURIComponent(JSON.stringify(payload));
  const headers = { Referer: "https://y.qq.com/" };
  if (current && current.cookie) headers.Cookie = qqCookieHeader(current);
  const res = await req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐推荐歌单接口返回 " + res.status);
  const data = jsonBody(res);
  const node = data && data.recomPlaylist && data.recomPlaylist.data;
  const raw = (node && (node.v_hot || node.v_hot_list || node.list)) || [];
  return (Array.isArray(raw) ? raw : []).map((p) => ({
    id: String(p.content_id || p.dissid || p.id || p.rid || ""),
    provider: "qq",
    name: p.title || p.dissname || p.name || "推荐歌单",
    coverUrl: qqSizedCover(p.cover || p.picurl || p.picUrl || p.imgurl || p.coverUrl || p.cover_pic || "", 600),
    trackCount: Number(p.song_num || p.songnum || p.song_count || p.total) || 0,
    creator: p.username || p.nickname || p.user_nick || (p.creator && (p.creator.nick || p.creator.name)) || "QQ 音乐推荐",
  })).filter((p) => p.id);
}

async function neteasePlaylistDetail(id, jars) {
  let lastErr = null;
  let loginRequired = false;
  for (let j = 0; j < jars.length; j++) {
    const jar = cleanJar(jars[j] || {});
    const headers = { Referer: "https://music.163.com/", Cookie: neteaseCookieForJar(jar) };
    try {
      // 对齐 NeriPlayer：POST n=100000&s=8，完整曲目通常直接随详情返回，未返回的部分再按 trackIds 补拉。
      const res = await req("POST", "https://music.163.com/api/v6/playlist/detail", {
        headers: Object.assign({ "Content-Type": "application/x-www-form-urlencoded" }, headers),
        body: "id=" + encodeURIComponent(String(id)) + "&n=100000&s=8",
      });
      if (res.status >= 200 && res.status < 300) {
        const data = jsonBody(res);
        if (neteaseIsOkCode(data) && data.playlist && typeof data.playlist === "object") return data;
        if (data && [301, 401, 403].indexOf(Number(data.code)) >= 0) loginRequired = true;
        else lastErr = new Error("网易云歌单详情返回 " + ((data && data.code) || res.status));
      } else {
        lastErr = new Error("网易云歌单详情返回 " + res.status);
      }
    } catch (err) { lastErr = err; }
    try {
      const res = await req("GET", "https://music.163.com/api/v6/playlist/detail?id=" + encodeURIComponent(String(id)) + "&n=1&s=0&_=" + Date.now(), { headers });
      if (res.status >= 200 && res.status < 300) {
        const data = jsonBody(res);
        if (neteaseIsOkCode(data) && data.playlist && typeof data.playlist === "object") return data;
        if (data && [301, 401, 403].indexOf(Number(data.code)) >= 0) loginRequired = true;
        else lastErr = new Error("网易云歌单详情返回 " + ((data && data.code) || res.status));
      } else {
        lastErr = new Error("网易云歌单详情返回 " + res.status);
      }
    } catch (err) { lastErr = err; }
  }
  if (loginRequired) throw new Error("该歌单需要登录网易云音乐后查看");
  throw lastErr || new Error("网易云歌单暂时无法读取");
}

async function neteaseSongDetailRaw(ids, jar) {
  const numeric = ids.map((id) => { const n = Number(id); return isFinite(n) ? n : id; });
  try {
    const res = await req("GET", "https://music.163.com/api/song/detail?ids=" + encodeURIComponent(JSON.stringify(numeric)) + "&_=" + Date.now(), {
      headers: { Referer: "https://music.163.com/", Cookie: neteaseCookieForJar(jar) },
    });
    if (res.status >= 200 && res.status < 300) {
      const data = jsonBody(res);
      if (neteaseIsOkCode(data) && Array.isArray(data.songs)) return data.songs;
    }
  } catch (_) {}
  const data = await neteaseWeapiJson("/weapi/v3/song/detail", {
    c: JSON.stringify(numeric.map((id) => ({ id }))),
    ids: JSON.stringify(numeric),
  }, jar);
  if (Array.isArray(data.songs)) return data.songs;
  throw new Error("网易云歌曲详情返回格式异常");
}

async function neteaseEnrichTrackCovers(tracks, jar) {
  const missing = [];
  const seen = {};
  for (let i = 0; i < tracks.length; i++) {
    const t = tracks[i];
    if (t.coverUrl) continue;
    const rawId = String((t.info && t.info.id) || t.id || "").replace(/^wy:/, "");
    if (!rawId || seen[rawId]) continue;
    seen[rawId] = true;
    missing.push(rawId);
  }
  if (!missing.length) return tracks;
  const byId = {};
  for (let i = 0; i < missing.length; i += 200) {
    try {
      const songs = await neteaseSongDetailRaw(missing.slice(i, i + 200), jar);
      for (let j = 0; j < songs.length; j++) {
        const t = neteaseTrack(songs[j]);
        if (t) byId[t.info.id] = t;
      }
    } catch (_) {}
  }
  if (!Object.keys(byId).length) return tracks;
  return tracks.map((t) => {
    if (t.coverUrl) return t;
    const rawId = String((t.info && t.info.id) || t.id || "").replace(/^wy:/, "");
    const hit = byId[rawId];
    if (!hit || !hit.coverUrl) return t;
    const info = Object.assign({}, t.info || {});
    if (!info.name && hit.info.name) info.name = hit.info.name;
    if (!info.singer && hit.info.singer) info.singer = hit.info.singer;
    if (!info.albumName && hit.info.albumName) info.albumName = hit.info.albumName;
    if (!info.albumId && hit.info.albumId) info.albumId = hit.info.albumId;
    return Object.assign({}, t, {
      coverUrl: hit.coverUrl,
      title: t.title || hit.title,
      artist: t.artist || hit.artist,
      album: t.album || hit.album,
      duration: t.duration || hit.duration,
      info,
    });
  });
}

async function neteasePlaylistTracks(auth, id) {
  const jar = neteaseAuthJar(auth);
  const jars = auth ? [jar, {}] : [{}];
  const detail = await neteasePlaylistDetail(id, jars);
  const playlist = (detail && detail.playlist) || {};
  const fallbackSongs = Array.isArray(playlist.tracks) ? playlist.tracks.map(neteaseTrack).filter(Boolean) : [];
  const trackIds = Array.isArray(playlist.trackIds) ? playlist.trackIds.map((t) => t && t.id).filter(Boolean) : [];
  if (!trackIds.length) return fallbackSongs;
  const existingMap = {};
  for (let i = 0; i < fallbackSongs.length; i++) {
    const t = fallbackSongs[i];
    existingMap[t.info.id] = t;
  }
  const missingIds = [];
  const missingSeen = {};
  for (let i = 0; i < trackIds.length; i++) {
    const key = String(trackIds[i]);
    if (existingMap[key] || missingSeen[key]) continue;
    missingSeen[key] = true;
    missingIds.push(trackIds[i]);
  }
  const fetchedMap = {};
  const batchSize = 200;
  const started = Date.now();
  const budgetMs = 15000;
  for (let i = 0; i < missingIds.length; i += batchSize) {
    if (i > 0 && Date.now() - started > budgetMs) break;
    const chunk = missingIds.slice(i, i + batchSize);
    let songs = null;
    for (let attempt = 0; attempt < 2 && !songs; attempt++) {
      try {
        songs = await neteaseSongDetailRaw(chunk, jar);
      } catch (_) {
        songs = null;
      }
    }
    if (!songs) continue;
    for (let j = 0; j < songs.length; j++) {
      const track = neteaseTrack(songs[j]);
      if (!track) continue;
      fetchedMap[track.info.id] = track;
    }
  }
  const merged = Object.assign({}, existingMap, fetchedMap);
  const out = [];
  const seenOut = {};
  for (let i = 0; i < trackIds.length; i++) {
    const track = merged[String(trackIds[i])];
    if (!track || seenOut[track.id]) continue;
    seenOut[track.id] = true;
    out.push(track);
  }
  if (!out.length && fallbackSongs.length) return fallbackSongs;
  return out;
}

function qqPipeTrack(item) {
  if (!item) return null;
  if (typeof item.data === "string" && item.data.indexOf("|") >= 0) {
    const parts = item.data.split("|");
    return qqTrack({
      songmid: parts[0] || "",
      name: parts[1] || "",
      singername: parts[3] || "",
      albummid: parts[4] || "",
      albumname: parts[5] || "",
      interval: parts[7] || 0,
    });
  }
  if (item.data && typeof item.data === "object") {
    return qqTrack(Object.assign({}, item, item.data));
  }
  return qqTrack(item);
}

async function qqDirPlaylistTracks(auth, dirid) {
  if (!auth) throw new Error("请先登录QQ音乐");
  const current = await qqAuthWithRefresh(auth);
  const jar = qqAuthJar(current);
  const uin = String(current.uid || "");
  const euin = String(jar.euin || "");
  const url = "https://s.plcloud.music.qq.com/fcgi-bin/fcg_musiclist_getinfo.fcg?uin=" + encodeURIComponent(euin || uin) +
    "&dirid=" + encodeURIComponent(String(dirid)) +
    "&new=0&dirinfo=1&miniportal=1&fromDir2Diss=1&mobile=1&from=0&to=500&format=json&g_tk=5381&_=" + Date.now();
  const res = await req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: qqCookieHeader(current) } });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐目录歌单返回 " + res.status);
  const text = String(res.body || "");
  let data = null;
  try {
    data = JSON.parse(text);
  } catch (_) {
    const start = text.indexOf("{");
    const end = text.lastIndexOf("}");
    if (start >= 0 && end > start) {
      try { data = JSON.parse(text.slice(start, end + 1)); } catch (_) {}
    }
  }
  if (!data) return [];
  const root = data.data || data;
  let raw = root.SongList || root.songlist || root.songList || root.songs || [];
  if (!Array.isArray(raw)) raw = [];
  if (raw.length === 1 && Array.isArray(raw[0])) raw = raw[0];
  return raw.map(qqPipeTrack).filter(Boolean);
}

async function qqUniformDissinfo(auth, disstid, songBegin, songNum) {
  const result = await qqMusicuPost(auth || null, "music.srfDissInfo.aiDissInfo", "uniform_get_Dissinfo", {
    disstid: Number(disstid),
    userinfo: 1,
    tag: 1,
    orderlist: 1,
    song_begin: songBegin,
    song_num: songNum,
    onlysonglist: 0,
    enc_host_uin: "",
  });
  const parsed = result.data || {};
  const node = parsed.req || parsed.req_0 || parsed;
  const globalCode = parsed && parsed.code !== undefined ? Number(parsed.code) : 0;
  const nodeCode = node && node.code !== undefined ? Number(node.code) : 0;
  if (globalCode !== 0 || nodeCode !== 0) {
    const err = new Error("QQ 音乐歌单内容返回 " + (nodeCode || globalCode || "未知"));
    err.qqCode = nodeCode || globalCode;
    throw err;
  }
  const data = node && node.data && typeof node.data === "object" ? node.data : null;
  if (!data) throw new Error("QQ 音乐歌单内容为空");
  return data;
}

/** 对齐 Folia/上游 publicPlaylist：旧歌单 CGI 在国内出口对部分歌单回 4000 / 算法歌单回 10 时，改读 musicu 的 uniform_get_Dissinfo。 */
async function qqUniformPlaylistTracks(auth, disstid) {
  if (!/^[1-9]\d{0,15}$/.test(disstid)) return [];
  const out = [];
  const seen = {};
  const pageSize = 150;
  let offset = 0;
  let total = 0;
  const startedAt = Date.now();
  for (let page = 0; page < 10; page++) {
    // 国内出口单页 150 首约 8~13 秒，宿主 QuickJS 调用上限 35 秒：剩余时间不足再拉下一页就超时，
    // 已拿到的曲目先返回（对齐 Folia 的分页读取，但按移动端超时预算收敛）。
    if (page > 0 && Date.now() - startedAt > 15_000) break;
    const data = await qqUniformDissinfo(auth, disstid, offset, pageSize);
    const dirinfo = data.dirinfo || {};
    if (page === 0) {
      total = Number(data.total_song_num || dirinfo.songnum || data.songnum || 0) || 0;
      const dirId = dirinfo.id !== undefined && dirinfo.id !== null ? String(dirinfo.id) : "";
      if (dirId && dirId !== disstid) throw new Error("QQ 音乐歌单内容不匹配");
    }
    const raw = Array.isArray(data.songlist) ? data.songlist : [];
    if (!raw.length) break;
    let added = 0;
    for (let i = 0; i < raw.length; i++) {
      const track = qqTrack(raw[i]);
      if (!track || seen[track.id]) continue;
      seen[track.id] = true;
      out.push(track);
      added++;
    }
    offset += raw.length;
    const hasMore = data.hasmore === true || Number(data.hasmore) === 1;
    if (raw.length < pageSize || added === 0) break;
    if (total > 0 && offset >= total) break;
    if (total === 0 && !hasMore) break;
  }
  return out;
}

async function qqPlaylistTracksViaLegacy(current, playlistId) {
  const gtk = (current && current.gtk) || 5381;
  const headers = { Referer: "https://y.qq.com/" };
  if (current && current.cookie) headers.Cookie = qqCookieHeader(current);
  const out = [];
  const seen = {};
  const pageSize = 100;
  let offset = 0;
  for (let page = 0; page < 50; page++) {
    const url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=" +
      encodeURIComponent(playlistId) + "&format=json&g_tk=" + encodeURIComponent(String(gtk)) +
      "&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&song_begin=" + offset +
      "&song_num=" + pageSize + "&_=" + Date.now();
    const res = await req("GET", url, { headers });
    if (res.status < 200 || res.status >= 300) {
      if (page === 0) throw new Error("QQ 音乐歌单详情返回 " + res.status);
      break;
    }
    let data;
    try { data = jsonBody(res); } catch (_) {
      if (page === 0) throw new Error("QQ 音乐歌单返回格式异常");
      break;
    }
    const cdlist = Array.isArray(data.cdlist) ? data.cdlist : [];
    const info = cdlist[0] || {};
    if (page === 0 && Number(data.code) === 10) return { kind: "official", items: [] };
    if (page === 0 && Number(data.subcode || 0) === 4000 && !info.dissname) return { kind: "privacy", items: [] };
    const songs = Array.isArray(info.songlist) ? info.songlist : [];
    if (!songs.length) {
      const total = Number(info.songnum || info.song_num || info.total_song_num || info.song_count || 0) || 0;
      if (page === 0 && total > 0) return { kind: "privacy", items: [] };
      break;
    }
    let added = 0;
    for (let i = 0; i < songs.length; i++) {
      const track = qqTrack(songs[i]);
      if (!track || seen[track.id]) continue;
      seen[track.id] = true;
      out.push(track);
      added++;
    }
    offset += songs.length;
    const total = Number(info.songnum || info.song_num || info.total_song_num || info.song_count || 0) || 0;
    if (songs.length < pageSize || added === 0) break;
    if (total > 0 && offset >= total) break;
  }
  return { kind: "ok", items: out };
}

async function qqPlaylistTracks(auth, id) {
  const playlistId = String(id || "");
  if (playlistId === "profile:favorites" || playlistId === "profile:favorite") {
    if (!auth) throw new Error("请先登录QQ音乐");
    const current = await qqAuthWithRefresh(auth);
    const out = [];
    const seen = {};
    const pageSize = 100;
    let offset = 0;
    for (let page = 0; page < 50; page++) {
      let pageData;
      try {
        pageData = await qqProfileOrderSongs(current, offset, pageSize);
      } catch (err) {
        if (page === 0) throw err;
        break;
      }
      if (!pageData.items.length) break;
      let added = 0;
      for (let i = 0; i < pageData.items.length; i++) {
        const track = pageData.items[i];
        if (!track || seen[track.id]) continue;
        seen[track.id] = true;
        out.push(track);
        added++;
      }
      offset += pageData.items.length;
      if (pageData.items.length < pageSize || added === 0) break;
      if (pageData.total > 0 && offset >= pageData.total) break;
    }
    return out;
  }
  if (playlistId.indexOf("profile:dir:") === 0) {
    return qqDirPlaylistTracks(auth, playlistId.slice("profile:dir:".length));
  }
  let current = auth;
  if (current) {
    try { current = await qqAuthWithRefresh(current); } catch (_) { current = auth; }
  }
  const legacy = await qqPlaylistTracksViaLegacy(current, playlistId);
  if (legacy.kind === "ok") return legacy.items;
  if (legacy.kind === "official") {
    if (!current) throw new Error("该歌单需要登录 QQ 音乐后查看");
    return qqUniformPlaylistTracks(current, playlistId);
  }
  // 旧 CGI 隐私/空列表兜底：先匿名 musicu（公开歌单），不行再用登录凭据。
  let items = [];
  try { items = await qqUniformPlaylistTracks(null, playlistId); } catch (_) { items = []; }
  if (!items.length && current) {
    try { items = await qqUniformPlaylistTracks(current, playlistId); } catch (_) { items = []; }
  }
  if (!items.length) throw new Error("QQ 音乐歌单暂时无法读取");
  return items;
}

function neteaseSongsFromPayload(data) {
  if (!data || !neteaseIsOkCode(data)) return null;
  const result = (data.result && typeof data.result === "object") ? data.result : data;
  let songs = null;
  if (Array.isArray(result.songs)) songs = result.songs;
  else if (Array.isArray(data.songs)) songs = data.songs;
  if (!songs) return null;
  return songs.map(neteaseTrack).filter(Boolean);
}

async function searchNetease(query, auth) {
  const jar = neteaseAuthJar(auth);
  const params = { s: query, type: "1", limit: "30", offset: "0", total: "true" };
  let items = null;
  // 对齐 NeriPlayer：WEAPI cloudsearch/get/web 与 PC EAPI cloudsearch/pc 并行尝试，谁先返回可用结果就用谁；
  // 两者都不可用时再走明文接口兜底（避免弱网下串行等两次超时拖垮全局搜索）。
  const tryWeapi = (async () => {
    try {
      const res = await neteaseWeapiPost("/weapi/cloudsearch/get/web", params, jar, {}, 8000);
      if (res.status >= 200 && res.status < 300) return neteaseSongsFromPayload(jsonBody(res));
    } catch (_) {}
    return null;
  })();
  const tryEapi = (async () => {
    try {
      const eapJar = cleanJar(jar);
      const deviceId = eapJar.deviceId || randomDeviceId();
      const payload = Object.assign({}, params, { header: neteaseEapiHeader(eapJar, deviceId) });
      const res = await neteaseEapiPost("/eapi/cloudsearch/pc", payload, eapJar, 8000);
      if (res.status >= 200 && res.status < 300) return neteaseSongsFromPayload(jsonBody(res));
    } catch (_) {}
    return null;
  })();
  const [weapiItems, eapiItems] = await Promise.all([tryWeapi, tryEapi]);
  items = weapiItems || eapiItems;
  if (!items) {
    // 明文 PC 搜索兜底：返回结构与 EAPI 一致，歌曲自带 al.picUrl。
    try {
      const res = await req("GET", "https://music.163.com/api/cloudsearch/pc?s=" + encodeURIComponent(query) + "&type=1&limit=30&offset=0", {
        headers: { Referer: "https://music.163.com/", Cookie: neteaseCookieHeader(jar, { os: "pc" }) },
        timeoutMs: 8000,
      });
      if (res.status >= 200 && res.status < 300) items = neteaseSongsFromPayload(jsonBody(res));
    } catch (_) {}
  }
  if (!items) {
    const res = await req("GET", "https://music.163.com/api/search/get/web?type=1&limit=30&offset=0&s=" + encodeURIComponent(query), {
      headers: { Referer: "https://music.163.com/", Cookie: neteaseCookieForJar(jar) },
      timeoutMs: 8000,
    });
    if (res.status < 200 || res.status >= 300) throw new Error("网易云搜索返回 " + res.status);
    const data = jsonBody(res);
    if (!neteaseIsOkCode(data)) throw new Error("网易云搜索返回 " + data.code);
    items = neteaseSongsFromPayload(data) || [];
  }
  if (items && items.some((t) => !t.coverUrl)) {
    try { items = await neteaseEnrichTrackCovers(items, jar); } catch (_) {}
  }
  return items || [];
}

function neteaseArtistItem(a) {
  if (!a || typeof a !== "object") return null;
  const id = String(a.id || "");
  const name = String(a.name || "").trim();
  if (!id || !name) return null;
  const aliasList = Array.isArray(a.alias) ? a.alias : (Array.isArray(a.alia) ? a.alia : []);
  return {
    id,
    provider: "netease",
    name,
    coverUrl: neteaseCover(a.picUrl || a.img1v1Url || a.coverUrl || "", 400),
    alias: aliasList.filter(Boolean).join(" / "),
    trackCount: Number(a.musicSize || a.songSize || 0) || 0,
    albumCount: Number(a.albumSize || 0) || 0,
  };
}

function neteaseAlbumItem(a) {
  if (!a || typeof a !== "object") return null;
  const id = String(a.id || a.idStr || "");
  const name = String(a.name || "").trim();
  if (!id || !name) return null;
  const artistList = Array.isArray(a.artists) && a.artists.length ? a.artists : (a.artist ? [a.artist] : []);
  const artist = artistList.map((x) => (x && x.name) || "").filter(Boolean).join(" / ");
  let year = 0;
  if (a.publishTime) {
    const d = new Date(Number(a.publishTime));
    if (!isNaN(d.getTime())) year = d.getFullYear();
  }
  return {
    id,
    provider: "netease",
    name,
    coverUrl: neteaseCover(a.picUrl || a.blurPicUrl || a.coverUrl || "", 800),
    artist,
    artistId: String((a.artist && a.artist.id) || (artistList[0] && artistList[0].id) || ""),
    trackCount: Number(a.size || a.songCount || 0) || 0,
    publishYear: year,
  };
}

async function neteaseSearchByType(query, type, limit, auth) {
  const jar = neteaseAuthJar(auth);
  const url = "https://music.163.com/api/search/get/web?type=" + encodeURIComponent(String(type)) +
    "&limit=" + encodeURIComponent(String(limit || 15)) + "&offset=0&s=" + encodeURIComponent(query);
  const res = await req("GET", url, {
    headers: {
      Referer: "https://music.163.com/",
      Cookie: neteaseCookieHeader(jar, { os: "pc" }),
    },
    timeoutMs: 8000,
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云搜索返回 " + res.status);
  const data = jsonBody(res);
  if (!neteaseIsOkCode(data)) throw new Error("网易云搜索返回 " + data.code);
  return (data && data.result && typeof data.result === "object") ? data.result : {};
}

async function searchNeteaseArtists(query, auth) {
  const result = await neteaseSearchByType(query, 100, 15, auth);
  return (Array.isArray(result.artists) ? result.artists : []).map(neteaseArtistItem).filter(Boolean);
}

async function searchNeteaseAlbums(query, auth) {
  const result = await neteaseSearchByType(query, 10, 15, auth);
  return (Array.isArray(result.albums) ? result.albums : []).map(neteaseAlbumItem).filter(Boolean);
}

function qqArtistItem(id, mid, name, cover, extra) {
  const m = String(mid || "").trim();
  const n = String(name || "").trim();
  if (!n || (!m && !id)) return null;
  const rawCover = String(cover || "").trim() ||
    (m ? "https://y.gtimg.cn/music/photo_new/T001R300x300M000" + m + ".jpg?max_age=2592000" : "");
  return Object.assign({
    id: m || String(id || ""),
    provider: "qq",
    name: n,
    coverUrl: qqSizedCover(rawCover, 400),
    alias: "",
    trackCount: 0,
    albumCount: 0,
  }, extra || {});
}

function qqAlbumItem(id, mid, name, artist, cover, extra) {
  const m = String(mid || "").trim();
  const n = String(name || "").trim();
  if (!n || (!m && !id)) return null;
  const rawCover = String(cover || "").trim() || (m ? "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + m + ".jpg?max_age=2592000" : "");
  return Object.assign({
    id: m || String(id || ""),
    provider: "qq",
    name: n,
    coverUrl: qqSizedCover(rawCover, 800),
    artist: String(artist || "").trim(),
    artistId: "",
    trackCount: 0,
    publishYear: 0,
  }, extra || {});
}

async function fetchQqSearchList(query, auth) {
  const url = "https://c.y.qq.com/soso/fcgi-bin/search_cp?ct=24&qqmusic_ver=1298&remoteplace=txt.yqq.song&t=0&aggr=1&cr=1&lossless=0&flag_qc=0&p=1&n=30&w=" +
    encodeURIComponent(query) + "&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
  const headers = { Referer: "https://y.qq.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = await req("GET", url, { headers, timeoutMs: 8000 });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐搜索返回 " + res.status);
  const data = jsonBody(res);
  return (data.data && data.data.song && Array.isArray(data.data.song.list)) ? data.data.song.list : [];
}

async function searchQq(query, auth) {
  const list = await fetchQqSearchList(query, auth);
  return list.map(qqTrack).filter(Boolean);
}

async function fetchQqSmartbox(query, auth) {
  const url = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?format=json&inCharset=utf-8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&uin=0&key=" +
    encodeURIComponent(query);
  const headers = { Referer: "https://y.qq.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = await req("GET", url, { headers, timeoutMs: 8000 });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐搜索联想返回 " + res.status);
  const data = jsonBody(res);
  if (Number(data.code || 0) !== 0) throw new Error("QQ 音乐搜索联想返回 " + data.code);
  return (data && data.data && typeof data.data === "object") ? data.data : {};
}

function mergeQqArtists(smart, list) {
  const seen = new Set();
  const out = [];
  const push = (item) => {
    if (!item || seen.has(item.id)) return;
    seen.add(item.id);
    out.push(item);
  };
  const singers = smart && smart.singer && Array.isArray(smart.singer.itemlist) ? smart.singer.itemlist : [];
  singers.forEach((s) => push(qqArtistItem(s.id, s.mid, s.name || s.singer, s.pic)));
  (Array.isArray(list) ? list : []).forEach((song) => {
    const arr = Array.isArray(song.singer) ? song.singer : [];
    arr.forEach((s) => push(qqArtistItem(s.id, s.mid, s.name, "")));
  });
  return out;
}

function mergeQqAlbums(smart, list) {
  const seen = new Set();
  const out = [];
  const push = (item) => {
    if (!item || seen.has(item.id)) return;
    seen.add(item.id);
    out.push(item);
  };
  const albums = smart && smart.album && Array.isArray(smart.album.itemlist) ? smart.album.itemlist : [];
  albums.forEach((a) => push(qqAlbumItem(a.id, a.mid, a.name, a.singer, a.pic)));
  (Array.isArray(list) ? list : []).forEach((song) => {
    const mid = String(song.albummid || "");
    if (!mid) return;
    const artist = (Array.isArray(song.singer) ? song.singer : []).map((s) => (s && s.name) || "").filter(Boolean).join(" / ");
    push(qqAlbumItem(song.albumid, mid, song.albumname, artist, ""));
  });
  return out;
}

async function searchQqBundle(query, auth) {
  const [songsRes, smartRes] = await Promise.allSettled([
    fetchQqSearchList(query, auth),
    fetchQqSmartbox(query, auth),
  ]);
  const list = songsRes.status === "fulfilled" ? songsRes.value : [];
  const smart = smartRes.status === "fulfilled" ? smartRes.value : {};
  if (songsRes.status === "rejected" && smartRes.status === "rejected") throw songsRes.reason || smartRes.reason;
  return {
    tracks: list.map(qqTrack).filter(Boolean),
    artists: mergeQqArtists(smart, list).slice(0, 30),
    albums: mergeQqAlbums(smart, list).slice(0, 30),
  };
}

async function neteaseArtistTracks(auth, id) {
  const jar = neteaseAuthJar(auth);
  const url = "https://music.163.com/api/artist/top/song?id=" + encodeURIComponent(String(id));
  const res = await req("GET", url, {
    headers: {
      Referer: "https://music.163.com/",
      Cookie: neteaseCookieHeader(jar, { os: "pc" }),
    },
    timeoutMs: 8000,
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云歌手歌曲返回 " + res.status);
  const data = jsonBody(res);
  if (!neteaseIsOkCode(data)) throw new Error("网易云歌手歌曲返回 " + data.code);
  let tracks = (Array.isArray(data.songs) ? data.songs : []).map(neteaseTrack).filter(Boolean);
  if (!tracks.length) {
    try {
      const alt = await neteaseApiGet("/api/v1/artist/" + encodeURIComponent(String(id)), jar);
      if (alt.status >= 200 && alt.status < 300) {
        const altData = jsonBody(alt);
        const hot = Array.isArray(altData.hotSongs) ? altData.hotSongs : [];
        tracks = hot.map(neteaseTrack).filter(Boolean);
      }
    } catch (_) {}
  }
  if (tracks.some((t) => !t.coverUrl)) {
    try { tracks = await neteaseEnrichTrackCovers(tracks, jar); } catch (_) {}
  }
  return tracks;
}

async function neteaseAlbumTracks(auth, id) {
  const jar = neteaseAuthJar(auth);
  const res = await neteaseApiGet("/api/v1/album/" + encodeURIComponent(String(id)), jar);
  if (res.status < 200 || res.status >= 300) throw new Error("网易云专辑歌曲返回 " + res.status);
  const data = jsonBody(res);
  const tracks = (Array.isArray(data.songs) ? data.songs : []).map(neteaseTrack).filter(Boolean);
  if (!tracks.length && data.code !== undefined && Number(data.code) !== 200 && Number(data.code) !== 0) {
    throw new Error("网易云专辑歌曲返回 " + data.code);
  }
  return tracks;
}

function qqMusicuNode(parsed) {
  const data = parsed && typeof parsed === "object" ? parsed : {};
  const node = data.req || data.req_0 || data.singerSongList || data.albumSongList || data;
  if (!node || typeof node !== "object") return { node: {}, code: -1, msg: "" };
  const code = node.code !== undefined ? Number(node.code) : (data.code !== undefined ? Number(data.code) : 0);
  return { node, code, msg: node.msg || node.message || "" };
}

async function qqArtistTracks(auth, id) {
  const mid = String(id || "").trim();
  if (!mid) throw new Error("缺少歌手 mid");
  const result = await qqMusicuPost(auth || null, "musichall.song_list_server", "GetSingerSongList", {
    order: 1,
    singerMid: mid,
    begin: 0,
    num: 30,
  });
  const top = result.data && result.data.code !== undefined ? Number(result.data.code) : 0;
  const node = result.data && result.data.req ? result.data.req : null;
  const code = node && node.code !== undefined ? Number(node.code) : top;
  if (top !== 0 || code !== 0) throw new Error("QQ 音乐歌手歌曲返回 " + (code || top || "未知"));
  const list = node && node.data && Array.isArray(node.data.songList) ? node.data.songList : [];
  return list.map((item) => qqTrack(item && item.songInfo ? item.songInfo : item)).filter(Boolean);
}

async function qqAlbumTracks(auth, id) {
  const mid = String(id || "").trim();
  if (!mid) throw new Error("缺少专辑 mid");
  const result = await qqMusicuPost(auth || null, "music.musichallAlbum.AlbumSongList", "GetAlbumSongList", {
    albumMid: mid,
    begin: 0,
    num: 30,
    order: 0,
  });
  const u = qqMusicuNode(result.data);
  if (u.code !== 0) throw new Error("QQ 音乐专辑歌曲返回 " + (u.code || "未知"));
  const list = u.node && u.node.data && Array.isArray(u.node.data.songList) ? u.node.data.songList : [];
  return list.map((item) => qqTrack(item && item.songInfo ? item.songInfo : item)).filter(Boolean);
}


async function neteaseLyrics(auth, id) {
  const url = "https://music.163.com/api/song/lyric?id=" + encodeURIComponent(String(id)) + "&lv=1&kv=1&tv=-1";
  const headers = { Referer: "https://music.163.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = await req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云歌词接口返回 " + res.status);
  const data = jsonBody(res);
  return { lyrics: (data.lrc && data.lrc.lyric) || "", translation: (data.tlyric && data.tlyric.lyric) || "", provider: "netease" };
}

function decodeMaybeBase64(text) {
  const raw = String(text || "");
  if (!raw) return "";
  if (/^[A-Za-z0-9+/=\s]+$/.test(raw) && raw.replace(/\s/g, "").length % 4 === 0) {
    try {
      const binary = atob(raw.replace(/\s/g, ""));
      let allBytes = true;
      for (let i = 0; i < binary.length; i++) {
        if (binary.charCodeAt(i) > 255) { allBytes = false; break; }
      }
      if (!allBytes) return binary;
      if (typeof TextDecoder !== "undefined") {
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i) & 0xff;
        return new TextDecoder().decode(bytes);
      }
      return binary;
    } catch (_) {}
  }
  return raw;
}

async function qqLyrics(auth, info) {
  const mid = String((info && (info.songmid || info.mid)) || "");
  if (!mid) return { lyrics: "", translation: "", provider: "qq" };
  let current = auth;
  if (current) {
    try { current = await qqAuthWithRefresh(current); } catch (_) { current = auth; }
  }
  const url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=" + encodeURIComponent(mid) +
    "&format=json&nobase64=0&g_tk=5381&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
  const headers = { Referer: "https://y.qq.com/" };
  if (current) headers.Cookie = qqCookieHeader(current);
  const res = await req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐歌词接口返回 " + res.status);
  const data = jsonBody(res);
  return { lyrics: decodeMaybeBase64(data.lyric || ""), translation: decodeMaybeBase64(data.trans || ""), provider: "qq" };
}

const ARCHIVE_COLLECTIONS = [
  { id: "librivoxaudio", name: "有声书" },
  { id: "opensource_audio", name: "开源音频" },
  { id: "netlabels", name: "独立厂牌" },
  { id: "audio_music", name: "音乐" },
];

function archiveText(value) {
  if (Array.isArray(value)) return value.map(archiveText).filter(Boolean).join(" / ");
  return value === undefined || value === null ? "" : String(value).trim();
}

async function archiveGetJson(url) {
  if (!String(url).startsWith("https://")) throw new Error("音频接口必须使用 HTTPS");
  const res = await req("GET", url, {});
  if (res.status < 200 || res.status >= 300) throw new Error("音频接口返回 " + res.status);
  return jsonBody(res);
}

async function archiveSearchDocs(query, sort, rows) {
  const terms = [];
  const q = String(query || "").trim();
  if (q) terms.push(q);
  if (sort === "date") terms.push("sort:date desc");
  else if (sort === "downloads") terms.push("sort:downloads desc");
  const fields = ["identifier", "title", "creator", "description", "year", "downloads"]
    .map((f) => "fl[]=" + encodeURIComponent(f)).join("&");
  const url = "https://archive.org/advancedsearch.php?q=" +
    encodeURIComponent(terms.join(" AND ") || "*:*") + "&" + fields +
    "&rows=" + encodeURIComponent(String(rows || 20)) + "&page=1&output=json";
  const data = await archiveGetJson(url);
  const docs = data && data.response && Array.isArray(data.response.docs) ? data.response.docs : [];
  return docs.filter((doc) => archiveText(doc && doc.identifier));
}

async function archiveMetadata(identifier) {
  const id = String(identifier || "").trim();
  if (!id) throw new Error("缺少音频条目标识");
  return await archiveGetJson("https://archive.org/metadata/" + encodeURIComponent(id));
}

function archiveCover(identifier) {
  return identifier ? "https://archive.org/services/img/" + encodeURIComponent(identifier) : "";
}

function archiveWorkFromDoc(doc) {
  const identifier = archiveText(doc && doc.identifier);
  const title = archiveText(doc && doc.title) || identifier;
  return {
    id: identifier,
    title,
    artist: archiveText(doc && doc.creator),
    album: archiveText(doc && doc.year),
    cover: archiveCover(identifier),
    stream: "",
    duration_seconds: null,
  };
}

function archiveAudioFiles(meta) {
  const identifier = archiveText(meta && meta.identifier) || archiveText(meta && meta.metadata && meta.metadata.identifier);
  const itemTitle = archiveText(meta && meta.metadata && meta.metadata.title) || identifier;
  const creator = archiveText(meta && meta.metadata && meta.metadata.creator);
  const files = Array.isArray(meta && meta.files) ? meta.files : [];
  const out = [];
  for (const file of files) {
    const name = archiveText(file && file.name);
    if (!/\.(mp3|m4a|ogg|opus|flac)$/i.test(name)) continue;
    const format = archiveText(file && file.format).toLowerCase();
    if (format.indexOf("64kbps") >= 0 || format.indexOf("64 kbps") >= 0) continue;
    const seconds = Math.round(Number(archiveText(file && file.length)) || 0);
    out.push({
      identifier,
      name,
      title: archiveText(file && file.title) || name.replace(/\.[^.]+$/, ""),
      artist: archiveText(file && file.artist) || creator,
      album: itemTitle,
      cover: archiveCover(identifier),
      stream: "https://archive.org/download/" + encodeURIComponent(identifier) + "/" +
        name.split("/").map(encodeURIComponent).join("/"),
      duration_seconds: seconds > 0 ? seconds : null,
    });
  }
  return out;
}

function archiveMime(name) {
  const ext = String(name || "").toLowerCase().split(".").pop();
  if (ext === "m4a") return "audio/mp4";
  if (ext === "ogg" || ext === "opus") return "audio/ogg";
  if (ext === "flac") return "audio/flac";
  return "audio/mpeg";
}

function archivePlaylist(id, name) {
  return { id, provider: "archive", name, coverUrl: "", trackCount: 0, creator: "Internet Archive" };
}

function archiveMusicTrack(doc) {
  const identifier = archiveText(doc && doc.identifier);
  const title = archiveText(doc && doc.title) || identifier;
  const artist = archiveText(doc && doc.creator);
  return {
    id: "archive:" + identifier,
    source: "archive",
    provider: "archive",
    info: { identifier, name: title, singer: artist, albumName: "Internet Archive", interval: "0" },
    title,
    artist,
    album: "Internet Archive",
    coverUrl: archiveCover(identifier),
    duration: 0,
  };
}

providers.register("media.home", {
  async accounts() {
    const out = [];
    for (const provider of PROVIDERS) {
      const auth = getAuth(provider);
      if (provider === "netease" && auth && !auth.profileChecked) {
        const hydrated = await hydrateNeteaseProfile(auth);
        out.push(neteaseAccountFromAuth(hydrated));
        continue;
      }
      out.push({
        provider,
        label: provider === "netease" ? "网易云音乐" : "QQ 音乐",
        loggedIn: Boolean(auth),
        uid: auth ? auth.uid || "" : "",
        nickname: auth ? auth.nickname || "" : "",
        avatarUrl: auth ? auth.avatarUrl || "" : "",
      });
    }
    out.push({
      provider: "archive",
      label: "免费音频",
      loggedIn: true,
      uid: "archive",
      nickname: "Internet Archive",
      avatarUrl: "",
    });
    return { accounts: out };
  },

  async loginQr(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (provider === "netease") return neteaseLoginQr();
    if (provider === "qq") return qqLoginQr();
    throw new Error("不支持的登录平台：" + provider);
  },

  async loginPoll(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (provider === "netease") return pollNetease(payload);
    if (provider === "qq") return pollQq(payload);
    throw new Error("不支持的登录平台：" + provider);
  },

  async logout(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (PROVIDERS.indexOf(provider) < 0) throw new Error("不支持的登录平台：" + provider);
    clearAuth(provider);
    storage.set("login." + provider, null);
    return { ok: true };
  },

  async playlists(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (provider === "archive") {
      return { provider, items: ARCHIVE_COLLECTIONS.map((c) => archivePlaylist(c.id, c.name)) };
    }
    const auth = getAuth(provider);
    if (!auth) throw new Error("请先登录" + (provider === "netease" ? "网易云音乐" : "QQ 音乐"));
    if (provider === "netease") return { provider, items: await neteasePlaylists(auth) };
    if (provider === "qq") return { provider, items: await qqPlaylists(auth) };
    throw new Error("不支持的登录平台：" + provider);
  },

  async recommended(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (provider === "archive") {
      return { provider, items: ARCHIVE_COLLECTIONS.map((c) => archivePlaylist(c.id, c.name)) };
    }
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await neteaseRecommended(auth) };
    if (provider === "qq") return { provider, items: await qqRecommended(auth) };
    throw new Error("不支持的推荐平台：" + provider);
  },

  async playlistTracks(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const id = String((payload && payload.id) || "");
    if (!id) throw new Error("缺少歌单 ID");
    if (provider === "archive") {
      const docs = await archiveSearchDocs("collection:" + id, "", 20);
      return { provider, items: docs.map(archiveMusicTrack) };
    }
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await neteasePlaylistTracks(auth, id) };
    if (provider === "qq") return { provider, items: await qqPlaylistTracks(auth, id) };
    throw new Error("不支持的登录平台：" + provider);
  },

  async lyrics(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const track = payload && payload.track && typeof payload.track === "object" ? payload.track : {};
    const info = track.info && typeof track.info === "object" ? track.info : {};
    const auth = getAuth(provider);
    if (provider === "archive") return { lyrics: "", translation: "", provider: "archive" };
    if (provider === "netease") {
      const id = String(info.id || track.id || "").replace(/^wy:/, "");
      return await neteaseLyrics(auth, id);
    }
    if (provider === "qq") return await qqLyrics(auth, info);
    throw new Error("不支持的歌词平台：" + provider);
  },

  async search(payload) {
    const query = String((payload && payload.query) || "").trim();
    const provider = String((payload && payload.provider) || "netease").toLowerCase();
    if (!query) return { provider, items: [], artists: [], albums: [] };
    if (provider === "all") {
      // 全局搜索：并行检索歌曲（网易云 / QQ 音乐 / 免费音频）、歌手与专辑（网易云 / QQ 音乐），任一来源失败不影响其他来源结果。
      const [wySongs, qqBundle, archive, wyArtists, wyAlbums] = await Promise.allSettled([
        searchNetease(query, getAuth("netease")),
        searchQqBundle(query, getAuth("qq")),
        archiveSearchDocs(query, "", 12).then((docs) => docs.map(archiveMusicTrack)),
        searchNeteaseArtists(query, getAuth("netease")),
        searchNeteaseAlbums(query, getAuth("netease")),
      ]);
      const items = [];
      const appendTracks = (res, limit) => {
        if (res.status === "fulfilled" && Array.isArray(res.value)) {
          for (let i = 0; i < res.value.length && i < limit; i++) items.push(res.value[i]);
        }
      };
      appendTracks(wySongs, 12);
      if (qqBundle.status === "fulfilled" && qqBundle.value && Array.isArray(qqBundle.value.tracks)) {
        for (let i = 0; i < qqBundle.value.tracks.length && i < 12; i++) items.push(qqBundle.value.tracks[i]);
      }
      appendTracks(archive, 8);

      const artists = [];
      const appendArtists = (list, limit) => {
        if (!Array.isArray(list)) return;
        for (let i = 0; i < list.length && i < limit; i++) {
          const item = list[i];
          if (!item || artists.some((x) => x.provider === item.provider && x.id === item.id)) continue;
          artists.push(item);
        }
      };
      if (wyArtists.status === "fulfilled") appendArtists(wyArtists.value, 12);
      if (qqBundle.status === "fulfilled" && qqBundle.value) appendArtists(qqBundle.value.artists, 12);

      const albums = [];
      const appendAlbums = (list, limit) => {
        if (!Array.isArray(list)) return;
        for (let i = 0; i < list.length && i < limit; i++) {
          const item = list[i];
          if (!item || albums.some((x) => x.provider === item.provider && x.id === item.id)) continue;
          albums.push(item);
        }
      };
      if (wyAlbums.status === "fulfilled") appendAlbums(wyAlbums.value, 12);
      if (qqBundle.status === "fulfilled" && qqBundle.value) appendAlbums(qqBundle.value.albums, 12);

      if (!items.length && !artists.length && !albums.length) {
        const errors = [wySongs, qqBundle, archive, wyArtists, wyAlbums].filter((r) => r.status === "rejected");
        if (errors.length === 5) {
          const reason = errors[0].reason;
          throw new Error((reason && reason.message) || "音乐搜索失败");
        }
      }
      return { provider: "all", items, artists, albums };
    }
    if (provider === "archive") {
      const docs = await archiveSearchDocs(query, "", 20);
      return { provider, items: docs.map(archiveMusicTrack) };
    }
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await searchNetease(query, auth) };
    if (provider === "qq") return { provider, items: await searchQq(query, auth) };
    throw new Error("不支持的搜索平台：" + provider);
  },

  async artistTracks(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const id = String((payload && payload.id) || "").trim();
    if (!id) throw new Error("缺少歌手 ID");
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await neteaseArtistTracks(auth, id) };
    if (provider === "qq") return { provider, items: await qqArtistTracks(auth, id) };
    throw new Error("不支持的歌手平台：" + provider);
  },

  async albumTracks(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const id = String((payload && payload.id) || "").trim();
    if (!id) throw new Error("缺少专辑 ID");
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await neteaseAlbumTracks(auth, id) };
    if (provider === "qq") return { provider, items: await qqAlbumTracks(auth, id) };
    throw new Error("不支持的专辑平台：" + provider);
  },
});

export const __test = {
  weapiEncrypt,
  weapiRsaEncrypt,
  aesCbcPkcs7,
  aesEcbPkcs7,
  base64FromBytes,
  bytesToHexUpper,
  md5Hex,
  eapiEncrypt,
  utf8Bytes,
  neteaseEapiPost,
  neteaseQrApp,
  neteaseQrWeapi,
  neteaseQrApi,
  neteaseLoginQr,
  pollNetease,
  stripNeteaseDeviceCookies,
  qqLoginQr,
  pollQq,
  parsePtuiCb,
  neteasePlaylists,
  qqPlaylists,
  neteasePlaylistTracks,
  qqPlaylistTracks,
  neteaseRecommended,
  qqRecommended,
  searchNetease,
  neteasePlaylistItem,
  qqProfileOrderPlaylists,
  qqProfileOrderSongs,
  qqAuthWithRefresh,
  qqRefreshAuth,
  applyQqCredential,
  getAuth,
  setAuth,
  clearAuth,
  parseCookies,
  cookieString,
  hash33,
  gtkFromKey,
  qqTrack,
  neteaseTrack,
  qqPlaylistItem,
  qqSizedCover,
  neteaseCover,
};

export default {
  async activate(ctx) {
    ctx.sources.register({
      async search(query, options) {
        const q = String(query || "").trim();
        if (!q) return { items: [] };
        const rows = Number(options && options.limit) || 20;
        const sort = String((options && options.sort) || "default");
        const docs = await archiveSearchDocs(q, sort, Math.min(Math.max(rows, 1), 50));
        return { items: docs.map(archiveWorkFromDoc) };
      },

      async getDetail(id) {
        const identifier = String(id || "").trim();
        const meta = await archiveMetadata(identifier);
        const title = archiveText(meta && meta.metadata && meta.metadata.title) || identifier;
        const creator = archiveText(meta && meta.metadata && meta.metadata.creator);
        return {
          id: identifier,
          title,
          artist: creator,
          album: archiveText(meta && meta.metadata && meta.metadata.year),
          cover: archiveCover(identifier),
          stream: "",
          tracks: archiveAudioFiles(meta).map((file) => ({
            id: identifier + "/" + file.name,
            work_id: identifier,
            title: file.title,
            artist: file.artist || creator,
            album: title,
            cover: archiveCover(identifier),
            stream: file.stream,
            duration: file.duration_seconds || 0,
            duration_seconds: file.duration_seconds,
          })),
        };
      },

      async getTracks(workId) {
        const identifier = String(workId || "").trim();
        const meta = await archiveMetadata(identifier);
        return {
          items: archiveAudioFiles(meta).map((file) => ({
            id: identifier + "/" + file.name,
            work_id: identifier,
            title: file.title,
            artist: file.artist,
            album: file.album,
            cover: file.cover,
            stream: file.stream,
            duration: file.duration_seconds || 0,
            duration_seconds: file.duration_seconds,
          })),
        };
      },

      async getStream(track, quality, payload) {
        const source = String((track && (track.source || track.provider)) || "").toLowerCase();
        const rawId = String((track && track.id) || "");
        const isCommercial = ["wy", "tx", "kw", "kg", "mg", "netease", "qq"].includes(source);
        if (isCommercial) {
          if (!__mytLxSources) throw new Error("内置落雪音源内核未初始化");
          return __mytLxSources.getStream(track, quality, payload);
        }
        let raw = rawId;
        if (raw.startsWith("archive:")) raw = raw.slice(8);
        if (!raw) throw new Error("缺少音频轨道 ID");
        if (raw.indexOf("/") >= 0) {
          const slash = raw.indexOf("/");
          const identifier = raw.slice(0, slash);
          const name = raw.slice(slash + 1);
          return {
            url: "https://archive.org/download/" + encodeURIComponent(identifier) + "/" +
              name.split("/").map(encodeURIComponent).join("/"),
            mime: archiveMime(name),
            quality: quality || "standard",
          };
        }
        const meta = await archiveMetadata(raw);
        const files = archiveAudioFiles(meta);
        if (!files.length) throw new Error("该音频条目没有可播放文件");
        return { url: files[0].stream, mime: archiveMime(files[0].name), quality: quality || "standard" };
      },

      async getLyrics() {
        return null;
      },

      async getCover(track) {
        let raw = String((track && track.id) || "");
        if (raw.startsWith("archive:")) raw = raw.slice(8);
        const identifier = raw.split("/")[0];
        return { url: archiveCover(identifier) };
      },

      async getPlaylists(query) {
        const q = String(query || "").trim();
        const all = ARCHIVE_COLLECTIONS.map((c) => ({
          id: "collection:" + c.id,
          title: c.name,
          artist: "Internet Archive",
          album: "",
          cover: "",
          stream: "",
        }));
        if (!q) return { items: all };
        const matched = all.filter((item) => item.title.indexOf(q) >= 0);
        return { items: matched.length ? matched : all };
      },
    });
  },
};
