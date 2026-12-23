# Rohrpost

Ein privater Messenger für einen kleinen Kreis: Android-App, Windows-App als gekoppeltes zweites Gerät und ein eigener Server. Nachrichten, Anrufe, Anhänge und Sicherungen sind Ende-zu-Ende verschlüsselt, mit dem Signal-Protokoll aus [libsignal](https://github.com/signalapp/libsignal). Der Server sieht nur Chiffretext und Kennungen.

Rohrpost ist ein unabhängiges Projekt und steht in keiner Verbindung zu Signal Messenger LLC oder der Signal Foundation.

## Was hier liegt

Der Quelltext zu den verteilten Fassungen der Apps. Entwickelt wird in einem eigenen, nicht öffentlichen Repo, hier erscheint je Fassung der passende Stand. Deshalb gibt es hier keine Zwischenschritte, und einzelne Kommentare verweisen auf interne Unterlagen, die fehlen.

| Ordner | Inhalt |
|---|---|
| `kern` | Verschlüsselung über libsignal, Zustellung, Verlauf (Kotlin Multiplatform) |
| `server` | Zustellserver (Ktor, MariaDB) |
| `android` | Android-App (Compose) |
| `desktop` | Windows-App (Compose Multiplatform) |
| `gestaltung` | gemeinsames Design |
| `play` | Texte und Bilder des Eintrags bei Google Play |

Beschreibung: [docs/ARCHITEKTUR.md](docs/ARCHITEKTUR.md), Schnittstelle des Servers: [docs/SERVER.md](docs/SERVER.md), Windows-App: [docs/DESKTOP.md](docs/DESKTOP.md), Grundregeln: [AGENTS.md](AGENTS.md), Änderungen: [CHANGELOG.md](CHANGELOG.md).

Die Anrufe der Windows-App laufen über eine eigene Bibliothek: [rohrpost-anrufe](https://github.com/The-Wild-World-Organization/rohrpost-anrufe) (intern `ringrtc-jvm`).

## Bauen

Nötig sind JDK 21 und das Android-SDK in den Fassungen aus `gradle/libs.versions.toml` (Pfad in `ANDROID_HOME`).

```
./gradlew :kern:allTests :server:test :desktop:test
./gradlew :android:assembleDebug
./gradlew :server:installDist
```

Das Windows-Paket baut `tools/paket.ps1`. Push auf Android braucht ein eigenes Firebase-Projekt (`google-services.json`, nicht enthalten), ohne es baut die App, bekommt aber keine Pushes.

## Lizenz

[GNU Affero General Public License, Version 3](LICENSE) (AGPL-3.0-only). libsignal und RingRTC stehen ebenfalls unter dieser Lizenz. Hinweise zu weiteren Bibliotheken liegen in den Apps und unter `desktop/paket-ressourcen/common/lizenzen`. Die Android-App nutzt außerdem Bibliotheken von Google mit eigenen Bedingungen.
