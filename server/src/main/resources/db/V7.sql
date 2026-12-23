-- Rohrpost, Schema 7 (Mitmach-Wort, 0.47). Googles Prüfroboter schickte über „Ich möchte mitmachen“ Anfragen an
-- das Handy des Eigentümers. Seitdem kann das Konto, das einlädt, ein Mitmach-Wort festlegen. Der Server hält davon nur den
-- Prüfwert (SHA-256, im Kern gebildet) und nimmt eine Anfrage nur mit passendem Prüfwert an.

ALTER TABLE konten ADD COLUMN mitmachwort VARBINARY(32) NULL;
