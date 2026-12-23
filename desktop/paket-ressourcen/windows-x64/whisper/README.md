# whisper.cpp im Windows-Paket

Hier liegt beim Paketbau (D6) das Programm `whisper-server.exe` samt seinen DLLs, gebaut aus whisper.cpp
(MIT) in der Fassung, die hier fest steht. Die Binärdateien gehören nicht ins Repo (`.gitignore`),
der Paketbau holt sie mit fester Fassung und SHA-256 und legt sie hier ab. Ohne sie baut alles weiter, nur die
Abschrift am PC fehlt dann.

- CPU-Fassung für alle PCs. Eine CUDA-Fassung (Zip 735 MB) bräuchte eine eigene Entscheidung zur Paketgröße.
- Nur der Server wird gestartet (127.0.0.1), siehe `docs/DESKTOP.md`, Abschnitt „Sprachmodell am PC“.

## Feste Fassung
whisper.cpp v1.9.6 (Release b5907, `whisper-bin-x64.zip`, SHA-256 `ecca07b2…582b`), Summen der Dateien in `SHA256SUMS`
(fest geprüft gegen `SHA256SUMS`). Aus `Release/` des Zips kommen alle dreizehn Dateien, dazu die
vier VC++-Laufzeit-DLLs (`msvcp140`, `vcruntime140`, `vcruntime140_1`, `vcomp140`) und die `LICENSE` von v1.9.6 (liegt im Repo, im Zip fehlt sie).
Die App startet nur ein `whisper-server.exe` mit der Summe aus `Engine.EXE_SHA256`. Die Dateien sind nicht signiert.
