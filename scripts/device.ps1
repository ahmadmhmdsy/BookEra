<#
.SYNOPSIS
  [device] checks on the running emulator/phone. Never starts or stops emulators.
.EXAMPLE
  .\scripts\device.ps1 -Install -Launch
  .\scripts\device.ps1 -Screenshot -Name "arabic-rtl" -Task T06
  .\scripts\device.ps1 -UiDump -Name "reader" -Task T06
  .\scripts\device.ps1 -Locale ar
  .\scripts\device.ps1 -Logcat -Task T06
  .\scripts\device.ps1 -OpenUri "content://..." -Mime application/pdf
#>
param(
  [string]$Serial = "",
  [string]$Package = "",
  [string]$Apk = "",
  [switch]$Install,
  [switch]$Launch,
  [switch]$Screenshot,
  [switch]$UiDump,
  [switch]$Logcat,
  [switch]$ClearData,
  [string]$Locale = "",
  [string]$OpenUri = "",
  [string]$Mime = "",
  [string]$Name = "",
  [string]$Task = ""
)

$ErrorActionPreference = "Continue"  # native tools write to stderr; errors use throw
$projectRoot = Split-Path -Parent $PSScriptRoot

# adb
$adb = (Get-Command adb.exe -ErrorAction SilentlyContinue).Source
if (-not $adb) {
  foreach ($p in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
    if ($p -and (Test-Path -LiteralPath (Join-Path $p "platform-tools\adb.exe"))) { $adb = Join-Path $p "platform-tools\adb.exe"; break }
  }
}
if (-not $adb) { throw "adb not found. Run: . .\scripts\env.ps1" }

# device
$devices = @(& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '\tdevice$' } | ForEach-Object { ($_ -split '\s+')[0] })
if (-not $Serial) {
  if ($devices.Count -eq 0) { throw "No device. Ask the user to start the emulator or connect a phone." }
  if ($devices.Count -gt 1) { Write-Output "Several devices: $($devices -join ', '); using $($devices[0]). Pass -Serial to choose." }
  $Serial = $devices[0]
}

# package (applicationId) from the app build file
if (-not $Package) {
  foreach ($f in @("app\build.gradle.kts", "app\build.gradle")) {
    $path = Join-Path $projectRoot $f
    if (Test-Path -LiteralPath $path) {
      $m = Select-String -LiteralPath $path -Pattern 'applicationId\s*=?\s*"([^"]+)"' | Select-Object -First 1
      if ($m) { $Package = $m.Matches[0].Groups[1].Value; break }
    }
  }
}

function Evidence-Path([string]$Ext) {
  $folder = if ($Task) { $Task } else { "misc" }
  $dir = Join-Path $projectRoot "docs\evidence\$folder"
  New-Item -ItemType Directory -Force -Path $dir | Out-Null
  $base = if ($Name) { $Name } else { "capture" }
  return Join-Path $dir ("{0}-{1}.{2}" -f $base, (Get-Date -Format "HHmmss"), $Ext)
}

if ($Install) {
  if (-not $Apk) { $Apk = Join-Path $projectRoot "app\build\outputs\apk\debug\app-debug.apk" }
  if (-not (Test-Path -LiteralPath $Apk)) { throw "APK not found: $Apk (run .\scripts\verify.ps1 first)" }
  & $adb -s $Serial install -r -t $Apk
  if ($LASTEXITCODE -ne 0) { throw "install failed" }
}

if ($ClearData) {
  if (-not $Package) { throw "Package unknown; pass -Package" }
  & $adb -s $Serial shell pm clear $Package | Out-Null
  Write-Output "Cleared data for $Package"
}

if ($Locale) {
  if (-not $Package) { throw "Package unknown; pass -Package" }
  & $adb -s $Serial shell cmd locale set-app-locales $Package --locales $Locale
  Write-Output "Per-app locale for $Package set to $Locale (Android 13+). Relaunch the app to apply."
}

if ($Launch) {
  if (-not $Package) { throw "Package unknown; pass -Package" }
  & $adb -s $Serial shell am force-stop $Package | Out-Null
  & $adb -s $Serial logcat -c | Out-Null
  & $adb -s $Serial shell monkey -p $Package -c android.intent.category.LAUNCHER 1 | Out-Null
  Start-Sleep -Seconds 3
  Write-Output "Launched $Package on $Serial"
}

if ($OpenUri) {
  $args2 = @("-s", $Serial, "shell", "am", "start", "-a", "android.intent.action.VIEW", "-d", $OpenUri)
  if ($Mime) { $args2 += @("-t", $Mime) }
  & $adb @args2
}

if ($Screenshot) {
  $file = Evidence-Path "png"
  $remote = "/sdcard/agent_shot.png"
  & $adb -s $Serial shell screencap -p $remote | Out-Null
  & $adb -s $Serial pull $remote $file | Out-Null
  & $adb -s $Serial shell rm $remote | Out-Null
  Write-Output "Screenshot: $file"
}

if ($UiDump) {
  $file = Evidence-Path "xml"
  $remote = "/sdcard/agent_ui.xml"
  & $adb -s $Serial shell uiautomator dump $remote | Out-Null
  & $adb -s $Serial pull $remote $file | Out-Null
  & $adb -s $Serial shell rm $remote | Out-Null
  Write-Output "UI dump: $file"
}

if ($Logcat) {
  $file = Evidence-Path "txt"
  $file = $file -replace '\\([^\\]+)\.txt$', '\logcat-$1.txt'
  & $adb -s $Serial logcat -d -v time "*:E" | Set-Content -LiteralPath $file -Encoding UTF8
  $crash = Select-String -LiteralPath $file -Pattern "FATAL EXCEPTION|ANR in" -SimpleMatch:$false
  Write-Output "Logcat errors: $file"
  if ($crash) { Write-Output "CRASH/ANR FOUND:"; $crash | Select-Object -First 5 | ForEach-Object { Write-Output $_.Line }; exit 2 }
}
exit 0
