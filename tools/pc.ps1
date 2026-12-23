# Startet Rohrpost für den PC aus dem Quelltext (Entwicklung, Windows PowerShell).
# Das Fenster hat oben rechts „Updaten und neu laden“: Es schließt sich mit einer Marke, dieses Skript holt dann den
# neuesten Stand des aktuellen Branches (git pull) und startet neu. Schließt du das Fenster normal, endet das Skript.
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
# Anrufe: RingRTC aus dem Repo ringrtc-jvm, wenn es neben diesem Ordner gebaut liegt (sonst gibt es am PC keine Anrufe).
$ringrtc = Join-Path (Split-Path -Parent (Get-Location)) 'ringrtc-jvm'
$dll = Join-Path $ringrtc 'target\release\ringrtc_jvm.dll'
if (-not $env:ROHRPOST_RINGRTC_BIBLIOTHEK -and (Test-Path $dll)) {
    $env:ROHRPOST_RINGRTC_BIBLIOTHEK = $dll
    if (-not $env:ROHRPOST_RINGRTC_KLASSEN) { $env:ROHRPOST_RINGRTC_KLASSEN = Join-Path $ringrtc 'out' }
}
$marke = Join-Path $env:APPDATA 'Rohrpost\neustart'
do {
    if (Test-Path $marke) { Remove-Item $marke }
    git pull
    & .\gradlew.bat :desktop:run
    $neu = Test-Path $marke
} while ($neu)
