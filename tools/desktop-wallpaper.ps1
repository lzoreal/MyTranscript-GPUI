param(
    # 启动：pwsh -File tools/desktop-wallpaper.ps1 [-Page home] [-Theme ct-pack-folia-poster] [-SubtitleWallpaper] [-Exe D:\gpui-target\debug\app.exe]
    # 停止：pwsh -File tools/desktop-wallpaper.ps1 -Stop
    [string]$Page = "home",
    [string]$Theme = "ct-pack-folia-poster",
    [switch]$SubtitleWallpaper,
    [string]$Exe = "D:\gpui-target\debug\app.exe",
    [switch]$Stop
)
$dir = Join-Path $env:LOCALAPPDATA "myt-gpui"
$pidFile = Join-Path $dir "desktop-wp.pid"
if ($Stop) {
    # 先落停止信号让壁纸进程自己解绑、还原窗口样式并重绘 WorkerW，1 秒轮询；超时再强杀。
    $sig = Join-Path $dir "desktop-wp.stop"
    Set-Content -Path $sig -Value "stop" -ErrorAction SilentlyContinue
    if (Test-Path $pidFile) {
        $old = Get-Content $pidFile -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($old) {
            $p = Get-Process -Id ([int]$old) -ErrorAction SilentlyContinue
            if ($p) {
                for ($i = 0; $i -lt 30 -and -not $p.HasExited; $i++) { Start-Sleep -Milliseconds 100 }
                if (-not $p.HasExited) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }
            }
        }
        Remove-Item $pidFile -Force -ErrorAction SilentlyContinue
    }
    Remove-Item $sig -Force -ErrorAction SilentlyContinue
    exit 0
}
if (-not (Test-Path $Exe)) { Write-Error "找不到 $Exe，先 cargo build --bin app"; exit 1 }
New-Item -ItemType Directory -Force -Path $dir | Out-Null
if (Test-Path $pidFile) {
    $old = Get-Content $pidFile -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($old) { Stop-Process -Id ([int]$old) -Force -ErrorAction SilentlyContinue }
}
$env:MYT_DESKTOP_WP = "1"
if ($SubtitleWallpaper) {
    $env:MYT_WP = "1"
} else {
    $env:MYT_PAGE = $Page
    $env:MYT_THEME = $Theme
}
$env:MYT_SIZE = "1600x900"
$p = Start-Process -FilePath $Exe -PassThru -WindowStyle Hidden
Set-Content -Path $pidFile -Value $p.Id
Write-Output "桌面壁纸已启动（PID $($p.Id)）。停止：pwsh -File tools/desktop-wallpaper.ps1 -Stop"