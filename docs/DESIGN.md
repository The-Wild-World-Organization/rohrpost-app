# Design „Rohrnetz“

Entschieden am 07.12.2026: Das Design leitet sich aus dem Logo ab (Wunsch des Eigentümers: „Design am Logo orientieren“). Drei Sechseck-Rohre in Koralle, Bernstein und Blau, runde Enden, eine Kapsel unterwegs. Davor galten andere Hausfarben (Leinen, Röstgold, Tannengrün).

Die Werte (Farben, Rundungen, Abstände, Schriftstufen, Symbolpfade) stehen seit dem Paket „PC-Design“ (19.12.2026) einmal im Modul `gestaltung` (reines Kotlin, ohne Bibliothek, siehe [Gemeinsames Regelwerk](#gemeinsames-regelwerk)). Android (`android/.../ui/Thema.kt`, `ui/Symbole.kt`) und PC (`desktop/.../Thema.kt`, `Bausteine.kt`) machen daraus nur Compose-Typen. Ansichten nehmen Farben nur aus `LocalFarben`, Schriften aus `MaterialTheme.typography` und Symbole nur über `Zeichen(Symbolform.…)`, nie als feste Werte oder Textzeichen. Ausnahmen sind die roten und grünen Anrufknöpfe (`annehmenGruen`, `auflegenRot`), die überall auf der Welt so aussehen.

Vorlage für alles Bildliche ist der Ordner `rohrpost/design/` im Projektordner: `designvorschlag.png` (Bogen mit Logo, Farben, Schrift und Musteransichten), `logo.py` und `vd.py` (erzeugen Logo und App-Symbol als SVG und Vector Drawable).

## Logo

Drei Sechseck-Rohre wie ein Netz: Koralle oben und links, Blau rechts mit einem Auslass nach unten, Bernstein in der Mitte mit dem Bogen nach rechts. Wo sich Rohre kreuzen, trennt sie eine schmale Fuge (das obere läuft über das untere). In der Mitte eine Rohrpostbüchse: heller Körper mit zwei Kappen in Koralle, keine Tablette. Nachgezeichnet aus dem Gemini-Entwurf „Konzept 2 vereinfacht“ (`rohrpost/icons/logo-konzept-2-vereinfacht.png`), mit gleich starken Rohren (7 von 100), Ecken nach dem Sechseck (60°) und runden Enden.

| Fassung | Datei | Wofür |
|---|---|---|
| Logo für hellen Grund | `res/drawable/logo.xml` | Seiten zum Einrichten (`Kapsel()`) |
| Logo für dunklen Grund (hellere Töne) | `res/drawable-night/logo.xml` | dieselben, im dunklen Modus |
| App-Symbol, Vordergrund | `res/drawable/ic_launcher_vordergrund.xml` | Logo mit 62 % in der sicheren Zone (66 von 108), Töne für dunklen Grund |
| App-Symbol, Hintergrund | `res/drawable/ic_launcher_hintergrund.xml` | Schiefer `#343A46` → `#22262E` |
| Themensymbol | `res/drawable/ic_launcher_monochrom.xml` | ab Android 13, einfarbig, kräftigere Rohre (8,4), Fugen ausgespart |
| Benachrichtigung | `res/drawable/ic_benachrichtigung.xml` | Statusleiste, wie das Themensymbol auf 24 |

Die Infoseite `/hilfe` zeigt die Fassung für dunklen Grund inline im Kopf aus Schiefer, die Fugen dort in `#2C313B` (Mitte des Verlaufs `#343A46` → `#22262E`).

Fugen sind echte Aussparungen (mit `vd.py` aus den Flächen gerechnet), deshalb passt das Logo auf jeden Grund. Wird es geändert, entstehen alle Fassungen neu aus `logo.py` und `vd.py`.

## Farben

| Rolle | Hell | Dunkel | Wofür |
|---|---|---|---|
| Grund (Leinen) | `#F7F6F3` | `#1B1F26` | Fläche |
| Karte | `#FFFFFF` | `#262B34` | Blasen anderer, Felder, Knöpfe mit Rahmen |
| Tinte (Schiefer) | `#232832` | `#ECEDEF` | Text |
| Leise | `#5A606B` | `#B4B9C2` | Kleingedrucktes |
| Linie | `#E1DED7` | `#383E49` | Rahmen, Trenner |
| Rohrblau | `#2D6E9E` (darauf Weiß) | `#8CCBF0` (darauf `#0B2A40`) | Hauptknöpfe, Stand, „gelesen“, Absender in Gruppen |
| Bernstein | `#E89A3C` | `#F2A640` | Gruppen |
| Bernstein hell | `#FFE3AE` | `#5C4517` | eigene Nachrichten, Hinweise im Chat |
| Bernstein für Text | `#A9641A` | `#F2A640` | Überschriften in Bernstein auf der Infoseite `/hilfe` (große Schrift, Kontrast 4,3 : 1 auf Leinen) |
| Koralle | `#B8423A` | `#FF8C7F` | Verpasstes, Warnungen, „Kein Internet“ |
| Koralle hell | `#FFE4DF` | `#4A2420` | Grund von Warnungen |
| Blau hell | `#DCEBF5` | `#24465C` | gewählte Stelle in der Leiste, Hinweise, Maus über Symbolknöpfen (PC) |
| Verlauf | `#D9574C` → `#3B84B8` | `#FF8C7F` → `#7CC4F0` | Neu-Knopf, Abspielen, eingeschaltete Schalter (Symbole selbst seit 18.12.2026 einfarbig Koralle) |

- Hell und dunkel folgen dem System. Dunkel ist Schiefer wie der Grund des App-Symbols, nicht mehr Braun.
- Bildchen von Menschen nehmen fest nach dem Namen eine der drei Logofarben (Koralle `#C9473E`, Blau `#3B84B8`, Bernstein `#E89A3C` mit dunkler Schrift). Gruppen sind Vierecke mit runden Ecken in Bernstein und dem Symbol für Gruppe.
- Annehmen bleibt Grün (`#1E7A46`), Ablehnen und Auflegen Rot (`#B3261E`), die Symbole darauf weiß.
- Rohrblau mit Weiß und Tinte auf Leinen erfüllen den Kontrast nach WCAG 2.1 AA für Text.

## Schrift

- **Nunito** für die ganze App (variable Schrift, eine Datei `res/font/nunito.ttf`, Stärken 200 bis 1000). Ihre runden Enden passen zu Rohren und Symbolen, sie bleibt in kleinen Größen klar.
- Groß wie im Klickentwurf für Mia und eine Stufe kräftiger als üblich: Fließtext 600, Titel und Knöpfe 800, große Namen (Anrufbildschirm, Überschriften) 900. Ziffern gleich breit (`tnum`), damit Uhrzeit und Anrufdauer nicht springen. Die Größen folgen der Schriftgröße von Android.
- Liegt in der App und wird nie aus dem Netz geladen (Regel 6). Lizenz SIL Open Font License 1.1, der Text steht in `assets/acknowledgments/nunito.md` und geht mit in die APK (`ApkRegelnTest`).

## Symbole

Set „Modern Line“ (abgenommen am 07.12.2026, Entwurf `rohrpost/icons/entwurf-modern-line.png`): Striche 2,3 auf 24 Einheiten, runde Enden und Ecken, einfarbig in Koralle (seit 18.12.2026, Stil „Ruhig“, vorher im Verlauf der Hausfarben). Die Formen folgen Lucide (ISC-Lizenz, Hinweis in `assets/acknowledgments/lucide.md`, in der APK). Alle stehen als Pfad in `Symbolform`, gezeichnet von `Zeichen`.

- Knöpfe im Stil „Ruhig“ (Wahl 18.12.2026, `rohrpost/knoepfe/varianten.png`): Hauptknopf weiße Karte mit weichem Schatten und Koralle-Schrift, Nebenknopf weiße Karte mit leiser Schrift, Kachelknöpfe (Foto, Video, Mehr, Sprechen) flach auf Grund mit 1,5 dp Linie und Koralle-Symbol, Anrufknöpfe (Annehmen, Ablehnen, Auflegen) als Karten-Quadrat mit rotem oder grünem Strichsymbol.
- Auf Abspielen und auf eingeschalteten Schaltern (Stumm, Lautsprecher, Bluetooth) ist das Symbol weiß und der Knopf mit dem Verlauf gefüllt. Ausgeschaltet ist der Schalter weiß mit Rahmen, das Symbol Koralle.
- Haken an Nachrichten: Uhr (wird gesendet), ein Haken (abgeschickt), zwei Haken (angekommen), zwei weiße Haken auf einem Kreis im Verlauf (gelesen, unterscheidet sich ohne Farbe), Warndreieck (nicht gesendet). Am PC dieselben Zeichen und Worte (`Zustellstand.kt`, `Zustellansicht.kt`).
- Knöpfe mit einem klaren nächsten Schritt tragen ihr Symbol vor dem Wort (`Hauptknopf`/`Nebenknopf` mit `zeichen`), das Wort bleibt immer da. Symbole allein gibt es nur, wo die Bedeutung eindeutig ist (Zurück, Menü, Senden), und dann mit Beschreibung für TalkBack.

## Formen

Rundungen nur aus der Skala `Rundung` in `Thema.kt` (seit 17.12.2026): klein 12 dp (Kleinteile, Zahlenmarken), mittel 16 dp (Felder, Chips), groß 20 dp (Knöpfe, Karten, Blasen), Blatt 28 dp (untere Blätter), große runde Knöpfe als Kreis. „Senden“ (Stil „Ruhig“, 17.12.2026) ist überall (Chat, Sprachnachricht, Abstimmung) ein Strichpfeil nach oben, im Chat in Koralle im Quadrat mit Rundung groß, leer grau, nie ein Papierflieger. Balken und Haken bis 9 dp dürfen Einzelwerte haben. Feste Farben, die in hell und dunkel gleich bleiben (Anrufgrün/-rot, Schiefer, Projektfarben der Neuigkeiten), stehen in `Festfarben`. `OberflaechenRegelnTest` hält das fest, ebenso eine Obergrenze für feste Schriftgrößen (Ziel 0, Typografie aus dem Thema). Senden: siehe oben (Strichpfeil, kein Papierflieger).

## Bilder für leere Seiten, Einrichten und Fehler

Dreizehn flache Bilder im Strichstil, mit Gemini erzeugt und vom Eigentümer am 17.12.2026 ausgewählt (kein Motiv aus Rohrpost-Büchse oder Figuren, nichts, was einem fremden Logo ähnelt). Sie liegen als WebP mit Transparenz, 512 px, in `android/src/main/res/drawable-nodpi/` (`bild_<name>.webp`, zusammen rund 200 KB). Für fünf Bilder, deren dunkle Linien auf dem dunklen Grund verschwinden (handy_wechseln, einrichten_name, einrichten_qr, leere_liste, willkommen), liegt eine aufgehellte Fassung in `drawable-night-nodpi/` (dunkle, unbunte Pixel auf ein helles Blaugrau gezogen). Gezeigt über `Szene(...)` in `Bausteine.kt`, ohne Beschreibung für TalkBack, der Text daneben sagt dasselbe. Knöpfe bleiben gezeichnet. Nicht eingebaut: „Anruf verpasst“ (die Zeile im Verlauf ist zu klein, der Anrufschirm hat dafür keine Stelle). Das Bild „Hilfe“ steht über dem Knopf in „Über Rohrpost“.

## Gemeinsames Regelwerk

Seit 19.12.2026 (Wunsch des Eigentümers: ein Design für den PC, angelehnt an das Handy, mit festen Regeln) liegt alles, was Handy und PC gleich haben, im Modul `gestaltung` (`gestaltung/src/main/kotlin/.../Regelwerk.kt`, `Symbolform.kt`). Es hat keine Abhängigkeit außer Kotlin selbst und kennt Compose nicht.

| Objekt | Inhalt |
|---|---|
| `Hausfarben.hell`, `Hausfarben.dunkel`, `Hausfarben.bildchen` | die Tabelle „Farben“ oben als ARGB |
| `Projektfarben` | welche Kopffarbe ein Projekt in den Neuigkeiten bekommt |
| `Festwerte` | Anrufgrün/-rot, Schiefer, Schleier, Farben der Neuigkeiten-Köpfe |
| `Rundungen` | 12, 16, 20, 28 dp (siehe „Formen“) |
| `Abstaende` | 4, 8, 12, 16, 22 dp |
| `Schriftstufen` | Größe, Zeilenhöhe, Stärke je Rolle (Material 3), `PC_FAKTOR` 0,86 |
| `Symbolform`, `Symbolmasse` | Pfade „Modern Line“, Strich 2,3 auf 24 |
| `PcMasse` | Leiste 88, Liste 340, Inhalt höchstens 680, einspaltig unter 900 dp |

- Eine Farbe ändert man nur dort, danach sieht sie auf Handy und PC gleich aus. Diese Datei wird im selben PR mitgeändert, `OberflaechenRegelnTest` im Modul `desktop` vergleicht die Tabelle „Farben“ mit dem Regelwerk.
- Ansichten auf beiden Geräten nehmen keine festen Farben (`Color(0x…)`), keine Rundungen über 9 dp außerhalb der Skala und (am PC gar keine, am Handy höchstens die Grenze) feste Schriftgrößen. Das prüfen die beiden `OberflaechenRegelnTest`.
- Nunito und die Lizenzhinweise (Nunito, Lucide) liegen einmal in der Android-App, der Bau des PC-Programms kopiert sie (`gestaltungKopieren`).

## PC

Variante B (Entwurf `rohrpost/pc-design/varianten.png`, Wahl des Eigentümers vom 19.12.2026): Stil „Ruhig, weich“ wie am Handy, angepasst an ein breites Fenster mit Maus und Tastatur.

- **Aufbau:** Links eine senkrechte Leiste (die untere Leiste vom Handy, gedreht): oben der Neu-Knopf mit Verlauf, darunter die Stellen mit Symbol im weichen Feld, Name und Zahl, unten die Einstellungen (aus dem Quelltext auch „Neu laden“). Daneben die Liste (340 dp, Gespräche als Karten), dann der Chat. Unter 900 dp Fensterbreite nur eine Spalte wie am Handy, mit Zurück im Kopf des Chats.
- **Breite:** Nachrichten, Schreibfeld und Seiten vor dem Koppeln stehen mittig und werden nie breiter als 680 dp. Blasen höchstens 78 % davon, eigene rechts in Bernstein hell, andere als weiße Karte links.
- **Maus:** Klickbares zeigt die Hand als Zeiger. Karten heben sich beim Überfahren leicht an (nur hell, dunkel ohne Schatten), Symbolknöpfe bekommen Blau hell als Grund. An einer Nachricht erscheint beim Überfahren eine kleine Leiste mit Antworten und den Reaktionen (am Handy: lange drücken).
- **Tastatur:** Enter sendet, Umschalt+Enter macht eine neue Zeile, der Hinweis steht unter dem Schreibfeld. Das Schreibfeld zeigt den Fokus mit blauem Rand.
- **Schrift:** dieselben Stufen wie am Handy mal 0,86 (Maus statt Finger, näher am Bildschirm).
- **Hell und dunkel** folgen Windows. Text ohne eigene Farbe ist Tinte. Der QR-Code zum Koppeln steht immer auf Weiß.
- **Anruffenster:** Grund Schiefer, Annehmen grün, Ablehnen und Auflegen rot (`Festfarben`), Bildchen wie in der Liste.
- **Vorschau:** `VorschauTest` zeichnet die Bausteine ohne Fenster nach `desktop/build/vorschau/` (hell und dunkel).

