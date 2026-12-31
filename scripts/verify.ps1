<#
.SYNOPSIS
  [auto] checks for the current task. Exit 0 = all passed.
.PARAMETER Tests
  Optional unit test filter, e.g. "*Paginator*" (passed to --tests).
.PARAMETER NoLint
  Skip lintDebug for quick loops. Lint runs by default.
.PARAMETER Task
  Task id; saves the output tail to docs/evidence/<Task>/verify-<time>.txt.
.PARAMETER SkipTests
  Skip unit tests and test-result checks (use -NoLint for a build-only run).
.PARAMETER ForceTests
  Run the unit tests even if nothing changed, instead of accepting Gradle's cached results.
#>
param(
  [string]$Tests = "",
  [switch]$NoLint,
  [string]$Task = "",
  [switch]$SkipTests,
  [switch]$ForceTests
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

function Write-Log([string]$Line) {
  Write-Host $Line
  [void]$log.Add($Line)
}

function Get-KnownSkips {
  $known = @{}
  $malformed = @()
  $path = Join-Path $projectRoot "scripts\known-skips.txt"
  if (Test-Path -LiteralPath $path) {
    foreach ($raw in (Get-Content -LiteralPath $path -Encoding UTF8)) {
      $line = $raw.Trim()
      if (-not $line -or $line.StartsWith("#")) { continue }
      $parts = $line -split '\s+[\u2014]\s+', 2
      if ($parts.Count -ne 2 -or -not $parts[0].Trim() -or -not $parts[1].Trim()) {
        $malformed += $line
        continue
      }
      $known[$parts[0].Trim()] = $parts[1].Trim()
    }
  }
  return @{ Entries = $known; Malformed = $malformed }
}

try {
  if (-not (Test-Path -LiteralPath ".\gradlew.bat")) { throw "gradlew.bat not found in $projectRoot" }

  if (-not (Step "contracts-check" { powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\contracts-check.ps1 })) { $failed = $true }

  if (-not $failed) {
    if (-not (Step "assembleDebug" { .\gradlew.bat assembleDebug --console=plain })) { $failed = $true }
  }

  $testsRan = $false
  if (-not $failed -and -not $SkipTests) {
    $testsRan = $true
    # --rerun applies only to the test task, so the build itself stays incremental.
    $rerun = @(if ($ForceTests) { "--rerun" })
    if ($Tests) {
      if (-not (Step "unit tests ($Tests)" { .\gradlew.bat testDebugUnitTest @rerun --tests $Tests --console=plain })) { $failed = $true }
    } else {
      if (-not (Step "unit tests" { .\gradlew.bat testDebugUnitTest @rerun --console=plain })) { $failed = $true }
    }
  }

  if ($testsRan) {
    Write-Host "=== test results"
    [void]$log.Add("=== test results")
    $resultsOk = $true
    try {
      $resultsDir = Join-Path $projectRoot "app\build\test-results\testDebugUnitTest"
      $files = @(Get-ChildItem -Path $resultsDir -Filter "TEST-*.xml" -ErrorAction SilentlyContinue)
      if ($files.Count -eq 0) { throw "no TEST-*.xml files in $resultsDir" }

      $knownInfo = Get-KnownSkips
      $knownSkips = $knownInfo.Entries
      $testCount = 0
      $failureCount = 0
      $errorCount = 0
      $skippedCount = 0
      $unknownSkips = @()

      foreach ($file in $files) {
        [xml]$xml = Get-Content -LiteralPath $file.FullName -Raw
        $cases = @($xml.testsuite.testcase)
        foreach ($case in $cases) {
          $testCount++
          if ($null -ne $case.SelectSingleNode("failure")) { $failureCount++ }
          if ($null -ne $case.SelectSingleNode("error")) { $errorCount++ }
          if ($null -ne $case.SelectSingleNode("skipped")) {
            $skippedCount++
            $className = [string]$case.classname
            $methodName = [string]$case.name
            $simpleClass = $className.Substring($className.LastIndexOf('.') + 1)
            $key = "$simpleClass#$methodName"
            $fullKey = "$className#$methodName"
            if (-not ($knownSkips.ContainsKey($key) -or $knownSkips.ContainsKey($fullKey))) {
              $unknownSkips += $key
            }
          }
        }
      }

      Write-Log ("tests={0} failures={1} errors={2} skipped={3}" -f $testCount, $failureCount, $errorCount, $skippedCount)

      if ($knownInfo.Malformed.Count -gt 0) {
        Write-Log "Malformed scripts/known-skips.txt entries (expected 'Class#method - reason' with an em dash):"
        foreach ($line in $knownInfo.Malformed) { Write-Log "  $line" }
        $resultsOk = $false
      }
      if ($unknownSkips.Count -gt 0) {
        Write-Log "Unallowlisted skipped tests (add to scripts/known-skips.txt or fix):"
        foreach ($skip in $unknownSkips) { Write-Log "  $skip" }
        $resultsOk = $false
      }
    } catch {
      Write-Log "ERROR: test results: $_"
      $resultsOk = $false
    }

    if ($resultsOk) {
      Write-Host "OK: test results"; [void]$log.Add("OK: test results")
    } else {
      Write-Host "FAILED: test results"; [void]$log.Add("FAILED: test results")
      $failed = $true
    }
  }

  if (-not $failed -and -not $NoLint) {
    if (-not (Step "lintDebug" { .\gradlew.bat lintDebug --console=plain })) {
      $failed = $true
    } else {
      $lintReport = Join-Path $projectRoot "app\build\reports\lint-results-debug.txt"
      if (Test-Path -LiteralPath $lintReport) {
        $lintSummary = (Get-Content -LiteralPath $lintReport -Tail 1).Trim()
        if ($lintSummary) { Write-Log "Lint report: $lintSummary" }
      }
    }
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
