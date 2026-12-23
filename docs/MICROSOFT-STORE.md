# Rohrpost für den PC im Microsoft Store

## Bauen und ausprobieren

`.\tools\paket.ps1 -Store` legt wie beim MSI alles Beizulegende ab, baut `:desktop:msixOrdner` und packt
`desktop\build\msix\Rohrpost-<Fassung>.msix`. Nötig sind das Windows SDK ab 10.0.26100 und
`cargo` samt Bauwerkzeugen von `ringrtc-jvm`, darunter Python 3 (`py.exe`; fehlt der Name `python3`, hilft sich das Skript): Für den Store baut das Skript die DLL aus dem festgehaltenen Stand. Die Datei ist unsigniert und so
für den Upload gedacht. Zum Ausprobieren ohne Signatur (Entwicklermodus von Windows):
`Add-AppxPackage -Register desktop\build\msix\inhalt\AppxManifest.xml`.

`desktop\msix\identitaet.properties` (nicht im Repo) trägt die Werte aus dem Partner Center, Seite „Product identity“.
Fehlt die Datei, entsteht ein Testpaket „Rohrpost Test“, das neben der Store-Fassung liegen kann:

| Zeile | Wert im Partner Center |
|---|---|
| `name=` | Package/Identity/Name |
| `herausgeber=` | Package/Identity/Publisher (`CN=…`) |
| `herausgeberName=` | Package/Properties/PublisherDisplayName |
| `titel=` | der reservierte Name der App |

Fassung: `1.<mittlere Zahl von VERSION>.0.0`, der vierte Teil gehört dem Store.

## Was im Paket anders ist

- **Datenordner** `%LOCALAPPDATA%\Packages\<Paketfamilie>\LocalState` statt `%APPDATA%\Rohrpost`. Windows
  [lenkt neue Dateien unter AppData im Paket um](https://learn.microsoft.com/en-us/windows/msix/desktop/desktop-to-uwp-behind-the-scenes),
  vorhandene würde es dagegen direkt ändern. MSI- und Store-Fassung würden sich so eine Ablage teilen und die
  Schlüsselstände verderben. Folge: Der PC wird in der Store-Fassung neu gekoppelt, und Deinstallieren löscht alle Daten
  auf dem PC (die Galerie-Ordner bleiben).
- **Paketfamilie** rechnet `msixOrdner` aus Name und Herausgeber und trägt sie als `rohrpost.paketfamilie` in die `.cfg`
  der Startdateien ein (`Storepaket.kt`).
- **Autostart** über `windows.startupTask`, ab dem ersten Start an, abschaltbar in den Windows-Einstellungen (Menü im
  Infobereich „Autostart einstellen …“). Er startet `RohrpostHintergrund.exe`, dasselbe Programm mit `--hintergrund` in
  der eigenen `.cfg`. Ein Eintrag in der Registry wirkt im Paket nicht.
- **Updates** kommen über den Store. Weil Rohrpost im Infobereich weiterläuft, wartet ein Update bis zum nächsten Start
  (`uap17:UpdateWhileInUse`, ab Windows 11 24H2). Auf älteren Fassungen entscheidet Windows, wann es Rohrpost schließt.
- **Fähigkeiten**: `runFullTrust`, `microphone`, `webcam`. `StorepaketTest` lässt keine weitere zu.
