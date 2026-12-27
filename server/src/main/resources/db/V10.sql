-- Rohrpost, Schema 10 (Konto zurückholen per Link). Das Handy des Eigentümers hinterlegt zu einem verschickten Link nur einen
-- Prüfwert. Öffnet das neue Handy den Link, liegt hier seine Anfrage als Chiffretext, bis der Eigentümer freigibt oder ablehnt.
-- Um welches Konto es geht, erfährt der Server erst mit der Freigabe (Einladung mit `ersetzt`). `einladung` ist deren
-- Prüfwert wie in `einladungen`: Steht sie dort noch, ist die Freigabe nicht eingelöst und lässt sich zurücknehmen.

CREATE TABLE rueckholungen (
    nummer BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    link BINARY(32) NOT NULL UNIQUE,
    angelegt BIGINT NOT NULL,
    gueltig_bis BIGINT NOT NULL,
    kennung BINARY(32) NULL UNIQUE,
    daten VARBINARY(4096) NULL,
    eingang BIGINT NULL,
    antwort VARBINARY(8192) NULL,
    einladung BINARY(32) NULL UNIQUE
) ENGINE=InnoDB;
