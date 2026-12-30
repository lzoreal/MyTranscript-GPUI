param(
  [int]$Sample = 30,
  [string]$Ref = 'main',
  [string]$Repo = 'lzoreal/MyTranscript-GPUI',
  [string]$Workflow = 'radio-catalog.yml',
  [int]$WaitSeconds = 0,
  [string]$OutFile = ''
)

# 用 GitHub PAT 手动触发 radio-catalog workflow_dispatch 的 probe_sample 输入。
# PAT 读取顺序：GITHUB_PAT / GH_TOKEN / GITHUB_TOKEN，最后回退到 git credential fill；
# 需要 repo + workflow 权限（经典 PAT）或 Actions read/write 权限（fine-grained PAT）。
# 指定 -WaitSeconds 时等待并下载 radio-probe-report artifact 到 out/radio-probe-report.json。

$ErrorActionPreference = 'Stop'
if ($Sample -lt 1 -or $Sample -gt 200) { throw 'Sample 需在 1..200 之间（建议 ≤30）' }

$root = Split-Path -Parent $PSScriptRoot
if (-not $OutFile) { $OutFile = Join-Path $root 'out\radio-probe-report.json' }

function Get-GitHubPat {
  foreach ($name in 'GITHUB_PAT', 'GH_TOKEN', 'GITHUB_TOKEN') {
    $value = [Environment]::GetEnvironmentVariable($name)
    if ($value) { return $value.Trim() }
  }
  $old = $env:GIT_TERMINAL_PROMPT
  $env:GIT_TERMINAL_PROMPT = '0'
  try {
    $cred = ("protocol=https`nhost=github.com`n`n" | git credential fill 2>$null)
  } finally {
    $env:GIT_TERMINAL_PROMPT = $old
  }
  if ($LASTEXITCODE -eq 0) {
    foreach ($line in $cred) {
      if ($line -match '^password=(.+)$') { return $Matches[1].Trim() }
    }
  }
  throw '未找到 GitHub PAT：请设置 GITHUB_PAT / GH_TOKEN，或先配置 git credential（需 repo + workflow 权限）'
}

$pat = Get-GitHubPat
$headers = @{
  Authorization          = "Bearer $pat"
  Accept                 = 'application/vnd.github+json'
  'X-GitHub-Api-Version' = '2022-11-28'
  'User-Agent'           = 'gpui-probe-radio-probe'
}
$api = 'https://api.github.com'
$workflowPath = "$api/repos/$Repo/actions/workflows/$Workflow"

function Get-WorkflowRuns {
  param([int]$PerPage = 30)
  try {
    return (Invoke-RestMethod -Uri "$workflowPath/runs?per_page=$PerPage" -Headers $headers).workflow_runs
  } catch {
    return @()
  }
}

$existing = @{}
foreach ($r in (Get-WorkflowRuns -PerPage 50)) { $existing[[string]$r.id] = $true }

$body = @{ ref = $Ref; inputs = @{ probe_sample = "$Sample" } } | ConvertTo-Json -Depth 4
Invoke-RestMethod -Method Post -Uri "$workflowPath/dispatches" -Headers $headers -Body $body -ContentType 'application/json' | Out-Null
Write-Output "已触发 $Workflow probe_sample=$Sample ref=$Ref"

$run = $null
$deadline = (Get-Date).AddSeconds(60)
do {
  Start-Sleep -Seconds 2
  foreach ($r in (Get-WorkflowRuns -PerPage 20)) {
    if (-not $existing.ContainsKey([string]$r.id) -and $r.event -eq 'workflow_dispatch') { $run = $r; break }
  }
} while (-not $run -and (Get-Date) -lt $deadline)
if (-not $run) { throw '触发后未在 60 秒内发现新的 workflow_dispatch run，请查看 Actions 页面' }

Write-Output "run_id=$($run.id)"
Write-Output "run_url=$($run.html_url)"
Write-Output "status=$($run.status) conclusion=$($run.conclusion)"

if ($WaitSeconds -le 0) {
  Write-Output "等待报告: pwsh -File tools/trigger-radio-probe.ps1 -Sample $Sample -WaitSeconds 600（或直接打开 run_url 下载 artifact）"
  exit 0
}

$artifact = $null
$deadline = (Get-Date).AddSeconds($WaitSeconds)
do {
  Start-Sleep -Seconds 5
  try {
    $runInfo = Invoke-RestMethod -Uri "$api/repos/$Repo/actions/runs/$($run.id)" -Headers $headers
  } catch {
    $runInfo = $null
  }
  try {
    $arts = (Invoke-RestMethod -Uri "$api/repos/$Repo/actions/runs/$($run.id)/artifacts" -Headers $headers).artifacts
  } catch {
    $arts = @()
  }
  $artifact = $arts | Where-Object { $_.name -eq 'radio-probe-report' -and -not $_.expired } | Select-Object -First 1
  if ($artifact) { break }
  if ($runInfo -and $runInfo.status -eq 'completed' -and $runInfo.conclusion -ne 'success') {
    throw "workflow 在生成 probe artifact 前结束：status=$($runInfo.status) conclusion=$($runInfo.conclusion) url=$($run.html_url)"
  }
} while ((Get-Date) -lt $deadline)
if (-not $artifact) { throw "等待 radio-probe-report artifact 超时（${WaitSeconds}s）：$($run.html_url)" }

Write-Output "artifact_id=$($artifact.id) size=$($artifact.size_in_bytes)"
New-Item -ItemType Directory -Force -Path (Split-Path -Parent $OutFile) | Out-Null
$zip = Join-Path ([IO.Path]::GetTempPath()) "radio-probe-$($run.id).zip"
$extract = Join-Path ([IO.Path]::GetTempPath()) "radio-probe-$($run.id)"
Invoke-WebRequest -Uri $artifact.archive_download_url -Headers $headers -OutFile $zip
if (Test-Path $extract) { Remove-Item -Recurse -Force $extract }
Expand-Archive -LiteralPath $zip -DestinationPath $extract -Force
$json = Get-ChildItem -Path $extract -Filter 'radio-probe-report.json' -Recurse | Select-Object -First 1
if (-not $json) { throw 'artifact 中未找到 radio-probe-report.json' }
Copy-Item -LiteralPath $json.FullName -Destination $OutFile -Force
Remove-Item -LiteralPath $zip -Force
Remove-Item -LiteralPath $extract -Recurse -Force
Write-Output "report=$OutFile"
