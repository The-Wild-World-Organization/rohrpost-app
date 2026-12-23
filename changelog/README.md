# Neuigkeiten-Schnipsel

Ein PR fasst `VERSION` und `CHANGELOG.md` nicht an. Stattdessen legt er hier eine Datei `<kurzer-name>.md` ab, in
einfachen Worten für Mia, mit denselben Überschriften wie im CHANGELOG:

```
### Neu

- Was man jetzt kann, in einem Satz für Mia.

### Repariert

- Was vorher nicht ging.
```

Erlaubt sind `### Neu`, `### Repariert`, `### Anders` (jede höchstens einmal je Datei) und Zeilen mit `- `
(Fortsetzungszeilen mit zwei Leerzeichen eingerückt). Nach dem Merge auf `main` zählt der Workflow „Version“
(`tools/version.sh`) die mittlere Zahl in `VERSION` um eins hoch, setzt über alle Schnipsel einen Abschnitt
`## <Version> · <Datum>` ganz oben in `CHANGELOG.md` und löscht die Schnipsel. Gibt es keinen Schnipsel, bleibt die
Version, wie sie ist. `tools/version.sh --pruefen` prüft die Form (läuft in `tools/check.sh` und der CI).
