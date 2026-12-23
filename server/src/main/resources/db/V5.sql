-- Rohrpost, Schema 5 (M8a). Zugangsschlüssel für Sealed Sender wie bei Signal: 16 Bytes, die das Konto selbst
-- aus seinem Profilschlüssel ableitet und nur seinen Kontakten gibt. Ohne ihn gilt weiter der Identitätsschlüssel.

ALTER TABLE konten ADD COLUMN zugangsschluessel VARBINARY(16) NULL;
