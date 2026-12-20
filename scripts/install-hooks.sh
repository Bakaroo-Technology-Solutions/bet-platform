#!/usr/bin/env sh
set -eu
root="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
git -C "$root" config core.hooksPath scripts/hooks
chmod +x "$root/scripts/hooks/pre-commit" "$root/scripts/hooks/pre-push" "$root/scripts/ci/check-migrations.sh" "$root/scripts/ci/require-recovery-evidence.sh"
printf '%s\n' 'Installed pre-commit and pre-push hooks for this clone.'
