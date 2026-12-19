<#
.SYNOPSIS
  [auto] checks for the current task. Exit 0 = all passed.
.PARAMETER Tests
  Optional unit test filter, e.g. "*Paginator*" (passed to --tests).
.PARAMETER Lint
  Also run lintDebug.
.PARAMETER Task
  Task id; saves the output tail to docs/evidence/<Task>/verify-<time>.txt.
.PARAMETER SkipTests
  Build only.
#>
param(
  [string]$Tests = "",
  [switch]$Lint,
  [string]$Task = "",
  [switch]$SkipTests
)

$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
. (Join-Path $PSScriptRoot "env.ps1") -Quiet   # same SDK/JDK as device.ps1 and run-app.ps1
$log = New-Object System.Collections.ArrayList
$failed = $false

function Step([string]$Name, [scriptblock]$Body) {
  Write-Host "=== $Name"
  [void]$log.Add("=== $Name")
  $out = & $Body 2>&1
  $code = $LASTEXITCODE
  $out | Select-Object -Last 40 | ForEach-Object { Write-Host $_; [void]$log.Add("$_") }
  if ($code -ne 0) {
    Write-Host "FAILED: $Name (exit $code)"; [void]$log.Add("FAILED: $Name (exit $code)")
    return $false
  }
  Write-Host "OK: $Name"; [void]$log.Add("OK: $Name")
  return $true
}

try {
  if (-not (Test-Path -LiteralPath ".\gradlew.bat")) { throw "gradlew.bat not found in $projectRoot" }

  if (-not (Step "contracts-check" { powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\contracts-check.ps1 })) { $failed = $true }

  if (-not $failed) {
    if (-not (Step "assembleDebug" { .\gradlew.bat assembleDebug --console=plain })) { $failed = $true }
  }

  if (-not $failed -and -not $SkipTests) {
    if ($Tests) {
      if (-not (Step "unit tests ($Tests)" { .\gradlew.bat testDebugUnitTest --tests $Tests --console=plain })) { $failed = $true }
    } else {
      if (-not (Step "unit tests" { .\gradlew.bat testDebugUnitTest --console=plain })) { $failed = $true }
    }
  }

  if (-not $failed -and $Lint) {
    if (-not (Step "lintDebug" { .\gradlew.bat lintDebug --console=plain })) { $failed = $true }
  }
} catch {
  Write-Output "ERROR: $_"; [void]$log.Add("ERROR: $_"); $failed = $true
} finally {
  if ($Task) {
    $dir = Join-Path $projectRoot "docs\evidence\$Task"
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $file = Join-Path $dir ("verify-{0}.txt" -f (Get-Date -Format "yyyyMMdd-HHmmss"))
    $log | Set-Content -LiteralPath $file -Encoding UTF8
    Write-Output "Saved: $file"
  }
  Pop-Location
}

if ($failed) { Write-Output "VERIFY: FAILED"; exit 1 }
Write-Output "VERIFY: PASSED"
exit 0
