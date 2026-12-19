<#
.SYNOPSIS
  Read-only check of a Windows Android toolchain. Changes nothing.
.PARAMETER Json
  Print results as JSON instead of text.
.PARAMETER ProjectDir
  Optional Android project folder to check (local.properties, Gradle wrapper).
#>
param(
  [switch]$Json,
  [string]$ProjectDir = ""
)

$ErrorActionPreference = "SilentlyContinue"
$results = New-Object System.Collections.ArrayList

function Add-Result([string]$Area, [string]$Status, [string]$Detail, [string]$Fix = "") {
  [void]$results.Add([pscustomobject]@{ Area = $Area; Status = $Status; Detail = $Detail; Fix = $Fix })
}

function First-Existing([string[]]$Paths) {
  foreach ($p in $Paths) {
    if ($p -and (Test-Path -LiteralPath $p)) { return $p }
  }
  return $null
}

# --- System ---------------------------------------------------------------
$os = Get-CimInstance Win32_OperatingSystem
Add-Result "Windows" "OK" ("{0} build {1}" -f $os.Caption, $os.BuildNumber)
Add-Result "PowerShell" "OK" $PSVersionTable.PSVersion.ToString()
$ramGb = [math]::Round($os.TotalVisibleMemorySize / 1MB, 1)
if ($ramGb -lt 16) {
  Add-Result "RAM" "WARN" "$ramGb GB" "Emulator + Gradle + agent is tight below 16 GB; prefer a USB phone or close other apps."
} else {
  Add-Result "RAM" "OK" "$ramGb GB"
}

# --- Android Studio and JDK --------------------------------------------------
$studio = First-Existing @(
  "$env:ProgramFiles\Android\Android Studio",
  "${env:ProgramFiles(x86)}\Android\Android Studio",
  "$env:LOCALAPPDATA\Programs\Android Studio"
)
if ($studio) {
  $build = Get-Content -LiteralPath (Join-Path $studio "build.txt") -TotalCount 1
  Add-Result "Android Studio" "OK" "$studio ($build)"
} else {
  Add-Result "Android Studio" "WARN" "Not found in the usual folders" "Optional. Recommended if no SDK/JDK exists: install from developer.android.com/studio."
}

$javaCandidates = @()
if ($env:JAVA_HOME) { $javaCandidates += (Join-Path $env:JAVA_HOME "bin\java.exe") }
if ($studio) { $javaCandidates += (Join-Path $studio "jbr\bin\java.exe") }
$javaOnPath = (Get-Command java.exe).Source
if ($javaOnPath) { $javaCandidates += $javaOnPath }
$javaExe = First-Existing $javaCandidates
if ($javaExe) {
  $ver = (& $javaExe -version 2>&1 | Select-Object -First 1) -join ""
  $src = "PATH"
  if ($env:JAVA_HOME -and $javaExe.StartsWith($env:JAVA_HOME)) { $src = "JAVA_HOME" }
  elseif ($studio -and $javaExe.StartsWith($studio)) { $src = "Android Studio jbr" }
  Add-Result "JDK" "OK" "$javaExe [$src] $ver"
  if (-not $env:JAVA_HOME) {
    Add-Result "JAVA_HOME" "WARN" "Not set" "Gradle can usually find Java, but set JAVA_HOME for agents: setup.ps1 -SessionEnv (session) or set it for the user."
  }
} else {
  Add-Result "JDK" "MISSING" "No java.exe found" "Install Android Studio (bundles a JDK) or a JDK 17+; then set JAVA_HOME."
}

# --- SDK root --------------------------------------------------------------
$sdkSources = [ordered]@{
  "ANDROID_HOME"           = $env:ANDROID_HOME
  "ANDROID_SDK_ROOT"       = $env:ANDROID_SDK_ROOT
  "LOCALAPPDATA default"   = "$env:LOCALAPPDATA\Android\Sdk"
  "USERPROFILE\Android\sdk" = "$env:USERPROFILE\Android\sdk"
}
if ($ProjectDir) {
  $lp = Join-Path $ProjectDir "local.properties"
  if (Test-Path -LiteralPath $lp) {
    $line = Select-String -LiteralPath $lp -Pattern '^\s*sdk\.dir\s*=' | Select-Object -First 1
    if ($line) {
      $dir = ($line.Line -split '=', 2)[1].Trim() -replace '\\\\', '\' -replace '\\:', ':'
      $sdkSources["local.properties"] = $dir
    }
  }
}
$sdk = $null; $sdkFrom = ""
# Prefer an SDK that has both platform-tools and the emulator (machines can have two SDKs).
foreach ($k in $sdkSources.Keys) {
  $p = $sdkSources[$k]
  if ($p -and (Test-Path -LiteralPath (Join-Path $p "platform-tools\adb.exe")) -and (Test-Path -LiteralPath (Join-Path $p "emulator\emulator.exe"))) { $sdk = $p; $sdkFrom = $k; break }
}
if (-not $sdk) {
  foreach ($k in $sdkSources.Keys) {
    $p = $sdkSources[$k]
    if ($p -and (Test-Path -LiteralPath (Join-Path $p "platform-tools")) ) { $sdk = $p; $sdkFrom = "$k (no emulator)"; break }
  }
}
if (-not $sdk) {
  foreach ($k in $sdkSources.Keys) {
    $p = $sdkSources[$k]
    if ($p -and (Test-Path -LiteralPath $p)) { $sdk = $p; $sdkFrom = "$k (incomplete)"; break }
  }
}
if ($sdk) {
  Add-Result "SDK root" "OK" "$sdk [found via $sdkFrom]"
  if (-not $env:ANDROID_HOME) {
    Add-Result "ANDROID_HOME" "WARN" "Not set" "Set ANDROID_HOME=$sdk for agents and command-line builds (setup.ps1 -SessionEnv or user env)."
  } elseif ($env:ANDROID_HOME -ne $sdk) {
    Add-Result "ANDROID_HOME" "WARN" "Points at $($env:ANDROID_HOME), which is incomplete" "Builds/emulator may break. Use the project's env.ps1 (overrides per shell) or set ANDROID_HOME=$sdk for the user (setup.ps1 -PersistUserEnv)."
  }
  $avdHome = if ($env:ANDROID_AVD_HOME) { $env:ANDROID_AVD_HOME } else { "$env:USERPROFILE\.android\avd (default)" }
  Add-Result "ANDROID_AVD_HOME" "INFO" $avdHome "AVDs are read from here; keep it set if your AVDs live elsewhere."
} else {
  Add-Result "SDK root" "MISSING" "No Android SDK found" "Ask the user: install Android Studio (recommended) or command-line tools only."
}

# --- SDK packages ------------------------------------------------------------
$adb = $null; $emulatorExe = $null; $sdkmanager = $null; $avdmanager = $null
if ($sdk) {
  $adb = First-Existing @((Join-Path $sdk "platform-tools\adb.exe"))
  if ($adb) { Add-Result "platform-tools (adb)" "OK" $adb } else { Add-Result "platform-tools (adb)" "MISSING" "" "Install package platform-tools." }

  $emulatorExe = First-Existing @((Join-Path $sdk "emulator\emulator.exe"))
  if ($emulatorExe) { Add-Result "emulator" "OK" $emulatorExe } else { Add-Result "emulator" "MISSING" "" "Install package emulator (only needed for virtual devices)." }

  $cmdl = Get-ChildItem -LiteralPath (Join-Path $sdk "cmdline-tools") -Directory | Sort-Object Name -Descending
  foreach ($d in $cmdl) {
    $c = Join-Path $d.FullName "bin\sdkmanager.bat"
    if (Test-Path -LiteralPath $c) { $sdkmanager = $c; $avdmanager = Join-Path $d.FullName "bin\avdmanager.bat"; break }
  }
  if ($sdkmanager) { Add-Result "cmdline-tools" "OK" $sdkmanager } else { Add-Result "cmdline-tools" "WARN" "sdkmanager not found" "Install 'Android SDK Command-line Tools (latest)' from Android Studio SDK Manager, or let Gradle auto-install SDK packages." }

  foreach ($group in @("build-tools", "platforms", "ndk", "cmake")) {
    $items = (Get-ChildItem -LiteralPath (Join-Path $sdk $group) -Directory | ForEach-Object { $_.Name }) -join ", "
    if ($items) { Add-Result $group "OK" $items }
    elseif ($group -in @("ndk", "cmake")) { Add-Result $group "INFO" "none" "Only needed for native (C/C++) code." }
    else { Add-Result $group "MISSING" "none" "Gradle usually installs these on first build; or install via sdkmanager." }
  }

  $imgs = Get-ChildItem -LiteralPath (Join-Path $sdk "system-images") -Recurse -Depth 2 -Directory |
    Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName "system.img") } |
    ForEach-Object { $_.FullName.Substring($sdk.Length + 1) -replace '\\', ';' }
  if ($imgs) { Add-Result "system-images" "OK" ($imgs -join ", ") } else { Add-Result "system-images" "WARN" "none" "Needed to create an emulator: install one x86_64 image." }
}

# --- AVDs, hypervisor, devices ----------------------------------------------
if ($emulatorExe) {
  $avds = & $emulatorExe -list-avds 2>$null | Where-Object { $_ -and ($_ -notmatch '^INFO|^WARNING') }
  if ($avds) { Add-Result "AVDs" "OK" ($avds -join ", ") } else { Add-Result "AVDs" "WARN" "none" "Create one: setup.ps1 -CreateAvd." }
  $accel = (& $emulatorExe -accel-check 2>&1) -join " "
  if ($accel -match "is installed and usable|accel:\s*0") { Add-Result "Hypervisor" "OK" ($accel.Trim()) }
  else { Add-Result "Hypervisor" "WARN" ($accel.Trim()) "Enable Windows Hypervisor Platform + BIOS virtualization (admin + reboot; the user does this)." }
}
if ($adb) {
  $devs = & $adb devices 2>$null | Select-Object -Skip 1 | Where-Object { $_ -match '\S' }
  if ($devs) { Add-Result "Connected devices" "OK" ($devs -join "; ") } else { Add-Result "Connected devices" "INFO" "none running" "Start one with start-emulator.ps1, or connect a phone with USB debugging." }
}

# --- Android CLI -----------------------------------------------------------
$androidCli = (Get-Command android.exe).Source
if (-not $androidCli) { $androidCli = (Get-Command android).Source }
if (-not $androidCli) { $androidCli = First-Existing @("$env:USERPROFILE\.android\bin\android-cli.exe", "$env:USERPROFILE\.android\bin\android.exe") }
if ($androidCli) {
  Add-Result "Android CLI" "OK" $androidCli "Optional helper. 'android emulator' is disabled on Windows; use emulator.exe."
} else {
  Add-Result "Android CLI" "INFO" "not found" "Optional: see references/android-cli.md."
}

# --- Gradle ------------------------------------------------------------------
$gh = $env:GRADLE_USER_HOME
if (-not $gh) { $gh = "$env:USERPROFILE\.gradle (default)" }
Add-Result "GRADLE_USER_HOME" "INFO" $gh "For sandboxed agents set it inside the project (see references/agent-settings.md)."

if ($ProjectDir) {
  if (Test-Path -LiteralPath (Join-Path $ProjectDir "gradlew.bat")) { Add-Result "Project wrapper" "OK" "gradlew.bat present" }
  else { Add-Result "Project wrapper" "WARN" "gradlew.bat missing" "Create the project first (android create, Android Studio, or the agent's first task)." }
  if (Test-Path -LiteralPath (Join-Path $ProjectDir "local.properties")) { Add-Result "local.properties" "OK" "present (keep it out of git)" }
  else { Add-Result "local.properties" "INFO" "absent" "Gradle uses ANDROID_HOME instead; fine if that is set." }
}

# --- Output ------------------------------------------------------------------
if ($Json) {
  [pscustomobject]@{ machine = $env:COMPUTERNAME; sdk = $sdk; adb = $adb; emulator = $emulatorExe; sdkmanager = $sdkmanager; avdmanager = $avdmanager; java = $javaExe; androidCli = $androidCli; results = $results } |
    ConvertTo-Json -Depth 4
} else {
  $results | Format-Table -AutoSize -Wrap Area, Status, Detail, Fix
  $missing = @($results | Where-Object { $_.Status -eq "MISSING" }).Count
  $warn = @($results | Where-Object { $_.Status -eq "WARN" }).Count
  Write-Output ("Summary: {0} missing, {1} warnings." -f $missing, $warn)
}
