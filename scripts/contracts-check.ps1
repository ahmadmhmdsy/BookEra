<#
.SYNOPSIS
  Fails (exit 1) if any file under a core/contracts folder differs from git HEAD
  (modified, added, deleted or untracked). Approved contract changes are committed first.
#>
$ErrorActionPreference = "Continue"  # native tools write to stderr; errors use throw
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
  $null = git rev-parse --is-inside-work-tree 2>$null
  if ($LASTEXITCODE -ne 0) { Write-Output "contracts-check: not a git repository; skipped (run git init)."; exit 0 }
  $changes = @(git status --porcelain --untracked-files=all 2>$null | Where-Object { $_ -match 'core[\\/]contracts[\\/]' })
  if ($changes.Count -gt 0) {
    Write-Output "contracts-check: FAILED. Contract files changed without approval:"
    $changes | ForEach-Object { Write-Output "  $_" }
    Write-Output "Revert with: git checkout -- <file>  (or commit after the user approves the change)"
    exit 1
  }
  Write-Output "contracts-check: OK"
  exit 0
} finally { Pop-Location }
