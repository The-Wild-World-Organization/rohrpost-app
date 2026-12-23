-- Rohrpost, Schema 8 (Patchnotes-Feed). Die Projekte melden nach einem Live-Deploy ihre Patchnotes an den Server,
-- die App zeigt sie auf Wunsch im Reiter „Neuigkeiten“. Öffentliche Patchnotes, kein Chiffretext, nie Nachrichten.

CREATE TABLE neuigkeiten (
    nummer BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    projekt VARCHAR(40) NOT NULL,
    version VARCHAR(40) NOT NULL,
    titel VARCHAR(200) NOT NULL,
    zeit BIGINT NOT NULL,
    neu TEXT NOT NULL,
    besser TEXT NOT NULL,
    behoben TEXT NOT NULL,
    UNIQUE (projekt, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
