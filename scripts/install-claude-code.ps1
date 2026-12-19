<#
.SYNOPSIS
  Copy the Claude Code project setup from claude-code\dot-claude\ into .claude\ (settings with
  permissions and the protect-paths hook, project skills, the reviewer subagent).
  Run it yourself once; re-run after the files in claude-code\dot-claude\ change.
.PARAMETER Force
  Overwrite files that already exist in .claude\ (your .claude\settings.local.json is never touched).
#>
param([switch]$Force)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$src = Join-Path $root "claude-code\dot-claude"
$dst = Join-Path $root ".claude"
if (-not (Test-Path -LiteralPath $src)) { throw "Source not found: $src" }

$copied = @(); $skipped = @()
Get-ChildItem -LiteralPath $src -Recurse -File | ForEach-Object {
  $rel = $_.FullName.Substring($src.Length + 1)
  if ($rel -eq "settings.local.json") { return }
  $target = Join-Path $dst $rel
  New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
  if ((Test-Path -LiteralPath $target) -and -not $Force) { $skipped += $rel }
  else { Copy-Item -LiteralPath $_.FullName -Destination $target -Force; $copied += $rel }
}
Write-Output "Copied into .claude\:"; $copied | ForEach-Object { Write-Output "  $_" }
if ($skipped.Count -gt 0) { Write-Output "Skipped (already there; use -Force):"; $skipped | ForEach-Object { Write-Output "  $_" } }
Write-Output "Start Claude Code in $root and type / to see: next-task, verify, install-launch, device-check, finish-task."
