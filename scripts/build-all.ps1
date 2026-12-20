$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

Push-Location (Join-Path $root 'bet-backend')
try { mvn verify } finally { Pop-Location }

foreach ($app in @('bet-admin', 'bet-web')) {
    Push-Location (Join-Path $root $app)
    try { npm ci; npm run lint; npm run build; npx playwright install chromium; npm run test:e2e } finally { Pop-Location }
}

if (-not (Get-Command flutter -ErrorAction SilentlyContinue)) { throw 'Flutter is required for the full pre-push checks.' }
Push-Location (Join-Path $root 'bet-player')
try { flutter pub get; flutter analyze --fatal-infos; flutter test; flutter build apk --debug } finally { Pop-Location }
