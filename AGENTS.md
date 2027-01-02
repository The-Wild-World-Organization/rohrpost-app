# Arbeitsregeln für dieses Repository

## Was Rohrpost ist

Ein privater Messenger für eine Handvoll Menschen (zuerst zwei, später zwei, drei weitere), für Android-Smartphones und, seit Freigabe des Eigentümers vom 17.12.2026, als gekoppeltes zweites Gerät für den Windows-PC (Modul `desktop`, [docs/DESKTOP.md](docs/DESKTOP.md)), mit eigenem Server. Ver- und entschlüsselt wird nur auf dem Gerät, mit dem Signal-Protokoll aus libsignal. Der Server sieht nur Chiffretext und Kennungen. Zwei Dinge zählen vor allem anderen: Eine Nachricht kommt sofort an, und Mia bedient die App ohne Erklärung. „Mia“ steht in diesem Repo für einen Menschen ohne Technikwissen, „Alex“ für den Eigentümer in Beispielen und Tests. Echte Namen kommen in keine Datei. Signal bleibt der Notweg, bis Rohrpost sich lange bewährt hat. Plan und Pakete: docs/PAKETE.md.

## Unverhandelbar

1. **Keine eigene Krypto.** Verfahren kommen nur aus libsignal oder aus der Plattform. Rohrpost steckt nur zusammen, was libsignal über seine öffentlichen Schnittstellen anbietet, und baut nichts davon nach. Jedes eigene Format (etwa für Anhänge oder die Sicherung) braucht Tests mit bekannten Testvektoren. Eine falsche MAC bricht immer ab.
2. **Der Server sieht keinen Klartext.** Er hält nur, was zum Zustellen nötig ist: Konten, Geräte, öffentliche Prekeys, verschlüsselte Nachrichten bis zur Zustellung, verschlüsselte Anhänge und Sicherungen. Zugestellte Nachrichten löscht er. Einzige Ausnahme: öffentliche Patchnotes der Projekte für den Reiter „Neuigkeiten“ (`docs/SERVER.md`), nie Nachrichteninhalt. Konten entstehen nur über Einladungen aus der App des Eigentümers, es gibt keine offene Registrierung (seit dem Paket „Mitmachen“ auch auf Anfrage aus der App, die Einladung macht dann die App des Eigentümers bei der Freigabe). Seit dem Paket „Store-reif“ löscht jeder sein Konto samt Serverdaten selbst (Pflicht bei Google Play), nur der Eigentümer nicht.
3. **Keine Geheimnisse im Repo.** Keine Kennwörter, Tokens, Schlüssel, Signierschlüssel, Firebase-Zugänge (`google-services.json`, Dienstkonten), Exporte oder echten Nachrichten. Auch nicht in Tests, Commits, Issues, PR-Texten oder CI-Logs. Tests laufen nur mit synthetischen Daten. Ein Fund wird nur als `datei:zeile` gemeldet.
4. **Keine Geheimnisse und keine Inhalte in Logs.** Auch nicht in Fehlermeldungen, Absturzberichten oder `toString()`. Der Server protokolliert keine Inhalte, keine Namen und keine Telefonnummern.
5. **Auf dem Gerät nur verschlüsselt.** Schlüssel im Android-Keystore, Android-Backup und Geräteumzug ausgeschlossen (`allowBackup="false"`, `data_extraction_rules.xml`). Screenshots erlaubt, `FLAG_SECURE` nur auf Seiten mit einem Geheimnis, das ein Konto übernehmen lässt (`Geheimschutz`). Ausnahmen: Fotos und Videos zusätzlich in der Galerie (abschaltbar), am PC in `Bilder\Rohrpost` und `Videos\Rohrpost` (ab Werk aus, Freigabe vom 22.12.2026), Benachrichtigungen tragen Name und Text, der Sperrbildschirm folgt Androids „Vertrauliche Inhalte ausblenden“ (Entscheidung vom 21.12.2026, vorher nur mit Android Auto, `Autoverbindung`). Wortlaut von 5 und 6 mit Entscheidungen: `docs/ARCHITEKTUR.md`.
6. **Netzwerk nur zum eigenen Server, zu Google-Push (FCM) und für Anrufe zu Cloudflare TURN.** Google sieht nur Chiffretext, Gerätekennung und Zeitpunkt. TURN-Zugang und -Adressen nur vom eigenen Server. Keine Telemetrie, kein Absturzdienst, keine Analyse. Die Serveradresse ist eine Einstellung, nicht im Code (Ausnahme: `rohrpost.linkRechner` für den App Link und, seit dem Paket „Mitmachen“, für „Ich möchte mitmachen“ vor dem Einrichten). Ausnahme seit dem Paket „Link-Vorschau“ (Freigabe vom 17.12.2026): Das Handy des Absenders ruft die Seite eines Links in der eigenen Nachricht ab (nur https, öffentliche Adressen, abschaltbar), nie der Server, nie der Empfänger. Seit Freigabe vom 22.12.2026 gilt das auch für die PC-App als gekoppeltes Gerät des Absenders, bei jedem Nutzer (Schalter am PC, ebenfalls nur https, öffentliche Adressen, abschaltbar, `desktop/…/link/Linkholer.kt`). Die PC-App lädt das Sprachmodell nur auf Wunsch herunter und rechnet lokal (Entscheidung 22.12.2026, kein Dienst im Netz). Freigabe vom 22.12.2026 für das Modell turbo-german q5_0 von huggingface.co (nur `huggingface.co` und `hf.co`, fester Stand, feste Größe und SHA-256, `desktop/…/sprachmodell/Lieferung.kt`). whisper.cpp selbst wird dem Installationspaket beigelegt, nicht heruntergeladen (Entscheidung 22.12.2026). Freigabe vom 02.01.2027 für die tägliche Sicherung in die eigene Google Drive des Nutzers (`www.googleapis.com`, ab Werk aus, nur die verschlüsselte Datei, `android/…/sicherung/drive`). Jedes weitere Ziel braucht eine ausdrückliche Freigabe des Eigentümers.
7. **Persönliche Daten gehören nicht ins Repo.**
8. **Einfach für Mia.** Was sie ohne Erklärung nicht bedienen kann, kommt nicht hinein oder verschwindet hinter der Einrichtung durch den Eigentümer. Jedes Paket mit Oberfläche endet mit einem kurzen Test mit Mia am echten Handy.

## Aufbau

`kern` (Kotlin Multiplatform, libsignal, Zustellung), `server` (Ktor, MariaDB), `android` (Compose), `desktop` (Compose Multiplatform auf der JVM, PC), `gestaltung` (Design-Regelwerk für beide Oberflächen, Farben nur dort). `haertetest` ist nur Testcode: echter Kern gegen echten Server unter Störungen (docs/HAERTETEST.md, braucht `ROHRPOST_TEST_DB`, läuft nicht in `tools/check.sh`). Seit der Entscheidung des Eigentümers vom 25.12.2026 zieht die PC-App auf Electron um (`desktop-electron`, Oberfläche), der Kern läuft dort als Hilfsprozess (`desktop/…/helfer`). Bis zum Umschalten gilt die bisherige App. Beschreibung: [docs/ARCHITEKTUR.md](docs/ARCHITEKTUR.md), Schnittstelle [docs/SERVER.md](docs/SERVER.md), Betrieb docs/BETRIEB.md, Design [docs/DESIGN.md](docs/DESIGN.md). Nie ganz lesen: mit `grep -n` den Abschnitt suchen. Beschreibung im selben PR mitändern.

- Nur `kern` spricht mit libsignal, `Geraet` ist die einzige öffentliche Klasse darüber. Oberfläche und Server sehen nur eigene Typen.
- Auch `desktop` spricht nur mit `kern`, nie mit libsignal. Der PC ist ein gekoppeltes Gerät desselben Kontos, Server und Protokoll bleiben unverändert. Schlüssel und Ablage auf dem PC nur über die Plattform (Windows DPAPI), nie im Klartext auf der Platte (einzige Ausnahme: Galerie, Regel 5), Zustellung per Websocket ohne FCM. Vorher speichert `desktop` keine Schlüssel.
- `desktop-electron` spricht nur mit dem Hilfsprozess (eine Zeile JSON je Befehl, kein Netzwerk-Port), nie mit libsignal. Schlüssel und Ablage bleiben im Hilfsprozess. Die Oberfläche lädt nichts aus dem Netz. RingRTC kommt dort als `@signalapp/ringrtc` von Signal, Fassung fest. npm-Pakete nur mit fester Fassung und `package-lock.json`, Installationsskripte nur in `allowScripts` freigegeben.
- Die App spricht nur über `Zentrale` mit `Brieftraeger` und `Verlauf`, nie mit `Postamt` oder libsignal.
- libsignal und RingRTC nur aus dem Maven-Repo von Signal, Fassung fest. In der APK nur `arm64-v8a`, keine Testbibliotheken (`ApkRegelnTest`).
- Eigene Formate (Inhalt, Anhänge, Sicherung, Ablage, Codes) nur mit Testvektoren.
- Neue Berechtigungen, exportierte Komponenten und Netzziele nur mit Freigabe des Eigentümers, `ApkRegelnTest` prüft das Manifest.
- Ändert sich, was der Server hält, ändert sich `datenschutz.html` mit.

## Verträglichkeit zwischen App-Fassungen

Wunsch des Eigentümers vom 12.12.2026: Wer eine neuere App hat, erreicht jeden mit einer älteren, und umgekehrt. Text, Foto, Sprach- und Videonachricht kommen zwischen allen Fassungen an.

- Text, Anhang und Bestätigung bleiben byte-gleich, `VertraeglichkeitTest` friert sie ein (nie anpassen). Kopf (Version, Typ, Kennung, Zeit, Kopie, Gruppe) nie ändern.
- Neue Felder nur hinten an einen bestehenden Typ, ohne dass die alten Felder anders gelesen werden müssen. Apps ab 0.28 übergehen sie. Nicht bei Vorstellung, Gruppenstand und Schlüsseln (Typ 4 bis 8, 12): Die bleiben streng, Neues dort braucht einen neuen Typ.
- Neue Typen: 16 bis 63, wenn sie sich als Nachricht zeigen (ältere zeigen „Bitte Rohrpost aktualisieren“), 64 bis 255 für Steuerung und Zusätze (ältere übergehen sie still). Ein Zusatz zu einer Nachricht geht als eigener Steuer-Inhalt neben der unveränderten Nachricht.
- Apps bis 0.27 lassen eine versiegelte Nachricht mit unbekanntem Typ oder angehängten Bytes spurlos fallen. Was sich zeigen soll, braucht deshalb einen Weg, der bei ihnen ankommt, oder einen Hinweis im CHANGELOG.
- Ein neues Format im Server-Protokoll nur zusätzlich, nie anstelle des alten, solange eine ältere App es nutzt.

## Abhängigkeiten

- Versionen nur fest in `gradle/libs.versions.toml`, die neueste stabile (keine Alpha, Beta, RC), Ausnahmen mit Grund. Jede Anhebung per PR mit grüner CI, neue Bibliotheken nur begründet.
- Danach `gradle/verification-metadata.xml` neu: `./gradlew --write-verification-metadata sha256` mit allen Aufgaben der CI und `:android:alleSystemeAufloesen`, neue Einträge im Diff prüfen.
- Plattform, Build-Tools, NDK und JDK 21 müssen zum Rechner der CI passen, dort ist nichts nachladbar: vorher mit dem Betrieb abstimmen.

## Bauen und prüfen

JDK 21 und Android-SDK (`ANDROID_HOME` oder `sdk.dir` in `local.properties`) laut `libs.versions.toml`.

- **Vor jedem Commit und PR:** `tools/check.sh`. Prüft wie die CI, Grün eine Zeile, Rot höchstens 20 Fehlerzeilen je Schritt, Exit 0/1. `--ohne-android`, `--laut` für alles. Logs sonst nur gefiltert lesen.
- Server-Tests gegen MariaDB statt H2: `ROHRPOST_TEST_DB=jdbc:mariadb://…/rohrpost_ci_… tools/check.sh`
- Server lokal starten und Play-Aufgaben: `docs/ARCHITEKTUR.md`, Abschnitt „Bauen und starten“.
- Jede Änderung, die man in der App merkt: im PR eine Datei `changelog/<name>.md` für Mia (`### Neu`, `### Repariert`, `### Anders`, Form in `changelog/README.md`). **`VERSION` und `CHANGELOG.md` fasst kein PR an**: Nach dem Merge zählt der Workflow „Version“ (`tools/version.sh`) die mittlere Zahl hoch und setzt den Abschnitt ein, so kollidieren parallele PRs nie. Neues auch in die Anleitung: passende Themenseite in `server/src/main/resources/web/hilfe/`, ein ganz neues Thema als eigene Datei samt Zeile in `seiten.txt`.

Unter Windows heißt es `.\gradlew.bat`, `tools/check.sh` läuft in Git Bash.
