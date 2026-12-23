-- Rohrpost, Schema 2 (M5d, Sealed Sender). Versiegelte Nachrichten kommen ohne Anmeldung, der Server kennt ihren
-- Absender nicht und speichert keinen.

ALTER TABLE nachrichten MODIFY absender CHAR(36) NULL;

ALTER TABLE nachrichten MODIFY absender_geraet INT NULL;
