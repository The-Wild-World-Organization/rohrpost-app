-- Rohrpost, Schema 3 (M7c). Stand des Servers: leer, bis `server wiederhergestellt` nach dem Zurückspielen einer
-- Sicherung einen neuen setzt. Die Geräte sehen den Wechsel und laden ihre Prekeys neu hoch.

CREATE TABLE serverstand (
    nummer INT NOT NULL PRIMARY KEY,
    stand VARCHAR(64) NOT NULL,
    geaendert BIGINT NOT NULL
) ENGINE=InnoDB;

INSERT INTO serverstand (nummer, stand, geaendert) VALUES (1, '', 0);
