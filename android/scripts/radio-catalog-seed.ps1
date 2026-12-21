#requires -Version 7
<#
.SYNOPSIS
  生成 Android 电台目录的内置种子（catalog_seed.json）。

.DESCRIPTION
  按与 App 在线刷新相同的口径，从公开网络目录尽量多地收集 HTTP/HTTPS 直播流，去重后写成
  RadioParsing.encodeStations 同构的 JSON 数组，供 RadioRepository 离线兜底与在线刷新合并：
    - COOL Radio 公开目录 https://cooltv.top/radio_public.json（多源聚合，优先 HTTPS，缺失时回退 HTTP 流）
    - radio-browser API（全球热门 + 国家 + 标签 + 语言切片，hidebroken=true，不限制 is_https）
    - GitHub deroverda/recommended-radio-streams（CC0-1.0，经 jsDelivr / Stately 镜像）
  去重键与 Kotlin RadioParsing.stationKeys 一致：URL、归一化主页、归一化台名；
  优先级：COOL Radio > radio-browser > deroverda，重复条目保留先出现者；
  同一台同时有 HTTP/HTTPS 时优先 HTTPS。

.EXAMPLE
  pwsh -File android/scripts/radio-catalog-seed.ps1 -Refresh
#>
param(
    [string]$OutFile = (Join-Path $PSScriptRoot '..\app\src\main\assets\radio\catalog_seed.json'),
    [string]$CacheDir = (Join-Path $env:TEMP 'myt-radio-seed-cache'),
    [switch]$Refresh,
    [int]$TopPages = 10,
    [int]$MaxLanguages = 90,
    [int]$MaxTags = 90
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$ua = 'MyTranscript-Android/0.1'
$browserUa = 'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36'

New-Item -ItemType Directory -Force -Path $CacheDir | Out-Null
# 缓存目录带协议版本后缀：旧目录 `rb` 是 is_https=true 的仅 HTTPS 切片，不能与新策略混用。
$rbDir = Join-Path $CacheDir 'rb-all-v1'
$deroDir = Join-Path $CacheDir 'dero'
New-Item -ItemType Directory -Force -Path $rbDir, $deroDir | Out-Null

function Get-CachedText {
    param([string]$Url, [string]$Path, [hashtable]$Headers = @{}, [string]$Referer = '')
    if (-not $Refresh -and (Test-Path -LiteralPath $Path) -and (Get-Item -LiteralPath $Path).Length -gt 20) {
        return [IO.File]::ReadAllText($Path, [Text.Encoding]::UTF8)
    }
    $h = @{ 'User-Agent' = $ua }
    foreach ($k in $Headers.Keys) { $h[$k] = $Headers[$k] }
    if ($Referer) { $h['Referer'] = $Referer }
    $last = $null
    for ($i = 0; $i -lt 3; $i++) {
        try {
            $r = Invoke-WebRequest -Uri $Url -Headers $h -TimeoutSec 60
            $text = if ($r.Content -is [byte[]]) { [Text.Encoding]::UTF8.GetString($r.Content) } else { [string]$r.Content }
            if ($text.Length -gt 20) {
                [IO.File]::WriteAllText($Path, $text, [Text.UTF8Encoding]::new($false))
                return $text
            }
        } catch { $last = $_.Exception.Message; Start-Sleep -Milliseconds (500 * ($i + 1)) }
    }
    if (Test-Path -LiteralPath $Path) { return [IO.File]::ReadAllText($Path, [Text.Encoding]::UTF8) }
    throw "fetch failed: $Url ($last)"
}

function Get-JavaHash([string]$Text) {
    [uint64]$h = 0
    foreach ($ch in $Text.ToCharArray()) {
        [uint64]$code = [int]$ch
        $h = (([uint64]31 * $h) + $code) % [uint64]4294967296
    }
    if ($h -ge [uint64]2147483648) { return [int]($h - [uint64]4294967296) }
    return [int]$h
}

function Get-JavaHex([string]$Text) {
    $n = Get-JavaHash $Text
    if ($n -lt 0) { return ('{0:x8}' -f ($n + 0x100000000)) }
    return ('{0:x}' -f $n)
}

function Get-NormName([string]$Text) {
    if (-not $Text) { return '' }
    return (($Text.Trim().ToLowerInvariant() -replace '[^\p{L}\p{N}]+', ' ').Trim())
}

function Get-HomeKey([string]$Text) {
    if (-not $Text) { return '' }
    $v = $Text.Trim().ToLowerInvariant()
    $v = $v -replace '^https?://', ''
    $v = $v -replace '^www\.', ''
    return $v.TrimEnd('/')
}

function Test-HttpsUrl([string]$Url) {
    if (-not $Url) { return $false }
    $t = $Url.Trim()
    if (-not $t.StartsWith('https://', [StringComparison]::OrdinalIgnoreCase)) { return $false }
    if ($t.Length -le 8 -or $t -match '[\s\x00-\x1f]') { return $false }
    $hostPart = ($t.Substring(8) -split '[/?#]', 2)[0]
    return ($hostPart.Length -gt 0 -and -not $hostPart.StartsWith(':') -and -not $hostPart.StartsWith('@'))
}

function Test-HttpUrl([string]$Url) {
    if (-not $Url) { return $false }
    $t = $Url.Trim()
    $lower = $t.ToLowerInvariant()
    if (-not ($lower.StartsWith('http://') -or $lower.StartsWith('https://'))) { return $false }
    if ($t.Length -le 8 -or $t -match '[\s\x00-\x1f]') { return $false }
    $hostPart = ($t.Substring($t.IndexOf('://') + 3) -split '[/?#]', 2)[0]
    return ($hostPart.Length -gt 0 -and -not $hostPart.StartsWith(':') -and -not $hostPart.StartsWith('@'))
}

function Get-InferCodec([string]$Url) {
    if (-not $Url) { return '' }
    $p = ($Url -split '[?#]', 2)[0].ToLowerInvariant()
    if ($p.Contains('.m3u8')) { return 'HLS' }
    if ($p.Contains('.mp3')) { return 'MP3' }
    if ($p.Contains('.aac')) { return 'AAC' }
    if ($p.Contains('.ogg')) { return 'OGG' }
    if ($p.Contains('.flac')) { return 'FLAC' }
    return ''
}

function Get-InferBitrate([string]$Url) {
    if (-not $Url) { return 0 }
    $m = [regex]::Match($Url, '(?:^|[^0-9])(\d{2,3})k(?:[^0-9]|$)', [Text.RegularExpressions.RegexOptions]::IgnoreCase)
    if (-not $m.Success) { return 0 }
    $n = 0
    if ([int]::TryParse($m.Groups[1].Value, [ref]$n) -and $n -ge 16 -and $n -le 640) { return $n }
    return 0
}

function Get-CoolTvTags([string]$Category) {
    $c = ("$Category" -replace '\s+', ' ').Trim()
    if (-not $c) { return 'music' }
    $tags = [System.Collections.Generic.List[string]]::new()
    if ($c -match '新闻|财经|体育') { $tags.Add('news'); $tags.Add('talk') }
    elseif ($c -eq '综合' -or $c -eq '交通' -or $c -eq '电视' -or $c -eq '网络') { $tags.Add('talk'); $tags.Add('music') }
    $musicHint = '音乐|流行|摇滚|爵士|电子|舞曲|古典|轻音乐|氛围|世界|怀旧|节日|乡村|嘻哈|说唱|节奏布鲁斯|另类|独立|拉丁|泰语|儿童|金曲'
    if ($c -match $musicHint -or $tags.Count -eq 0) { $tags.Add('music') }
    $tags.Add($c)
    $seen = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    $out = [System.Collections.Generic.List[string]]::new()
    foreach ($t in $tags) {
        $t = $t.Trim()
        if ($t -and $seen.Add($t)) { $out.Add($t) }
    }
    return ($out -join ', ')
}

$stations = [System.Collections.Generic.List[object]]::new()
$seenKeys = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$sourceStats = [ordered]@{}

function Add-Station {
    param(
        [string]$Source, [string]$Id, [string]$Name, [string]$Url, [string]$Tags = '',
        [string]$Country = '', [string]$City = '', [string]$Favicon = '',
        [string]$Codec = '', [int]$Bitrate = 0, [string]$SiteHome = ''
    )
    if (-not $Name -or -not $Name.Trim()) { return $false }
    if (-not (Test-HttpUrl $Url)) { return $false }
    $name = (($Name -replace '\s+', ' ').Trim())
    if ($name.Length -gt 120) { $name = $name.Substring(0, 120) }
    $url = $Url.Trim()
    $keys = [System.Collections.Generic.List[string]]::new()
    $keys.Add('url:' + $url.ToLowerInvariant())
    $homeKey = Get-HomeKey $SiteHome
    if ($homeKey) { $keys.Add('home:' + $homeKey) }
    $nameKey = Get-NormName $name
    if ($nameKey) { $keys.Add('name:' + $nameKey) }
    foreach ($k in $keys) { if ($seenKeys.Contains($k)) { return $false } }
    foreach ($k in $keys) { [void]$seenKeys.Add($k) }
    $countryClean = (("$Country" -replace '\s+', ' ').Trim())
    $cityClean = (("$City" -replace '\s+', ' ').Trim())
    $tagsClean = (("$Tags" -replace '\s+', ' ').Trim())
    $fav = if (Test-HttpsUrl "$Favicon") { "$Favicon".Trim() } else { '' }
    $siteHomeClean = if (Test-HttpUrl "$SiteHome") { "$SiteHome".Trim() } else { '' }
    if (-not $Codec) { $Codec = Get-InferCodec $url }
    if (-not $Bitrate) { $Bitrate = Get-InferBitrate $url }
    $stations.Add([ordered]@{
        stationuuid = $Id
        name = $name
        url_resolved = $url
        tags = $tagsClean
        country = $countryClean
        city = $cityClean
        favicon = $fav
        codec = $Codec
        bitrate = [int]$Bitrate
        homepage = $siteHomeClean
        builtin = $false
    })
    if (-not $sourceStats.Contains($Source)) { $sourceStats[$Source] = 0 }
    $sourceStats[$Source] = [int]$sourceStats[$Source] + 1
    return $true
}

# ---------- 1) COOL Radio 公开目录 ----------
$coolPath = Join-Path $CacheDir 'cooltv.json'
$coolText = Get-CachedText -Url 'https://cooltv.top/radio_public.json' -Path $coolPath -Referer 'https://cooltv.top/'
$cool = $coolText | ConvertFrom-Json
$coolRaw = 0; $coolReady = 0
foreach ($x in @($cool.data)) {
    $coolRaw++
    $name = "$($x.name)".Trim()
    if (-not $name) { continue }
    $url = $null
    foreach ($part in ("$($x.stream_url)" -split ';')) {
        $t = $part.Trim()
        if (Test-HttpsUrl $t) { $url = $t; break }
    }
    if (-not $url) {
        foreach ($part in ("$($x.stream_url)" -split ';')) {
            $t = $part.Trim()
            if (Test-HttpUrl $t) { $url = $t; break }
        }
    }
    if (-not $url) { continue }
    $coolReady++
    $sid = "$($x.sid)".Trim()
    $sidClean = ($sid -replace '[^A-Za-z0-9_.-]', '_').Trim('_')
    if ($sidClean.Length -gt 32) { $sidClean = $sidClean.Substring(0, 32) }
    $urlHash = Get-JavaHex $url
    $idPart = if ($sidClean) { $sidClean + '_' + $urlHash } else { 'h' + $urlHash }
    $codec = Get-InferCodec $url
    if (-not $codec) {
        $ext = ("$($x.stream_exts)" -split ';')[0].Trim().ToLowerInvariant()
        switch ($ext) {
            'm3u8' { $codec = 'HLS' }
            'mp3' { $codec = 'MP3' }
            'aac' { $codec = 'AAC' }
            'ogg' { $codec = 'OGG' }
            'flac' { $codec = 'FLAC' }
        }
    }
    [void](Add-Station -Source 'cooltv' -Id ('cooltv:' + $idPart) -Name $name -Url $url `
        -Tags (Get-CoolTvTags "$($x.category)") -Country "$($x.country)" -City '' `
        -Favicon "$($x.logo)" -Codec $codec -Bitrate 0 -SiteHome '')
}
Write-Host "INFO  cooltv raw=$coolRaw stream_ready=$coolReady kept=$($sourceStats['cooltv'])"

# ---------- 2) radio-browser 多切片（热门 + 全部国家/地区 + 热门语言/标签） ----------
$queries = [System.Collections.Generic.List[object]]::new()
$seenQueries = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
$usedSlugs = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
function Get-Slug([string]$Text) {
    $s = ($Text.ToLowerInvariant() -replace '[^a-z0-9_-]+', '_').Trim('_')
    if (-not $s) { $s = 'x' }
    if ($s.Length -gt 40) { $s = $s.Substring(0, 40) }
    return $s
}
function Add-Query([string]$Slug, [string]$Query) {
    $q = $Query.Trim()
    if (-not $q -or -not $seenQueries.Add($q)) { return }
    $base = if ($Slug -and $Slug.Length -le 60) { $Slug } else { 'q-' + (Get-JavaHex $q) }
    $slug = $base; $n = 2
    while (-not $usedSlugs.Add($slug)) { $slug = "${base}_$n"; $n++ }
    $queries.Add([pscustomobject]@{ slug = $slug; q = $q })
}
function Get-RankedList([string]$Endpoint, [string]$CacheName) {
    $raw = Get-CachedText -Url "https://de1.api.radio-browser.info/json/$Endpoint" -Path (Join-Path $CacheDir $CacheName)
    try { return @($raw | ConvertFrom-Json | Sort-Object { [int]$_.stationcount } -Descending) } catch { return @() }
}

$topCount = [Math]::Max(1, $TopPages) * 100
for ($off = 0; $off -lt $topCount; $off += 100) { Add-Query "top-$off" "offset=$off&order=clickcount&reverse=true" }

$countryRows = Get-RankedList 'countrycodes' 'list-countries.json'
$countrySeen = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
foreach ($row in $countryRows) {
    $c = "$($row.name)".Trim()
    if ($c -notmatch '^[A-Za-z]{2}$' -or [int]$row.stationcount -le 0) { continue }
    if (-not $countrySeen.Add($c)) { continue }
    Add-Query "country-$($c.ToUpperInvariant())" "countrycode=$($c.ToUpperInvariant())&order=clickcount&reverse=true"
}

$tagStatic = 'news','talk','jazz','classical','rock','pop','electronic','hiphop','country','oldies','reggae','metal','folk','blues','sports','comedy','80s','90s','00s','chillout','lounge','world','christian','dance','house','techno','indie','alternative','r-and-b','soundtrack'
$tagNames = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
foreach ($t in $tagStatic) { [void]$tagNames.Add($t) }
$tagRows = Get-RankedList 'tags' 'list-tags.json'
foreach ($row in ($tagRows | Select-Object -First ([Math]::Max(1, $MaxTags)))) {
    $t = "$($row.name)".Trim()
    if ($t.Length -lt 2 -or $t.Length -gt 40 -or [int]$row.stationcount -lt 5) { continue }
    if ($t -match '["\\<>]') { continue }
    [void]$tagNames.Add($t)
}
foreach ($t in $tagNames) {
    $enc = [uri]::EscapeDataString($t)
    Add-Query ("tag-" + (Get-Slug $t)) "tag=$enc&order=clickcount&reverse=true"
}

$langStatic = 'chinese','english','spanish','french','german','russian','japanese','korean','portuguese','italian','arabic','hindi','turkish','dutch','polish','swedish','indonesian','thai','vietnamese'
$langNames = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
foreach ($l in $langStatic) { [void]$langNames.Add($l) }
$langRows = Get-RankedList 'languages' 'list-languages.json'
foreach ($row in ($langRows | Select-Object -First ([Math]::Max(1, $MaxLanguages)))) {
    $l = "$($row.name)".Trim()
    if ($l.Length -lt 2 -or $l.Length -gt 40 -or [int]$row.stationcount -lt 5) { continue }
    if ($l -match '["\\<>]') { continue }
    [void]$langNames.Add($l)
}
foreach ($l in $langNames) {
    $enc = [uri]::EscapeDataString($l)
    Add-Query ("lang-" + (Get-Slug $l)) "language=$enc&order=clickcount&reverse=true"
}
Write-Host "INFO  radio-browser queries=$($queries.Count) (top=$TopPages pages, countries=$($countrySeen.Count), tags=$($tagNames.Count), languages=$($langNames.Count))"

if ($Refresh) {
    Get-ChildItem -LiteralPath $rbDir -Filter '*.json' -ErrorAction SilentlyContinue | Remove-Item -Force
}
$queries | ForEach-Object -Parallel {
    $q = $_
    $dir = $using:rbDir
    $out = Join-Path $dir ($q.slug + '.json')
    if ((Test-Path -LiteralPath $out) -and (Get-Item -LiteralPath $out).Length -gt 20) { return }
    $url = "https://de1.api.radio-browser.info/json/stations/search?limit=100&hidebroken=true&$($q.q)"
    for ($try = 0; $try -lt 2; $try++) {
        try {
            $r = Invoke-WebRequest -Uri $url -Headers @{ 'User-Agent' = $using:ua } -TimeoutSec 40
            if (([string]$r.Content).TrimStart().StartsWith('[')) {
                [IO.File]::WriteAllText($out, [string]$r.Content, [Text.UTF8Encoding]::new($false))
                break
            }
        } catch { Start-Sleep -Milliseconds 400 }
    }
} -ThrottleLimit 8

$rbRaw = 0; $rbReady = 0
foreach ($f in (Get-ChildItem -LiteralPath $rbDir -Filter '*.json' | Sort-Object Name)) {
    try { $arr = @([IO.File]::ReadAllText($f.FullName, [Text.Encoding]::UTF8) | ConvertFrom-Json) } catch { continue }
    foreach ($x in $arr) {
        $rbRaw++
        $name = "$($x.name)".Trim()
        if (-not $name) { continue }
        $url = ''
        $urlResolved = "$($x.url_resolved)".Trim()
        $urlPlain = "$($x.url)".Trim()
        if ($urlResolved -and (Test-HttpsUrl $urlResolved)) { $url = $urlResolved }
        elseif ($urlPlain -and (Test-HttpsUrl $urlPlain)) { $url = $urlPlain }
        elseif ($urlResolved -and (Test-HttpUrl $urlResolved)) { $url = $urlResolved }
        elseif ($urlPlain -and (Test-HttpUrl $urlPlain)) { $url = $urlPlain }
        if (-not $url) { continue }
        $rbReady++
        $uuid = "$($x.stationuuid)".Trim()
        if (-not $uuid) { $uuid = 'rb:' + (Get-JavaHex $url) }
        $codec = "$($x.codec)".Trim().ToUpperInvariant()
        if (-not $codec) { $codec = Get-InferCodec $url }
        $bitrate = 0
        if ("$($x.bitrate)" -match '^\d+$') { $bitrate = [int]$x.bitrate }
        if ($bitrate -le 0) { $bitrate = Get-InferBitrate $url }
        [void](Add-Station -Source 'radio-browser' -Id $uuid -Name $name -Url $url `
            -Tags "$($x.tags)" -Country "$($x.country)" -City "$($x.city)" -Favicon "$($x.favicon)" `
            -Codec $codec -Bitrate $bitrate -SiteHome "$($x.homepage)")
    }
}
Write-Host "INFO  radio-browser files=$(@(Get-ChildItem -LiteralPath $rbDir -Filter '*.json').Count) raw=$rbRaw stream_ready=$rbReady kept=$($sourceStats['radio-browser'])"

# ---------- 3) deroverda/recommended-radio-streams M3U ----------
$genreTags = @{
    'news-spoken-word' = 'news, talk, spoken word'
    'campus-public-radio' = 'talk, news, culture, public radio'
    'jazz-blues' = 'music, jazz, blues'
    'classical-opera' = 'music, classical, opera'
    'electronic' = 'music, electronic'
    'ambient-lo-fi-chill' = 'music, ambient, lo-fi, chill'
    'rock-indie-alternative-country-folk' = 'music, rock, indie, alternative, country, folk'
    'world-regional' = 'music, world, regional'
    'experimental-nerdy-scanners' = 'music, experimental'
    'funk-soul-hip-hop-disco' = 'music, funk, soul, hip hop, disco'
    'metal-heavy' = 'music, metal, heavy'
    'reggae-dub' = 'music, reggae, dub'
    'video-game-chiptune-soundtracks' = 'music, chiptune, soundtrack'
    'decades-oldies-nostalgia' = 'music, oldies, decades'
    'christmas-holiday' = 'music, holiday, christmas'
    'global-independent-online-communities' = 'music, independent, community'
}

function Get-DeroList([string]$Name) {
    $p = Join-Path $deroDir $Name
    if (-not $Refresh -and (Test-Path -LiteralPath $p) -and (Get-Item -LiteralPath $p).Length -gt 20) {
        $cached = [IO.File]::ReadAllText($p, [Text.Encoding]::UTF8)
        if (-not $cached.StartsWith('239 187 191')) { return $cached }
    }
    foreach ($hostName in 'https://cdn.jsdelivr.net/', 'https://fastly.jsdelivr.net/') {
        try {
            $r = Invoke-WebRequest -Uri ($hostName + 'gh/deroverda/recommended-radio-streams@main/playlists/' + $Name) -Headers @{ 'User-Agent' = $ua } -TimeoutSec 40
            $text = if ($r.Content -is [byte[]]) { [Text.Encoding]::UTF8.GetString($r.Content) } else { [string]$r.Content }
            if ($text.Length -gt 20) {
                [IO.File]::WriteAllText($p, $text, [Text.UTF8Encoding]::new($false))
                return $text
            }
        } catch { }
    }
    return ''
}

function Read-M3u([string]$Raw) {
    $items = [System.Collections.Generic.List[object]]::new()
    $pendingName = ''; $pendingHome = ''; $pendingGroup = ''; $pendingLogo = ''
    foreach ($lineRaw in ($Raw -split "`r?`n")) {
        $line = $lineRaw.Trim().TrimStart([char]0xFEFF)
        if (-not $line -or $line.StartsWith('##')) { continue }
        if ($line.StartsWith('#EXTINF', [StringComparison]::OrdinalIgnoreCase)) {
            $comma = $line.IndexOf(',')
            $pendingName = if ($comma -ge 0) { $line.Substring($comma + 1).Trim() } else { '' }
            $m = [regex]::Match($line, 'group-title="([^"]*)"')
            $pendingGroup = if ($m.Success) { $m.Groups[1].Value.Trim() } else { '' }
            $m = [regex]::Match($line, 'tvg-logo="([^"]*)"')
            $pendingLogo = if ($m.Success) { $m.Groups[1].Value.Trim() } else { '' }
        } elseif ($line.StartsWith('# Homepage:', [StringComparison]::OrdinalIgnoreCase)) {
            $pendingHome = $line.Substring($line.IndexOf(':') + 1).Trim()
        } elseif ($line.StartsWith('http://', [StringComparison]::OrdinalIgnoreCase) -or $line.StartsWith('https://', [StringComparison]::OrdinalIgnoreCase)) {
            $items.Add([pscustomobject]@{ name = $pendingName; url = $line; homepage = $pendingHome; logo = $pendingLogo; group = $pendingGroup })
            $pendingName = ''; $pendingHome = ''; $pendingGroup = ''; $pendingLogo = ''
        }
    }
    return $items
}

$tagByUrl = @{}
foreach ($slug in $genreTags.Keys) {
    $raw = Get-DeroList ($slug + '.m3u')
    if (-not $raw) { continue }
    foreach ($it in (Read-M3u $raw)) {
        if (-not (Test-HttpUrl $it.url)) { continue }
        $k = $it.url.Trim().ToLowerInvariant()
        if (-not $tagByUrl.ContainsKey($k)) { $tagByUrl[$k] = [System.Collections.Generic.List[string]]::new() }
        $tagByUrl[$k].Add($genreTags[$slug])
    }
}
$deroAll = Get-DeroList 'all-stations.m3u'
$deroReady = 0
foreach ($it in (Read-M3u $deroAll)) {
    if (-not (Test-HttpUrl $it.url) -or -not $it.name) { continue }
    $deroReady++
    $k = $it.url.Trim().ToLowerInvariant()
    $tagParts = if ($tagByUrl.ContainsKey($k)) { $tagByUrl[$k] } else { @('music') }
    $seenTag = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    $flatTags = [System.Collections.Generic.List[string]]::new()
    foreach ($part in $tagParts) {
        foreach ($t in ("$part" -split '[,;]')) {
            $t = $t.Trim()
            if ($t -and $seenTag.Add($t)) { $flatTags.Add($t) }
        }
    }
    [void](Add-Station -Source 'deroverda' -Id ('deroverda:' + (Get-JavaHex $it.url)) -Name $it.name -Url $it.url `
        -Tags ($flatTags -join ', ') -Country '' -City '' -Favicon $it.logo -Codec '' -Bitrate 0 `
        -SiteHome $(if (Test-HttpUrl $it.homepage) { $it.homepage } else { '' }))
}
Write-Host "INFO  deroverda all_ready=$deroReady kept=$($sourceStats['deroverda'])"

# ---------- 4) 校验并输出 ----------
$urls = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
$ids = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$bad = 0; $dupIds = 0; $httpStations = 0
foreach ($s in $stations) {
    if (-not (Test-HttpUrl $s.url_resolved)) { $bad++ }
    if ("$($s.url_resolved)".Trim().StartsWith('http://', [StringComparison]::OrdinalIgnoreCase)) { $httpStations++ }
    if (-not $urls.Add("$($s.url_resolved)".Trim().ToLowerInvariant())) { $bad++ }
    if (-not $ids.Add("$($s.stationuuid)")) { $dupIds++ }
}
if ($bad -gt 0) { throw "validation failed: bad/duplicate url=$bad" }
if ($dupIds -gt 0) { throw "validation failed: duplicate id=$dupIds" }
if ($stations.Count -lt 5000) { throw "unexpectedly small catalog: $($stations.Count)" }

$outDir = Split-Path -Parent $OutFile
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$json = ConvertTo-Json -InputObject $stations.ToArray() -Depth 3 -Compress
$tmp = $OutFile + '.tmp'
[IO.File]::WriteAllText($tmp, $json, [Text.UTF8Encoding]::new($false))
Move-Item -LiteralPath $tmp -Destination $OutFile -Force
$size = (Get-Item -LiteralPath $OutFile).Length

Write-Host "INFO  seed total=$($stations.Count) http=$httpStations https=$($stations.Count - $httpStations) bytes=$size out=$OutFile"
Write-Host "INFO  by_source=$((($sourceStats.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" }) -join ', '))"