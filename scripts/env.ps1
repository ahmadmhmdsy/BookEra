<#
.SYNOPSIS
  Dot-source to set Android build variables for this shell:  . .\scripts\env.ps1
  Picks the SDK that really has platform-tools AND the emulator, even when a system-wide
  ANDROID_HOME points at an incomplete SDK (common on machines with two SDKs).
.PARAMETER ProjectGradleHome
  Put the Gradle cache inside the project (.gradle-home) for sandboxes that only allow
  writes in the workspace. First build downloads dependencies again.
.PARAMETER Quiet
  Print nothing unless something is missing.
#>
param([switch]$ProjectGradleHome, [switch]$Quiet)

$projectRoot = Split-Path -Parent $PSScriptRoot

function Test-Sdk([string]$p, [switch]$NeedEmulator) {
  if (-not $p) { return $false }
  if (-not (Test-Path -LiteralPath (Join-Path $p "platform-tools\adb.exe"))) { return $false }
  if ($NeedEmulator -and -not (Test-Path -LiteralPath (Join-Path $p "emulator\emulator.exe"))) { return $false }
  return $true
}

function Test-Writable([string]$p) {
  # Gradle installs missing SDK packages (e.g. a new compileSdk platform) itself, but only into a
  # writable SDK. A system-wide SDK that only Administrators can write to makes the build fail.
  $probe = Join-Path $p (".bookera-write-test-{0}" -f [guid]::NewGuid().ToString("N"))
  try { New-Item -ItemType File -Path $probe -ErrorAction Stop | Out-Null; Remove-Item -LiteralPath $probe -Force; return $true } catch { return $false }
}

$candidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk", "$env:USERPROFILE\Android\sdk") | Where-Object { $_ } | Select-Object -Unique
$sdk = $candidates | Where-Object { (Test-Sdk $_ -NeedEmulator) -and (Test-Writable $_) } | Select-Object -First 1
if (-not $sdk) { $sdk = $candidates | Where-Object { Test-Sdk $_ -NeedEmulator } | Select-Object -First 1 }
if (-not $sdk) { $sdk = $candidates | Where-Object { Test-Sdk $_ } | Select-Object -First 1 }

$notes = @()
if ($sdk) {
  if ($env:ANDROID_HOME -and ($env:ANDROID_HOME -ne $sdk)) { $notes += "ANDROID_HOME was '$($env:ANDROID_HOME)' (incomplete or read-only SDK); using '$sdk' for this shell." }
  $env:ANDROID_HOME = $sdk
  $env:ANDROID_SDK_ROOT = $sdk
  foreach ($sub in @("platform-tools", "emulator")) {
    $dir = Join-Path $sdk $sub
    if ((Test-Path -LiteralPath $dir) -and ($env:Path -notlike "*$dir*")) { $env:Path = "$dir;$env:Path" }
  }
}

if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
  foreach ($p in @("$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr")) {
    if (Test-Path -LiteralPath (Join-Path $p "bin\java.exe")) { $env:JAVA_HOME = $p; break }
  }
}

if ($ProjectGradleHome) { $env:GRADLE_USER_HOME = Join-Path $projectRoot ".gradle-home" }

$avdHome = if ($env:ANDROID_AVD_HOME) { $env:ANDROID_AVD_HOME } else { "$env:USERPROFILE\.android\avd (default)" }

if (-not $Quiet) {
  $notes | ForEach-Object { Write-Output "NOTE: $_" }
  Write-Output ("ANDROID_HOME={0}" -f $env:ANDROID_HOME)
  Write-Output ("JAVA_HOME={0}" -f $env:JAVA_HOME)
  Write-Output ("ANDROID_AVD_HOME={0}" -f $avdHome)
  Write-Output ("GRADLE_USER_HOME={0}" -f $(if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { "(default)" }))
}
if (-not $sdk) { Write-Output "WARNING: no Android SDK with platform-tools found. Run the android-dev-env-windows doctor." }
if (-not $env:JAVA_HOME) { Write-Output "WARNING: JDK not found. Install Android Studio or set JAVA_HOME (JDK 17+)." }
