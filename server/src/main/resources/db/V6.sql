-- Rohrpost, Schema 6 (Paket „Mitmachen“). Wer die App neu hat, bittet aus der App um Aufnahme, das Handy des Eigentümers gibt
-- frei. Der Server hält nur den öffentlichen Schlüssel des Eigentümers für Anfragen und die Anfragen als
-- Chiffretext (Name und E-Mail nur für das Handy des Eigentümers lesbar) bis zur Ablehnung oder zum Ablauf.

ALTER TABLE konten ADD COLUMN anfrageschluessel VARBINARY(33) NULL;

CREATE TABLE anfragen (
    nummer BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kennung BINARY(32) NOT NULL UNIQUE,
    daten VARBINARY(4096) NOT NULL,
    angelegt BIGINT NOT NULL,
    gueltig_bis BIGINT NOT NULL,
    antwort VARBINARY(8192) NULL
) ENGINE=InnoDB;
