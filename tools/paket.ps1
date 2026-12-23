# Baut das Windows-Installationspaket (MSI) von Rohrpost am PC (Windows PowerShell, Paket D6).
# Legt zuerst whisper.cpp (feste Fassung, Summen aus desktop\paket-ressourcen\windows-x64\whisper\SHA256SUMS), die
# VC++-Laufzeit und RingRTC (DLL plus Klassen) in desktop\paket-ressourcen\windows-x64 ab und prüft alles, dann
# baut Gradle den Installer. Kein Download: alle Dateien kommen von diesem PC.
#   .\tools\paket.ps1
#   .\tools\paket.ps1 -WhisperOrdner D:\whisper-paket -RingrtcOrdner D:\ringrtc-jvm
# Ohne Angabe liegen beide Ordner neben diesem Repo.
# Mit -Store entsteht statt des MSI das Paket für den Microsoft Store (MSIX, docs/MICROSOFT-STORE.md). Es ist unsigniert,
# signieren tut der Store. Zum Ausprobieren ohne Signatur (Entwicklermodus): Add-AppxPackage -Register <Manifest>.
#   .\tools\paket.ps1 -Store
param(
    [switch]$Store,
    [string]$WhisperOrdner,
    [string]$RingrtcOrdner
)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$daneben = Split-Path -Parent (Get-Location).Path
if (-not $WhisperOrdner) { $WhisperOrdner = Join-Path $daneben 'whisper-paket' }
if (-not $RingrtcOrdner) { $RingrtcOrdner = Join-Path $daneben 'ringrtc-jvm' }
$res = Join-Path (Get-Location) 'desktop\paket-ressourcen\windows-x64'
$wZiel = Join-Path $res 'whisper'
$rZiel = Join-Path $res 'ringrtc'
New-Item -ItemType Directory -Force $rZiel | Out-Null

# Zum weitergegebenen Paket muss der passende Quelltext belegbar sein (AGPL-3.0): beide Stände festhalten, für den Store
# nur ohne offene Änderungen, auch ohne neue Dateien, die Git noch nicht kennt (Gradle und cargo übersetzen sie mit).
$staende = foreach ($repo in @(@('rohrpost', (Get-Location).Path), @('ringrtc-jvm', $RingrtcOrdner))) {
    $commit = & git -C $repo[1] rev-parse HEAD
    if ($LASTEXITCODE) { throw "Kein Git-Stand in $($repo[1])" }
    $offen = & git -C $repo[1] status --porcelain
    if ($offen -and $Store) { throw "Offene Git-Aenderungen in $($repo[1]), so entsteht kein Store-Paket: $($offen -join ', ')" }
    "$($repo[0]) $commit$(if ($offen) { ' (veraendert)' })"
}

# 1. whisper.cpp: Zip entpacken (oder schon entpackter Ordner), Release\* und LICENSE.
$zip = Get-ChildItem $WhisperOrdner -Filter 'whisper-bin-x64*.zip' -ErrorAction SilentlyContinue | Select-Object -First 1
$quelle = $WhisperOrdner
if ($zip) {
    $quelle = Join-Path $env:TEMP 'rohrpost-whisper-entpackt'
    if (Test-Path $quelle) { Remove-Item -Recurse -Force $quelle }
    Expand-Archive $zip.FullName $quelle
}
$release = Get-ChildItem $quelle -Recurse -Filter 'whisper-server.exe' | Select-Object -First 1
if (-not $release) { throw "whisper-server.exe nicht gefunden in $WhisperOrdner" }
Copy-Item (Join-Path $release.DirectoryName '*') $wZiel -Force -Exclude 'SHA256SUMS', 'README.md'
$lizenz = Get-ChildItem $WhisperOrdner -Recurse -Filter 'LICENSE*' | Select-Object -First 1
if ($lizenz) { Copy-Item $lizenz.FullName (Join-Path $wZiel 'LICENSE') -Force }

# 2. VC++-Laufzeit (fehlt im Zip) aus System32, sie liegt dort mit der „Visual C++ Redistributable“.
foreach ($n in 'msvcp140.dll', 'vcruntime140.dll', 'vcruntime140_1.dll', 'vcomp140.dll') {
    $q = Join-Path $env:SystemRoot "System32\$n"
    if (-not (Test-Path $q)) { throw "$n fehlt in System32 (Visual C++ Redistributable 2015-2022 x64 installieren)" }
    Copy-Item $q $wZiel -Force
}

# 3. RingRTC: DLL aus dem Bau und die Klassen (Native.class) als Jar, beides mit der AGPL-Lizenz.
# Für den Store baut cargo die DLL aus dem festgehaltenen Stand (ist sie aktuell, tut es nichts). Sonst gilt die vorhandene.
if ($Store) {
    # Der Bau von RingRTC ruft `python3` auf. Unter Windows heißt es meist nur python.exe, und python3 ist der Platzhalter
    # aus dem Store. Dann hilft eine eigene Umgebung im TEMP-Ordner, im PATH nur für dieses Skript.
    $ohnePython3 = -not (Get-Command python3 -ErrorAction SilentlyContinue)
    if (-not $ohnePython3) {
        $ErrorActionPreference = 'Continue' # der Platzhalter schreibt auf die Fehlerausgabe, das ist hier kein Abbruch
        & python3 -c 'pass' 2>&1 | Out-Null
        $ohnePython3 = $LASTEXITCODE -ne 0
        $ErrorActionPreference = 'Stop'
    }
    if ($ohnePython3) {
        if (-not (Get-Command py.exe -ErrorAction SilentlyContinue)) { throw 'Python 3 fehlt (python.org), der Bau von RingRTC braucht es' }
        $umgebung = Join-Path $env:TEMP 'rohrpost-python3'
        & py.exe -3 -m venv $umgebung
        if ($LASTEXITCODE) { throw 'Python-Umgebung fehlgeschlagen' }
        $skripte = Join-Path $umgebung 'Scripts'
        Copy-Item (Join-Path $skripte 'python.exe') (Join-Path $skripte 'python3.exe') -Force
        $env:PATH = "$skripte;$env:PATH"
    }
    Push-Location (Join-Path $RingrtcOrdner 'native')
    try {
        & cargo build --release --locked
        if ($LASTEXITCODE) { throw 'cargo fehlgeschlagen' }
    } finally { Pop-Location }
}
$dll = Join-Path $RingrtcOrdner 'target\release\ringrtc_jvm.dll'
if (-not (Test-Path $dll)) { throw "ringrtc_jvm.dll fehlt: $dll" }
Copy-Item $dll $rZiel -Force
Copy-Item (Join-Path $RingrtcOrdner 'LICENSE') (Join-Path $rZiel 'LICENSE') -Force
$hinweise = Join-Path $RingrtcOrdner 'lizenzen'
if (-not (Test-Path $hinweise)) { throw "Lizenzhinweise von RingRTC fehlen: $hinweise (ringrtc-jvm auf den Stand von main bringen)" }
Copy-Item $hinweise $rZiel -Recurse -Force
[IO.File]::WriteAllLines((Join-Path $rZiel 'QUELLSTAND.txt'), [string[]]$staende)
$klassen = Join-Path $env:TEMP 'rohrpost-ringrtc-klassen'
if (Test-Path $klassen) { Remove-Item -Recurse -Force $klassen }
New-Item -ItemType Directory $klassen | Out-Null
& javac -d $klassen (Join-Path $RingrtcOrdner 'java\de\m3n5ch\ringrtc\Native.java')
if ($LASTEXITCODE) { throw 'javac fehlgeschlagen' }
& jar --create --file (Join-Path $rZiel 'ringrtc-jvm.jar') -C $klassen .
if ($LASTEXITCODE) { throw 'jar fehlgeschlagen' }

# 4. Prüfen und bauen. `paketPruefen` bricht ab, wenn eine Summe nicht stimmt oder etwas fehlt.
if (-not $Store) {
    & .\gradlew.bat :desktop:paketPruefen :desktop:packageMsi
    if ($LASTEXITCODE) { throw 'Gradle fehlgeschlagen' }
    $msi = Get-ChildItem 'desktop\build\compose\binaries' -Recurse -Filter '*.msi' | Select-Object -First 1
    Write-Host "Fertig: $($msi.FullName)"
    exit 0
}

# 5. Store-Paket: makepri (Symbole je Größe) und makeappx aus dem Windows SDK, das neueste, mindestens 26100
# (ältere kennen `uap17:UpdateWhileInUse` im Manifest nicht).
$kits = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
$sdk = Get-ChildItem $kits -Directory -Filter '10.0.*' -ErrorAction SilentlyContinue |
    Where-Object { (Test-Path (Join-Path $_.FullName 'x64\makeappx.exe')) -and (Test-Path (Join-Path $_.FullName 'x64\makepri.exe')) } |
    Sort-Object { [version]$_.Name } | Select-Object -Last 1
if (-not $sdk -or [version]$sdk.Name -lt [version]'10.0.26100.0') { throw "Windows SDK ab 10.0.26100 fehlt (makeappx.exe, makepri.exe) unter $kits" }
$werkzeug = Join-Path $sdk.FullName 'x64'

& .\gradlew.bat :desktop:paketPruefen :desktop:msixOrdner
if ($LASTEXITCODE) { throw 'Gradle fehlgeschlagen' }
$msix = Join-Path (Get-Location) 'desktop\build\msix'
$inhalt = Join-Path $msix 'inhalt'
$manifest = Join-Path $inhalt 'AppxManifest.xml'
$pri = Join-Path $msix 'priconfig.xml'
& (Join-Path $werkzeug 'makepri.exe') createconfig /cf $pri /dq de-DE /pv 10.0.0 /o | Out-Null
if ($LASTEXITCODE) { throw 'makepri createconfig fehlgeschlagen' }
# Nur die Symbole ins Verzeichnis der Größen, nicht das ganze Programm.
$bilder = Join-Path $msix 'bilder'
if (Test-Path $bilder) { Remove-Item -Recurse -Force $bilder }
New-Item -ItemType Directory $bilder | Out-Null
Copy-Item (Join-Path $inhalt 'Bilder') $bilder -Recurse
& (Join-Path $werkzeug 'makepri.exe') new /pr $bilder /cf $pri /mn $manifest /of (Join-Path $inhalt 'resources.pri') /o | Out-Null
if ($LASTEXITCODE) { throw 'makepri new fehlgeschlagen' }
$fassung = ([xml](Get-Content $manifest -Raw -Encoding UTF8)).Package.Identity.Version
$datei = Join-Path $msix "Rohrpost-$fassung.msix"
& (Join-Path $werkzeug 'makeappx.exe') pack /o /h SHA256 /d $inhalt /p $datei | Out-Null
if ($LASTEXITCODE) { throw 'makeappx fehlgeschlagen (Meldung: Aufruf ohne Out-Null wiederholen)' }
Write-Host "Fertig: $datei"
Write-Host "Ausprobieren: Add-AppxPackage -Register '$manifest'"
