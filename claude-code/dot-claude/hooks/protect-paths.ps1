<#
  Claude Code PreToolUse hook (Edit/Write/NotebookEdit).
  Blocks edits to the frozen contracts and to secret files. Exit 2 = block; stderr is the reason
  Claude sees. The user can allow contract edits for one session by setting
  BOOKERA_ALLOW_CONTRACTS=1 before starting Claude Code.
#>
$ErrorActionPreference = "Stop"
try {
  $raw = [Console]::In.ReadToEnd()
  $data = $raw | ConvertFrom-Json
} catch {
  [Console]::Error.WriteLine("Blocked: protect-paths hook could not read its input.")
  exit 2
}

$path = ""
if ($data.tool_input -and $data.tool_input.file_path) { $path = [string]$data.tool_input.file_path }
elseif ($data.tool_input -and $data.tool_input.notebook_path) { $path = [string]$data.tool_input.notebook_path }
if (-not $path) { exit 0 }
$norm = $path -replace '\\', '/'

$secretPatterns = @('\.jks$', '\.keystore$', '/local\.properties$', '/keystore\.properties$', '/signing\.properties$', '/\.env$', '/\.env\.[^/]+$', '/adbkey')
foreach ($p in $secretPatterns) {
  if ($norm -match $p) {
    [Console]::Error.WriteLine("Blocked: $path is a secret/signing file. Agents never edit these (AGENTS.md).")
    exit 2
  }
}

if ($norm -match '/core/contracts/' -and $env:BOOKERA_ALLOW_CONTRACTS -ne "1") {
  [Console]::Error.WriteLine("Blocked: $path is a frozen contract (docs/blueprint/contracts.md). Ask the user; they can allow contract edits for a session by setting BOOKERA_ALLOW_CONTRACTS=1.")
  exit 2
}
exit 0
