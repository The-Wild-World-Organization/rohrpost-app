#!/usr/bin/env bash
# Leiser Check: dieselben Prüfungen wie die CI (.github/workflows/ci.yml), aber knapp ausgegeben.
# Grün: eine Zeile. Rot: je fehlerhaftem Schritt höchstens 20 Fehlerzeilen. Exit 0 oder 1.
#
#   tools/check.sh                  alles wie die CI (ohne Upload)
#   tools/check.sh --ohne-android   nur Kern und Server (etwa ohne Android-SDK)
#   tools/check.sh --laut           volle Ausgabe jedes Schritts
#
# Mit ROHRPOST_TEST_DB laufen die Server-Tests zusätzlich gegen diese MariaDB (Name mit _ci_ oder test).
# Ohne Netz zu services.gradle.org wird die Prüfung des Wrappers übersprungen und das gemeldet.
set -u

laut=0
android=1
for arg in "$@"; do
  case "$arg" in
    --laut) laut=1 ;;
    --ohne-android) android=0 ;;
    -h|--help) sed -n 2,10p "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "check: unbekannte Option $arg (--laut, --ohne-android)"; exit 1 ;;
  esac
done

cd "$(dirname "$0")/.." || exit 1
gradle=(./gradlew --console=plain -q)
[ "$laut" = 1 ] && gradle=(./gradlew --console=plain)
logs=$(mktemp -d)
trap 'rm -rf "$logs"' EXIT
touch "$logs/start"

rot=0
hinweise=()

schritt() {
  # schritt <name> <befehl…>: führt aus, merkt Fehler, zeigt nur bei Rot einen Auszug.
  local name=$1; shift
  local log="$logs/$(printf "%s" "$name" | tr -c 'a-zA-Z0-9' '_').log"
  if [ "$laut" = 1 ]; then
    echo "== $name"
    "$@" 2>&1 | tee "$log"
    local code=${PIPESTATUS[0]}
  else
    "$@" >"$log" 2>&1
    local code=$?
  fi
  if [ "$code" -ne 0 ]; then
    rot=1
    echo "ROT: $name (Exit $code)"
    if [ "$laut" = 0 ]; then
      local auszug
      auszug=$(grep -E 'FAILED|FAILURE|What went wrong|^e: |error:|Error:|Exception|expected|::error::|FEHLER' "$log" | head -20)
      [ -n "$auszug" ] || auszug=$(tail -20 "$log")
      echo "$auszug" | sed 's/^/  /'
    fi
  fi
}

wrapper() {
  local eigenschaften=gradle/wrapper/gradle-wrapper.properties version basis jar_soll zip_soll
  version=$(sed -nE 's|^distributionUrl=.*/gradle-([0-9][0-9.]*)-bin[.]zip$|\1|p' "$eigenschaften")
  [ -n "$version" ] || { echo "::error::distributionUrl zeigt nicht auf eine -bin.zip"; return 1; }
  grep -qxF "distributionUrl=https\\://services.gradle.org/distributions/gradle-$version-bin.zip" "$eigenschaften" \
    || { echo "::error::distributionUrl zeigt nicht auf services.gradle.org"; return 1; }
  basis=https://services.gradle.org/distributions/gradle-$version
  # Nur ohne Verbindung (HTTP-Code 000) gilt der Schritt als übersprungen, jede andere Antwort außer 200 ist rot.
  holen() {
    local antwort code
    antwort=$(curl -sL --retry 2 -w '\n%{http_code}' "$1")
    code=${antwort##*$'\n'}
    [ "$code" = 000 ] && return 2
    [ "$code" = 200 ] || { echo "::error::$1 antwortet mit HTTP $code" >&2; return 1; }
    echo "${antwort%$'\n'*}"
  }
  jar_soll=$(holen "$basis-wrapper.jar.sha256"); local a=$?
  [ "$a" = 0 ] && { zip_soll=$(holen "$basis-bin.zip.sha256"); a=$?; }
  [ "$a" = 2 ] && { echo "offline"; return 0; }
  [ "$a" = 0 ] || return 1
  [ "$(sha256sum gradle/wrapper/gradle-wrapper.jar | cut -d' ' -f1)" = "$jar_soll" ] \
    || { echo "::error::gradle-wrapper.jar ist nicht der offizielle Wrapper von Gradle $version"; return 1; }
  [ "$(sed -nE 's/^distributionSha256Sum=([0-9a-f]{64})$/\1/p' "$eigenschaften")" = "$zip_soll" ] \
    || { echo "::error::distributionSha256Sum fehlt oder passt nicht zu Gradle $version"; return 1; }
}

pruefsummen() {
  local datei=gradle/verification-metadata.xml
  [ -f "$datei" ] || { echo "::error::$datei fehlt"; return 1; }
  grep -q "<verify-metadata>true</verify-metadata>" "$datei" || { echo "::error::verify-metadata ist aus"; return 1; }
  if grep -Eq "<trust (group|name|version)=" "$datei"; then echo "::error::$datei nimmt Gruppen oder Module aus"; return 1; fi
}

geheimnisse() {
  if git ls-files | grep -Ei "[.](jks|keystore|p12|pfx|pem|key|apk|aab)$|(^|/)[.]env|(^|/)google-services[.]json$"; then
    echo "::error::Im Repo liegen Dateien, die dort nie liegen dürfen (AGENTS.md, Regel 3)"; return 1
  fi
}

schritt "Gradle-Wrapper" wrapper
grep -qx offline "$logs/Gradle_Wrapper.log" 2>/dev/null && hinweise+=("Wrapper offline ungeprüft")
schritt "Gradle-Prüfsummen" pruefsummen
schritt "Geheimnisse" geheimnisse
schritt "Neuigkeiten-Schnipsel" tools/version.sh --pruefen
[ -f tools/test_feed_nachtrag.py ] && schritt "Feed-Nachtrag" python3 -I tools/test_feed_nachtrag.py
# Die Tests brauchen nur Node, keine Pakete. Die CI prüft zusätzlich mit "npm ci", ob die Lockdatei passt.
if command -v node >/dev/null; then
  schritt "Tests PC-Oberfläche" bash -c 'cd desktop-electron && node --test'
else
  hinweise+=("PC-Oberfläche ungeprüft, Node fehlt")
fi
[ -f tools/oeffentlich.py ] && schritt "Öffentlicher Stand" python3 tools/oeffentlich.py "$logs/oeffentlich"
# Wie die CI zuerst gegen H2, auch wenn ROHRPOST_TEST_DB gesetzt ist.
schritt "Tests Kern und Server" env -u ROHRPOST_TEST_DB "${gradle[@]}" :kern:allTests :server:test :desktop:test
if [ -n "${ROHRPOST_TEST_DB:-}" ]; then
  schritt "Server-Tests gegen MariaDB" "${gradle[@]}" :server:test --rerun
fi
if [ "$android" = 1 ]; then
  schritt "Android bauen, testen, Lint" "${gradle[@]}" :android:assembleDebug :android:bundleDebug :android:testDebugUnitTest :android:lintDebug
  schritt "Bibliotheken für Windows" "${gradle[@]}" :android:alleSystemeAufloesen :desktop:alleSystemeAufloesen
else
  hinweise+=("Android ausgelassen")
fi
serverpaket() {
  "${gradle[@]}" :server:installDist || return 1
  local paket=server/build/install/server
  [ -x "$paket/bin/server" ] && [ -f "$paket/BAUSTAND" ] || { echo "::error::Serverpaket unvollständig"; return 1; }
}
schritt "Serverpaket" serverpaket

# Testzahl nur aus Berichten, die dieser Lauf geschrieben hat (aktuelle Gradle-Aufgaben schreiben keine).
zahl() {
  local dirs=(kern/build/test-results server/build/test-results desktop/build/test-results)
  [ "$android" = 1 ] && dirs+=(android/build/test-results)
  find "${dirs[@]}" -name 'TEST-*.xml' -newer "$logs/start" 2>/dev/null \
    | xargs -r grep -ho '<testsuite [^>]*' \
    | sed -nE "s/.* $1=\"([0-9]+)\".*/\1/p" | awk '{s+=$1} END {print s+0}'
}

if [ "$rot" = 0 ]; then
  n=$(zahl tests)
  if [ "$n" = 0 ]; then zeile="check grün: Tests unverändert grün (Gradle aktuell)"; else zeile="check grün: $n Tests"; fi
  [ "$android" = 1 ] && zeile="$zeile, Lint ok"
  [ "${#hinweise[@]}" -gt 0 ] && zeile="$zeile ($(IFS=,; echo "${hinweise[*]}" | sed 's/,/, /g'))"
  echo "$zeile"
  exit 0
fi
echo "check rot"
exit 1
