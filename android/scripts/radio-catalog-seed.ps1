#requires -Version 7
<#
.SYNOPSIS
  生成 Android 与桌面端点共用的内置电台种子（仓库根 assets/radio/catalog_seed.json）。

.DESCRIPTION
  从公开网络目录尽量多地收集 HTTP/HTTPS 直播流，去重后写成 RadioParsing.encodeStations 同构的 JSON 数组，
  同时作为 Android 资产与桌面端共享目录源使用：
    - COOL Radio 公开目录 https://cooltv.top/radio_public.json（多源聚合，优先 HTTPS，缺失时回退 HTTP 流）
    - radio-browser API（全球热门 + 国家 + 标签 + 语言切片，hidebroken=true，不限制 is_https）
    - GitHub deroverda/recommended-radio-streams（CC0-1.0，经 jsDelivr / Stately 镜像）
    - IPRD 国际公共电台目录（MIT，https://github.com/iprd-org/iprd，24,000+ 台结构化元数据）
  去重键与 Kotlin RadioParsing.stationKeys 一致：直播 URL、主页+台名根、台名根+国家；
  优先级：COOL Radio > radio-browser > deroverda > IPRD，重复条目保留先出现者；
  同一台多个流时优先可靠性高、HTTPS、码率高的直链，跳过 DASH .mpd 与非法地址。

.EXAMPLE
  pwsh -File android/scripts/radio-catalog-seed.ps1 -Refresh
#>
param(
    [string]$OutFile = (Join-Path $PSScriptRoot '..\..\assets\radio\catalog_seed.json'),
    [string]$CacheDir = (Join-Path $env:TEMP 'myt-radio-seed-cache'),
    [switch]$Refresh,
    [int]$TopPages = 10,
    [int]$MaxLanguages = 90,
    [int]$MaxTags = 90,
    [int]$CacheMaxAgeHours = 24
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

function Test-CacheFresh {
    param([string]$Path)
    if (-not (Test-Path -LiteralPath $Path)) { return $false }
    $item = Get-Item -LiteralPath $Path
    if ($item.Length -le 20) { return $false }
    if ($CacheMaxAgeHours -le 0) { return $true }
    return (((Get-Date).ToUniversalTime() - $item.LastWriteTimeUtc).TotalHours -lt $CacheMaxAgeHours)
}

function ConvertTo-CleanUrl {
    param([string]$Url)
    if (-not $Url) { return '' }
    $t = [System.Net.WebUtility]::HtmlDecode($Url.Trim())
    $hash = $t.IndexOf('#')
    if ($hash -ge 0) { $t = $t.Substring(0, $hash) }
    return $t.Trim()
}

function Get-CachedText {
    param([string]$Url, [string]$Path, [hashtable]$Headers = @{}, [string]$Referer = '')
    if (-not $Refresh -and (Test-CacheFresh $Path)) {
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
    if (Test-Path -LiteralPath $Path) {
        Write-Warning "using stale cache: $Path ($last)"
        return [IO.File]::ReadAllText($Path, [Text.Encoding]::UTF8)
    }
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

function Get-NameRoot([string]$Text) {
    if (-not $Text) { return '' }
    # “Deutschlandfunk | DLF | MP3 128k”这类带码率/编码后缀的展示名，取首段做去重根。
    return (Get-NormName (($Text -split '\|')[0]))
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

function Get-IprdTags {
    param($Genres, $Tags)
    $tokens = [System.Collections.Generic.List[string]]::new()
    $seen = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($src in @($Genres, $Tags)) {
        foreach ($t in @($src)) {
            $s = ("$t" -replace '\s+', ' ').Trim()
            if ($s -and $seen.Add($s)) { $tokens.Add($s) }
        }
    }
    if ($tokens.Count -eq 0) { return 'music' }
    $lower = ($tokens -join ', ').ToLowerInvariant()
    $hasNews = $lower -match 'news|noticias|新闻|actualit|nachrichten'
    $hasTalk = $lower -match 'talk|spoken|culture|documentary|interview|谈话|文化'
    $hasMusic = $lower -match 'music|jazz|rock|pop|classical|electronic|hits|hitz|dance|house|techno|oldies|soul|funk|country|folk|blues|reggae|metal|ambient|chill|world|latin|salsa|bachata|merengue|cumbia|bollywood|top 40|easy|adult|variety|80s|90s|00s|70s|60s|音乐|流行|摇滚|爵士|古典|电子'
    if ($hasNews -and $lower -notmatch 'news|新闻|talk') { [void]$seen.Add('news'); $tokens.Add('news') }
    if ($hasTalk -and $lower -notmatch 'talk|interview|podcast|谈话|culture|documentary') { [void]$seen.Add('talk'); $tokens.Add('talk') }
    if ($hasMusic -and $lower -notmatch 'music|jazz|rock|pop|classical|electronic|音乐') { [void]$seen.Add('music'); $tokens.Add('music') }
    if (-not $hasNews -and -not $hasTalk -and -not $hasMusic) { [void]$seen.Add('music'); $tokens.Add('music') }
    return ($tokens -join ', ')
}

$stations = [System.Collections.Generic.List[object]]::new()
$seenKeys = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$sourceStats = [ordered]@{}

function Add-Station {
    param(
        [string]$Source, [string]$Id, [string]$Name, [string]$Url, [string]$Tags = '',
        [string]$Country = '', [string]$City = '', [string]$Favicon = '',
        [string]$Codec = '', [int]$Bitrate = 0, [string]$SiteHome = '',
        [string]$Language = ''
    )
    if (-not $Name -or -not $Name.Trim()) { return $false }
    $url = ConvertTo-CleanUrl $Url
    if (-not (Test-HttpUrl $url)) { return $false }
    $name = (($Name -replace '\s+', ' ').Trim())
    if ($name.Length -gt 120) { $name = $name.Substring(0, 120) }
    $countryClean = (("$Country" -replace '\s+', ' ').Trim())
    $cityClean = (("$City" -replace '\s+', ' ').Trim())
    $siteHomeValue = ConvertTo-CleanUrl "$SiteHome"
    $homeKey = Get-HomeKey $siteHomeValue
    $nameRoot = Get-NameRoot $name
    $countryKey = Get-NormName $countryClean
    $keys = [System.Collections.Generic.List[string]]::new()
    $keys.Add('url:' + $url.ToLowerInvariant())
    # 不用裸台名或裸主页去重：不同地区的 “Radio 1” 会撞名，同一广播集团的多个台会共用官网；
    # 用「主页+台名根」识别跨源同台，再用「台名根+国家」兜住无官网源的同国重复。
    if ($homeKey -and $nameRoot) { $keys.Add('hn:' + $homeKey + '|' + $nameRoot) }
    if ($nameRoot -and $countryKey) { $keys.Add('nc:' + $nameRoot + '|' + $countryKey) }
    # SomaFM 同频道有不同码率/格式的镜像台，按官方频道页归并，只保留首条。
    if ($homeKey -match '^somafm\.com/([^/]+)') {
        $somaChannel = $Matches[1]
        if ($somaChannel -and $somaChannel -ne 'listen') { $keys.Add('soma:' + $somaChannel) }
    }
    # 仅有通用 /listen/ 主页的 “SomaFM - Drone Zone” 等，按归一化台名兜底去重。
    if ($nameRoot -like 'somafm *') { $keys.Add('somaname:' + $nameRoot) }
    foreach ($k in $keys) { if ($seenKeys.Contains($k)) { return $false } }
    foreach ($k in $keys) { [void]$seenKeys.Add($k) }
    $tagsClean = (("$Tags" -replace '\s+', ' ').Trim())
    $favRaw = ConvertTo-CleanUrl "$Favicon"
    $fav = if (Test-HttpsUrl $favRaw) { $favRaw } else { '' }
    $siteHomeClean = if (Test-HttpUrl $siteHomeValue) { $siteHomeValue } else { '' }
    if (-not $Codec) { $Codec = Get-InferCodec $url }
    if (-not $Bitrate) { $Bitrate = Get-InferBitrate $url }
    $row = [ordered]@{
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
    }
    $langClean = if ($Language) { ($Language -replace '\s+', ' ').Trim().ToLowerInvariant() } else { '' }
    if ($langClean) { $row['language'] = $langClean }
    $stations.Add($row)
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
} else {
    Get-ChildItem -LiteralPath $rbDir -Filter '*.json' -ErrorAction SilentlyContinue |
        Where-Object { -not (Test-CacheFresh $_.FullName) } |
        Remove-Item -Force -ErrorAction SilentlyContinue
}
$queryResults = $queries | ForEach-Object -Parallel {
    $q = $_
    $dir = $using:rbDir
    $out = Join-Path $dir ($q.slug + '.json')
    $fresh = $false
    if (-not $using:Refresh -and (Test-Path -LiteralPath $out)) {
        $item = Get-Item -LiteralPath $out
        $maxAge = [int]$using:CacheMaxAgeHours
        if ($item.Length -gt 20 -and ($maxAge -le 0 -or (((Get-Date).ToUniversalTime() - $item.LastWriteTimeUtc).TotalHours -lt $maxAge))) {
            $fresh = $true
        }
    }
    if ($fresh) { return [pscustomobject]@{ slug = $q.slug; ok = $true; cached = $true } }
    $ok = $false
    $url = "https://de1.api.radio-browser.info/json/stations/search?limit=100&hidebroken=true&$($q.q)"
    for ($try = 0; $try -lt 2; $try++) {
        try {
            $r = Invoke-WebRequest -Uri $url -Headers @{ 'User-Agent' = $using:ua } -TimeoutSec 40
            if (([string]$r.Content).TrimStart().StartsWith('[')) {
                [IO.File]::WriteAllText($out, [string]$r.Content, [Text.UTF8Encoding]::new($false))
                $ok = $true
                break
            }
        } catch { Start-Sleep -Milliseconds 400 }
    }
    [pscustomobject]@{ slug = $q.slug; ok = $ok; cached = $false }
} -ThrottleLimit 8
$failedQueries = @($queryResults | Where-Object { -not $_.ok } | ForEach-Object { $_.slug })
if ($failedQueries.Count -gt 0) {
    $preview = ($failedQueries | Select-Object -First 12) -join ', '
    throw "radio-browser query failed: $($failedQueries.Count)/$($queries.Count) ($preview)"
}
Write-Host "INFO  radio-browser queries_ok=$(@($queryResults | Where-Object { $_.ok }).Count)/$($queries.Count) cached=$(@($queryResults | Where-Object { $_.cached }).Count)"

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
            -Codec $codec -Bitrate $bitrate -SiteHome "$($x.homepage)" -Language "$($x.language)")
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
    if (-not $Refresh -and (Test-CacheFresh $p)) {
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

# ---------- 4) IPRD 国际公共电台目录（MIT 许可，结构化 JSON，多流按可靠性/HTTPS/码率择优） ----------
$iprdPath = Join-Path $CacheDir 'iprd-catalog.json'
$iprdText = Get-CachedText -Url 'https://cdn.jsdelivr.net/gh/iprd-org/iprd@main/docs/site_data/metadata/catalog.json' -Path $iprdPath
$iprd = $iprdText | ConvertFrom-Json
$iprdRaw = 0; $iprdReady = 0
foreach ($x in @($iprd.stations)) {
    $iprdRaw++
    $name = ("$($x.name)" -replace '\s+', ' ').Trim()
    if (-not $name) { continue }
    $bestUrl = ''; $bestRel = -1.0; $bestHttps = -1; $bestBr = -1; $bestFormat = ''; $bestBitrate = 0
    foreach ($st in @($x.streams)) {
        $u = "$($st.url)".Trim()
        if (-not (Test-HttpUrl $u)) { continue }
        if ($u -match '\.mpd(\?|$)') { continue }
        $rel = 0.0; [void][double]::TryParse("$($st.reliability)", [ref]$rel)
        $isHttps = if ($u.StartsWith('https://', [StringComparison]::OrdinalIgnoreCase)) { 1 } else { 0 }
        $br = 0; if ("$($st.bitrate)" -match '^\d+$') { $br = [int]$st.bitrate }
        if (-not $bestUrl -or $rel -gt $bestRel -or ($rel -eq $bestRel -and $isHttps -gt $bestHttps) -or ($rel -eq $bestRel -and $isHttps -eq $bestHttps -and $br -gt $bestBr)) {
            $bestUrl = $u; $bestRel = $rel; $bestHttps = $isHttps; $bestBr = $br
            $bestFormat = "$($st.format)".Trim().ToUpperInvariant(); $bestBitrate = $br
        }
    }
    if (-not $bestUrl) { continue }
    $iprdReady++
    $idRaw = "$($x.id)".Trim()
    $idClean = ($idRaw -replace '[^A-Za-z0-9_.-]', '_').Trim('_')
    if (-not $idClean -or $idClean.Length -gt 64) { $idClean = 'h' + (Get-JavaHex $bestUrl) }
    $codec = $bestFormat
    if ($codec -eq 'UNKNOWN') { $codec = '' }
    if (-not $codec) { $codec = Get-InferCodec $bestUrl }
    $bitrate = if ($bestBitrate -gt 0 -and $bestBitrate -le 1024) { $bestBitrate } else { Get-InferBitrate $bestUrl }
    $tags = Get-IprdTags $x.genres $x.tags
    [void](Add-Station -Source 'iprd' -Id ('iprd:' + $idClean) -Name $name -Url $bestUrl `
        -Tags $tags -Country "$($x.country)" -City '' -Favicon "$($x.logo)" `
        -Codec $codec -Bitrate $bitrate -SiteHome "$($x.website)")
}
Write-Host "INFO  iprd raw=$iprdRaw stream_ready=$iprdReady kept=$($sourceStats['iprd'])"

# ---------- 5) 校验并输出 ----------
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
$minBySource = @{ 'cooltv' = 1000; 'radio-browser' = 10000; 'deroverda' = 150; 'iprd' = 10000 }
foreach ($sourceName in $minBySource.Keys) {
    $got = if ($sourceStats.Contains($sourceName)) { [int]$sourceStats[$sourceName] } else { 0 }
    if ($got -lt $minBySource[$sourceName]) {
        throw "source regression: $sourceName kept=$got < $($minBySource[$sourceName])"
    }
}
if ($stations.Count -lt 30000) { throw "unexpectedly small catalog: $($stations.Count)" }

$outDir = Split-Path -Parent $OutFile
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$json = ConvertTo-Json -InputObject $stations.ToArray() -Depth 3 -Compress
$tmp = $OutFile + '.tmp'
[IO.File]::WriteAllText($tmp, $json, [Text.UTF8Encoding]::new($false))
Move-Item -LiteralPath $tmp -Destination $OutFile -Force

# 生成原始种子后依次执行 P1 数据清洗（实体/fragment/homepage/country_code）与离线分类/中文标签增强（幂等）。
$repoRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$python = Get-Command python -ErrorAction SilentlyContinue
if (-not $python) { throw "python not found: 需要 python 运行 radio_cleanup.py / radio-classify.py" }
$cleaner = Join-Path $repoRoot 'scripts\radio_cleanup.py'
if (-not (Test-Path -LiteralPath $cleaner)) { throw "radio_cleanup.py not found: $cleaner" }
& $python.Source $cleaner --seed $OutFile --taxonomy (Join-Path $outDir 'taxonomy.json') --report (Join-Path $repoRoot 'out\radio-cleanup-report.json')
if ($LASTEXITCODE -ne 0) { throw "radio_cleanup.py failed with exit code $LASTEXITCODE" }
$classifier = Join-Path $PSScriptRoot 'radio-classify.py'
$taxonomyPath = Join-Path $outDir 'taxonomy.json'
& $python.Source $classifier --seed $OutFile --taxonomy $taxonomyPath
if ($LASTEXITCODE -ne 0) { throw "radio-classify.py failed with exit code $LASTEXITCODE" }
$size = (Get-Item -LiteralPath $OutFile).Length

Write-Host "INFO  seed total=$($stations.Count) http=$httpStations https=$($stations.Count - $httpStations) bytes=$size out=$OutFile"
Write-Host "INFO  by_source=$((($sourceStats.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" }) -join ', '))"
Write-Host "INFO  classified=true taxonomy=$taxonomyPath"