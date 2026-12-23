-- Rohrpost, Schema 9 (Löschauftrag für einen abgemeldeten PC). Meldet das Handy einen PC ab, hebt der Server dessen
-- Ende-zu-Ende verschlüsselten Löschauftrag auf, bis der PC ihn holt, höchstens ein Jahr. Das Gerät selbst ist dann
-- schon ausgetragen, deshalb hängt die Zeile am Prüfwert seines Zugangs und nicht an `geraete`.

CREATE TABLE abmeldungen (
    zugang BINARY(32) NOT NULL PRIMARY KEY,
    konto CHAR(36) NOT NULL,
    geraet INT NOT NULL,
    art TINYINT NOT NULL,
    daten VARBINARY(8192) NOT NULL,
    angelegt BIGINT NOT NULL,
    CONSTRAINT abmeldungen_konto FOREIGN KEY (konto) REFERENCES konten (kennung) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE INDEX abmeldungen_angelegt ON abmeldungen (angelegt);
