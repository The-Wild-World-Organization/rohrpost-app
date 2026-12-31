# Startet die neue PC-Oberfläche (Electron) über dem Kotlin-Kern aus dem Quelltext (Windows PowerShell).
# Vorher die bisherige PC-App beenden: Beide benutzen dieselbe Ablage, es läuft immer nur eine.
# Braucht Java 21 (wie tools/pc.ps1) und Node.js ab Fassung 22.
param([switch]$Beispiel)
$ErrorActionPreference = 'Stop'
$wurzel = Split-Path -Parent $PSScriptRoot
Set-Location $wurzel
& .\gradlew.bat :desktop:helferOrdner
if ($LASTEXITCODE -ne 0) { throw 'Kern nicht gebaut.' }
Set-Location (Join-Path $wurzel 'desktop-electron')
if (-not (Get-Command npm -ErrorAction SilentlyContinue)) { throw 'Node.js fehlt: https://nodejs.org/de/download' }
# Nur die festgehaltenen Fassungen. Die Installationsschritte laden Electron und RingRTC (mit Prüfsumme).
npm ci
if ($LASTEXITCODE -ne 0) { throw 'npm ci ist gescheitert.' }
# Electron direkt statt "npm start -- --beispiel": PowerShell verschluckt dort das "--", und dann fehlte "--beispiel".
if ($Beispiel) { & .\node_modules\.bin\electron.cmd . --beispiel } else { & .\node_modules\.bin\electron.cmd . }
