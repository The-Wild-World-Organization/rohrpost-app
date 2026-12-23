-- Rohrpost, Schema 4 (M7d). Benutzte Einrichtungscodes, nur als SHA-256: Jeder Code richtet genau einmal ein
-- Konto ein, das erste oder, mit dem Ersatzcode, das Konto des Eigentümers auf einem neuen Handy.

CREATE TABLE einrichtungscodes (
    code BINARY(32) NOT NULL PRIMARY KEY,
    benutzt BIGINT NOT NULL
) ENGINE=InnoDB;
