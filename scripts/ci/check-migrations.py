from pathlib import Path
import os
import re
import sys

pattern = re.compile(
    r"^\s*(?:DROP\s+(?:TABLE|COLUMN|DATABASE)|TRUNCATE(?:\s+TABLE)?|"
    r"DELETE\s+FROM|UPDATE\s+`?[a-zA-Z0-9_]+`?\s+SET|RENAME\s+TABLE|DROP\s+TRIGGER)"
    r"|ALTER\s+TABLE.+(?:DROP\s+(?:COLUMN|INDEX|KEY|CHECK|CONSTRAINT)|"
    r"MODIFY\s+COLUMN|CHANGE\s+COLUMN)",
    re.IGNORECASE | re.MULTILINE,
)

migration_dir = Path("bet-backend/src/main/resources/db/migration")
files = sorted(migration_dir.glob("V*__*.sql"))
if not files:
    print(f"No Flyway migrations found under {migration_dir}", file=sys.stderr)
    raise SystemExit(1)

destructive_files = [path for path in files if pattern.search(path.read_text(encoding="utf-8"))]
destructive = bool(destructive_files)
for path in destructive_files:
    print(f"Destructive SQL detected in {path}; a verified backup and restore test are required before deployment.", file=sys.stderr)

output = os.environ.get("GITHUB_OUTPUT")
if output:
    with open(output, "a", encoding="utf-8") as handle:
        handle.write(f"destructive={str(destructive).lower()}\n")
print("Repository migration history contains destructive SQL; recovery approval is required." if destructive else "No destructive statements detected in Flyway migration history.")
