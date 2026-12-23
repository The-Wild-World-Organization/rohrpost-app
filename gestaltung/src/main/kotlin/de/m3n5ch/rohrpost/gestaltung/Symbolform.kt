package de.m3n5ch.rohrpost.gestaltung

private const val HOERER_PFAD =
    "M22 16.9v3a2 2 0 0 1-2.2 2 19.8 19.8 0 0 1-8.6-3.1 19.5 19.5 0 0 1-6-6A19.8 19.8 0 0 1 2.1 4.2 2 2 0 0 1 4.1 2h3a2 2 0 0 1 2 1.7c.1 1 .4 1.9.7 2.8a2 2 0 0 1-.5 2.1L8.1 9.9a16 16 0 0 0 6 6l1.3-1.3a2 2 0 0 1 2.1-.4c.9.3 1.8.6 2.8.7a2 2 0 0 1 1.7 2z"

/**
 * Das Symbol-Set „Modern Line“ (seit 07.12.2026, docs/DESIGN.md): Striche 2,3 auf 24 Einheiten, runde Enden und
 * Ecken. Die Formen folgen Lucide (ISC-Lizenz, Hinweis in `assets/acknowledgments/lucide.md`), als Pfade nach
 * SVG-Schreibweise. Kreise und Rechtecke stehen als Bögen darin, damit alles ein einziger Pfad ist.
 */
enum class Symbolform(val pfad: String, val flaeche: String? = null) {
    GLOCKE_AUS("M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9M10.3 21a1.94 1.94 0 0 0 3.4 0M3 3l18 18"),
    HOERER(HOERER_PFAD),
    VERPASST(HOERER_PFAD + "M16 2l6 6M22 2l-6 6"),
    ZURUECKRUFEN(HOERER_PFAD + "M16 2h6v6M22 2l-6 6"),
    MIKROFON("M12 2a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V5a3 3 0 0 1 3-3zM19 10v1a7 7 0 0 1-14 0v-1M12 18v4M8.5 22h7"),
    MIKROFON_AUS("M15 9.3V5a3 3 0 0 0-5.7-1.3M9 9v2a3 3 0 0 0 5.1 2.1M19 10v1a7 7 0 0 1-1.1 3.8M5 10v1a7 7 0 0 0 11.5 5.4M12 18v4M8.5 22h7M3 3l18 18"),
    LAUTSPRECHER("M11 5L6 9H3v6h3l5 4zM15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14"),
    BLUETOOTH("M7 7l10 10-5 5V2l5 5L7 17"),
    OHR("M6 8.5a6.5 6.5 0 1 1 13 0c0 6-6 6-6 10.5a3.5 3.5 0 0 1-6.5 1.7M15 8.5a2.5 2.5 0 0 0-5 0v1c0 1.5 2 2 2 4"),
    VIDEO("M4 6h10a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2zM16 10l6-3.5v11L16 14"),
    UMDREHEN("M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8M21 3v5h-5M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16M8 16H3v5"),
    KAMERA("M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3zM8.5 13a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0"),
    GALERIE("M6 3h12a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3zM7 9a2 2 0 1 0 4 0a2 2 0 1 0-4 0M21 15l-5-5L5 21"),
    /** Seit dem Paket „Abstimmungen“: Säulen wie bei Lucide „chart-column“. */
    ABSTIMMUNG("M3 3v16a2 2 0 0 0 2 2h16M18 17V9M13 17V5M8 17v-3"),
    DATEI("M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zM14 2v6h6M8 13h8M8 17h5"),
    SENDEN("M12 19V5M5 12l7-7 7 7"),
    ABSPIELEN("M7 4.5v15l12-7.5z"),
    PAUSE("M7 4.5h2a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-13a1 1 0 0 1 1-1zM15 4.5h2a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1v-13a1 1 0 0 1 1-1z"),
    STOPP("M7 5h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z"),
    VERWERFEN("M3 6h18M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6M10 11v6M14 11v6"),
    UHR("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0M12 7v5l3 2"),
    /** Kindersicherung im Videoanruf: Schloss zu und offen (Lucide „lock“ und „lock-open“). */
    SCHLOSS("M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2zM7 11V7a5 5 0 0 1 10 0v4"),
    SCHLOSS_OFFEN("M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2zM7 11V7a5 5 0 0 1 9.9-1"),
    HAKEN("M4 12.5l5 5 11-11"),
    ZWEI_HAKEN("M2 12.5l5 5 10-10M12.5 17l.5.5 10-10"),

    /** Gelesen: zwei Haken weiß auf einem Kreis im Verlauf, damit es sich ohne Farbe von „angekommen“ abhebt. */
    GELESEN("M6 12.3l3 3 6.2-6.2M11.6 14.9l.4.4 6.2-6.2", flaeche = "M1 12a11 11 0 1 0 22 0a11 11 0 1 0-22 0"),
    WARNUNG("M10.3 3.9L1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0zM12 9v4M12 17h.01"),
    ZURUECK("M15 18l-6-6 6-6"),
    MENUE("M12 5h.01M12 12h.01M12 19h.01"),
    KONTAKT_NEU("M5 8a4 4 0 1 0 8 0a4 4 0 1 0-8 0M2 21a7 7 0 0 1 14 0M19 8v6M16 11h6"),
    GRUPPE("M5 8a4 4 0 1 0 8 0a4 4 0 1 0-8 0M2 21a7 7 0 0 1 14 0M16 3.5a4 4 0 0 1 0 8.5M22 21a7 7 0 0 0-4-6.3"),
    GRUPPE_NEU("M4 9a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0M1.5 21a6 6 0 0 1 12 0M13 6a3.5 3.5 0 0 1 0 6.5M18.5 21a6 6 0 0 0-3-5.2M19.5 3v6M16.5 6h6"),
    QR_LESEN("M3 7V5a2 2 0 0 1 2-2h2M17 3h2a2 2 0 0 1 2 2v2M21 17v2a2 2 0 0 1-2 2h-2M7 21H5a2 2 0 0 1-2-2v-2M7.5 7h3a.5.5 0 0 1 .5.5v3a.5.5 0 0 1-.5.5h-3a.5.5 0 0 1-.5-.5v-3a.5.5 0 0 1 .5-.5zM13.5 13h3a.5.5 0 0 1 .5.5v3a.5.5 0 0 1-.5.5h-3a.5.5 0 0 1-.5-.5v-3a.5.5 0 0 1 .5-.5zM13 7h4v3M7 14v3h3"),
    QR_ZEIGEN("M4 3h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM17 3h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM4 16h3a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1zM21 16h-3a2 2 0 0 0-2 2v3M21 21v.01M12 7v3a2 2 0 0 1-2 2H7M3 12h.01M12 3h.01M12 16v.01M16 12h1M21 12v.01M12 21v-1"),
    TEILEN("M15 5a3 3 0 1 0 6 0a3 3 0 1 0-6 0M3 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0M15 19a3 3 0 1 0 6 0a3 3 0 1 0-6 0M8.6 13.5l6.8 4M15.4 6.5l-6.8 4"),
    KOPIEREN("M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2zM4 16a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2"),
    VERLASSEN("M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9"),
    NEUES_HANDY("M5 2h7a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM8.5 18h.01M19 8v6M16 11h6"),
    KEIN_INTERNET("M2 8.8a15 15 0 0 1 4.2-2.6M10.7 5.1A15 15 0 0 1 22 8.8M5 12.9a10 10 0 0 1 5.2-2.7M16.8 11.1A10 10 0 0 1 19 12.9M8.5 16.4a5 5 0 0 1 7 0M12 20h.01M2 2l20 20"),
    GLOCKE("M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9M10.3 21a1.9 1.9 0 0 0 3.4 0"),
    AKKU("M4 7h12a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2zM22 11v2M6 11v2M10 11v2"),
    SICHERUNG("M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10zM9 12l2 2 4-4"),
    SCHLUESSEL("M2.5 15.5a5 5 0 1 0 10 0a5 5 0 1 0-10 0M11 12L21 2M17 6l3 3M14.5 8.5L17 11"),
    INFO("M2 12a10 10 0 1 0 20 0a10 10 0 1 0-20 0M12 16v-4M12 8h.01"),
    FERTIG("M2 12a10 10 0 1 0 20 0a10 10 0 1 0-20 0M8 12l3 3 5-5"),

    /** Diktieren (Paket „Diktieren“): Mikrofon mit Textzeilen, anders als „Sprechen“ für Sprachnachrichten. */
    DIKTIEREN("M5.5 2a2.5 2.5 0 0 0-2.5 2.5v5a2.5 2.5 0 0 0 5 0v-5A2.5 2.5 0 0 0 5.5 2zM10.5 9a5 5 0 0 1-10 0M5.5 14v3M13 6h8M13 11h8M13 16h6M5 21h16"),

    /** Auf eine Nachricht antworten (Lucide „reply“, Paket „Antworten“). */
    ANTWORTEN("M9 17l-5-5 5-5M20 18v-2a4 4 0 0 0-4-4H4"),
    WEITERLEITEN("M15 17l5-5-5-5M4 18v-2a4 4 0 0 1 4-4h12"),

    /** Knopf „Mehr“ unter dem Schreibfeld (Lucide „circle-plus“, Paket „Knopf Mehr“). */
    MEHR("M2 12a10 10 0 1 0 20 0a10 10 0 1 0-20 0M8 12h8M12 8v8"),

    /** Untere Leiste und Neu-Knopf (Lucide „message-circle“, „newspaper“, „plus“). */
    CHATS("M7.9 20A9 9 0 1 0 4 16.1L2 22z"),
    NEUIGKEITEN("M4 22h16a2 2 0 0 0 2-2V4a2 2 0 0 0-2-2H8a2 2 0 0 0-2 2v16a2 2 0 0 1-2 2zM4 22a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2h2M18 14h-8M15 18h-5M10 6h8v4h-8z"),
    /** Einstellungen (Lucide „sliders-horizontal“). */
    EINSTELLUNGEN("M21 4h-7M10 4H3M21 12h-9M8 12H3M21 20h-5M12 20H3M14 2v4M8 10v4M16 18v4"),
    PLUS("M12 5v14M5 12h14"),

    /** Abbrechen, etwa eine Antwort (Lucide „x“). */
    SCHLIESSEN("M18 6L6 18M6 6l12 12"),
    LUPE("M3 11a8 8 0 1 0 16 0a8 8 0 1 0-16 0M21 21l-4.3-4.3"),

    /** Emoji-Auswahl öffnen (Lucide „smile“). */
    SMILEY("M2 12a10 10 0 1 0 20 0a10 10 0 1 0-20 0M8 14s1.5 2 4 2 4-2 4-2M9 9h.01M15 9h.01"),

    /** Zurück zur Tastatur (Lucide „keyboard“). */
    TASTATUR("M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM6 8h.01M10 8h.01M14 8h.01M18 8h.01M8 12h.01M12 12h.01M16 12h.01M7 16h10"),

    /** Ein Zeichen vor der Schreibmarke löschen (Lucide „delete“). */
    ZURUECK_LOESCHEN("M10 5a2 2 0 0 0-1.3.5l-6.4 5.8a1 1 0 0 0 0 1.4l6.4 5.8A2 2 0 0 0 10 19h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2zM12 9l6 6M18 9l-6 6"),
}
