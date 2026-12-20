$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
git -C $root config core.hooksPath scripts/hooks
$bash = Get-Command bash -ErrorAction SilentlyContinue
if (-not $bash) { throw 'Git Bash is required to make the repository hook scripts executable.' }
& $bash.Source -c 'chmod +x scripts/hooks/pre-commit scripts/hooks/pre-push scripts/ci/check-migrations.sh scripts/ci/require-recovery-evidence.sh'
Write-Host 'Installed pre-commit and pre-push hooks for this clone.'
Write-Host 'Git for Windows executes the shell hooks through its bundled sh.'
