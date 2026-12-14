param([int]$Settle = 1500, [int]$Tries = 10)
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System; using System.Runtime.InteropServices;
public class P2 {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
  [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint flags);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int cmd);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
}
"@
Get-Process app -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Milliseconds 300
$env:MYT_PAGE = "home"; $env:MYT_THEME = "console"; $env:MYT_SIZE = "1120x700"
$psi = New-Object System.Diagnostics.ProcessStartInfo "D:\gpui-target\debug\app.exe"
$psi.UseShellExecute = $false
$psi.WorkingDirectory = "D:\gpui-probe"
$proc = [System.Diagnostics.Process]::Start($psi)
$h = [IntPtr]::Zero
while ($h -eq [IntPtr]::Zero) { Start-Sleep -Milliseconds 200; $proc.Refresh(); $h = $proc.MainWindowHandle }
[void][P2]::ShowWindow($h, 5); [void][P2]::SetForegroundWindow($h)
Start-Sleep -Milliseconds $Settle
$wr = New-Object P2+RECT
[void][P2]::GetWindowRect($h, [ref]$wr)
$bmp = New-Object System.Drawing.Bitmap ($wr.Right - $wr.Left), ($wr.Bottom - $wr.Top)
for ($i = 0; $i -lt $Tries; $i++) {
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $hdc = $g.GetHdc(); $ok = [P2]::PrintWindow($h, $hdc, 2); $g.ReleaseHdc($hdc); $g.Dispose()
  $w = 0; $n = 0
  for ($y = 0; $y -lt $bmp.Height; $y += 60) { for ($x = 0; $x -lt $bmp.Width; $x += 60) { $c = $bmp.GetPixel($x, $y); if ($c.R -gt 245 -and $c.G -gt 245 -and $c.B -gt 245) { $w++ }; $n++ } }
  "{0}: ok={1} white={2:P0} sample={3}" -f $i, $ok, ($w / [double]$n), $bmp.GetPixel(10, 10)
  Start-Sleep -Milliseconds 1500
}
$bmp.Save("D:\gpui-probe\out\probe\diag.png", [System.Drawing.Imaging.ImageFormat]::Png)
Stop-Process -Id $proc.Id -Force
