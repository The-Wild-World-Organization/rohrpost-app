package de.m3n5ch.rohrpost.play;

import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Werkzeug für den Play-Testkanal, nicht Teil der App. Lädt ein App Bundle in eine Spur der Google Play Console
 * (Google Play Developer API v3: Bearbeitung öffnen, Bundle hochladen, Spur setzen, abschließen). Liegt in einem
 * eigenen Source-Set des Servers, das nicht ins Serverpaket kommt.
 *
 * <p>Angemeldet wird mit einem Dienstkonto (JSON-Schlüssel von Google Cloud). Das JWT signiert {@code java.security}
 * mit RS256, keine Bibliothek. Erreicht werden nur {@code oauth2.googleapis.com} und
 * {@code androidpublisher.googleapis.com}, ohne Weiterleitungen. Schlüssel, JWT und Zugriffstoken stehen nie in einer
 * Ausgabe. Fehler sind feste Texte mit HTTP-Status und Googles Begründung, gekürzt und ohne Mailadressen und lange
 * Zeichenketten ({@link #begruendung}).
 */
public final class PlayHochladen {
    static final String TOKEN_ADRESSE = "https://oauth2.googleapis.com/token";
    static final String API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/";
    static final String UPLOAD = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/";
    static final String BEREICH = "https://www.googleapis.com/auth/androidpublisher";
    static final Pattern PAKETNAME = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");
    private static final Pattern SPUR = Pattern.compile("internal|alpha|beta");
    private static final Pattern STATUS = Pattern.compile("completed|draft");
    private static final Pattern KENNUNG = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    static final int GRUND_LAENGE = 300;
    /** So viel wird höchstens durchsucht, sonst wächst die Laufzeit des Musters quadratisch. */
    private static final int SUCH_LAENGE = 4_000;
    /**
     * Was nicht ins Log darf (dazu alles ab einem PEM-Kopf, siehe {@link #begruendung}): Mailadressen (auch die des Dienstkontos, auch mit {@code %40}),
     * lange Zeichenketten wie Token und JWT sowie langes Base64 mit Schrägstrich. Kurze Kennungen bleiben stehen. Ohne
     * wiederholte Gruppen, denn die sprengen bei langen Eingaben den Stapel.
     */
    private static final Pattern VERTRAULICH = Pattern.compile("[\\w.+-]+(?:@|%40)[\\w-]+\\.[\\w.-]+"
            + "|[A-Za-z0-9_.+=-]{40,}"
            + "|(?=[a-z0-9+/=]*[A-Z])(?=[A-Za-z+/=]*[0-9])[A-Za-z0-9+/=]{40,}");

    private PlayHochladen() {}

    /** Fehlertext ohne Eingabewerte und ohne Ursache. */
    static final class Fehler extends Exception {
        private static final long serialVersionUID = 1L;

        Fehler(String text) {
            super(text, null, false, false);
        }
    }

    /** Antwort einer Anfrage, nur Status und Inhalt. */
    record Antwort(int status, String inhalt) {}

    /** Das Netz, im Test ersetzt. */
    interface Netz {
        Antwort senden(HttpRequest anfrage) throws IOException, InterruptedException;
    }

    /** Was aus dem JSON-Schlüssel des Dienstkontos gebraucht wird. {@code toString} zeigt den Schlüssel nie. */
    record Dienstkonto(String mail, PrivateKey schluessel) {
        @Override
        public String toString() {
            return "Dienstkonto";
        }
    }

    public static void main(String[] args) {
        try {
            if (args.length != 4) throw new Fehler("Aufruf: <Paketname> <Bundle .aab> <Spur> <Status>");
            long versionCode = hochladen(netz(), dienstkontoAusUmgebung(), args[0], Path.of(args[1]), args[2], args[3], Instant.now());
            System.out.println("Hochgeladen: " + args[0] + " versionCode " + versionCode + " in Spur " + args[2]);
        } catch (Fehler e) {
            System.err.println("Fehler: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Liest den JSON-Schlüssel aus der Datei, die {@code PLAY_DIENSTKONTO} nennt. */
    static Dienstkonto dienstkontoAusUmgebung() throws Fehler {
        String dienstkonto = System.getenv("PLAY_DIENSTKONTO");
        if (dienstkonto == null || dienstkonto.isEmpty()) throw new Fehler("PLAY_DIENSTKONTO fehlt (Pfad zum JSON-Schlüssel).");
        String json;
        try {
            json = Files.readString(Path.of(dienstkonto));
        } catch (IOException | RuntimeException e) {
            throw new Fehler("Der Schlüssel des Dienstkontos lässt sich nicht lesen.");
        }
        return dienstkontoLesen(json);
    }

    /** Das echte Netz: {@code java.net.http} ohne Weiterleitungen. */
    static Netz netz() {
        HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(ProxySelector.getDefault())
            .connectTimeout(Duration.ofSeconds(30))
            .build();
        return anfrage -> {
            HttpResponse<String> r = client.send(anfrage, HttpResponse.BodyHandlers.ofString());
            return new Antwort(r.statusCode(), r.body());
        };
    }

    /** Lädt das Bundle hoch und gibt den versionCode zurück, den Play gelesen hat. Bei einem Fehler bleibt nichts offen. */
    static long hochladen(Netz netz, Dienstkonto konto, String paket, Path bundle, String spur, String status, Instant jetzt)
        throws Fehler {
        if (!PAKETNAME.matcher(paket).matches()) throw new Fehler("Ungültiger Paketname.");
        if (!SPUR.matcher(spur).matches()) throw new Fehler("Spur muss internal, alpha oder beta sein.");
        if (!STATUS.matcher(status).matches()) throw new Fehler("Status muss completed oder draft sein.");
        if (!bundle.getFileName().toString().endsWith(".aab") || !Files.isRegularFile(bundle)) {
            throw new Fehler("Das App Bundle fehlt.");
        }
        String token = zugriffstoken(netz, konto, jetzt);
        String kennung = bearbeitungOeffnen(netz, paket, token);
        try {
            HttpRequest.BodyPublisher inhalt;
            try {
                inhalt = HttpRequest.BodyPublishers.ofFile(bundle);
            } catch (IOException e) {
                throw new Fehler("Das App Bundle lässt sich nicht lesen.");
            }
            Antwort geladen = senden(netz, anfrage(UPLOAD + paket + "/edits/" + kennung + "/bundles?uploadType=media", token)
                .timeout(Duration.ofMinutes(15))
                .header("Content-Type", "application/octet-stream")
                .POST(inhalt), "Bundle hochladen");
            Long versionCode = zahlfeld(geladen.inhalt(), "versionCode");
            if (versionCode == null || versionCode < 1) throw new Fehler("Play hat keinen versionCode gemeldet.");
            senden(netz, anfrage(API + paket + "/edits/" + kennung + "/tracks/" + spur, token)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(spurKoerper(spur, versionCode, status))), "Spur setzen");
            senden(netz, anfrage(API + paket + "/edits/" + kennung + ":commit", token)
                .POST(HttpRequest.BodyPublishers.noBody()), "Bearbeitung abschließen");
            return versionCode;
        } catch (Fehler e) {
            verwerfen(netz, paket, kennung, token);
            throw e;
        }
    }

    /** Öffnet eine Bearbeitung und gibt ihre Kennung zurück. */
    static String bearbeitungOeffnen(Netz netz, String paket, String token) throws Fehler {
        Antwort offen = senden(netz, anfrage(API + paket + "/edits", token).POST(HttpRequest.BodyPublishers.ofString("{}"))
            .header("Content-Type", "application/json"), "Bearbeitung öffnen");
        String kennung = textfeld(offen.inhalt(), "id");
        if (kennung == null || !KENNUNG.matcher(kennung).matches()) throw new Fehler("Play hat keine Bearbeitung geöffnet.");
        return kennung;
    }

    /** Verwirft eine Bearbeitung, ohne Fehler: Eine offene Bearbeitung verfällt bei Play ohnehin von selbst. */
    static void verwerfen(Netz netz, String paket, String kennung, String token) {
        try {
            netz.senden(anfrage(API + paket + "/edits/" + kennung, token).DELETE().build());
        } catch (IOException | RuntimeException ignoriert) {
            // Eine offene Bearbeitung verfällt bei Play von selbst.
        } catch (InterruptedException ignoriert) {
            Thread.currentThread().interrupt();
        }
    }

    static String spurKoerper(String spur, long versionCode, String status) {
        return "{\"track\":\"" + spur + "\",\"releases\":[{\"versionCodes\":[\"" + versionCode + "\"],\"status\":\"" + status + "\"}]}";
    }

    /** Tauscht ein JWT des Dienstkontos (RFC 7523) gegen ein Zugriffstoken. */
    static String zugriffstoken(Netz netz, Dienstkonto konto, Instant jetzt) throws Fehler {
        String koerper = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.UTF_8)
            + "&assertion=" + jwt(konto, jetzt);
        Antwort a = senden(netz, HttpRequest.newBuilder(URI.create(TOKEN_ADRESSE)).timeout(Duration.ofSeconds(60))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(koerper)), "Anmelden bei Google");
        String token = textfeld(a.inhalt(), "access_token");
        if (token == null || token.isEmpty()) throw new Fehler("Google hat kein Zugriffstoken geliefert.");
        return token;
    }

    /** JWT mit RS256 für {@link #BEREICH}, eine Stunde gültig. */
    static String jwt(Dienstkonto konto, Instant jetzt) throws Fehler {
        long iat = jetzt.getEpochSecond();
        String kopf = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}";
        String inhalt = "{\"iss\":\"" + konto.mail() + "\",\"scope\":\"" + BEREICH + "\",\"aud\":\"" + TOKEN_ADRESSE
            + "\",\"iat\":" + iat + ",\"exp\":" + (iat + 3600) + "}";
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        String unsigniert = b64.encodeToString(kopf.getBytes(StandardCharsets.UTF_8)) + "."
            + b64.encodeToString(inhalt.getBytes(StandardCharsets.UTF_8));
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initSign(konto.schluessel());
            s.update(unsigniert.getBytes(StandardCharsets.US_ASCII));
            return unsigniert + "." + b64.encodeToString(s.sign());
        } catch (GeneralSecurityException e) {
            throw new Fehler("Das JWT lässt sich nicht signieren.");
        }
    }

    /** Liest Mailadresse und privaten Schlüssel aus dem JSON-Schlüssel. Andere Token-Adressen lehnt es ab. */
    static Dienstkonto dienstkontoLesen(String json) throws Fehler {
        if (!"service_account".equals(textfeld(json, "type"))) throw new Fehler("Das ist kein Schlüssel eines Dienstkontos.");
        String adresse = textfeld(json, "token_uri");
        if (adresse != null && !adresse.equals(TOKEN_ADRESSE)) throw new Fehler("Unerwartete token_uri im Schlüssel.");
        String mail = textfeld(json, "client_email");
        if (mail == null || !mail.matches("[a-z0-9-]+@[a-z0-9.-]+\\.iam\\.gserviceaccount\\.com")) {
            throw new Fehler("client_email fehlt oder ist kein Dienstkonto.");
        }
        String pem = textfeld(json, "private_key");
        if (pem == null) throw new Fehler("private_key fehlt im Schlüssel.");
        String basis = pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", "").replaceAll("\\s", "");
        try {
            byte[] der = Base64.getDecoder().decode(basis);
            return new Dienstkonto(mail, KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der)));
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            throw new Fehler("private_key ist kein RSA-Schlüssel im PKCS#8-Format.");
        }
    }

    static HttpRequest.Builder anfrage(String adresse, String token) {
        return HttpRequest.newBuilder(URI.create(adresse)).timeout(Duration.ofSeconds(60)).header("Authorization", "Bearer " + token);
    }

    static Antwort senden(Netz netz, HttpRequest.Builder anfrage, String schritt) throws Fehler {
        Antwort a;
        try {
            a = netz.senden(anfrage.build());
        } catch (IOException e) {
            throw new Fehler(schritt + ": keine Verbindung.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Fehler(schritt + ": abgebrochen.");
        }
        if (a.status() / 100 != 2) throw new Fehler(schritt + ": HTTP " + a.status() + "." + begruendung(a.inhalt()));
        return a;
    }

    /**
     * Googles Begründung aus einer Fehlerantwort, als Anhang an den Fehlertext, sonst leer. Nur {@code message} (API) oder
     * {@code error_description} (Anmeldung), nie die ganze Antwort. Eine Zeile, ohne {@link #VERTRAULICH}es, höchstens
     * {@link #GRUND_LAENGE} Zeichen.
     */
    static String begruendung(String inhalt) {
        String text = textfeld(inhalt, "message");
        if (text == null) text = textfeld(inhalt, "error_description");
        if (text == null) return "";
        text = text.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]+", " ").strip();
        if (text.length() > SUCH_LAENGE) text = text.substring(0, SUCH_LAENGE);
        // Vor dem Muster abschneiden, sonst kann eine lange Zeichenkette davor den Kopf verschlucken.
        int pem = text.indexOf("-----BEGIN");
        if (pem >= 0) text = text.substring(0, pem) + "…";
        text = VERTRAULICH.matcher(text).replaceAll("…");
        if (text.length() > GRUND_LAENGE) text = text.substring(0, GRUND_LAENGE);
        return text.isEmpty() ? "" : " Google: " + text;
    }

    /**
     * Erstes Textfeld {@code name} in einem JSON-Objekt, mit den Escapes aus RFC 8259. Reicht für den Schlüssel des
     * Dienstkontos und die Antworten von Google. Ohne regulären Ausdruck, denn der private Schlüssel ist lang.
     */
    static String textfeld(String json, String name) {
        String muster = "\"" + name + "\"";
        for (int von = json.indexOf(muster); von >= 0; von = json.indexOf(muster, von + 1)) {
            int i = leer(json, von + muster.length());
            if (i >= json.length() || json.charAt(i) != ':') continue;
            i = leer(json, i + 1);
            if (i >= json.length() || json.charAt(i) != '"') continue;
            StringBuilder sb = new StringBuilder();
            for (i++; i < json.length(); i++) {
                char c = json.charAt(i);
                if (c == '"') return sb.toString();
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (++i >= json.length()) return null;
                char e = json.charAt(i);
                switch (e) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        if (i + 4 >= json.length()) return null;
                        try {
                            sb.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                        } catch (NumberFormatException x) {
                            return null;
                        }
                        i += 4;
                    }
                    default -> sb.append(e);
                }
            }
            return null;
        }
        return null;
    }

    private static int leer(String json, int i) {
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        return i;
    }

    /** Erstes Zahlenfeld {@code name}, als Zahl oder als Text mit Ziffern. */
    static Long zahlfeld(String json, String name) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(name) + "\"\\s*:\\s*\"?([0-9]{1,18})\"?").matcher(json);
        return m.find() ? Long.parseLong(m.group(1)) : null;
    }
}
