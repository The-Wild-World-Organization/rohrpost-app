package de.m3n5ch.rohrpost.play;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Werkzeug für App Links, nicht Teil der App. Fragt Play nach dem SHA-256-Fingerabdruck des Zertifikats, mit dem Google
 * die App signiert (Play App Signing), über {@code generatedapks.list} (Google Play Developer API v3), und gibt ihn so
 * aus, wie {@code assetlinks.json} ihn braucht ({@code AB:CD:…}). Ohne versionCode nimmt es den höchsten aus allen
 * Spuren, dafür öffnet es eine Bearbeitung nur zum Lesen und verwirft sie wieder. Der Fingerabdruck ist öffentlich.
 * Anmeldung, Netz und Fehler wie {@link PlayHochladen}. Das Dienstkonto braucht dafür das Recht „App-Informationen
 * ansehen“.
 */
public final class PlayFingerabdruck {
    private static final Pattern VERSIONCODES = Pattern.compile("\"versionCodes\"\\s*:\\s*\\[([^\\]]*)\\]");
    private static final Pattern ZAHL = Pattern.compile("[0-9]{1,18}");
    private static final Pattern VERSIONCODE = Pattern.compile("[1-9][0-9]{0,17}");

    private PlayFingerabdruck() {}

    public static void main(String[] args) {
        try {
            if (args.length < 1 || args.length > 2) throw new PlayHochladen.Fehler("Aufruf: <Paketname> [versionCode]");
            if (!PlayHochladen.PAKETNAME.matcher(args[0]).matches()) throw new PlayHochladen.Fehler("Ungültiger Paketname.");
            Long versionCode = null;
            if (args.length == 2 && !args[1].isEmpty()) {
                if (!VERSIONCODE.matcher(args[1]).matches()) throw new PlayHochladen.Fehler("versionCode muss eine Zahl ab 1 sein.");
                versionCode = Long.parseLong(args[1]);
            }
            PlayHochladen.Dienstkonto konto = PlayHochladen.dienstkontoAusUmgebung();
            Ergebnis e = fingerabdruecke(PlayHochladen.netz(), konto, args[0], versionCode, Instant.now());
            System.out.println("App-Signatur von " + args[0] + " (versionCode " + e.versionCode() + "):");
            for (String f : e.fingerabdruecke()) System.out.println("SHA-256: " + f);
        } catch (PlayHochladen.Fehler e) {
            System.err.println("Fehler: " + e.getMessage());
            System.exit(1);
        }
    }

    record Ergebnis(long versionCode, List<String> fingerabdruecke) {}

    static Ergebnis fingerabdruecke(PlayHochladen.Netz netz, PlayHochladen.Dienstkonto konto, String paket, Long versionCode, Instant jetzt)
        throws PlayHochladen.Fehler {
        if (!PlayHochladen.PAKETNAME.matcher(paket).matches()) throw new PlayHochladen.Fehler("Ungültiger Paketname.");
        String token = PlayHochladen.zugriffstoken(netz, konto, jetzt);
        long code = versionCode != null ? versionCode : hoechsterVersionCode(netz, paket, token);
        PlayHochladen.Antwort a = PlayHochladen.senden(netz,
            PlayHochladen.anfrage(PlayHochladen.API + paket + "/generatedApks/" + code, token).GET(), "Signierte APKs abfragen");
        List<String> liste = new ArrayList<>(auslesen(a.inhalt()));
        if (liste.isEmpty()) throw new PlayHochladen.Fehler("Play nennt für diesen versionCode keine App-Signatur.");
        return new Ergebnis(code, liste);
    }

    /** Höchster versionCode aus allen Spuren, gelesen in einer Bearbeitung, die danach verworfen wird. */
    static long hoechsterVersionCode(PlayHochladen.Netz netz, String paket, String token) throws PlayHochladen.Fehler {
        String kennung = PlayHochladen.bearbeitungOeffnen(netz, paket, token);
        try {
            PlayHochladen.Antwort a = PlayHochladen.senden(netz,
                PlayHochladen.anfrage(PlayHochladen.API + paket + "/edits/" + kennung + "/tracks", token).GET(), "Spuren lesen");
            long hoechster = 0;
            Matcher m = VERSIONCODES.matcher(a.inhalt());
            while (m.find()) {
                Matcher z = ZAHL.matcher(m.group(1));
                while (z.find()) hoechster = Math.max(hoechster, Long.parseLong(z.group()));
            }
            if (hoechster < 1) throw new PlayHochladen.Fehler("In keiner Spur liegt ein Bundle.");
            return hoechster;
        } finally {
            PlayHochladen.verwerfen(netz, paket, kennung, token);
        }
    }

    /** Alle verschiedenen {@code certificateSha256Hash} der Antwort, als Hex mit Doppelpunkten. */
    static Set<String> auslesen(String json) throws PlayHochladen.Fehler {
        String name = "certificateSha256Hash";
        Set<String> ergebnis = new LinkedHashSet<>();
        for (int i = json.indexOf("\"" + name + "\""); i >= 0; i = json.indexOf("\"" + name + "\"", i + 1)) {
            String wert = PlayHochladen.textfeld(json.substring(i), name);
            if (wert != null) ergebnis.add(normal(wert));
        }
        return ergebnis;
    }

    /** Nimmt Hex (mit oder ohne Doppelpunkte) oder Base64 von 32 Bytes an und gibt {@code AB:CD:…} zurück. */
    static String normal(String wert) throws PlayHochladen.Fehler {
        String hex = wert.replace(":", "");
        byte[] bytes = null;
        if (hex.matches("[0-9A-Fa-f]{64}")) {
            bytes = HexFormat.of().parseHex(hex);
        } else {
            for (Base64.Decoder d : List.of(Base64.getDecoder(), Base64.getUrlDecoder())) {
                try {
                    byte[] b = d.decode(wert);
                    if (b.length == 32) {
                        bytes = b;
                        break;
                    }
                } catch (IllegalArgumentException ignoriert) {
                    // nächste Schreibweise
                }
            }
        }
        if (bytes == null) throw new PlayHochladen.Fehler("Play hat einen Fingerabdruck in unbekannter Form geliefert.");
        return HexFormat.ofDelimiter(":").withUpperCase().formatHex(bytes);
    }
}
