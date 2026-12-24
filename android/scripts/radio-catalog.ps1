param(
    [string]$Adb = "D:\JDK\platform-tools\adb.exe",
    [string]$Serial = "emulator-5554",
    [string]$Package = "com.myt.cover",
    [string]$OutDir = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) "out\mobile")
)

# 电台目录扩容验收（多端共享种子）：
#   1) 全新数据启动，读取仓库根 assets/radio/catalog_seed.json（桌面/Android 共用一份 37000+ 台），
#      种子聚合 COOL Radio + radio-browser + GitHub deroverda M3U + IPRD 国际公共电台目录 + SomaFM 51 频道；
#      在线增量（若可达）再去重合并，电台墙总数达到 36000+；
#   2) 缓存 cache/radio-catalog-cache/catalog.json 落盘，包含内置 SomaFM、deroverda、COOL Radio、IPRD 台，
#      直播流为 HTTP/HTTPS（存在大量纯 HTTP 台）且 URL/ID 唯一；
#   3) 新闻 / 音乐 / 谈话分类数量与缓存按同一规则计算一致，再切回全部；
#   4) 打开内置台 SomaFM Beat Blender：面板展示电台与未适配节目单的诚实空态，直播页拿到 SomaFM now_playing 并标「· SomaFM」；
#   5) 实播纯 HTTP 台 Nation Hits，验证明文流量策略与 Media3 播放链路。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-radio-catalog-ui.xml"
$cacheJson = Join-Path $env:TEMP "myt-radio-catalog.json"
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 4
}
function Clean-App {
    Adb shell pm clear $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
}
function Get-UiXml {
    # 写到 /data/local/tmp 再 pull：/sdcard 走 FUSE，MuMu 偶发配额错误会写出 0 字节 XML。
    for ($i = 0; $i -lt 8; $i++) {
        if (Test-Path -LiteralPath $ui) { Remove-Item -LiteralPath $ui -Force -ErrorAction SilentlyContinue }
        Adb shell "rm -f /data/local/tmp/myt-radio-catalog-ui.xml; uiautomator dump /data/local/tmp/myt-radio-catalog-ui.xml >/dev/null 2>&1"
        & $AdbBin -s $Serial pull /data/local/tmp/myt-radio-catalog-ui.xml $ui 2>$null | Out-Null
        if ((Test-Path -LiteralPath $ui) -and ((Get-Item -LiteralPath $ui).Length -gt 50)) {
            try {
                $xml = [xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
                if ($null -ne $xml.SelectSingleNode('/hierarchy')) { return $xml }
            } catch { }
        }
        Start-Sleep -Milliseconds 400
    }
    throw "uiautomator dump failed"
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
}
function Dump-Desc {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@content-desc]') | ForEach-Object { $_.'content-desc' } | Where-Object { $_ })
}
function Wait-Pattern([string]$pattern, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        try {
            $t = Dump-Text
            if ($t | Where-Object { $_ -like $pattern }) { return $t }
        } catch { }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    try { return (Dump-Text) } catch { return @() }
}
function Wait-Desc([string]$pattern, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        try {
            $d = Dump-Desc
            if ($d | Where-Object { $_ -like $pattern }) { return $d }
        } catch { }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    try { return (Dump-Desc) } catch { return @() }
}
function Wait-HeaderCount {
    param([int]$Expected = -1, [int]$Seconds = 25)
    $until = (Get-Date).AddSeconds($Seconds)
    $last = @{ count = -1; line = "" }
    do {
        try {
            $texts = Dump-Text
            $line = $texts | Where-Object { $_ -match '^\d+ 个台 · 直播$' } | Select-Object -First 1
            if ($line) {
                $n = [int]($line -replace ' 个台 · 直播$', '')
                $last = @{ count = $n; line = $line }
                if ($Expected -lt 0 -or $n -eq $Expected) { return $last }
            }
        } catch { }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    return $last
}
function Expect([string]$name, [string[]]$patterns, [string[]]$all) {
    $missing = @($patterns | Where-Object { $p = $_; -not ($all | Where-Object { $_ -like $p }) })
    if ($missing.Count -eq 0) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  missing=[$($missing -join ', ')]" }
}
function Check([string]$name, [bool]$ok, [string]$detail = "") {
    if ($ok) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  $detail" }
}
function Tap-Node($node) {
    if ($null -eq $node) { throw "node is null" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Text([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "text not found: $label" }
    Tap-Node $node
}
function Tap-Desc([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node[@content-desc]') | Where-Object { $_.'content-desc' -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "desc not found: $label" }
    Tap-Node $node
}
function Run-As([string]$cmd) {
    return ((& $AdbBin -s $Serial shell "run-as $Package sh -c '$cmd'") -join "`n")
}
function Capture([string]$name) {
    Adb shell screencap -p /sdcard/radio-catalog.png
    & $AdbBin -s $Serial pull /sdcard/radio-catalog.png (Join-Path $OutDir $name) 2>$null | Out-Null
}
function Open-RadioWall {
    Start-App
    $until = (Get-Date).AddSeconds(35)
    do {
        $xml = Get-UiXml
        $texts = @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
        if ($texts | Where-Object { $_ -match '^\d+ 个台 · 直播$' -or $_ -like '*正在加载电台目录*' }) { return }
        $dockRadio = $xml.SelectNodes('//node[@text="电台"]') | Where-Object {
            if ($_.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { [int]$Matches[2] -gt 1500 } else { $false }
        } | Select-Object -First 1
        if ($null -ne $dockRadio) { Tap-Node $dockRadio; Start-Sleep -Seconds 2; continue }
        $expand = $xml.SelectNodes('//node[@content-desc="展开底栏"]') | Select-Object -First 1
        if ($null -ne $expand) { Tap-Node $expand; Start-Sleep -Milliseconds 1600; continue }
        Adb shell input keyevent 4
        Start-Sleep -Milliseconds 800
    } while ((Get-Date) -lt $until)
    throw "radio wall not reachable"
}
function Scroll-WallTop {
    for ($i = 0; $i -lt 5; $i++) { Adb shell input swipe 540 520 540 1560 420; Start-Sleep -Milliseconds 280 }
    Start-Sleep -Milliseconds 500
}
function Swipe-Chips([int]$dir) {
    $xml = Get-UiXml
    $anchor = $xml.SelectNodes('//node[@text]') | Where-Object {
        if ($_.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { return $false }
        $top = [int]$Matches[2]
        $bottom = [int]$Matches[4]
        if ($top -lt 250 -or $bottom -gt 420) { return $false }
        $_.text -match '^(全部 \d+|收藏 \d+|新闻|音乐|谈话|体育|文化|生活|宗教|娱乐|少儿)$'
    } | Select-Object -First 1
    $cy = 331
    if ($null -ne $anchor -and $anchor.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $cy = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
    }
    if ($dir -lt 0) { Adb shell input swipe 980 $cy 100 $cy 320 } else { Adb shell input swipe 100 $cy 980 $cy 320 }
    Start-Sleep -Milliseconds 350
}
function Tap-Category([string]$key) {
    for ($i = 0; $i -lt 8; $i++) {
        $xml = Get-UiXml
        $node = $xml.SelectNodes('//node[@text]') | Where-Object {
            if ($_.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { return $false }
            $top = [int]$Matches[2]
            $bottom = [int]$Matches[4]
            if ($top -lt 250 -or $bottom -gt 420) { return $false }
            if ($key -eq "all") { $_.text -match '^全部 \d+$' } else { $_.text -eq $key }
        } | Select-Object -First 1
        if ($null -ne $node) { Tap-Node $node; return }
        if ($key -eq "all") { Swipe-Chips 1 } else { Swipe-Chips -1 }
    }
    throw "category chip not found: $key"
}
function Read-Cache {
    $until = (Get-Date).AddSeconds(15)
    do {
        try {
            $lines = @(& $AdbBin -s $Serial exec-out run-as $Package cat cache/radio-catalog-cache/catalog.json 2>$null)
            $raw = ($lines -join "`n").Trim()
            if ($raw.StartsWith("[")) {
                $arr = @($raw | ConvertFrom-Json)
                if ($arr.Count -gt 0) {
                    Set-Content -LiteralPath $cacheJson -Value $raw -Encoding utf8 -NoNewline
                    return $arr
                }
            }
        } catch { }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    return @()
}
function Matches-Category($s, [string]$cat) {
    $cats = @($s.categories)
    $subs = @($s.subcategories)
    if ($cats.Count -gt 0) {
        return ($cats -contains $cat -or $subs -contains $cat)
    }
    # 旧缓存兜底：无增强分类时按标签/台名启发式。
    $t = "$($s.tags) $($s.name)".ToLower()
    switch ($cat) {
        "news" { return ($t -match 'news|新闻|talk') }
        "music" { return ($t -match 'music|jazz|rock|pop|音乐|classical|electronic') }
        "talk" { return ($t -match 'talk|interview|podcast|谈话|culture|documentary') }
        "sports" { return ($t -match 'sport|体育|deporte') }
        "culture" { return ($t -match 'culture|文化|art') }
        "lifestyle" { return ($t -match 'lifestyle|生活|health') }
        "religion" { return ($t -match 'religion|宗教|christian|gospel') }
        "entertainment" { return ($t -match 'entertainment|娱乐|comedy') }
        "kids" { return ($t -match 'kids|children|少儿|儿童') }
    }
    return $true
}
function Open-Station([string]$name) {
    for ($i = 0; $i -lt 30; $i++) {
        $xml = Get-UiXml
        $node = $xml.SelectNodes('//node[@content-desc]') | Where-Object {
            $d = $_.'content-desc'
            ($d -eq $name -or $d -like "$name，*") -and
            ($_.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]' -and
                ([int]$Matches[2] -ge 390) -and ([int]$Matches[4] -le 1410) -and
                (([int]$Matches[4] - [int]$Matches[2]) -ge 160))
        } | Select-Object -First 1
        if ($null -ne $node) { Tap-Node $node; Start-Sleep -Seconds 1; return }
        Adb shell input swipe 540 1320 540 430 350
        Start-Sleep -Milliseconds 450
    }
    throw "station not found on radio wall: $name"
}

try {
    Clean-App
    Open-RadioWall
    $h = Wait-HeaderCount -Seconds 75
    $total = $h.count
    Check "catalog-size-expanded" ($total -ge 36000) "got [$($h.line)]"

    $cacheList = Run-As "ls cache/radio-catalog-cache"
    Check "catalog-cache-file-written" ($cacheList -match "catalog\.json") "[$cacheList]"
    $metaRaw = Run-As "cat cache/radio-catalog-cache/catalog.meta.json"
    $taxPath = Join-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) "assets/radio/taxonomy.json"
    $meta = $null
    $tax = $null
    try { $meta = $metaRaw | ConvertFrom-Json } catch { }
    try { $tax = Get-Content -Raw -Encoding UTF8 -LiteralPath $taxPath | ConvertFrom-Json } catch { }
    Check "catalog-cache-meta-versioned" (
        $null -ne $meta -and $null -ne $tax -and
        [int]$meta.schema -eq 2 -and
        "$($meta.seed_version)" -eq "$($tax.seed_sha256)" -and
        [int]$meta.count -eq $total -and
        "$($meta.source)" -in @("offline", "online")
    ) "meta=[$metaRaw] taxonomy=[$taxPath]"

    $catalog = Read-Cache
    Check "catalog-cache-count-matches-ui" ($catalog.Count -eq $total) "cache=$($catalog.Count) ui=$total"
    $missingCats = @($catalog | Where-Object { @($_.categories).Count -eq 0 -or @($_.subcategories).Count -eq 0 }).Count
    $missingTags = @($catalog | Where-Object { "$($_.tags)".Trim() -eq "" }).Count
    Check "catalog-cache-has-hierarchical-categories" ($missingCats -eq 0) "missing=$missingCats"
    Check "catalog-cache-has-display-tags" ($missingTags -eq 0) "missing=$missingTags"

    $somaCount = @($catalog | Where-Object { $_.homepage -like 'https://somafm.com/*' }).Count
    $deroCount = @($catalog | Where-Object { $_.stationuuid -like 'deroverda:*' }).Count
    $cooltvCount = @($catalog | Where-Object { $_.stationuuid -like 'cooltv:*' }).Count
    $iprdCount = @($catalog | Where-Object { $_.stationuuid -like 'iprd:*' }).Count
    $rbCount = @($catalog | Where-Object {
        $_.stationuuid -notlike 'builtin:*' -and $_.stationuuid -notlike 'deroverda:*' -and
        $_.stationuuid -notlike 'cooltv:*' -and $_.stationuuid -notlike 'iprd:*'
    }).Count
    $httpCount = @($catalog | Where-Object { "$($_.url_resolved)".Trim().ToLowerInvariant().StartsWith("http://") }).Count
    $httpsCount = $catalog.Count - $httpCount
    $validSchemes = @($catalog | Where-Object { -not ("$($_.url_resolved)".Trim() -match '^https?://') }).Count -eq 0
    $uniqueUrls = @($catalog | ForEach-Object { "$($_.url_resolved)".Trim().ToLower() } | Sort-Object -Unique).Count
    $uniqueIds = @($catalog | ForEach-Object { "$($_.stationuuid)" } | Sort-Object -Unique).Count
    Check "catalog-somafm-51-channels" ($somaCount -eq 51) "somafm=$somaCount"
    Check "catalog-deroverda-github-included" ($deroCount -ge 300) "deroverda=$deroCount"
    Check "catalog-cooltv-included" ($cooltvCount -ge 1900) "cooltv=$cooltvCount"
    Check "catalog-radio-browser-included" ($rbCount -ge 14000) "radio-browser=$rbCount"
    Check "catalog-iprd-included" ($iprdCount -ge 19000) "iprd=$iprdCount"
    Check "catalog-all-streams-http-or-https" $validSchemes
    Check "catalog-http-streams-included" ($httpCount -ge 13000) "http=$httpCount"
    Check "catalog-https-streams-preserved" ($httpsCount -ge 21000) "https=$httpsCount"
    Check "catalog-stream-urls-unique" ($uniqueUrls -eq $catalog.Count) "unique=$uniqueUrls total=$($catalog.Count)"
    Check "catalog-station-ids-unique" ($uniqueIds -eq $catalog.Count) "uniqueIds=$uniqueIds total=$($catalog.Count)"
    Check "catalog-has-new-somafm-beatblender" ([bool]($catalog | Where-Object { $_.stationuuid -eq "builtin:somafm:beatblender" }))
    Check "catalog-has-deroverda-station" ([bool]($catalog | Where-Object { $_.stationuuid -like "deroverda:*" }))
    Check "catalog-has-cooltv-station" ([bool]($catalog | Where-Object { $_.stationuuid -like "cooltv:*" }))
    Check "catalog-has-iprd-station" ([bool]($catalog | Where-Object { $_.stationuuid -like "iprd:*" }))
    Write-Host "INFO  total=$total http=$httpCount https=$httpsCount somafm=$somaCount deroverda=$deroCount cooltv=$cooltvCount radio-browser=$rbCount iprd=$iprdCount"
    Capture "radio-catalog-wall.png"

    $cats = @(
        @{ key = "news"; label = "新闻"; shot = "radio-catalog-news.png" },
        @{ key = "music"; label = "音乐"; shot = "radio-catalog-music.png" },
        @{ key = "talk"; label = "谈话"; shot = "radio-catalog-talk.png" },
        @{ key = "sports"; label = "体育"; shot = "radio-catalog-sports.png" },
        @{ key = "kids"; label = "少儿"; shot = "radio-catalog-kids.png" }
    )
    foreach ($c in $cats) {
        $expected = @($catalog | Where-Object { Matches-Category $_ $c.key }).Count
        Tap-Category $c.label
        $ch = Wait-HeaderCount -Expected $expected -Seconds 20
        $ok = ($ch.count -eq $expected)
        Check "category-$($c.key)-count" $ok "expected=$expected got=[$($ch.line)]"
        if ($ok) {
            Capture $c.shot
            if ($c.key -eq "news") {
                $texts = Dump-Text
                Check "category-all-chip-keeps-total" ($texts -contains "全部 $total") "all chip missing 全部 $total"
            }
        }
    }

    Tap-Category "all"
    $back = Wait-HeaderCount -Expected $total -Seconds 20
    Check "category-back-to-all" ($back.count -eq $total) "got=[$($back.line)]"
    Capture "radio-catalog-all-back.png"

    # 新内置 SomaFM 台：面板 + 官方 now_playing
    Open-Station "SomaFM Beat Blender"
    $sheet = Wait-Pattern "*今天节目单*" 8
    Expect "somafm-beatblender-sheet" @("SomaFM Beat Blender", "今天节目单", "*没有已适配的公开节目单*") $sheet
    Capture "radio-catalog-somafm-sheet.png"
    Tap-Text "收听直播"
    $desc = Wait-Desc "收起播放器" 10
    if (-not ($desc | Where-Object { $_ -like "*收起播放器*" })) { throw "live player did not open for SomaFM Beat Blender" }
    $live = Wait-Pattern "*· SomaFM*" 25
    Expect "somafm-beatblender-live-now-playing" @("正在播放", "*· SomaFM*") $live
    Start-Sleep -Milliseconds 1200
    Capture "radio-catalog-somafm-live.png"

    # HTTP 明文直播流：清空 logcat 后实播纯 HTTP 台，验证系统明文策略与 Media3 播放链路
    Tap-Desc "收起播放器"
    Start-Sleep -Milliseconds 900
    $httpPreferred = @($catalog | Where-Object { "$($_.url_resolved)".Trim().ToLowerInvariant().StartsWith("http://") -and $_.name -eq "Nation Hits" }) | Select-Object -First 1
    if ($null -eq $httpPreferred) {
        $httpPreferred = @($catalog | Where-Object { "$($_.url_resolved)".Trim().ToLowerInvariant().StartsWith("http://") -and $_.name -match '^[\x20-\x7e]+$' }) | Select-Object -First 1
    }
    $httpName = "$($httpPreferred.name)"
    $httpUrl = "$($httpPreferred.url_resolved)"
    $logCheck = (& $AdbBin -s $Serial logcat -c 2>&1) -join "`n"
    Open-Station $httpName
    Tap-Text "收听直播"
    $httpDesc = Wait-Desc "收起播放器" 10
    if (-not ($httpDesc | Where-Object { $_ -like "*收起播放器*" })) { throw "live player did not open for HTTP station $httpName" }
    $httpNow = Wait-Pattern "*ICY 流内元数据*" 25
    Expect "http-station-plays-cleartext" @("正在播放", "*ICY 流内元数据*") $httpNow
    $logText = (& $AdbBin -s $Serial logcat -d -t 800 2>$null | Out-String)
    $cleartextBlocked = $logText -match 'Cleartext HTTP traffic to .* not permitted|CLEARTEXT communication to .* not permitted'
    Check "http-station-not-blocked-by-cleartext-policy" (-not $cleartextBlocked) "logcat reported cleartext block"
    Capture "radio-catalog-http-live.png"
} finally {
    Clean-App
}

Write-Host ""
Write-Host "radio-catalog summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }
