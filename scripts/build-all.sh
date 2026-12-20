#!/usr/bin/env sh
set -eu
root="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
(cd "$root/bet-backend" && mvn verify)
for app in bet-admin bet-web; do
  (cd "$root/$app" && npm ci && npm run lint && npm run build && npx playwright install chromium && npm run test:e2e)
done
(command -v flutter >/dev/null 2>&1) || { echo 'Flutter is required for the full pre-push checks.' >&2; exit 1; }
(cd "$root/bet-player" && flutter pub get && flutter analyze --fatal-infos && flutter test && flutter build apk --debug)
