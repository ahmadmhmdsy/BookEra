<#
.SYNOPSIS
  One command for people: set env, start an emulator if no device is attached, build the
  debug APK, install it and launch it. (Agents use verify.ps1 + device.ps1 instead and never
  start emulators.)
.PARAMETER Avd
  AVD to start when no device is attached. Default: $env:AVD_NAME, else the first AVD listed.
.PARAMETER ColdBoot
  Start the emulator without loading its snapshot (fixes most snapshot errors).
.PARAMETER NoBuild
  Install and launch the existing APK.
.EXAMPLE
  powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-app.ps1
  powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\run-app.ps1 -Avd Nawa_Phone -ColdBoot
#>
param([string]$Avd = "", [switch]$ColdBoot, [switch]$NoBuild, [int]$BootTimeoutSec = 300)

$ErrorActionPreference = "Continue"
$projectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot "env.ps1")
if (-not $env:ANDROID_HOME) { throw "Android SDK not found." }
$adb = Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"
$emulator = Join-Path $env:ANDROID_HOME "emulator\emulator.exe"

$online = @(& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '\tdevice$' })
if ($online.Count -eq 0) {
  if (-not (Test-Path -LiteralPath $emulator)) { throw "No device attached and no emulator installed in $($env:ANDROID_HOME)." }
  $avds = @(& $emulator -list-avds 2>$null | Where-Object { $_ -and ($_ -notmatch '^INFO|^WARNING') })
  if ($avds.Count -eq 0) { throw "No AVDs found (ANDROID_AVD_HOME=$($env:ANDROID_AVD_HOME)). Create one in Android Studio." }
  if (-not $Avd) { $Avd = if ($env:AVD_NAME) { $env:AVD_NAME } else { $avds[0] } }
  if ($avds -notcontains $Avd) { throw "AVD '$Avd' not found. Available: $($avds -join ', ')" }
  $emuArgs = @("-avd", $Avd, "-no-boot-anim")
  if ($ColdBoot) { $emuArgs += "-no-snapshot-load" }
  Write-Output "Starting emulator $Avd ..."
  Start-Process -FilePath $emulator -ArgumentList $emuArgs | Out-Null
  $deadline = (Get-Date).AddSeconds($BootTimeoutSec)
  $booted = $false
  while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 3
    $state = (& $adb shell getprop sys.boot_completed 2>$null) -join ""
    if ($state.Trim() -eq "1") { $booted = $true; break }
  }
  if (-not $booted) { throw "Emulator did not boot within $BootTimeoutSec s. Retry with -ColdBoot." }
  Write-Output "Emulator booted."
} else {
  Write-Output "Using attached device: $($online[0])"
}

Push-Location $projectRoot
try {
  if (-not $NoBuild) {
    & .\gradlew.bat assembleDebug --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Build failed (exit $LASTEXITCODE)." }
  }
} finally { Pop-Location }

& powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot "device.ps1") -Install -Launch
exit $LASTEXITCODE
