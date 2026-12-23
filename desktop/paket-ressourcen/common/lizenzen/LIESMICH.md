# Lizenzen in Rohrpost für den PC

Rohrpost für den PC steht wegen libsignal und RingRTC unter der GNU Affero General Public License, Fassung 3
(`AGPL-3.0.txt`). Der Stand des Quelltexts, aus dem dieses Paket gebaut ist, steht in `../ringrtc/QUELLSTAND.txt`.

## Bibliotheken

Links die Maven-Gruppe (`:desktop:lizenzenPruefen` vergleicht die Spalte mit dem, was wirklich im Paket landet).

| Gruppe | Was | Lizenz | Text |
|---|---|---|---|
| `org.signal` | libsignal | AGPL-3.0 | `AGPL-3.0.txt`, Bestandteile in `libsignal-hinweise-jni.md` und `libsignal-hinweise-desktop.md` |
| `org.bytedeco` | FFmpeg 8.1.2 | LGPL-3.0 oder neuer | `LGPL-3.0.txt`, `GPL-3.0.txt`, Bestandteile in `bestandteile.md` |
| `org.bytedeco` | JavaCV, JavaCPP | Apache-2.0 (gewählt aus Apache-2.0 oder GPL-2.0) | `Apache-2.0.txt` |
| `org.jetbrains.skiko` | Skiko mit Skia | Apache-2.0, Skia BSD-3-Clause | `Apache-2.0.txt`, Bestandteile in `bestandteile.md` |
| `io.github.jaredmdobson` | Concentus (Opus) | BSD-3-Clause | `bestandteile.md` |
| `de.sfuhrm` | JAAD, mit einer korrigierten Klasse in Rohrpost | gemeinfrei | |
| `com.google.zxing` | ZXing | Apache-2.0 | `Apache-2.0.txt` |
| `com.squareup.okhttp3` | OkHttp mit Public Suffix List | Apache-2.0, Liste MPL-2.0 | `Apache-2.0.txt`, `bestandteile.md` |
| `com.squareup.okio` | Okio | Apache-2.0 | `Apache-2.0.txt` |
| `androidx.*` | AndroidX | Apache-2.0 | `Apache-2.0.txt` |
| `org.jetbrains.compose.*` | Compose Multiplatform | Apache-2.0 | `Apache-2.0.txt` |
| `org.jetbrains.androidx.*` | AndroidX für Compose Multiplatform | Apache-2.0 | `Apache-2.0.txt` |
| `org.jetbrains.kotlin` | Kotlin | Apache-2.0 | `Apache-2.0.txt` |
| `org.jetbrains.kotlinx` | Kotlin-Bibliotheken | Apache-2.0 | `Apache-2.0.txt` |
| `org.jetbrains` | JetBrains Annotations | Apache-2.0 | `Apache-2.0.txt` |
| `org.jetbrains.runtime` | JetBrains Runtime API | Apache-2.0 | `Apache-2.0.txt` |
| `org.jspecify` | JSpecify | Apache-2.0 | `Apache-2.0.txt` |

## Sonstiges

- RingRTC (Anrufe): AGPL-3.0, `../ringrtc/LICENSE`, Hinweise der Bestandteile in `../ringrtc/lizenzen`.
- whisper.cpp (Abschrift): MIT, `../whisper/LICENSE`. Darin cpp-httplib und JSON for Modern C++ (MIT, Texte in
  `bestandteile.md`), miniaudio und stb_vorbis (gemeinfrei). Die Microsoft-Laufzeit daneben steht unter den Bedingungen von Visual C++.
- Schrift Nunito (SIL OFL 1.1) und Symbole nach Lucide (ISC): Texte im Programm unter `acknowledgments`.
- Java-Laufzeit (OpenJDK, GPL-2.0 mit Classpath-Ausnahme): Texte im Ordner `runtime\legal`.
