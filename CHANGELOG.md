# Was ist neu in Rohrpost

Einzige Quelle für die Neuigkeiten: Der Server zeigt diese Datei unter `<server>/hilfe/neu` („Was ist neu“). Jede
Änderung, die man in der App merkt, legt in ihrem PR einen Schnipsel in `changelog/` ab (siehe dortige README), in
einfachen Worten für Mia. Diese Datei und `VERSION` fasst kein PR an: Nach dem Merge zählt der Workflow „Version“
die mittlere Zahl hoch und setzt den Abschnitt ganz oben ein. Der Bau prüft, dass der erste Abschnitt die Version aus `VERSION` trägt,
die Server-Tests (`HilfeTest`) prüfen die Form: `## <Major.Minor> · <Datum>`, darunter
`### Neu`, `### Repariert` oder `### Anders` und Zeilen mit `- `. Was über dem ersten `##` steht, zeigt die
Seite nicht.

## 0.146 · 2. Januar 2027

### Neu

- Notizen: ein Chat nur für dich, fest oben in der Liste. Was du dort schreibst, ist auf Handy und PC da, sobald auf
  beiden die neue Rohrpost läuft. Am PC heißt der Chat vorerst noch „Unbekannt“.
- Aus den Notizen lässt sich ein Text in einen anderen Chat setzen, noch ändern und dann abschicken.

## 0.145 · 2. Januar 2027

### Neu

- Rohrpost kann deine Chats jeden Tag von selbst verschlüsselt in deine Google Drive sichern. Du schaltest es unter
  „Einstellungen“, „Sicherung und Notfallcode“ ein, ab Werk ist es aus. Auf einem neuen Handy holst du sie dort mit
  „Aus Drive holen“ zurück.

## 0.144 · 2. Januar 2027

### Repariert

- Hast du in eine Gruppe geschrieben, während bei jemandem noch „Neues Handy“ zu klären war, schickt Rohrpost ihm die
  Nachrichten der letzten 7 Tage nach, sobald du „Trotzdem weiterschreiben“ wählst. Kennt sein neues Handy die Gruppe
  noch nicht, erscheinen sie erst, wenn an der Gruppe etwas geändert wurde. Vorher kamen sie bei ihm nie an.

## 0.143 · 2. Januar 2027

### Repariert

- Frisch gekoppelter PC: Reaktionen, geänderte Nachrichten und Abstimmungen gehen nicht mehr verloren, wenn sie schneller ankommen als der bisherige Verlauf.

## 0.142 · 1. Januar 2027

### Repariert

- Wird eine Nachricht für alle gelöscht, während ein neuer PC noch den Verlauf bekommt, steht dort jetzt auch „Nachricht gelöscht“.

## 0.141 · 1. Januar 2027

### Repariert

- Ein neu gekoppelter PC zeigt gelöschte Nachrichten mit dem Hinweis „gelöscht“ statt als leere Blase.

## 0.140 · 1. Januar 2027

### Repariert

- Löschst du eine noch wartende Nachricht „bei mir“, etwa ohne Internet, wird sie nicht mehr verschickt.

### Anders

- Nach „Bei mir löschen“ steht an der Stelle jetzt „Du hast diese Nachricht gelöscht“, auch bei früher gelöschten.

## 0.139 · 1. Januar 2027

### Repariert

- Unter „Neuigkeiten“ werden lange Punkte nicht mehr abgeschnitten. Mit „Mehr“ liest du jetzt den ganzen Text.
- Merkt dein PC beim Übertragen der Chats, dass jemand inzwischen ein neues Handy haben könnte, sagt er dir das
  jetzt im Chat. Hattet ihr euch geprüft, schickt er dorthin erst wieder, wenn du „Trotzdem weiterschreiben“ wählst.
  Vorher blieb es unbemerkt.

## 0.138 · 31. Dezember 2026

### Anders

- Die Technik für Anrufe ist auf dem neuesten Stand.

## 0.137 · 31. Dezember 2026

### Repariert

- Nimmst du einen Anruf an einem anderen Gerät an, steht am Handy jetzt „Auf einem anderen Gerät angenommen“ statt „Aufgelegt“.
- Textnachrichten lassen sich wieder löschen und weiterleiten.

## 0.136 · 31. Dezember 2026

### Neu

- Richtet jemand Rohrpost neu ein, sagt dir der Chat das jetzt auch dann, wenn ihr eure Schlüssel nie geprüft habt. Nach dem Aktualisieren kann der Hinweis einmal auch für einen Wechsel kommen, der schon länger her ist, am Handy und am PC jeweils für sich.

## 0.135 · 31. Dezember 2026

### Repariert

- Geht die Uhr am Handy falsch, kommen deine Nachrichten trotzdem an.

## 0.134 · 31. Dezember 2026

### Repariert

- Wenn eine Nachricht unterwegs hängen blieb, während schon neue ankamen, konnte sie verloren gehen. Rohrpost holt sie jetzt gleich mit ab.

## 0.133 · 31. Dezember 2026

### Repariert

- Muss der Server einmal aus einer Sicherung zurückgeholt werden, schickt Rohrpost Nachrichten, die dabei verloren gingen, von selbst noch einmal.

## 0.132 · 31. Dezember 2026

### Repariert

- Wechselt jemand das Handy, kommen auch die Nachrichten an, die er auf dem alten noch nicht bekommen hatte.

## 0.131 · 31. Dezember 2026

### Repariert

- Rohrpost prüft ankommende Nachrichten strenger.

## 0.130 · 28. Dezember 2026

### Neu

- Kommt eine Nachricht 30 Tage lang nicht an, schickt Rohrpost sie von selbst noch einmal, bis zu dreimal. Danach steht darunter „Erneut senden“. Bei großen Videos und Dateien steht es gleich da, damit nichts ungefragt mobile Daten verbraucht.

## 0.129 · 27. Dezember 2026

### Anders

- Der Knopf „Android-Abschrift erproben“ (nur beim Eigentümer) ist wieder weg. Abgeschrieben wird wie bisher.

## 0.128 · 27. Dezember 2026

### Neu

- Du kannst alle Chats, Fotos und Dateien in einer verschlüsselten Datei speichern und selbst aufheben, zum Beispiel bei
  Google Drive oder OneDrive. Du findest das in den Einstellungen unter „Sicherung und Notfallcode“.
- Aus so einer Datei holst du deine Chats mit dem Notfallcode zurück, auf einem neuen Handy und auch, wenn Rohrpost schon
  läuft.

## 0.127 · 27. Dezember 2026

### Neu

- Neues Handy, aber niemand in der Nähe, der dich einlädt? Jetzt geht das auch mit einem Link. Am Telefon vergleicht ihr
  kurz eine Zahl, dann ist dein Rohrpost auf dem neuen Handy. Den Notfallcode brauchst du weiterhin.

## 0.126 · 27. Dezember 2026

### Neu

- In der Anleitung steht jetzt unter „Handy verloren“, was zu tun ist, wenn dein Handy weg ist.

## 0.125 · 27. Dezember 2026

### Neu

- Fotos, Videos, Dateien und Sprachnachrichten kannst du an andere Apps geben: lange drücken,
  „Weiterleiten“ und dann „Andere App …“ antippen.

## 0.124 · 25. Dezember 2026

### Neu

- Zu Fotos kannst du vor dem Senden einen Text schreiben, er steht im Chat unter dem Bild.

## 0.123 · 25. Dezember 2026

### Repariert

- Unter „Neuigkeiten“ steht eine neue Rohrpost-Fassung nur noch einmal.

## 0.122 · 25. Dezember 2026

### Repariert

- Unter „Neuigkeiten“ rutscht eine alte Meldung nicht mehr nach oben, nur weil sie noch einmal geschickt wurde.

## 0.121 · 25. Dezember 2026

### Anders

- „Android-Abschrift erproben“ (nur beim Eigentümer) probiert die Nachrichten jetzt in doppeltem und dreifachem Tempo und zeigt, wie lange es gedauert hat.

## 0.120 · 25. Dezember 2026

### Neu

- Nur für den Betreiber: Unter den Einstellungen zur Abschrift gibt es einen Versuch, Sprachnachrichten mit Androids eigener Erkennung abzuschreiben.

## 0.119 · 23. Dezember 2026

### Neu

- Der Quelltext von Rohrpost ist jetzt öffentlich. In den Einstellungen gibt es dafür die Zeile „Quelltext“, am Handy und am PC.

## 0.118 · 23. Dezember 2026

### Repariert

- Niemand kann mehr das Koppeln von PCs für alle anderen blockieren. Wer sehr oft hintereinander einen neuen QR-Code anzeigt, liest am PC, dass er zehn Minuten warten soll.

## 0.117 · 23. Dezember 2026

### Anders

- In den Texten der App und in der Anleitung steht jetzt „der Betreiber“ statt eines Namens. An der Bedienung ändert sich nichts.

## 0.116 · 23. Dezember 2026

### Neu

- Eine Seite „Regeln und Melden“ sagt, was in Rohrpost erlaubt ist und wie du etwas meldest. Du findest sie in der
  Anleitung und am PC in den Einstellungen.

## 0.115 · 23. Dezember 2026

### Neu

- Meldest du unter „Meine PCs“ einen PC ab, löscht er seine Chats selbst, sobald Rohrpost dort wieder ins Internet kommt.

### Repariert

- „Meine PCs“ zeigt an, wenn ein PC noch nicht fertig eingerichtet ist, und bleibt beim Drehen des Handys offen.

### Anders

- Dein Konto löschen, weitere Geräte koppeln und die Sicherung holen kann nur noch dein Handy, kein gekoppelter PC.

## 0.114 · 23. Dezember 2026

### Repariert

- Lässt sich eine Nachricht nicht öffnen, baut Rohrpost die Verbindung zu diesem Kontakt jetzt von selbst neu auf,
  höchstens einmal in der Stunde, damit die nächste wieder ankommt.
- Nachrichten, die du kurz vor, während oder gleich nach dem Koppeln eines PCs schreibst, kommen jetzt auch am PC an.

## 0.113 · 23. Dezember 2026

### Neu

- Rohrpost am PC lässt sich ansehen, bevor ein Handy gekoppelt ist: „Beispiel ansehen“ zeigt erfundene Chats zum
  Ausprobieren. Nichts davon geht hinaus.

## 0.112 · 23. Dezember 2026

### Neu

- „Meine PCs“ in den Einstellungen zeigt alle gekoppelten PCs. Ist einer weg oder brauchst du ihn nicht mehr, meldest
  du ihn dort mit einem Tipp ab.

### Repariert

- Ist eine gespeicherte Verbindung zu jemandem beschädigt, baut Rohrpost sie jetzt von selbst neu auf. Vorher
  konnten danach alle Nachrichten im Ausgang hängen bleiben, auch die an andere.
- Eine Nachricht, die sich dabei nicht mehr öffnen lässt, steht jetzt sichtbar im Chat, statt unbemerkt zu fehlen.

## 0.111 · 23. Dezember 2026

### Neu

- „PC koppeln“ gibt es jetzt bei allen: Zahnrad oben rechts, dann „PC koppeln“. So liest und schreibst du mit deinem
  eigenen Konto auch am PC.
- Am PC steht jetzt neben deinen Nachrichten, ob sie abgeschickt, angekommen oder gelesen sind. In Gruppen heißt es etwa
  „2 von 3 gelesen“, ein Klick darauf zeigt die Namen.

### Repariert

- Schreibst du am PC in eine Gruppe, zeigt auch das Handy, wer es gelesen hat, und umgekehrt.
- Änderst oder löschst du eine Gruppennachricht nicht an dem Gerät, an dem du sie geschrieben hast, kommt das jetzt bei
  allen an.
- Teilst du einen Kontakt und schaltest das Gerät danach aus, kümmert sich dein anderes Gerät um die Antwort.

## 0.110 · 22. Dezember 2026

### Neu

- Gruppen am PC: Ein Klick auf den Namen der Gruppe zeigt, wer dabei ist. Verwalter ändern dort Namen und Mitglieder,
  laden jemanden ein und machen andere zu Verwaltern. Jeder kann die Gruppe dort auch verlassen.
- Einladungen in eine Gruppe lassen sich auch am PC mit „Ja, beitreten“ oder „Nein“ beantworten.

### Repariert

- Sagt jemand Ja zu einer Einladung in eine Gruppe, kommt er sofort hinein, auch wenn das Handy oder der PC, von dem die
  Einladung kam, gerade aus ist. Das andere Gerät übernimmt.
- Wer eine Gruppe angelegt hat, sie verlässt und wiederkommt, ist wieder Verwalter. Vorher ließ sich die Gruppe danach
  nicht mehr richtig ändern.
- Am PC öffnet ein zweiter Klick auf Rohrpost jetzt das laufende Fenster, statt das Programm doppelt zu starten.

## 0.109 · 22. Dezember 2026

### Neu

- Die Windows-App hat jetzt „Personen“: alle Menschen nach dem ABC, mit Schreiben, Anrufen und den gemeinsamen Gruppen.
- Am PC kannst du deinen eigenen Code zeigen oder als Link kopieren, damit dich jemand hinzufügt.
- „Kontakt teilen“ geht jetzt auch in der Windows-App. Fragen und Karten beantwortest du dort direkt im Chat.

### Repariert

- Wen du am PC hinzufügst, der sieht jetzt deinen Namen und nicht mehr den Namen deines Rechners.

## 0.108 · 22. Dezember 2026

### Neu

- Die Windows-App hat jetzt eine Seite „Einstellungen“ (links unten): Schriftgröße, Lesebestätigungen, Link-Vorschau,
  Anleitung und mehr an einer Stelle.
- Auf Wunsch legt die Windows-App alle Fotos und Videos von selbst in den Ordnern „Bilder\Rohrpost“ und
  „Videos\Rohrpost“ ab. Ab Werk ist das aus.
- „Neuigkeiten“ gibt es auch in der Windows-App. Einschalten kannst du sie in den Einstellungen.
- Mit „Dieses Gerät abmelden“ trennst du einen PC wieder von deinem Konto, und Rohrpost räumt dort alles auf.

### Anders

- „Link-Vorschau“ und „Abschrift und Diktieren“ stehen am PC jetzt in den Einstellungen statt hinter „Mehr“.

## 0.107 · 22. Dezember 2026

### Neu

- Am PC stehen Sprachnachrichten jetzt auch als Text da. Einmal einrichten unter „Mehr“ neben dem Schreibfeld, „Abschrift und Diktieren“. Der PC lädt dafür einmal ein Sprachmodell, danach geht es ohne Internet.
- Am PC kannst du jetzt diktieren: Klick rechts im Schreibfeld auf das Mikrofon mit den Zeilen, sprich, dann „Fertig“. Der Text steht im Feld, gesendet wird erst, wenn du auf Senden klickst.

## 0.106 · 22. Dezember 2026

### Neu

- Am PC kannst du jetzt in den Chats suchen: die Lupe oben in der Liste durchsucht alle Chats, die Lupe im Chat nur diesen. Treffer sind gelb markiert.
- Am PC lassen sich Nachrichten jetzt weiterleiten und der Text kopieren (Menü „⋯“ oder Rechtsklick).
- Am PC gibt es jetzt auch die sechste Reaktion 😢.
- Am PC sind Links in Nachrichten anklickbar und zeigen eine Karte mit Bild und Titel. Schickst du einen Link, holt der PC die Vorschau selbst (im Menü „Mehr“ neben dem Schreibfeld abschaltbar).

## 0.105 · 22. Dezember 2026

### Neu

- Rohrpost gibt es für den Windows-PC jetzt als Installationspaket. Anrufe laufen damit ohne Zusatzschritte, und Rohrpost bleibt nach dem Schließen als kleines Symbol unten rechts erhalten. Dort lässt sich auch „Mit Windows starten“ einschalten.

## 0.104 · 22. Dezember 2026

### Neu

- Am PC meldet sich Rohrpost jetzt mit einer Windows-Meldung, wenn eine neue Nachricht kommt oder jemand anruft.
- Am PC lassen sich Chats mit der Glocke oben stumm schalten (8 Stunden, 1 Woche oder immer). Stumme Chats melden sich nicht, Anrufe klingeln weiter.

## 0.103 · 22. Dezember 2026

### Neu

- Am PC erscheint jetzt wie am Handy ein Hinweis, wenn sich bei jemandem Rohrpost neu eingerichtet hat. Mit „Trotzdem weiterschreiben“ geht es weiter.

## 0.102 · 22. Dezember 2026

### Neu

- Am PC gibt es unter dem Chat jetzt Knöpfe für Foto und Video, mehrere Fotos gehen auf einmal.
- Ein kopiertes Bild oder kopierte Dateien lassen sich mit Strg+V direkt in den Chat einfügen und senden.

### Anders

- Der Anrufknopf am PC bleibt sichtbar, auch wenn Anrufe dort noch nicht eingerichtet sind, dann ist er grau.

## 0.101 · 21. Dezember 2026

### Repariert

- In der Benachrichtigung stehen jetzt immer Name und Nachricht. Vorher blieb bei gesperrtem Handy oft nur „Neue Nachricht“ stehen, auch nach dem Entsperren.

## 0.100 · 20. Dezember 2026

### Neu

- Beim Senden von Fotos, Videos und Dateien läuft jetzt ein Balken in der Nachricht und zeigt, wie viel schon
  gesendet ist, am Handy und am PC.

### Repariert

- Bricht das Internet beim Senden eines großen Videos ab, fängt Rohrpost nicht mehr von vorn an, sondern macht von
  selbst dort weiter, wo es war.

## 0.99 · 20. Dezember 2026

### Neu

- Am PC laufen Videos gleich im Chat, mit Abspielen, Pause und Zeitleiste.
- Am PC kannst du Videos und Dateien mit „Speichern …“ ablegen.
- Schickt jemand ein Bild oder Video als Datei, siehst du das Bild jetzt gleich im Chat.

### Repariert

- Ein Bild, das du am PC als Datei schickst, kommt jetzt immer als Foto an, auch wenn Windows die Endung nicht kennt.

## 0.98 · 20. Dezember 2026

### Neu

- Am PC kannst du Sprachnachrichten anhören und selbst welche aufnehmen und schicken. Ein Klick auf
  „Sprachnachricht“ startet die Aufnahme, „Senden“ schickt sie. Sie kommen auf jedem Handy an.

## 0.97 · 20. Dezember 2026

### Neu

- Am PC stehen Anrufe jetzt im Chat, wie am Handy: verpasst, abgelehnt, nicht angenommen oder wie lange ihr gesprochen habt.
- Am PC wählst du im Anruf Mikrofon, Lautsprecher und Kamera über den kleinen Pfeil neben „Stumm“ und „Kamera“. Rohrpost merkt sich die Wahl. Steckst du das Headset ab, nimmt Rohrpost von selbst das Gerät von Windows und wechselt zurück, sobald es wieder da ist.

## 0.96 · 19. Dezember 2026

### Anders

- Rohrpost am PC sieht jetzt aus wie am Handy: dieselben Farben, dieselbe Schrift, Gespräche als Karten und links eine Leiste wie unten am Handy.
- Am PC zeigt eine kleine Leiste beim Überfahren einer Nachricht mit der Maus „Antworten“ und die Reaktionen.

## 0.95 · 19. Dezember 2026

### Neu

- Am PC: Rechtsklick oder „⋯“ an einer Nachricht zum Antworten, Bearbeiten und Löschen (bei mir oder für alle).
- Am PC: Abstimmungen anklicken, anlegen, bearbeiten und beenden, mit „+“ neben dem Eingabefeld.
- Am PC: „Neue Gruppe“ links über den Gesprächen.

## 0.94 · 19. Dezember 2026

### Neu

- Am PC lässt sich im Anruf die Kamera einschalten, die andere Seite sieht dann dein Bild.

## 0.93 · 19. Dezember 2026

### Neu

- Unter „Über Rohrpost“ → „Zustellung“ → „Logs“ gibt es „Logs teilen“. So kann der Betreiber nachsehen, was schiefging, ohne zu raten. Darin stehen nur Uhrzeiten und Stichworte, nie Nachrichten.
- Am PC schreibt Rohrpost eine Logdatei, der Knopf „Log öffnen“ zeigt sie.

## 0.92 · 19. Dezember 2026

### Repariert

- Der Verlauf kommt nach dem Koppeln des PCs jetzt zuverlässig an. Das Handy versucht es so lange wieder, bis der PC bereit ist.

## 0.91 · 19. Dezember 2026

### Anders

- Am PC muss man beim Koppeln nichts mehr eintippen: Server und Name des PCs sind schon eingetragen, man drückt nur noch „QR-Code anzeigen“.

## 0.90 · 18. Dezember 2026

### Neu

- Beim Koppeln des PCs geht dein Verlauf mit allen Kontakten und Gruppen automatisch vom Handy auf den PC. Dafür muss das Handy online sein.

## 0.89 · 18. Dezember 2026

### Neu

- Nachrichten löschen: Halte eine Nachricht gedrückt und tipp auf „Löschen“. „Bei mir löschen“ räumt sie nur bei dir weg,
  „Für alle löschen“ (nur bei deinen eigenen) zieht sie bei allen zurück, dort steht dann „Nachricht gelöscht“.
  Wer noch eine ältere Rohrpost hat, sieht die Nachricht trotzdem weiter.

## 0.88 · 18. Dezember 2026

### Anders

- Alle Knöpfe und Symbole sehen jetzt gleich ruhig aus: weiße Karten, feine Linien und Symbole in Koralle. Auch die Anrufknöpfe sind weiche Karten statt bunter Kreise.

## 0.87 · 18. Dezember 2026

### Neu

- Nachrichten suchen: Oben in der Übersicht gibt es eine Lupe. Tipp darauf, schreib ein Wort, und du siehst alle Nachrichten mit diesem Wort aus allen Chats. Ein Tipp öffnet den Chat genau an der Stelle.
- Auch in einem einzelnen Chat gibt es oben eine Lupe: Die Treffer sind gelb, mit den Pfeilen springst du zum vorigen oder nächsten Treffer.

## 0.86 · 18. Dezember 2026

### Neu

- Lesebestätigungen lassen sich abschalten: In den Einstellungen unter „Privatsphäre“ gibt es die Zeile „Lesebestätigungen“. Ist sie aus, sieht niemand, dass du etwas gelesen oder angehört hast, und du siehst es bei den anderen auch nicht. „Angekommen“ bleibt immer.
- Schickst du einen Link, zeigt die Nachricht jetzt Bild und Titel der Seite. Ein Tipp darauf öffnet sie. Das geht
  auch an ältere Rohrpost-Fassungen: Dort steht der Link wie bisher als Text. Wer das nicht möchte, schaltet es unter
  „Über Rohrpost“ aus.

## 0.85 · 18. Dezember 2026

### Neu

- Chats und Gruppen kannst du jetzt stumm schalten: 8 Stunden, 1 Woche oder immer. Tipp oben im Chat auf die Glocke, oder drück in der Liste lange auf einen Chat. Dann gibt es keinen Ton und keine Benachrichtigung, die Nachrichten kommen aber trotzdem an. Anrufe klingeln weiter.

## 0.84 · 18. Dezember 2026

### Neu

- Nachrichten weiterleiten: Lange auf einen Text, ein Foto, eine Datei, eine Sprach- oder Videonachricht drücken, „Weiterleiten“ tippen und den Chat wählen. Es geht sofort ab, auch an Gruppen.

## 0.83 · 17. Dezember 2026

### Anders

- Im Chat ist „Senden“ jetzt ein Pfeil nach oben in einem runden Quadrat. Der gleiche Pfeil steht bei Sprachnachricht und Abstimmung.
- Die Einstellungen sind jetzt weiche Karten, genau wie die Chats.

## 0.82 · 17. Dezember 2026

### Repariert

- Beim Wechsel zwischen den ruhigen Seiten (Einstellungen und Co.) blendet es zuverlässig weich über und folgt der Einstellung von Android, auch wenn du sie unterwegs änderst.
- Die Seite „Sicherung“ bleibt nicht mehr leer, wenn der Stand gerade fehlt.
- Die Anleitung zum Konto löschen nennt jetzt das Zahnrad statt des Menüs.

## 0.81 · 17. Dezember 2026

### Neu

- In der Benachrichtigung gibt es jetzt unter „Antworten“ einen Knopf „Als gelesen markieren“. Ein Tipp, und die Nachricht ist gelesen, ohne dass die App aufgeht.

### Anders

- Die Liste der Chats und der Personen sieht ruhiger aus: Jedes Gespräch steht auf einer eigenen weichen Karte, ohne Striche dazwischen.

## 0.80 · 17. Dezember 2026

### Anders

- „Über Rohrpost“ ist übersichtlicher: Abschrift, Galerie, Neuigkeiten, Sicherung und Konto haben jetzt in den Einstellungen ihre eigene Zeile und Seite. Unter „Über Rohrpost“ stehen nur noch Version, Anleitung, Zustellung prüfen und Logs.
- Hinweise (zum Beispiel „Kein Internet“ oder Fehler) sehen überall gleich aus: blau für Information, rot für Achtung und Fehler.
- Beim Wechsel zwischen Seiten blendet das Bild kurz über. Wem das nicht gefällt, schaltet es in den Einstellungen unter „Weiche Übergänge“ aus.

## 0.79 · 17. Dezember 2026

### Neu

- Oben rechts auf der Startseite ist jetzt ein Zahnrad. Es öffnet die Seite „Einstellungen“ mit allem Wichtigen an einem Ort: Schriftgröße, Zustellung prüfen, Sicherung, Konto, Hilfe und Info.

### Anders

- Das Menü mit den drei Punkten auf der Startseite ist weg. Kontakt und Gruppe stehen hinter dem „Neu“-Knopf, alles andere unter dem Zahnrad.

## 0.78 · 17. Dezember 2026

### Anders

- Chats, Personen und Neuigkeiten (wenn eingeschaltet) liegen jetzt als Leiste unten am Bildschirm, nicht mehr oben als Reiter.
- „Kontakt hinzufügen“, „Gruppe anlegen“ und „Jemanden einladen“ sind jetzt hinter dem runden „Neu“-Knopf unten rechts. Die zwei breiten Knöpfe unten fallen weg.
- Offene Mitmach-Anfragen (nur auf dem Handy des Betreibers) zeigt die Zahl an „Personen“, die Anfragen selbst stehen oben in „Personen“.

## 0.77 · 17. Dezember 2026

### Neu

- Rohrpost hat jetzt kleine Bilder: eine offene Tür zum Willkommen, ein Briefkasten bei „Keine Anfragen“, eine Lupe, wenn die Suche nichts findet, und mehr. Leere Seiten und Fehler wirken dadurch freundlicher.

## 0.76 · 17. Dezember 2026

### Neu

- Wer jemanden in eine bestehende Gruppe holen will, lädt ihn ein: Er bekommt im Chat eine Karte mit dem Gruppennamen und
  sieht, wer schon dabei ist, und tritt erst mit „Ja, beitreten“ bei. In der Gruppe steht dann „… ist der Einladung gefolgt“
  (oder „… hat die Einladung abgelehnt“).
- Bei Fassungen ab 0.28 steht an der Stelle „Bitte Rohrpost aktualisieren“, dort lässt sich nicht antworten. Bei 0.27 und älter
  kommt die Einladung gar nicht an.

## 0.75 · 17. Dezember 2026

### Neu

- Im Menü gibt es „PC koppeln“ (nur auf dem Handy des Betreibers): Der PC zeigt einen Code, das Handy scannt ihn, danach ist der PC ein weiteres Gerät.

## 0.74 · 17. Dezember 2026

### Neu

- In einer Gruppe steht jetzt als kleine Zeile, wer hinzugefügt oder entfernt wurde und wer die Gruppe verlassen hat.

### Repariert

- Beim Teilen einer riesigen Datei aus einer anderen App sagt Rohrpost meist sofort „Zu groß“, statt erst beim Senden.
- Hängt ein Anruf am Ohr ohne Ende, bleibt der Bildschirm nicht mehr endlos aus.

## 0.73 · 17. Dezember 2026

### Repariert

- Antwort aus der Benachrichtigung (etwa im Auto) erscheint nicht mehr ein zweites Mal, wenn sie schon unterwegs ist.
- Die App verbindet sich nicht mehr im Sekundentakt neu, wenn der Server gerade nicht mitspielt.
- Anfragen zum Mitmachen kommen auch an, wenn beim Hinweis kurz das Netz fehlte.

## 0.72 · 17. Dezember 2026

### Anders

- Knöpfe, Karten und Felder haben jetzt überall gleich runde Ecken.

## 0.71 · 16. Dezember 2026

### Repariert

- Die Kindersicherung im Videoanruf sitzt jetzt mit Abstand zum Rand der hellen Fläche, nicht mehr direkt an der Kante.

## 0.70 · 16. Dezember 2026

### Anders

- Die Fehlerzeile zur Abschrift unter „Über Rohrpost“ ist wieder weg, sie wurde nur zur Fehlersuche gebraucht.

## 0.69 · 16. Dezember 2026

### Repariert

- Die Abschrift von Sprachnachrichten auf dem Pixel läuft jetzt über den vorgesehenen Weg von Google. Ein Abschnitt mit Geräuschen, den Google nicht versteht, kippt nicht mehr die ganze Abschrift, er erscheint als „…“. Schlägt sie fehl, steht unter „Über Rohrpost“ die Fehlerart.

## 0.68 · 16. Dezember 2026

### Neu

- „Über Rohrpost“ ist aufgeräumt: oben drei Reiter „Allgemein“, „Zustellung“ und „Konto“.
- Im Reiter „Zustellung“ gibt es den neuen Knopf „Logs“. Dort steht, was auf dem Weg der Nachrichten geschah, auch wenn etwas nicht gesendet oder nicht abgeschrieben werden konnte. Die Einträge der letzten 14 Tage bleiben nur auf dem Handy.

## 0.67 · 16. Dezember 2026

### Neu

- Beim Einrichten der Abschrift siehst du jetzt, wie viele MB schon geladen sind, und kannst das Warten abbrechen und es neu versuchen.

## 0.66 · 16. Dezember 2026

### Repariert

- Der Griff der Kindersicherung im Videoanruf sitzt jetzt mit etwas Abstand zum Rand der Schiebefläche.

## 0.65 · 16. Dezember 2026

### Neu

- Unter „Über Rohrpost“ gibt es den Knopf „Abschrift einrichten“. Er lädt auf Pixel-Handys das Sprachmodell, damit Sprachnachrichten als Text erscheinen.

## 0.64 · 16. Dezember 2026

### Neu

- Im Videoanruf gibt es eine Kindersicherung: Den weißen Kreis über den Knöpfen ganz nach rechts schieben, es
  vibriert, und der Bildschirm reagiert auf nichts mehr. Zum Aufheben wieder ganz nach links schieben.

## 0.63 · 16. Dezember 2026

### Anders

- Beim Hochziehen für Sprach- und Videonachricht füllt sich der Knopf von unten und wird rot. So sieht man, wie weit man noch ziehen muss. Sobald er voll ist, vibriert das Handy kurz und die Aufnahme beginnt.

## 0.62 · 16. Dezember 2026

### Anders

- Unter „Über Rohrpost“ steht jetzt, warum die Abschrift auf deinem Handy fehlt, zum Beispiel dass das Sprachmodell noch nicht geladen ist.

## 0.61 · 16. Dezember 2026

### Neu

- Sprachnachrichten kannst du jetzt vorspulen und zurückspulen: Tippe auf den Balken oder ziehe ihn mit dem Finger,
  dann spielt die Nachricht ab dieser Stelle weiter.

### Repariert

- Lange Sprachnachrichten brechen nicht mehr mittendrin ab: Beim Abspielen schaltet sich der Bildschirm nicht mehr von selbst aus.

### Anders

- Im Anruf füllt das Bild jetzt den ganzen Bildschirm, oben und unten sind keine Leisten mehr zu sehen. Wer vom Rand wischt, sieht sie kurz wieder.

## 0.60 · 16. Dezember 2026

### Neu

- Unter „Über Rohrpost“ steht jetzt, ob dein Handy Sprachnachrichten abschreiben kann („Abschrift: verfügbar“ oder „nicht verfügbar“).
- Ältere Sprachnachrichten ohne Text lassen sich nachträglich abschreiben: Unter der Nachricht steht „Abschreiben“, ein Tipp genügt (nur auf Handys, die das können).

## 0.59 · 16. Dezember 2026

### Neu

- Hat dein Handy eine eingebaute Spracherkennung (neue Pixel-Handys), schreibt es empfangene Sprachnachrichten ab.
  Der Text steht klein unter der Sprachnachricht und in der Benachrichtigung, das Auto kann ihn vorlesen. Das geht
  ohne Internet. Auf anderen Handys ändert sich nichts, du musst nichts einstellen.

## 0.58 · 16. Dezember 2026

### Anders

- Die Abschrift von Sprachnachrichten ist wieder weg, sie war zu ungenau. Dadurch ist Rohrpost auf dem Handy
  deutlich kleiner. Das Auto sagt bei einer Sprachnachricht wieder nur, dass eine gekommen ist und wie lang sie ist.
  Diktieren beim Schreiben bleibt.

## 0.57 · 15. Dezember 2026

### Neu

- Videos und Dateien lassen sich jetzt bis 1 GB schicken, vorher waren es 90 MB. Große Sachen brauchen etwas länger
  und gehen am besten im WLAN.

### Anders

- Wer noch eine ältere Rohrpost hat (vor dieser Fassung), sieht bei Dateien über etwa 100 MB nur „Bitte Rohrpost
  aktualisieren“ (Fassungen vor 0.28 sehen gar nichts). Bitte vorher aktualisieren lassen, bevor du etwas so Großes schickst.

## 0.56 · 15. Dezember 2026

### Repariert

- In den Neuigkeiten hat jedes Projekt jetzt seine eigene Farbe, auch wenn es viele Projekte werden.

### Anders

- Die Farben der Projekte in den Neuigkeiten können sich einmalig ändern.

## 0.55 · 14. Dezember 2026

### Anders

- Bei deinen Sprachnachrichten steht neben dem „gelesen“-Haken jetzt ein Mikrofon: grau, solange die andere Person sie noch nicht abgespielt hat, blau, sobald sie angehört wurde.

## 0.54 · 14. Dezember 2026

### Repariert

- „Abschrift neu machen“ (im Blatt nach langem Drücken, wenn „Abschrift prüfen“ an ist) probiert das große Modell jetzt
  wirklich noch einmal. Vorher blieb es für immer beim kleinen, sobald das große einmal gescheitert war.
- Wenn Android Rohrpost beim Abschreiben im Hintergrund beendet, gibt Rohrpost das große Modell erst nach dem dritten
  Mal auf, nicht schon nach dem ersten.

## 0.53 · 14. Dezember 2026

### Anders

- Im Reiter „Neuigkeiten“ fehlen jetzt die Knöpfe „Kontakt hinzufügen“ und „Gruppe anlegen“. Dort gibt es nur zu lesen,
  die Knöpfe findest du weiter in „Chats“ und „Personen“.

## 0.52 · 14. Dezember 2026

### Neu

- Neuer Schalter „Abschrift prüfen“ unter „Über Rohrpost“, ab Werk aus. Ist er an, steht unter dem abgeschriebenen
  Text einer Sprachnachricht klein, ob das große oder das kleine Modell ihn geschrieben hat, und lang auf die
  Sprachnachricht drücken bietet „Abschrift neu machen“ an.

### Anders

- Die Abschrift bekommt einen kurzen deutschen Satz vorweg, damit sie bei Deutsch bleibt und Satzzeichen setzt.

## 0.51 · 14. Dezember 2026

### Repariert

- Wer beim Mitmachen ein Wort nennt, das nicht mehr stimmt (weil das Wort geändert wurde), verschwindet beim Betreiber nicht mehr spurlos: Die Anfrage steht im Reiter „Anfragen“ unter „Abgelehnt“.
- Ein neu eingerichtetes oder zurückgespieltes Handy des Betreibers nimmt das Mitmach-Wort nicht mehr heimlich beim Server weg.
- Die Sperre nach drei falschen Wörtern lässt sich nicht mehr durch erfundene Absenderadressen umgehen. Dazu gibt es einen Gesamtdeckel: Nach 30 falschen Wörtern in einer Stunde nimmt der Server bis zum Ende der Stunde keine Anfrage zum Mitmachen mehr an.


## 0.49 · 14. Dezember 2026

### Neu

- Webadressen in Nachrichten sind jetzt unterstrichen. Ein Tipp darauf öffnet die Seite im Browser. Das gilt auch
  für „www.“-Adressen und für Beschriftungen unter Fotos. Zum Kopieren oder Antworten hältst du den Finger wie
  gewohnt auf die Nachricht.

## 0.48 · 14. Dezember 2026

### Neu

- Wer möchte, schaltet den Reiter „Neuigkeiten“ ein: Tipp auf die drei Punkte, „Über Rohrpost“, „Neuigkeiten“. Dort
  stehen die Neuigkeiten von den Projekten des Betreibers in bunten Kacheln, mit Auswahl und Suche nach Projekten. Ab Werk ist er aus.

## 0.47 · 14. Dezember 2026

### Neu

- Wer ohne Code mitmachen will, braucht jetzt ein Mitmach-Wort, das der Betreiber ihm sagt. Ein falsches Wort meldet
  Rohrpost sofort, nach drei falschen Versuchen geht es eine Stunde lang nicht.
- Für den Betreiber: Im Reiter „Anfragen“ steht ganz oben das Mitmach-Wort zum Festlegen oder Ändern.

### Repariert

- Googles Prüfroboter, der jede neue Fassung durchklickt, kann dem Betreiber keine Anfragen mehr schicken.

## 0.46 · 14. Dezember 2026

### Neu

- Nur für den Betreiber: ein dritter Reiter „Anfragen“ neben Chats und Personen. Oben stehen die offenen Anfragen zum
  Mitmachen mit „Freigeben“ und „Ablehnen“, darunter alle bisherigen mit ihrem Stand: freigegeben, dabei,
  abgelehnt oder abgelaufen. Eine rote Zahl am Reiter zeigt, wie viele noch offen sind.

## 0.45 · 14. Dezember 2026

### Repariert

- Googles Prüfroboter, der jede neue Fassung durchklickt, kann nicht mehr um Aufnahme bitten. So landen beim
  Betreiber keine Anfragen von „Test User“ mehr.

## 0.44 · 13. Dezember 2026

### Anders

- Oben im Chat steht jetzt der ganze Name, lange Namen bekommen eine zweite Zeile.
- Anrufen geht über den Hörer oben rechts: Tipp darauf und wähl „Anrufen“ oder „Videoanruf“. Aus Versehen
  getippt? „Abbrechen“, daneben tippen oder Zurück, dann passiert nichts.
- Die Knöpfe Foto, Sprechen, Video und Mehr unter dem Schreibfeld sind flacher. So siehst du mehr Nachrichten.
- „Diktieren“ ist jetzt das kleine blaue Mikrofon mit Zeilen rechts im Schreibfeld.

## 0.43 · 13. Dezember 2026

### Anders

- Im Videoanruf siehst du jetzt mehr vom anderen: Schultern und ein Stück vom Raum, nicht nur das Gesicht. Oben
  und unten (oder an der Seite) bleibt dafür etwas Schwarz. Dein eigenes kleines Bild oben rechts zeigt auch mehr.

## 0.42 · 13. Dezember 2026

### Anders
- Sprachnachrichten werden jetzt viel genauer abgeschrieben, auch Mundart und Ortsnamen. Rohrpost nutzt dafür eine
  größere Spracherkennung, die weiterhin nur auf deinem Handy läuft. Der Text kommt dafür ein paar Sekunden später,
  und die App braucht etwa 500 MB mehr Platz.
- Sprachnachrichten vom letzten Tag, bei denen bisher kein Text kam, versucht Rohrpost noch einmal.

## 0.41 · 13. Dezember 2026

### Neu

- Sprachnachrichten am Ohr anhören: Halte das Handy beim Abspielen ans Ohr wie beim Telefonieren. Der Bildschirm
  wird dunkel, damit du nichts aus Versehen drückst, und der Ton kommt leise aus der Hörmuschel. Nimmst du das Handy
  weg, hält die Nachricht an. Ein Tipp auf das Abspielzeichen spielt laut weiter.

## 0.40 · 13. Dezember 2026

### Neu

- Mitmachen ohne Code: Wer Rohrpost neu hat und keinen Code bekommen hat, tippt auf „Ich habe keinen Code und möchte
  mitmachen“ und schreibt seinen Namen. Der Betreiber bekommt Bescheid, tippt auf „Freigeben“, und Rohrpost richtet sich
  von selbst ein. Den Namen sieht dabei nur das Handy des Betreibers, nicht der Server.

## 0.39 · 13. Dezember 2026

### Repariert

- Wurde Rohrpost beendet, während es eine Sprachnachricht in Text umschrieb, blieb diese Nachricht für immer ohne
  Text. Jetzt versucht Rohrpost es danach noch einmal.

## 0.38 · 13. Dezember 2026

### Repariert

- Im Auto sagt Rohrpost bei einer Sprachnachricht jetzt „Sprachnachricht, 12 Sekunden“. Vorher las das Auto die
  Länge wie eine Uhrzeit vor („null Uhr zwölf“). Für Videonotizen gilt dasselbe.

## 0.37 · 13. Dezember 2026

### Repariert

- Im Auto mit Android Auto hat eine Nachricht jetzt den Knopf „Gelesen“. Damit schließt du die Anzeige, ohne alles
  beenden zu müssen. Die Nachricht gilt dann als gelesen.

## 0.35 · 13. Dezember 2026

### Anders

- Unter dem Schreibfeld gibt es jetzt den Knopf „Mehr“ (ganz rechts, Plus im Kreis). Dort findest du „Datei
  schicken“ und „Abstimmung“. Hinter „Foto“ sind jetzt nur noch Fotos.

## 0.34 · 13. Dezember 2026

### Neu

- Du kannst jemanden weitergeben, den du kennst, etwa Mia an Anna. Öffne den Chat mit Anna, tipp oben rechts ins
  Menü auf „Kontakt teilen“ und wähle Mia.
- Mia wird vorher gefragt: „Darf Alex dich an Anna weitergeben?“ Erst wenn sie „Ja“ tippt, bekommt Anna eine
  Karte mit Mia und kann sie mit „Hinzufügen“ in ihre Liste holen. Sagt Mia „Nein“, bekommt Anna nichts.
- Wer noch eine ältere Rohrpost hat, kann die Frage nicht beantworten. Kommt eine Woche lang keine Antwort, steht
  das in deinem Chat. Dann erst Rohrpost aktualisieren lassen und den Kontakt noch einmal teilen.

## 0.33 · 13. Dezember 2026

### Neu

- Du kannst deine Abstimmung nachträglich ändern: Unten auf „Wer hat was gewählt?“ tippen, dann auf „Abstimmung
  bearbeiten“. Die geänderte Abstimmung kommt unten im Chat neu, mit „Bearbeitet am …“ und Datum und Uhrzeit. Alle
  bisherigen Stimmen sind dann weg, alle stimmen neu ab. Die alte Abstimmung verschwindet.
- Wer noch eine ältere Rohrpost hat, sieht die geänderte Abstimmung als neue Abstimmung. Die alte bleibt dort stehen,
  ist aber beendet.

## 0.32 · 13. Dezember 2026

### Neu

- Oben in der Übersicht gibt es jetzt zwei Reiter: „Chats“ und „Personen“. Unter „Personen“ siehst du alle, die du
  kennst, nach dem ABC, auch die aus deinen Gruppen. Tipp auf einen Namen, dann kannst du schreiben, anrufen oder
  den Namen ändern.

## 0.31 · 13. Dezember 2026

### Neu

- Sprachnachrichten zum Lesen: Kommt eine Sprachnachricht, schreibt Rohrpost sie auf deinem Handy ab. In der
  Benachrichtigung und klein unter der Sprachnachricht im Chat steht dann, was gesagt wurde. Im Auto liest Android
  Auto es dir vor.
- Das Abschreiben passiert nur auf deinem Handy, ohne Internet. Niemand sonst hört oder liest mit.
- Manchmal verhört sich Rohrpost. Im Zweifel hör dir die Sprachnachricht an.

## 0.30 · 13. Dezember 2026

### Repariert

- Der Knopf „Diktieren“ im Schreibfeld fehlte. Jetzt ist er da. Kann dein Handy nicht ohne Internet diktieren,
  sagt Rohrpost dir das, wenn du darauf tippst.

## 0.29 · 12. Dezember 2026

### Neu

- Du kannst auf eine bestimmte Nachricht antworten. Halte den Finger darauf und tipp auf „Antworten“, oder zieh die
  Nachricht ein Stück nach rechts. Über dem Schreibfeld steht dann, worauf du antwortest. Deine Antwort darf Text, eine
  Sprachnachricht oder ein Foto sein.
- In der Antwort steht oben klein die Nachricht, auf die sie sich bezieht. Ein Tipp darauf springt im Chat dorthin.
- Den Text einer Nachricht kannst du kopieren: Finger darauf halten und auf „Kopieren“ tippen. Dann kannst du ihn
  woanders einfügen.
- Wer noch eine ältere Rohrpost hat, bekommt deine Antwort ganz normal, nur ohne das Zitat oben.

## 0.28 · 12. Dezember 2026

### Anders

- Wenn dir jemand mit einer neueren Rohrpost etwas schickt, das deine App noch nicht kennt, steht im Chat jetzt
  „Bitte Rohrpost im Play Store aktualisieren“, und du bekommst eine Benachrichtigung. Vorher kam so etwas gar
  nicht an.
- Texte, Fotos, Sprach- und Videonachrichten kommen weiter immer an, egal welche Rohrpost die andere Person hat.

## 0.27 · 12. Dezember 2026

### Neu

- Videonotizen: Neben „Sprechen“ steht jetzt „Video“. Drück darauf und zieh den Daumen nach oben, dann nimmt
  Rohrpost ein kurzes Video von dir auf, bis zu 20 Sekunden. Du siehst dich dabei in einem runden Bild.
- Mit „Stopp“ kannst du dir das Video erst ansehen und dann senden oder löschen.
- Im Chat steht die Videonotiz als runder Kreis. Tipp darauf, dann spielt sie mit Ton.

## 0.26 · 12. Dezember 2026

### Neu

- Abstimmungen: Tipp auf „Foto“ und dann auf „Abstimmung“. Schreib eine Frage und die Antworten, dann „Abstimmung
  senden“. Gut für Gruppen, zum Beispiel „Wann grillen wir?“.
- Abstimmen geht mit einem Tipp auf eine Antwort. Noch ein Tipp nimmt deine Stimme zurück, ein Tipp auf eine andere
  Antwort ändert sie. Alle sehen, wer was gewählt hat.
- Wer die Abstimmung gestellt hat, kann sie beenden. Danach kann niemand mehr abstimmen.
- Wer noch eine ältere Rohrpost hat, sieht statt der Abstimmung „unlesbar“, bis die App sich aktualisiert hat.

## 0.25 · 12. Dezember 2026

### Anders

- Die Anleitung hat jetzt eine eigene Seite für jedes Thema. Unter „Anleitung und Neuigkeiten“ siehst du zuerst
  große Kacheln, zum Beispiel „Anrufen und Video“ oder „Notfallcode“. Tipp auf eine, dann steht dort in Ruhe, wie
  es geht. Mit „Alle Themen“ kommst du zurück, mit „Weiter“ zum nächsten Thema.
- Was neu ist, steht jetzt unter der Kachel „Was ist neu“.

## 0.21 · 12. Dezember 2026

### Neu

- Menschen umbenennen: Tipp im Chat oben auf den Namen (oder im Menü auf „Name ändern“), schreib den neuen Namen
  und tipp auf „Speichern“. So heißt die Person dann überall in deiner App, auch in Gruppen und Benachrichtigungen.
- Der Name gilt nur auf deinem Handy. Die andere Person sieht ihn nicht.

## 0.20 · 12. Dezember 2026

### Neu

- Rohrpost im Auto: Mit Android Auto liest das Auto neue Nachrichten vor. Danach sagst du einfach, was du
  antworten willst, und das Auto schickt es ab. Die Nachricht gilt dann als gelesen.
- Damit das Auto vorlesen kann, zeigt Rohrpost Name und Text auch bei gesperrtem Handy, aber nur solange es mit
  dem Auto verbunden ist.
- In der Benachrichtigung auf dem Handy steht jetzt „Antworten“. So schreibst du zurück, ohne Rohrpost zu öffnen.
- Sprachnachrichten liest das Auto noch nicht vor, es sagt nur „Sprachnachricht“.

## 0.19 · 12. Dezember 2026

### Neu

- Gruppen haben jetzt Verwalter. Verwalter dürfen den Namen der Gruppe ändern, Leute hinzufügen und herausnehmen.
- Wer eine Gruppe anlegt, ist Verwalter und kann weitere Verwalter bestimmen: oben auf den Namen der Gruppe
  tippen, dann „Name oder Mitglieder ändern“ und bei einem Menschen den Schalter „Verwalter“ einschalten.
- In der Liste der Mitglieder steht bei Verwaltern ein kleines blaues Schild „Verwalter“.

## 0.16 · 12. Dezember 2026

### Repariert

- Eine Sprachnachricht hörte auf, wenn der Bildschirm nach kurzer Zeit von selbst ausging. Jetzt bleibt der
  Bildschirm an, solange du sprichst, und du kannst in Ruhe auch lange Nachrichten aufnehmen.

## 0.15 · 12. Dezember 2026

### Anders

- Beim Videoanruf sieht dein eigenes kleines Bild oben rechts jetzt ordentlich aus: runde Ecken, kein heller
  Rahmen mehr, dafür ein leichter Schatten.

## 0.14 · 12. Dezember 2026

### Neu

- Diktieren: Im Schreibfeld steht rechts „Diktieren“. Tipp darauf und sprich, deine Worte erscheinen als Text im
  Feld. Tipp auf „Fertig“, wenn du fertig bist. Dann kannst du den Text noch ändern und mit dem Pfeil senden.
- Deine Stimme bleibt dabei auf deinem Handy, nichts geht ins Internet. Gibt es auf deinem Handy keine
  Spracherkennung, die ohne Internet geht, fehlt der Knopf einfach.
- „Sprechen“ unten bleibt wie bisher für Sprachnachrichten.

## 0.13 · 9. Dezember 2026

### Repariert

- Die blaue Linie „Neue Nachrichten“ blieb im Chat stehen, auch wenn du längst alles gelesen hattest. Jetzt
  verschwindet sie, sobald du wieder in Rohrpost kommst und nichts Neues mehr da ist. Ist wieder etwas Neues
  gekommen, steht sie über dieser Nachricht.

## 0.12 · 9. Dezember 2026

### Anders

- Ist dein Handy im Internet, aber der Rohrpost-Server gerade nicht zu erreichen, steht oben jetzt „Rohrpost-Server
  gerade nicht erreichbar“ statt „Gerade kein Internet“. Dann liegt es nicht an deinem Handy. Schreiben kannst du
  trotzdem, es geht von selbst raus.

## 0.11 · 8. Dezember 2026

### Neu

- Unter „Über Rohrpost“ steht ganz unten die Datenschutzerklärung: kurz und ehrlich, was mit deinen Daten passiert.
- Dort kannst du dein Konto auch löschen. Der Server vergisst dann alles zu deinem Konto, und Rohrpost auf deinem
  Handy fängt von vorn an. Fotos und Videos in deiner Galerie bleiben.

## 0.10 · 8. Dezember 2026

### Neu

- Beim Videoanruf siehst du das Bild jetzt ganz: Nach ein paar Sekunden verschwinden die Knöpfe. Tipp aufs Bild,
  dann sind sie wieder da.

### Anders

- Zum Auflegen hältst du den roten Knopf kurz gedrückt, bis sich der Ring schließt. Eine leichte Berührung legt
  nicht mehr auf.
- Hast du dich stumm geschaltet, steht das jetzt groß im Bild, damit du es nicht übersiehst.

## 0.9 · 8. Dezember 2026

### Neu

- Emojis gibt es jetzt direkt in Rohrpost, egal welche Tastatur du hast: Tipp auf das lächelnde Gesicht links im
  Schreibfeld. Die zuletzt benutzten stehen ganz vorn.
- Schickst du nur ein, zwei oder drei Emojis ohne Text, erscheinen sie groß. Im Text bleiben sie so groß wie die
  Buchstaben.

## 0.8 · 8. Dezember 2026

### Neu

- Hast du neue Nachrichten, öffnet sich der Chat genau dort, wo sie anfangen. Eine blaue Linie „Neue Nachrichten“
  zeigt, ab wo du noch nicht gelesen hast.
- Zwischen den Tagen steht jetzt eine deutliche Linie mit dem Datum: „Heute“, „Gestern“ oder Wochentag und Datum,
  aus dem letzten Jahr auch mit Jahreszahl.

## 0.7 · 8. Dezember 2026

### Neu

- Du kannst auf Nachrichten mit einem Zeichen antworten, etwa einem Herz oder Daumen hoch. Halte dafür den Finger
  etwas länger auf die Nachricht und tipp auf ein Zeichen. Es steht dann klein unter der Nachricht. Noch einmal
  tippen nimmt es wieder weg.

## 0.6 · 8. Dezember 2026

### Neu

- Bei Sprachnachrichten siehst du jetzt, ob sie angehört wurden: Statt „gelesen“ steht dort „angehört“ mit einem
  blauen Mikrofon, sobald der andere sie abgespielt hat.
- Sprachnachrichten, die du noch nicht angehört hast, haben einen blauen Punkt neben der Länge.

## 0.5 · 8. Dezember 2026

### Anders

- Eine Sprachnachricht nimmt Rohrpost erst auf, wenn du „Sprechen“ drückst und den Daumen nach oben ziehst.
  Kommst du nur aus Versehen auf den Knopf, passiert nichts. Danach geht es wie gewohnt mit „Stopp“, Anhören und
  „Senden“.

## 0.4 · 8. Dezember 2026

### Neu

- Fotos und Videos aus Rohrpost liegen jetzt auch in der Galerie deines Handys, in den Ordnern „Rohrpost Bilder“
  und „Rohrpost Videos“. Das gilt für alles, was du schickst und bekommst. So kann auch deine Fotos-App sie
  sichern. Wer das nicht möchte, schaltet es unter „Über Rohrpost“ aus.

## 0.3 · 8. Dezember 2026

### Repariert

- Deine eigenen Nachrichten stehen wieder ganz rechts am Rand, ohne Lücke daneben. Das gilt für jede
  Schriftgröße.

## 0.2 · 8. Dezember 2026

### Neu

- Eine Anleitung mit allem, was Rohrpost kann, und diese Liste mit den Neuigkeiten. Du findest beides im Menü oben
  rechts unter „Anleitung und Neuigkeiten“ und unter „Über Rohrpost“.
- „Über Rohrpost“ zeigt oben groß, welche Version du hast.
- „Zustellung prüfen“ im Menü: Rohrpost schaut selbst nach, ob dein Handy Nachrichten sofort durchlässt
  (Benachrichtigungen, Akku, Hintergrund). Was fehlt, steht dort in Rot oder Gelb, mit einem Knopf, der genau
  die richtige Einstellung öffnet.
- „Schriftgröße“ im Menü: Klein, Mittel, Groß oder Sehr groß. Schrift, Knöpfe und Abstände wachsen zusammen.

### Repariert

- Nachrichten kamen manchmal erst an, wenn man Rohrpost geöffnet hat, weil die Anmeldung für Benachrichtigungen
  hängen blieb. Jetzt meldet sich Rohrpost richtig an, und unter „Über Rohrpost“ steht, was mit jeder Nachricht
  passiert ist.
- Sprachnachrichten verschwanden manchmal, ohne dass etwas rausging. Jetzt geht es so wie in anderen Messengern:
  auf „Sprechen“ tippen, sprechen, auf „Stopp“ tippen, anhören und erst dann „Senden“.

### Anders

- Auch wenn du nur mit einer Person schreibst, führt der Pfeil oben links im Chat jetzt immer zur Übersicht
  mit allen Chats.

## 0.1 · 7. Dezember 2026

Die erste Fassung.

### Neu

- Schreiben, Fotos, Sprachnachrichten und Dateien schicken, alles Ende-zu-Ende verschlüsselt.
- Anrufen und Videoanrufe zu zweit.
- Kontakte hinzufügen und Gruppen anlegen.
- Sicherung jeden Tag mit Notfallcode, damit auf einem neuen Handy alle Chats wieder da sind.
- Einladung per QR-Code oder als Link, wenn die Person nicht daneben steht.

### Repariert

- Beim allerersten Öffnen kam „Daten nicht öffnen“. Jetzt startet Rohrpost gleich richtig.
- Der Einladungslink war in Signal nicht antippbar. Jetzt ist er ein normaler blauer Link.
- Bei „Neues Foto machen“ ging nur die Kamera hinten. Jetzt gibt es „Umdrehen“ für die Kamera vorn.

### Anders

- Screenshots gehen jetzt. Gesperrt bleiben nur die Seiten mit dem Notfallcode und dem QR-Code einer Einladung.
