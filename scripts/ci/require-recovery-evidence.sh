#!/usr/bin/env bash
set -euo pipefail

if [[ -z "${BACKUP_REFERENCE:-}" || -z "${RECOVERY_REFERENCE:-}" ]]; then
  echo 'Set DB_BACKUP_VERIFICATION_REFERENCE and DB_RECOVERY_TEST_REFERENCE on the target-specific protected database-recovery environment.' >&2
  exit 1
fi
if [[ "$BACKUP_REFERENCE" == "$RECOVERY_REFERENCE" ]]; then
  echo 'Backup verification and recovery test must have distinct evidence references.' >&2
  exit 1
fi
echo 'Backup and recovery evidence references are present; the protected environment reviewer must verify them before approving this deployment.'
