# Schnittstelle des Servers (Version 1)

Alle Wege unter `/v1`, nur über HTTPS (Cloudflare-Tunnel). Körper sind JSON in UTF-8, Bytes als Base64 mit Auffüllung. Unbekannte Felder lehnt der Server ab. Fehler kommen als `{"fehler":"<wort>"}` mit festen Wörtern: `anmelden` (401), `abgelehnt` (403), `unbekannt` (404), `ungueltig` (400), `identitaet` (409), `zu-gross` und `zu-viele` (413), `spaeter` (429), `server` (500).

## Anmeldung

Jedes Gerät erzeugt beim Einrichten 32 Zufallsbytes als Zugang und schickt sie einmal mit (`zugang`). Danach meldet es sich bei jeder Anfrage mit HTTP Basic an: Name `<konto>.<gerät>`, Kennwort der Zugang als Base64url ohne Auffüllung. Der Server speichert nur SHA-256 davon.

## Konto anlegen

`POST /v1/konten` mit `{"einladung": <32 Bytes>, "zugang": <32 Bytes>}`, für das allererste Konto stattdessen `{"einrichtungscode": "<Text>", "zugang": …}`. Antwort `{"konto": "<uuid>", "geraet": 1, "eingeladenVon": "<uuid>", "ersetzt": false}`. Danach `Geraet.einrichten` im Kern und Prekeys hochladen. Bis dahin sieht niemand das Gerät.

Seit M7d (Schema 4) nimmt `einrichtungscode` auch den Ersatzcode für ein neues Handy des Eigentümers (`ROHRPOST_ERSATZCODE_DATEI`, mindestens 32 Zeichen). Dann richtet der Server das Konto neu ein, das einladen darf, wie eine Einladung mit `ersetzt`: alle Geräte samt Postfächern und die Identität fallen weg, das neue Handy wird Gerät 1, Sicherung und gesicherte Anhänge bleiben. Die Antwort trägt `"ersetzt": true`, das Handy holt danach die Sicherung mit dem Notfallcode. Jeder Code (auch der Einrichtungscode) geht genau einmal, der Server merkt sich SHA-256 benutzter Codes (`einrichtungscodes`). Ohne Konto, ohne Datei oder mit einem benutzten Code: 403 `abgelehnt`.

`DELETE /v1/konto` (angemeldet, Paket „Store-reif“, Pflicht bei Google Play) löscht das eigene Konto samt Geräten, Prekeys, Postfächern, Push-Kennungen, Zugangsschlüssel, Einladungen und Kopplungen, die es nennen, und Sicherung samt gesicherten Anhängen. 204. Verschickte Anhänge tragen kein Konto und laufen wie immer nach 30 Tagen ab. Das Konto, das einladen darf, bleibt: 403 `eigentuemer`. Danach löscht die App alle ihre Daten (`clearApplicationUserData`). Ohne App löscht der Betreiber mit `server konto-loeschen <kennung>` (`docs/BETRIEB.md`).

`POST /v1/einladungen` (angemeldet, nur das erste Konto) mit `{}` oder `{"ersetzt": "<uuid>"}`. Antwort `{"einladung": <32 Bytes>, "gueltigBis": <ms>}`. Die App zeigt Serveradresse, Einladung, das eigene Konto, den eigenen Namen und (seit dem Paket „Schlüssel prüfen“) den eigenen Identitätsschlüssel und einen Beleg, den der Server nie sieht, als QR-Code (`Einladungscode` im Kern).

## Prekeys

- `PUT /v1/prekeys` mit `{"paket": Prekeypaket.zuBytes()}`, Antwort 204. Erstes Hochladen braucht signierten Prekey und letzten Ausweg. Höchstens 200 einmalige Prekeys je Art liegen bereit.
- `GET /v1/prekeys`: eigener Vorrat `{"einmal": n, "kyber": n, "stand": "…", "wechsel": "…"}`. `stand` ist leer, bis der Server aus einer Sicherung zurückgespielt wurde (seit M7c, `server wiederhergestellt` oder vom Dienst selbst bemerkt). Ändert er sich, lädt das Gerät alle seine Prekeys neu hoch. `wechsel` ist leer, bis zum ersten Mal ein Postfach verloren ging: weil ein neues Handy ein altes abgelöst hat (sobald es seine Schlüssel hochgeladen hat) oder weil der Server aus einer Sicherung zurückgespielt wurde. Er ändert sich dann jedes Mal. Der Server weiß nicht, von wem die verlorenen Nachrichten kamen, und weckt deshalb alle Geräte mit einem Push, der nur `w` trägt. Jedes Handy schickt daraufhin noch einmal, was in den letzten 30 Tagen niemand bestätigt hat. Doppeltes erkennt der Empfänger an der Kennung.
- `GET /v1/prekeys/<konto>/<gerät>`: `{"buendel": Schluesselbuendel.zuBytes()}`, verbraucht je einen einmaligen EC- und Kyber-Prekey. 404, solange das Gerät keine Schlüssel hat.
- `GET /v1/konten/<konto>/geraete`: `{"geraete": [{"geraet": 1, "registrierung": 1234, "bereit": true}]}`, nur Geräte mit Schlüsseln.

## Sealed Sender (seit M5d)

`GET /v1/zertifikat` (angemeldet): `{"zertifikat": <SenderCertificate>, "wurzel": <öffentlicher Schlüssel>, "gueltigBis": <ms>}`. Das Absenderzertifikat nennt Konto, Gerät und Identitätsschlüssel des Kontos und gilt einen Tag, die App erneuert es ab der Hälfte. 404, solange der Server keine Zertifikatsdatei hat oder das Konto noch keine Schlüssel. Die App merkt sich die Wurzel und prüft damit Zertifikate in versiegelten Nachrichten (libsignal).

Versiegelt senden (Art 3, `SealedSessionCipher` aus libsignal): derselbe Weg wie unten, aber **ohne** Anmeldung, dafür mit der Kopfzeile `Zustellausweis: <Base64>`: seit M8a der Zugangsschlüssel des Empfängerkontos, solange es keinen abgelegt hat, sein Identitätsschlüssel. Passt er nicht, 401 `anmelden`, dann schickt die App offen. Ohne Anmeldung sind nur Umschläge der Art 3 erlaubt, angemeldet nie, sonst 400. Der Server speichert versiegelte Nachrichten ohne Absender und geht an alle Geräte des Kontos. An eigene Geräte schickt die App immer offen.

Zugangsschlüssel (seit M8a, Schema 5): `PUT /v1/zugangsschluessel` (angemeldet) mit `{"schluessel": <16 Bytes>}`, Antwort 204, sonst 400 `ungueltig`. Die App leitet ihn mit libsignal aus ihrem Profilschlüssel ab (`ProfileKey.deriveAccessKey`, wie bei Signal), den nur ihre Kontakte kennen. Danach nimmt der Server als Zustellausweis nur noch ihn, verglichen in konstanter Zeit. Ein neu eingerichtetes Konto (Einladung mit `ersetzt`, Ersatzcode) verliert ihn mit der Identität.

## Anrufe (seit M9a)

`GET /v1/turn` (angemeldet): Zugang zum Vermittlungsknoten Cloudflare Realtime TURN (AGENTS.md, Regel 6), den der Server für jede Anfrage bei Cloudflare frisch holt (`POST https://rtc.live.cloudflare.com/v1/turn/keys/<Schlüssel>/credentials/generate-ice-servers`, gültig 8 Stunden). Antwort `{"server": [{"urls": ["stun:…"]}, {"urls": ["turn:…?transport=udp", "turns:…:443?transport=tcp"], "benutzer": "…", "kennwort": "…"}], "gueltigBis": <ms>}`, nur Adressen mit `stun:`, `turn:` und `turns:`, TURN nur mit Zugangsdaten. 404 `unbekannt` ohne TURN-Datei (`ROHRPOST_TURN_DATEI`), 429 `spaeter` nach 30 Abrufen eines Geräts in der Stunde, 503 `spaeter`, wenn Cloudflare nicht antwortet. Die App holt ihn je Anruf und merkt ihn sich, solange er noch mindestens 6 Stunden gilt.

Die Anrufsignale selbst (Angebot, Antwort, ICE, Auflegen, Besetzt von RingRTC) sind für den Server gewöhnliche Nachrichten: versiegelt, nur das Angebot `dringend`, Inhaltsart 9 im Kern. Er sieht keinen Anruf.

## Nachrichten

`PUT /v1/nachrichten/<konto>` mit `{"umschlaege": [{"geraet": n, "registrierung": Umschlag.zielRegistrierung, "art": Umschlagart.zahl, "daten": Umschlag.daten}], "dringend": bool}`. `dringend` (fehlt es, gilt `true`) sagt, ob der Push mit hoher Priorität weckt: nur für Text und Anhänge an andere, nicht für Bestätigungen, Vorstellungen und Kopien an eigene Geräte (wie `urgent` bei Signal, seit M5c). Genau ein Umschlag für jedes Gerät des Kontos mit Schlüsseln, beim eigenen Konto ohne das sendende Gerät.

- 200 `{"kennungen": [...]}`: angenommen
- 409 `{"fehlend": [...], "ueberzaehlig": [...]}`: für fehlende Bündel holen, für überzählige `sitzungVerwerfen`, neu senden
- 410 `{"veraltet": [...]}`: Gerät neu eingerichtet, `sitzungVerwerfen`, neu senden
- 404: Konto unbekannt

Abholen: `GET /v1/nachrichten` liefert `{"nachrichten": [{"kennung", "absender", "absenderGeraet", "art", "daten", "eingang"}], "mehr": bool, "wechsel": "…"}` (höchstens 100, `wechsel` wie bei `GET /v1/prekeys`). Bei versiegelten Nachrichten (Art 3) fehlen `absender` und `absenderGeraet`. Nach dem Entschlüsseln `DELETE /v1/nachrichten/<kennung>` (204, auch wenn schon weg). Erst die Quittung löscht.

## Websocket

`GET /v1/verbindung` mit derselben Anmeldung in der Kopfzeile, solange die App offen ist. Der Server schickt Textrahmen `{"art":"nachricht","nachricht":{…}}` für alles im Postfach und danach `{"art":"leer"}`. Das Gerät antwortet je Nachricht mit `{"art":"quittung","kennung":n}`. Anderes schließt die Verbindung. Ping alle 20 Sekunden. Eine neue Verbindung desselben Geräts schließt die alte.

## Push

`PUT /v1/push` mit `{"token": "<FID>"}`, `DELETE /v1/push` entfernt es. Seit M5c ist das die Firebase Installation ID, auf die FCM von Registrierungstokens umstellt (firebase-messaging 26), der Server schickt an `fid`. Ein Push ist eine reine Datennachricht, mit hoher Priorität nur, wenn der Absender die Nachricht `dringend` nennt, sonst mit normaler. Android stuft Apps zurück, die auf Pushs mit hoher Priorität keine Benachrichtigung zeigen:

- kurz: `k` Kennung, `a` Absenderkonto, `g` Absendergerät, `t` Art, `d` Chiffretext (Base64), `z` Eingang. Die App entschlüsselt daraus direkt und quittiert per `DELETE`. Versiegelt (`t` 3) fehlen `a` und `g`.
- lang oder nur Weckruf: nur `k`, die App holt mit `GET /v1/nachrichten` ab.

Die App erkennt Doppeltes (Websocket und Push) an `k`.

## Mitmachen (Paket „Mitmachen“, Schema 6)

Wer die App neu hat und keinen Code, bittet aus der App um Aufnahme, das Handy des Eigentümers gibt frei. Format und Verschlüsselung im Kern (`Mitmachen.kt`, HPKE aus libsignal), der Server sieht weder Name noch E-Mail.

1. Eigentümer: `PUT /v1/anfragen/schluessel` (angemeldet, nur das Konto, das einladen darf, sonst 403 `abgelehnt`) mit `{"schluessel": <33 Bytes>}`, 204. Die App ruft das bei jedem Start.
2. Neues Handy: `GET /v1/anfragen/schluessel` ohne Anmeldung, Antwort `{"schluessel": …}`, ohne abgelegten Schlüssel 404 `unbekannt`. Dann `POST /v1/anfragen` mit `{"kennung": <32 Zufallsbytes>, "anfrage": <bis 2 KiB Chiffretext>}`, Antwort `{"gueltigBis": <ms>}` (7 Tage). Höchstens 20 offene und 10 neue je Stunde, sonst 429 `spaeter`. Der Server weckt alle Geräte des Eigentümers mit einem Push, der nur `m` trägt.
3. Eigentümer: `GET /v1/anfragen` (angemeldet, nur der Eigentümer) liefert `{"anfragen": [{"nummer", "anfrage", "angelegt"}]}`. Freigeben: `PUT /v1/anfragen/<nummer>` mit `{"antwort": …}` (Einladung, verschlüsselt für das neue Handy), 204, danach gilt die Anfrage noch 48 Stunden. Ablehnen: `DELETE /v1/anfragen/<nummer>`, 204. Schon beantwortet, abgelehnt oder abgelaufen: 404 `unbekannt`.
4. Neues Handy: `GET /v1/anfragen/abholen/<kennung als Base64url>?warten=ja` wartet bis 25 Sekunden, 204 heißt weiter warten, 404 abgelehnt oder abgelaufen. Die Antwort `{"antwort": …}` bleibt bis zum Ablauf abholbar (eine unterwegs verlorene Antwort ist keine Ablehnung), dann richtet sich das Handy mit der Einladung ein wie nach einem Link (`POST /v1/konten`).

Der Server speichert die Kennung nur als SHA-256. Ältere Apps holen auf den Push `m` nur ihr Postfach ab.

Mitmach-Wort (seit 0.47, Schema 7, Befund vom 14.12.2026: Googles Prüfroboter schickte Anfragen): Der Eigentümer legt mit `PUT /v1/anfragen/wort` und `{"pruefwert": <32 Bytes>}` (angemeldet, nur das Konto, das einladen darf, sonst 403 `abgelehnt`) einen Prüfwert ab, `DELETE /v1/anfragen/wort` nimmt ihn weg, beides 204. Den Prüfwert bildet der Kern (`Mitmachen.wortPruefwert`, SHA-256, Testvektor), das Wort selbst sieht der Server nie. Ist einer gesetzt, braucht `POST /v1/anfragen` das Feld `"wort": <32 Bytes>` mit genau diesem Wert, sonst 403 `wort` (auch Apps bis 0.46 ohne das Feld). Nach drei falschen in einer Stunde nimmt der Server von dieser Adresse (`CF-Connecting-IP` vom Tunnel, nur geglaubt, wenn die Anfrage von der eigenen Maschine kommt und der Kopf eine echte IP-Adresse ist) eine Stunde lang nichts an: 429 `spaeter`. Dazu ein Gesamtdeckel: 30 falsche Wörter in einer Stunde von allen Adressen zusammen sperren `POST /v1/anfragen` für den Rest der Stunde (gefälschte Adressen oder eine volle Liste helfen beim Raten nicht; Preis: Wer 30 falsche Wörter schickt, hält für den Rest der Stunde auch Echte vom Mitmachen ab, Einladungen aus der App des Eigentümers gehen weiter). Die Adressen stehen nur im Arbeitsspeicher (`Mitmachsperre`), nie in Logs oder der Datenbank. Ohne gesetzten Prüfwert geht alles wie vorher.

## Konto zurückholen per Link (Schema 10)

Jemand hat ein neues Handy und ist nicht in der Nähe des Eigentümers (Wahl des Eigentümers vom 27.12.2026). Der Link allein öffnet nichts, erst die Freigabe nach dem Vergleich einer Zahl am Telefon. Format und Verschlüsselung im Kern (`Rueckholen.kt`, HPKE aus libsignal wie beim Mitmachen). Der Server sieht vom Link nur einen Prüfwert (`Rueckholen.linkPruefwert`, davon speichert er SHA-256) und erfährt das Konto erst mit der Freigabe.

1. Eigentümer: `POST /v1/rueckholungen` (angemeldet, nur Gerät 1 des Kontos, das einladen darf, sonst 403 `abgelehnt`) mit `{"link": <32 Bytes>}`, Antwort `{"nummer", "gueltigBis"}` (1 Stunde). Höchstens 20 offene, sonst 429 `spaeter`. Zurückziehen: `DELETE /v1/rueckholungen/<nummer>`, 204, 404 `unbekannt`, wenn es ihn nicht (mehr) gibt.
2. Neues Handy, ohne Anmeldung: `POST /v1/rueckholungen/einloesen` mit `{"link", "kennung": <32 Zufallsbytes>, "anfrage": <bis 2 KiB Chiffretext>}`, Antwort `{"gueltigBis"}` (ab jetzt 24 Stunden). Genau einmal: Danach, abgelaufen, zurückgezogen oder unbekannt 404 `unbekannt`. Nur dieselbe Kennung darf es wiederholen, falls die Antwort verloren ging. 429 `spaeter` ab dem elften Versuch einer Netzadresse in 10 Minuten (`Kopplungsbremse` wie beim Koppeln, eigene Zählung, nur im Arbeitsspeicher). Der Server weckt den Eigentümer mit demselben Push `m` wie beim Mitmachen.
3. Eigentümer: `GET /v1/rueckholungen` liefert `{"anfragen": [{"nummer", "anfrage", "angelegt"}]}`, nur geöffnete Links. Freigeben: `PUT /v1/rueckholungen/<nummer>` mit `{"antwort": …, "einladung": <32 Bytes>}` (eine Einladung mit `ersetzt`, verschlüsselt für das neue Handy, dazu ihr Code, den der Server selbst ausgegeben hat und nur als SHA-256 behält), 204, danach so lange abholbar, wie die Einladung gilt (48 Stunden). Schon freigegeben: 409 `zu-spaet` (ging die Antwort verloren, ist das für die App ein Erfolg), nicht mehr offen oder Einladung unbekannt: 404 `unbekannt`. Ablehnen: `DELETE` wie oben. Es nimmt auch eine Freigabe samt Einladung zurück, solange das neue Handy sie nicht eingelöst hat, danach 409 `zu-spaet`.
4. Neues Handy: `GET /v1/rueckholungen/abholen/<kennung als Base64url>?warten=ja` wie beim Mitmachen (204 weiter warten, 404 abgelehnt oder abgelaufen, sonst `{"antwort"}`). Dann `POST /v1/konten` mit der Einladung: Erst damit fallen die alten Geräte des Kontos weg, nicht schon mit der Freigabe. Geht die Antwort verloren, darf das Handy es mit demselben `zugang` wiederholen (nur bei Einladungen aus einer Rückholung) und bekommt dieselbe Antwort.

Löst ein Handy eine Einladung mit `ersetzt` ein, egal ob per Link oder QR-Code, verfallen alle anderen für dasselbe Konto samt ihren Freigaben. Sonst nähme ein früher freigegebenes Handy das Konto später wieder weg.

## Neuigkeiten (Patchnotes-Feed, 0.48, Schema 8)

Öffentliche Patchnotes der Projekte, die der Server nur durchreicht (Ausnahme zu Regel 2, nie Nachrichteninhalt). Die App holt sie nur, wenn der Nutzer „Neuigkeiten“ einschaltet.

- `POST /v1/feed` (ohne Konto): `Authorization: Bearer <Token des Projekts>` (32 bis 200 Zeichen), Körper höchstens 64 KiB: `{"projekt","version","titel","zeit","neu":[],"besser":[],"behoben":[]}`. `zeit` ISO-8601 in UTC (`2026-12-14T09:12:00Z`), `titel` bis 200 Zeichen, je Gruppe bis 20 Punkte à 600 Zeichen, mindestens ein Punkt, `version` wie `0.48` oder `2.3.1` (bis 40 Zeichen). `projekt` muss zum Token passen (ohne Beachtung der Groß-/Kleinschreibung, gespeichert wird der Name aus der Feed-Datei), sonst 403 `abgelehnt`. Unbekanntes oder fehlendes Token 401 `anmelden`, ungültige Meldung 400 `ungueltig`, ohne Feed-Datei 404 `unbekannt`. Dieselbe Fassung noch einmal ersetzt die alte (atomar, sie behält ihre Nummer). Sind Titel und Punkte unverändert, bleiben auch `zeit` und damit der Platz in der Liste, sonst gilt die neue `zeit`. Erfolg 204. Es bleiben die neuesten 500 nach `zeit`.
- `GET /v1/feed?vor=<nummer>&limit=<1..100>&projekt=<A,B>` (angemeldet): `{"eintraege":[{"nummer","projekt","version","titel","zeit","neu","besser","behoben"}],"projekte":[…]}`, neueste zuerst nach `zeit` (bei gleicher Zeit nach Nummer, nicht nach Eingang, so stehen nachgetragene ältere Fassungen unten), `vor` blättert ab dem Eintrag mit dieser Nummer abwärts (ohne ihn), `projekte` listet alle Projekte mit Einträgen für das Dropdown. Standard 50 Einträge.
- Token liegen nur als SHA-256 in `ROHRPOST_FEED_DATEI` (je Zeile `<SHA-256 des Tokens in Hex, 64 Zeichen> <Projektname>`, `#` Kommentar), erzeugt und gesetzt vom Betrieb. Der Hash wird aus dem Token als UTF-8-Text gebildet (`printf %s "$TOKEN" | sha256sum`).

## Geräte koppeln

1. Neues Gerät: `POST /v1/kopplungen` mit `{"zugang": <32 Bytes>}`, Antwort `{"kennung": <32 Bytes>, "gueltigBis": <ms>}` (10 Minuten). 429 `spaeter` ab der elften neuen Kopplung einer Netzadresse in 10 Minuten (`Kopplungsbremse`: IPv6 je /64, Adresse wie beim Mitmach-Wort aus `CF-Connecting-IP`, nur im Arbeitsspeicher) oder bei 200 offenen für alle zusammen. Es zeigt `Kopplungsanfrage.qrInhalt()` und die Kennung als QR-Code.
2. Vorhandenes Gerät: `kopplungBeantworten(qr)`, dann `PUT /v1/kopplungen/<kennung als Base64url>` mit `{"antwort": …}`. Antwort `{"geraet": n}`.
3. Neues Gerät: `GET /v1/kopplungen/<kennung>?warten=ja` wartet bis 25 Sekunden, 204 heißt weiter warten. Höchstens zwei wartende Abfragen je Kennung und 16 insgesamt fragen wiederholt die Datenbank (`Wartebremse`, ebenso bei `/v1/anfragen/abholen`), weitere antworten erst am Ende der Wartezeit nach einer einzigen weiteren Prüfung. Antwort `{"konto", "geraet", "antwort"}` genau einmal, dann `Geraet.gekoppelt` und Prekeys hochladen.

`GET /v1/geraete` listet die eigenen Geräte, seit dem Paket „PCs abmelden“ mit `angelegt` (ms, nur hier, nie bei `GET /v1/konten/<konto>/geraete`), `DELETE /v1/geraete/<n>` entfernt eins samt Postfach: das Handy (Gerät 1) jedes gekoppelte, ein PC nur sich selbst, das Handy nie jemand, sonst 403 `abgelehnt`. Gekoppelte Geräte bekommen Nummern ab 2.

**Nur für das Handy** (Gerät 1, seit dem Paket „Abgemeldeter PC löscht sich“, sonst 403 `abgelehnt`): `DELETE /v1/konto`, `POST /v1/einladungen`, `PUT /v1/kopplungen/<kennung>`, die Verwaltung unter `/v1/anfragen` und alles unter `/v1/sicherung`. Wer an einem gekoppelten PC sitzt, soll nicht das ganze Konto in der Hand haben.

## PC abmelden mit Löschauftrag (Schema 9)

- `POST /v1/geraete/<n>/abmelden` (nur das Handy, `n` ab 2) mit einem Umschlag wie beim Senden, `{"geraet": n, "registrierung", "art": 1 oder 2, "daten"}` (höchstens 8 KiB): trägt das Gerät aus und hebt den Umschlag auf, beides oder nichts. 204, 404 `unbekannt`, 410 `{"veraltet":[n]}` bei anderer Registrierung (dann ist nichts geschehen).
- `GET /v1/abmeldung` mit dem Zugang des ausgetragenen Geräts: `{"art","daten"}`, ohne Auftrag 401 `anmelden`. `DELETE /v1/abmeldung` bestätigt und löscht ihn, 204.
- Der Server hält ihn in `abmeldungen` unter dem Prüfwert des alten Zugangs, höchstens ein Jahr und je Konto die neuesten 20. Mit dem Konto fällt er weg.
- Ein 401 allein heißt nie „löschen“: Es kommt auch, wenn der Server aus einer Sicherung zurückgespielt wurde. Es zählt nur der Umschlag, den das Handy Ende zu Ende verschlüsselt hat.

## Anhänge

`POST /v1/anhaenge` mit dem verschlüsselten Anhang als Körper (bis 100 MB), Antwort `{"kennung": "<uuid>"}`. `GET /v1/anhaenge/<uuid>` lädt ihn (angemeldet). Nach 30 Tagen löscht der Server ihn.

Größere Anhänge (seit „Große Videos“, bis 1 GB, verschlüsselt höchstens 1,2 GB) gehen in Teilen, weil Cloudflare höchstens 100 MB je Anfrage nimmt; der Weg oben bleibt für ältere Apps und kleine Anhänge:

- `POST /v1/anhaenge/teile` (leerer Körper) legt es an, Antwort `{"kennung": "<uuid>"}`, die spätere Kennung des Anhangs.
- `PUT /v1/anhaenge/teile/<kennung>/<n>` mit Teil `n` (ab 0) als Körper, höchstens 64 MiB, höchstens 40 Teile. Ein erneut gesendeter Teil ersetzt den alten. 204.
- `POST /v1/anhaenge/teile/<kennung>/fertig/<anzahl>` fügt Teil 0 bis anzahl − 1 zusammen und legt den Anhang an, Antwort `{"kennung": …}`. Fehlt ein Teil: 400, die Teile bleiben. Ein wiederholtes `fertig` liefert dieselbe Kennung. Danach lädt `GET /v1/anhaenge/<uuid>` wie gewohnt.

Angefangene Teile ohne `fertig` löscht das stündliche Aufräumen nach 24 Stunden. Je Konto höchstens 3 angefangene Uploads zugleich, alle Teile eines Uploads zusammen höchstens 1,2 GB. Alle Anhänge auf dem Server zusammen höchstens 30 GB (Entscheidung des Eigentümers vom 15.12.2026): darüber antwortet `POST /v1/anhaenge` und `POST /v1/anhaenge/teile` mit 507 `voll`. Gesicherte Anhänge (`/v1/sicherung/anhaenge`) bleiben bei 100 MB je Anhang, größere kommen nicht in die Sicherung.

## Sicherung (seit M7)

`PUT /v1/sicherung` legt die verschlüsselte Sicherung des eigenen Kontos ab (angemeldet, Körper bis 80 MiB, Antwort 204), sie ersetzt die vorige erst, wenn sie ganz angekommen ist. `GET /v1/sicherung` liefert sie (angemeldet, nur die des eigenen Kontos), ohne Sicherung 404 `unbekannt`. Format im Kern (`Sicherung.kt`), der Server sieht nur Chiffretext und die Größe. Die Datei liegt unter `<ROHRPOST_ANHAENGE>/sicherungen/<konto>` und bleibt auch nach einer Ersatzeinladung (`ersetzt`), damit das neue Handy sie holen kann.

## Gesicherte Anhänge (seit M7c)

Alles angemeldet und nur für das eigene Konto. `<sha256>` ist die Prüfsumme aus der Nachricht (SHA-256 über den ganzen verschlüsselten Anhang) als 64 Hexzeichen in Kleinbuchstaben.

- `GET /v1/sicherung/anhaenge`: `{"anhaenge": ["<sha256>", …], "belegt": n, "erlaubt": n}` (Bytes).
- `PUT /v1/sicherung/anhaenge/<sha256>` mit dem verschlüsselten Anhang als Körper (bis 100 MB), Antwort 204, auch wenn er schon da ist. Passt der Inhalt nicht zur Prüfsumme: 400 `ungueltig`. Mehr als 20 GiB je Konto: 507 `voll`.
- `GET /v1/sicherung/anhaenge/<sha256>`: der Anhang, sonst 404 `unbekannt`.
- `DELETE /v1/sicherung/anhaenge/<sha256>`: 204, auch wenn er nicht da war.

Die Dateien liegen unter `<ROHRPOST_ANHAENGE>/sicherungen/<konto>.anhaenge/` und bleiben über eine Ersatzeinladung. Der Server sieht nur Chiffretext, Größe und dass es derselbe Chiffretext ist wie ein früher hochgeladener Anhang.

## Antippbare Links (Paket „Einladung als Link“)

Außerhalb von `/v1`, ohne Anmeldung, nur feste Inhalte:

- `GET /einladung`, `GET /kontakt`: eine feste Seite für die Links `<server>/einladung#…` und `<server>/kontakt#…`, dazu `GET /link.js` und `GET /link.css`. Der Code hinter `#` kommt nie beim Server an. CSP `default-src 'none'; script-src 'self'; style-src 'self'; font-src 'self'`, `Referrer-Policy: no-referrer`.
- `GET /hilfe`: feste Startseite der Anleitung mit allen Themen als Kacheln, `GET /hilfe/<thema>` je Thema (`web/hilfe/seiten.txt`, sonst 404), „Was ist neu“ aus `CHANGELOG.md` unter `/hilfe/neu`, ohne Skript, gleiche Kopfzeilen, dazu `GET /hilfe.css` und `GET /nunito.ttf` (Schrift der App, SIL OFL 1.1).
- `GET /datenschutz`, `GET /konto-loeschen` (Paket „Store-reif“), `GET /regeln` (Microsoft Store): Datenschutzerklärung, wie man das Konto löscht, Regeln für Inhalte und wie man etwas meldet, im Design der Infoseite, ohne Skript, gleiche Kopfzeilen. Wer den Server betreibt, kommt aus `ROHRPOST_BETREIBER_DATEI` (nicht im Repo), jede Zeile maskiert. Beide Adressen stehen in der Play Console (Datenschutzerklärung, Kontolöschung).
- `GET /`: 302 auf `/hilfe` (seit 08.12.2026), auf dem Port für `/health` weiter 404.
- `GET /.well-known/assetlinks.json`: Digital Asset Links für den App Link (Paket `de.m3n5ch.rohrpost`, SHA-256 des App-Signaturzertifikats aus Play), ohne Fingerabdruck 404. Android fragt das beim Installieren selbst ab, ohne Weiterleitung.
