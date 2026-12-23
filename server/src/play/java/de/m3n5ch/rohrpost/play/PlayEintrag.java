package de.m3n5ch.rohrpost.play;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Werkzeug für den Store-Eintrag, nicht Teil der App. Legt Texte und Bilder aus einem Ordner im Repo als Store-Eintrag
 * in die Play Console (Google Play Developer API v3: Bearbeitung öffnen, {@code edits.listings.patch},
 * {@code edits.images.deleteall} und {@code edits.images.upload}, abschließen). Anmeldung, Netz und Fehler wie
 * {@link PlayHochladen}. Das Dienstkonto braucht dafür das Recht „Store-Präsenz verwalten“.
 *
 * <p>Aufbau des Ordners, je Sprache ein Unterordner (etwa {@code de-DE}):
 * <pre>
 * de-DE/titel.txt          höchstens 30 Zeichen
 * de-DE/kurz.txt           Kurzbeschreibung, höchstens 80 Zeichen
 * de-DE/beschreibung.txt   vollständige Beschreibung, höchstens 4000 Zeichen
 * de-DE/bilder/icon/               genau ein PNG, 512 × 512
 * de-DE/bilder/featureGraphic/     genau ein PNG, 1024 × 500
 * de-DE/bilder/phoneScreenshots/   2 bis 8 PNG, in der Reihenfolge der Dateinamen
 * </pre>
 * Die drei Texte müssen da sein. Ein Bildordner ersetzt alle Bilder seiner Art, eine fehlende Art bleibt bei Play,
 * wie sie ist, ebenso Sprachen ohne Ordner und Felder des Eintrags außer den drei Texten (etwa das Video), denn die
 * Texte gehen mit {@code edits.listings.patch}. Was nicht in diesen Aufbau passt, bricht vor der ersten Anfrage ab.
 */
public final class PlayEintrag {
    static final Pattern SPRACHE = Pattern.compile("[a-z]{2,3}(-[A-Z]{2})?");
    static final Set<String> TEXTE = Set.of("titel.txt", "kurz.txt", "beschreibung.txt");
    /** Bildarten der API mit höchster Zahl an Bildern. */
    static final Map<String, Integer> BILDARTEN = Map.of(
        "icon", 1,
        "featureGraphic", 1,
        "phoneScreenshots", 8,
        "sevenInchScreenshots", 8,
        "tenInchScreenshots", 8);
    /** Weniger Screenshots fürs Handy nimmt Play nicht als vollständigen Eintrag. */
    static final int MINDESTENS_HANDY = 2;
    static final long HOECHSTENS_BYTES = 8L * 1024 * 1024;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a};

    private PlayEintrag() {}

    /** Eine Sprache des Eintrags. Bilder je Art in der Reihenfolge der Dateinamen. */
    record Sprache(String kennung, String titel, String kurz, String beschreibung, Map<String, List<Path>> bilder) {}

    public static void main(String[] args) {
        try {
            if (args.length != 2) throw new PlayHochladen.Fehler("Aufruf: <Paketname> <Ordner mit dem Store-Eintrag>");
            if (!PlayHochladen.PAKETNAME.matcher(args[0]).matches()) throw new PlayHochladen.Fehler("Ungültiger Paketname.");
            List<Sprache> sprachen = lesen(Path.of(args[1]));
            PlayHochladen.Dienstkonto konto = PlayHochladen.dienstkontoAusUmgebung();
            int bilder = hochladen(PlayHochladen.netz(), konto, args[0], sprachen, Instant.now());
            System.out.println("Store-Eintrag gespeichert: " + args[0] + ", " + sprachen.size() + " Sprache(n), " + bilder + " Bild(er)");
        } catch (PlayHochladen.Fehler e) {
            System.err.println("Fehler: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Liest und prüft den Ordner. Meldungen nennen höchstens Sprache, Datei oder Bildart aus dem Repo. */
    static List<Sprache> lesen(Path ordner) throws PlayHochladen.Fehler {
        if (!Files.isDirectory(ordner)) throw new PlayHochladen.Fehler("Der Ordner mit dem Store-Eintrag fehlt.");
        List<Sprache> sprachen = new ArrayList<>();
        for (Path p : eintraege(ordner)) {
            String name = p.getFileName().toString();
            if (!Files.isDirectory(p) || !SPRACHE.matcher(name).matches()) {
                throw new PlayHochladen.Fehler("Unerwarteter Eintrag im Ordner: " + sicher(name));
            }
            sprachen.add(sprache(p, name));
        }
        if (sprachen.isEmpty()) throw new PlayHochladen.Fehler("Im Ordner steht keine Sprache.");
        return sprachen;
    }

    private static Sprache sprache(Path ordner, String kennung) throws PlayHochladen.Fehler {
        Map<String, List<Path>> bilder = new TreeMap<>();
        for (Path p : eintraege(ordner)) {
            String name = p.getFileName().toString();
            if (TEXTE.contains(name) && Files.isRegularFile(p)) continue;
            if (name.equals("bilder") && Files.isDirectory(p)) continue;
            throw new PlayHochladen.Fehler(kennung + ": unerwarteter Eintrag " + sicher(name));
        }
        String titel = text(ordner.resolve("titel.txt"), kennung, 30);
        String kurz = text(ordner.resolve("kurz.txt"), kennung, 80);
        String beschreibung = text(ordner.resolve("beschreibung.txt"), kennung, 4000);
        Path bildordner = ordner.resolve("bilder");
        if (Files.isDirectory(bildordner)) {
            for (Path art : eintraege(bildordner)) {
                String name = art.getFileName().toString();
                Integer hoechstens = BILDARTEN.get(name);
                if (hoechstens == null || !Files.isDirectory(art)) {
                    throw new PlayHochladen.Fehler(kennung + ": unbekannte Bildart " + sicher(name));
                }
                List<Path> dateien = eintraege(art);
                int mindestens = name.equals("phoneScreenshots") ? MINDESTENS_HANDY : 1;
                if (dateien.size() < mindestens || dateien.size() > hoechstens) {
                    throw new PlayHochladen.Fehler(kennung + "/" + name + ": " + mindestens + " bis " + hoechstens + " Bild(er) erwartet.");
                }
                for (Path d : dateien) bildPruefen(d, kennung, name);
                bilder.put(name, dateien);
            }
        }
        return new Sprache(kennung, titel, kurz, beschreibung, bilder);
    }

    /** Text in UTF-8 ohne Leerraum am Rand, nicht leer, höchstens {@code hoechstens} Zeichen. */
    static String text(Path datei, String sprache, int hoechstens) throws PlayHochladen.Fehler {
        String name = sprache + "/" + datei.getFileName();
        if (!Files.isRegularFile(datei)) throw new PlayHochladen.Fehler(name + " fehlt.");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(datei)))
                .toString()
                .replace("\r\n", "\n")
                .strip();
        } catch (CharacterCodingException e) {
            throw new PlayHochladen.Fehler(name + " ist kein UTF-8.");
        } catch (IOException e) {
            throw new PlayHochladen.Fehler(name + " lässt sich nicht lesen.");
        }
        if (text.isEmpty()) throw new PlayHochladen.Fehler(name + " ist leer.");
        int zeichen = text.codePointCount(0, text.length());
        if (zeichen > hoechstens) throw new PlayHochladen.Fehler(name + " hat " + zeichen + " Zeichen, höchstens " + hoechstens + ".");
        return text;
    }

    /** Nur PNG, höchstens 8 MiB, Symbol 512 × 512, Grafik 1024 × 500, Screenshots 320 bis 3840 bei höchstens 2:1. */
    static void bildPruefen(Path datei, String sprache, String art) throws PlayHochladen.Fehler {
        String name = sprache + "/" + art + "/" + sicher(datei.getFileName().toString());
        byte[] kopf = new byte[24];
        long groesse;
        try {
            if (!Files.isRegularFile(datei)) throw new PlayHochladen.Fehler(name + " ist keine Datei.");
            groesse = Files.size(datei);
            try (var ein = Files.newInputStream(datei)) {
                if (ein.readNBytes(kopf, 0, 24) != 24) throw new PlayHochladen.Fehler(name + " ist kein PNG.");
            }
        } catch (IOException e) {
            throw new PlayHochladen.Fehler(name + " lässt sich nicht lesen.");
        }
        if (!datei.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) throw new PlayHochladen.Fehler(name + ": nur .png.");
        for (int i = 0; i < PNG.length; i++) {
            if (kopf[i] != PNG[i]) throw new PlayHochladen.Fehler(name + " ist kein PNG.");
        }
        if (kopf[12] != 'I' || kopf[13] != 'H' || kopf[14] != 'D' || kopf[15] != 'R') throw new PlayHochladen.Fehler(name + " ist kein PNG.");
        if (groesse > (art.equals("icon") ? 1024 * 1024 : HOECHSTENS_BYTES)) throw new PlayHochladen.Fehler(name + " ist zu groß.");
        long breite = zahl32(kopf, 16);
        long hoehe = zahl32(kopf, 20);
        boolean passt = switch (art) {
            case "icon" -> breite == 512 && hoehe == 512;
            case "featureGraphic" -> breite == 1024 && hoehe == 500;
            default -> Math.min(breite, hoehe) >= 320 && Math.max(breite, hoehe) <= 3840
                && Math.max(breite, hoehe) <= 2 * Math.min(breite, hoehe);
        };
        if (!passt) throw new PlayHochladen.Fehler(name + ": " + breite + " × " + hoehe + " passt nicht zur Bildart.");
    }

    private static long zahl32(byte[] b, int i) {
        return ((b[i] & 0xffL) << 24) | ((b[i + 1] & 0xffL) << 16) | ((b[i + 2] & 0xffL) << 8) | (b[i + 3] & 0xffL);
    }

    /** Legt alle Sprachen in einer Bearbeitung ab und gibt die Zahl der Bilder zurück. Bei einem Fehler bleibt nichts offen. */
    static int hochladen(PlayHochladen.Netz netz, PlayHochladen.Dienstkonto konto, String paket, List<Sprache> sprachen, Instant jetzt)
        throws PlayHochladen.Fehler {
        if (!PlayHochladen.PAKETNAME.matcher(paket).matches()) throw new PlayHochladen.Fehler("Ungültiger Paketname.");
        String token = PlayHochladen.zugriffstoken(netz, konto, jetzt);
        String kennung = PlayHochladen.bearbeitungOeffnen(netz, paket, token);
        String bearbeitung = PlayHochladen.API + paket + "/edits/" + kennung;
        int bilder = 0;
        try {
            for (Sprache s : sprachen) {
                if (!SPRACHE.matcher(s.kennung()).matches()) throw new PlayHochladen.Fehler("Ungültige Sprache.");
                PlayHochladen.senden(netz, PlayHochladen.anfrage(bearbeitung + "/listings/" + s.kennung(), token)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString(eintragKoerper(s), StandardCharsets.UTF_8)),
                    s.kennung() + ": Texte speichern");
                for (Map.Entry<String, List<Path>> art : s.bilder().entrySet()) {
                    String adresse = s.kennung() + "/" + art.getKey();
                    PlayHochladen.senden(netz, PlayHochladen.anfrage(bearbeitung + "/listings/" + adresse, token).DELETE(),
                        adresse + ": alte Bilder entfernen");
                    for (Path datei : art.getValue()) {
                        HttpRequest.BodyPublisher inhalt;
                        try {
                            inhalt = HttpRequest.BodyPublishers.ofFile(datei);
                        } catch (IOException e) {
                            throw new PlayHochladen.Fehler(adresse + ": Bild lässt sich nicht lesen.");
                        }
                        PlayHochladen.senden(netz, PlayHochladen.anfrage(
                                PlayHochladen.UPLOAD + paket + "/edits/" + kennung + "/listings/" + adresse + "?uploadType=media", token)
                            .timeout(java.time.Duration.ofMinutes(5))
                            .header("Content-Type", "image/png")
                            .POST(inhalt), adresse + ": Bild hochladen");
                        bilder++;
                    }
                }
            }
            PlayHochladen.senden(netz, PlayHochladen.anfrage(bearbeitung + ":commit", token)
                .POST(HttpRequest.BodyPublishers.noBody()), "Bearbeitung abschließen");
            return bilder;
        } catch (PlayHochladen.Fehler e) {
            PlayHochladen.verwerfen(netz, paket, kennung, token);
            throw e;
        }
    }

    static String eintragKoerper(Sprache s) {
        return "{\"language\":" + json(s.kennung()) + ",\"title\":" + json(s.titel()) + ",\"shortDescription\":" + json(s.kurz())
            + ",\"fullDescription\":" + json(s.beschreibung()) + "}";
    }

    /** JSON-Text nach RFC 8259, Steuerzeichen als {@code \\uXXXX}. */
    static String json(String text) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"').toString();
    }

    private static List<Path> eintraege(Path ordner) throws PlayHochladen.Fehler {
        try (Stream<Path> s = Files.list(ordner)) {
            return s.filter(p -> !p.getFileName().toString().equals(".gitkeep")).sorted().toList();
        } catch (IOException e) {
            throw new PlayHochladen.Fehler("Ein Ordner des Store-Eintrags lässt sich nicht lesen.");
        }
    }

    /** Dateinamen nur gekürzt und ohne Steuerzeichen in Meldungen. */
    private static String sicher(String name) {
        String s = name.replaceAll("[^A-Za-z0-9._ -]", "?");
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }
}
