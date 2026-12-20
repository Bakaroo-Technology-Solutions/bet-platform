#!/usr/bin/env bash
set -euo pipefail

destructive=false
while IFS= read -r file; do
  [[ -f "$file" ]] || continue
  if grep -Eiq '^[[:space:]]*(DROP[[:space:]]+(TABLE|COLUMN|DATABASE)|TRUNCATE([[:space:]]+TABLE)?|DELETE[[:space:]]+FROM|UPDATE[[:space:]]+[`a-zA-Z0-9_]+[[:space:]]+SET|RENAME[[:space:]]+TABLE)|ALTER[[:space:]]+TABLE.+(DROP[[:space:]]+(COLUMN|INDEX|KEY)|MODIFY[[:space:]]+COLUMN|CHANGE[[:space:]]+COLUMN)' "$file"; then
    echo "Destructive SQL detected in $file; a verified backup and restore test are required before deployment." >&2
    destructive=true
  fi
done < <(find bet-backend/src/main/resources/db/migration -maxdepth 1 -type f -name 'V*__*.sql' | sort)

echo "destructive=$destructive" >> "${GITHUB_OUTPUT:-/dev/null}"
if [[ "$destructive" == true ]]; then
  echo 'Repository migration history contains destructive SQL; this deployment requires the protected database-recovery-approval environment.'
else
  echo 'No destructive statements detected in Flyway migration history.'
fi
