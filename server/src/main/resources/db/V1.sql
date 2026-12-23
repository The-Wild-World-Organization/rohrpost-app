-- Rohrpost, Schema 1 (M3). Der Server hält nur, was zum Zustellen nötig ist: Konten, Geräte, öffentliche
-- Prekeys, verschlüsselte Nachrichten bis zur Quittung, Einladungen, Kopplungen und Verweise auf
-- verschlüsselte Anhänge. Keine Namen, keine Telefonnummern, kein Klartext. Zeiten in Millisekunden seit 1970.
-- Jede Anweisung endet mit einem Semikolon am Zeilenende (Migration.kt teilt dort).

CREATE TABLE konten (
    kennung CHAR(36) NOT NULL PRIMARY KEY,
    identitaet VARBINARY(64) NULL,
    einladen BOOLEAN NOT NULL,
    angelegt BIGINT NOT NULL
) ENGINE=InnoDB;

CREATE TABLE geraete (
    konto CHAR(36) NOT NULL,
    nummer INT NOT NULL,
    zugang BINARY(32) NOT NULL,
    registrierung INT NULL,
    push VARCHAR(4096) NULL,
    angelegt BIGINT NOT NULL,
    PRIMARY KEY (konto, nummer),
    CONSTRAINT geraete_konto FOREIGN KEY (konto) REFERENCES konten (kennung) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE prekeys (
    konto CHAR(36) NOT NULL,
    geraet INT NOT NULL,
    art TINYINT NOT NULL,
    kennung INT NOT NULL,
    schluessel VARBINARY(2048) NOT NULL,
    signatur VARBINARY(64) NULL,
    PRIMARY KEY (konto, geraet, art, kennung),
    CONSTRAINT prekeys_geraet FOREIGN KEY (konto, geraet) REFERENCES geraete (konto, nummer) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE nachrichten (
    kennung BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    konto CHAR(36) NOT NULL,
    geraet INT NOT NULL,
    absender CHAR(36) NOT NULL,
    absender_geraet INT NOT NULL,
    art TINYINT NOT NULL,
    daten MEDIUMBLOB NOT NULL,
    eingang BIGINT NOT NULL,
    CONSTRAINT nachrichten_geraet FOREIGN KEY (konto, geraet) REFERENCES geraete (konto, nummer) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE INDEX nachrichten_postfach ON nachrichten (konto, geraet, kennung);

CREATE INDEX nachrichten_eingang ON nachrichten (eingang);

CREATE TABLE einladungen (
    code BINARY(32) NOT NULL PRIMARY KEY,
    von CHAR(36) NOT NULL,
    ersetzt CHAR(36) NULL,
    gueltig_bis BIGINT NOT NULL,
    CONSTRAINT einladungen_von FOREIGN KEY (von) REFERENCES konten (kennung) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE kopplungen (
    kennung BINARY(32) NOT NULL PRIMARY KEY,
    zugang BINARY(32) NOT NULL,
    konto CHAR(36) NULL,
    geraet INT NULL,
    antwort VARBINARY(8192) NULL,
    gueltig_bis BIGINT NOT NULL
) ENGINE=InnoDB;

CREATE TABLE anhaenge (
    kennung CHAR(36) NOT NULL PRIMARY KEY,
    groesse BIGINT NOT NULL,
    angelegt BIGINT NOT NULL
) ENGINE=InnoDB;
