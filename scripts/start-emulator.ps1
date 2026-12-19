<#
.SYNOPSIS
  Start an Android emulator (detached) and wait until it has booted.
.PARAMETER AvdName
  AVD to start. Default: the first one from 'emulator -list-avds'.
.PARAMETER Sdk
  SDK root. Default: ANDROID_HOME, ANDROID_SDK_ROOT, then %LOCALAPPDATA%\Android\Sdk.
.PARAMETER TimeoutSec
  How long to wait for boot. Default 240.
.PARAMETER ColdBoot
  Ignore the saved snapshot.
#>
param(
  [string]$AvdName = "",
  [string]$Sdk = "",
  [int]$TimeoutSec = 240,
  [switch]$ColdBoot
)

$ErrorActionPreference = "Continue"  # native tools write to stderr; errors use throw

if (-not $Sdk) {
  foreach ($p in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
    if ($p -and (Test-Path -LiteralPath (Join-Path $p "emulator\emulator.exe"))) { $Sdk = $p; break }
  }
}
if (-not $Sdk) { throw "Android SDK with the emulator package not found. Run doctor.ps1." }

$emulator = Join-Path $Sdk "emulator\emulator.exe"
$adb = Join-Path $Sdk "platform-tools\adb.exe"
if (-not (Test-Path -LiteralPath $adb)) { throw "adb not found at $adb. Install platform-tools." }

$avds = @(& $emulator -list-avds 2>$null | Where-Object { $_ -and ($_ -notmatch '^INFO|^WARNING') })
if ($avds.Count -eq 0) { throw "No AVDs exist. Create one with setup.ps1 -CreateAvd." }
if (-not $AvdName) { $AvdName = $avds[0] }
if ($avds -notcontains $AvdName) { throw "AVD '$AvdName' not found. Available: $($avds -join ', ')" }

$before = @(& $adb devices | Select-String -Pattern '^emulator-\d+' | ForEach-Object { ($_.Line -split '\s+')[0] })

$argList = @("-avd", $AvdName, "-no-boot-anim")
if ($ColdBoot) { $argList += "-no-snapshot-load" }
Write-Output "Starting $AvdName ..."
Start-Process -FilePath $emulator -ArgumentList $argList -WindowStyle Normal | Out-Null

$deadline = (Get-Date).AddSeconds($TimeoutSec)
$serial = $null
while ((Get-Date) -lt $deadline) {
  Start-Sleep -Seconds 3
  $now = @(& $adb devices | Select-String -Pattern '^emulator-\d+' | ForEach-Object { ($_.Line -split '\s+')[0] })
  $new = @($now | Where-Object { $before -notcontains $_ })
  if ($new.Count -gt 0) { $serial = $new[0] }
  elseif (-not $serial -and $now.Count -gt 0 -and $before.Count -eq 0) { $serial = $now[0] }
  if ($serial) {
    $booted = (& $adb -s $serial shell getprop sys.boot_completed 2>$null) -join ""
    if ($booted.Trim() -eq "1") {
      Write-Output "BOOTED $serial ($AvdName)"
      exit 0
    }
  }
}
throw "Emulator did not finish booting within $TimeoutSec s. Check the emulator window, or retry with -ColdBoot."
