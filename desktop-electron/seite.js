'use strict';
// Eigenes Protokoll app://rohrpost/ statt file://: Die Fenster erreichen nur die hier genannten Dateien.
const fs = require('node:fs');
const path = require('node:path');
const { farbenCss } = require('./farben');

const URSPRUNG = 'app://rohrpost';
const RICHTLINIE = "default-src 'none'; script-src 'self'; style-src 'self'; font-src 'self'; img-src data:; media-src 'self'; "
  + "base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
const EIGENE = {
  '/ui/index.html': 'text/html; charset=utf-8',
  '/ui/app.js': 'text/javascript; charset=utf-8',
  '/ui/zusaetze.js': 'text/javascript; charset=utf-8',
  '/ui/medien.js': 'text/javascript; charset=utf-8',
  '/ui/stil.css': 'text/css; charset=utf-8',
  '/anruf/index.html': 'text/html; charset=utf-8',
};

/** Farben und Schrift kommen aus `gestaltung` und der Android-App, im Paket aus dem Ordner `resources`. */
function quellen(paketiert, ressourcen) {
  if (paketiert) {
    return { regelwerk: path.join(ressourcen, 'gestaltung', 'Regelwerk.kt'), schrift: path.join(ressourcen, 'gestaltung', 'nunito.ttf') };
  }
  const wurzel = path.join(__dirname, '..');
  return {
    regelwerk: path.join(wurzel, 'gestaltung', 'src', 'main', 'kotlin', 'de', 'm3n5ch', 'rohrpost', 'gestaltung', 'Regelwerk.kt'),
    schrift: path.join(wurzel, 'android', 'src', 'main', 'res', 'font', 'nunito.ttf'),
  };
}

function antworten(adresse, woher) {
  let url;
  try {
    url = new URL(adresse);
  } catch {
    return new Response(null, { status: 404 });
  }
  if (url.protocol !== 'app:' || url.host !== 'rohrpost') return new Response(null, { status: 404 });
  const liefern = (inhalt, art) => new Response(inhalt, {
    headers: { 'Content-Type': art, 'Content-Security-Policy': RICHTLINIE, 'X-Content-Type-Options': 'nosniff' },
  });
  try {
    if (url.pathname === '/ui/farben.css') return liefern(farbenCss(fs.readFileSync(woher.regelwerk, 'utf8')), 'text/css; charset=utf-8');
    if (url.pathname === '/schrift/nunito.ttf') return liefern(fs.readFileSync(woher.schrift), 'font/ttf');
    if (Object.hasOwn(EIGENE, url.pathname)) {
      return liefern(fs.readFileSync(path.join(__dirname, url.pathname)), EIGENE[url.pathname]);
    }
  } catch {
    // Datei fehlt: wie unbekannt.
  }
  return new Response(null, { status: 404 });
}

module.exports = { URSPRUNG, RICHTLINIE, quellen, antworten };
