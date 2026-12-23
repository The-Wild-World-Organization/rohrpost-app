#!/usr/bin/env bash
# Version nach dem Merge: sammelt die Schnipsel aus changelog/*.md (ohne README.md), zählt die mittlere Zahl in
# VERSION hoch und setzt einen Abschnitt ganz oben in CHANGELOG.md. Löscht danach die Schnipsel.
#
#   tools/version.sh --pruefen   nur die Form der Schnipsel prüfen (Exit 0/1)
#   tools/version.sh             Version hochzählen (ändert VERSION, CHANGELOG.md, changelog/), schreibt die neue
#                                Version nach stdout, ohne Schnipsel nichts und Exit 0
#   ROHRPOST_DATUM="14. Dezember 2026" überschreibt das Datum (Tests)
set -euo pipefail
cd "$(dirname "$0")/.."

dateien=()
for f in changelog/*.md; do
  [ -e "$f" ] || continue
  [ "$(basename "$f")" = README.md ] && continue
  dateien+=("$f")
done

pruefen() {
  local f z abschnitt ok=0
  for f in "${dateien[@]}"; do
    abschnitt=""; local gesehen=" " inhalt=0
    while IFS= read -r z || [ -n "$z" ]; do
      case "$z" in
        "### Neu"|"### Repariert"|"### Anders")
          case "$gesehen" in *" $z "*) echo "::error::$f: „$z“ kommt doppelt vor"; ok=1 ;; esac
          gesehen="$gesehen$z "; abschnitt=$z ;;
        "- "*) [ -n "$abschnitt" ] || { echo "::error::$f: Zeile mit „- “ vor der ersten Überschrift"; ok=1; }; inhalt=1 ;;
        "  "*) [ "$inhalt" = 1 ] || { echo "::error::$f: eingerückte Zeile ohne „- “ davor"; ok=1; } ;;
        "") ;;
        *) echo "::error::$f: ungültige Zeile „$z“ (erlaubt: ### Neu/Repariert/Anders, „- “, Einrückung)"; ok=1 ;;
      esac
    done < "$f"
    [ "$inhalt" = 1 ] || { echo "::error::$f: kein Eintrag mit „- “"; ok=1; }
  done
  return $ok
}

if [ "${1:-}" = "--pruefen" ]; then pruefen; exit $?; fi
[ "${#dateien[@]}" -gt 0 ] || exit 0
pruefen

alt=$(tr -d '[:space:]' < VERSION)
[[ "$alt" =~ ^([0-9]+)[.]([0-9]+)$ ]] || { echo "::error::VERSION muss Major.Minor sein"; exit 1; }
neu="${BASH_REMATCH[1]}.$((BASH_REMATCH[2] + 1))"

if [ -n "${ROHRPOST_DATUM:-}" ]; then datum=$ROHRPOST_DATUM; else
  monate=(Januar Februar März April Mai Juni Juli August September Oktober November Dezember)
  tag=$(TZ=Europe/Berlin date +%-d); m=$(TZ=Europe/Berlin date +%-m); j=$(TZ=Europe/Berlin date +%Y)
  datum="$tag. ${monate[m-1]} $j"
fi

abschnitt=$(mktemp); trap 'rm -f "$abschnitt"' EXIT
echo "## $neu · $datum" > "$abschnitt"
for titel in Neu Repariert Anders; do
  # Zeilen aus allen Schnipseln unter dieser Überschrift, Dateien in Namensreihenfolge
  zeilen=$(for f in "${dateien[@]}"; do
    awk -v t="### $titel" '/^### /{an=($0==t); next} an && NF {print}' "$f"
  done)
  [ -n "$zeilen" ] && printf '\n### %s\n\n%s\n' "$titel" "$zeilen" >> "$abschnitt"
done

erste=$(grep -n '^## ' CHANGELOG.md | head -1 | cut -d: -f1)
{ head -n $((erste - 1)) CHANGELOG.md; cat "$abschnitt"; echo; tail -n +"$erste" CHANGELOG.md; } > CHANGELOG.md.neu
mv CHANGELOG.md.neu CHANGELOG.md
echo "$neu" > VERSION
rm -f "${dateien[@]}"
echo "$neu"
