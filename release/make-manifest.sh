#!/bin/sh
# Erzeugt manifest.json für ein GitHub-Release (Update-Info für Karoo/Companion-App).
# Aufruf: release/make-manifest.sh "Release-Notizen" > manifest.json
set -e
cd "$(dirname "$0")/.."
NAME=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
CODE=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts)
NOTES=$(printf '%s' "${1:-}" | sed 's/\\/\\\\/g; s/"/\\"/g')
cat <<JSON
{
  "label": "FuelBuddy",
  "packageName": "app.fuelbuddy",
  "latestApkUrl": "https://github.com/flover94/FuelBuddy/releases/latest/download/fuelbuddy.apk",
  "latestVersion": "$NAME",
  "latestVersionCode": $CODE,
  "developer": "flover94",
  "description": "Erinnert ans Essen und Trinken, zeigt KH/h und Trinkmenge mit Ampel, loggt per Tipp aufs Datenfeld; optional KH-Ziel und Defizit aus Leistung oder Herzfrequenz.",
  "releaseNotes": "$NOTES"
}
JSON
