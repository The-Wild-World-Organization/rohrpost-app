# Baut das Testpaket (MSIX) der neuen PC-Oberfläche (Electron) am PC (Windows PowerShell).
#   .\tools\paket-electron.ps1              nur bauen
#   .\tools\paket-electron.ps1 -Installieren   bauen und für diesen Benutzer einrichten (Entwicklermodus)
# Braucht Java 21, Node.js ab Fassung 22 und das Windows SDK ab 10.0.26100. Das Paket ist unsigniert.
param([switch]$Installieren)
$ErrorActionPreference = 'Stop'
$wurzel = Split-Path -Parent $PSScriptRoot
Set-Location $wurzel

$kits = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
$sdk = Get-ChildItem $kits -Directory -Filter '10.0.*' -ErrorAction SilentlyContinue |
    Where-Object { (Test-Path (Join-Path $_.FullName 'x64\makeappx.exe')) -and (Test-Path (Join-Path $_.FullName 'x64\makepri.exe')) } |
    Sort-Object { [version]$_.Name } | Select-Object -Last 1
if (-not $sdk -or [version]$sdk.Name -lt [version]'10.0.26100.0') { throw "Windows SDK ab 10.0.26100 fehlt (makeappx.exe, makepri.exe) unter $kits" }
$werkzeug = Join-Path $sdk.FullName 'x64'

# Ein eingerichtetes Testpaket läuft aus dem Bauordner und muss vor dem Neubau weg (samt seinen Daten).
if (Get-AppxPackage -Name 'Rohrpost.Test.Electron') {
    if (-not $Installieren) { throw 'Testpaket ist eingerichtet. Mit -Installieren neu bauen oder zuerst: Get-AppxPackage Rohrpost.Test.Electron | Remove-AppxPackage' }
    Get-Process -Name 'Rohrpost' -ErrorAction SilentlyContinue | Where-Object { $_.Path -like "$wurzel\*" } | Stop-Process -Force
    Get-AppxPackage -Name 'Rohrpost.Test.Electron' | Remove-AppxPackage
}

& .\gradlew.bat :desktop:helferOrdner
if ($LASTEXITCODE -ne 0) { throw 'Kern nicht gebaut.' }
Set-Location (Join-Path $wurzel 'desktop-electron')
if (-not (Get-Command npm -ErrorAction SilentlyContinue)) { throw 'Node.js fehlt: https://nodejs.org/de/download' }
npm ci
if ($LASTEXITCODE -ne 0) { throw 'npm ci ist gescheitert.' }
node bau\paket.js
if ($LASTEXITCODE -ne 0) { throw 'Paketbau ist gescheitert.' }

$aus = Join-Path (Get-Location) 'bau\aus'
$inhalt = Join-Path $aus 'Rohrpost-win32-x64'
$manifest = Join-Path $inhalt 'AppxManifest.xml'
$pri = Join-Path $aus 'priconfig.xml'
& (Join-Path $werkzeug 'makepri.exe') createconfig /cf $pri /dq de-DE /pv 10.0.0 /o | Out-Null
if ($LASTEXITCODE) { throw 'makepri createconfig fehlgeschlagen' }
$bilder = Join-Path $aus 'bilder'
New-Item -ItemType Directory -Force $bilder | Out-Null
Copy-Item (Join-Path $inhalt 'Bilder') $bilder -Recurse -Force
& (Join-Path $werkzeug 'makepri.exe') new /pr $bilder /cf $pri /mn $manifest /of (Join-Path $inhalt 'resources.pri') /o | Out-Null
if ($LASTEXITCODE) { throw 'makepri new fehlgeschlagen' }
$datei = Join-Path $aus 'Rohrpost-Electron-Test.msix'
& (Join-Path $werkzeug 'makeappx.exe') pack /o /h SHA256 /d $inhalt /p $datei | Out-Null
if ($LASTEXITCODE) { throw 'makeappx fehlgeschlagen (Meldung: Aufruf ohne Out-Null wiederholen)' }
Write-Host "Fertig: $datei"

if ($Installieren) {
    Add-AppxPackage -Register $manifest
    Write-Host 'Eingerichtet. Start ueber das Startmenue: "Rohrpost Electron Test".'
}
