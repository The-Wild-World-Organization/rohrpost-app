'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const { quellen, antworten } = require('../seite');
const { farbenCss } = require('../farben');

const woher = quellen(false);
const holen = async (adresse) => {
  const a = antworten(adresse, woher);
  return { status: a.status, art: a.headers.get('content-type'), richtlinie: a.headers.get('content-security-policy'), text: await a.text() };
};

test('Die Seiten laden alles, worauf sie verweisen, mit strenger Richtlinie', async () => {
  for (const seite of ['ui/index.html', 'anruf/index.html']) {
    const start = `app://rohrpost/${seite}`;
    const html = await holen(start);
    assert.strictEqual(html.status, 200);
    assert.match(html.richtlinie, /default-src 'none'; script-src 'self'; style-src 'self'/);
    for (const [, ziel] of html.text.matchAll(/(?:href|src)="([^"]+)"/g)) {
      assert.strictEqual((await holen(new URL(ziel, start).href)).status, 200, `${seite}: ${ziel}`);
    }
  }
  assert.strictEqual((await holen('app://rohrpost/schrift/nunito.ttf')).art, 'font/ttf');
});

test('Andere Dateien gibt es über app:// nicht', async () => {
  for (const adresse of ['app://rohrpost/main.js', 'app://rohrpost/anruf/preload.js', 'app://rohrpost/ui/../main.js',
    'app://rohrpost/ui/%2e%2e/main.js', 'app://rohrpost/constructor', 'app://anders/ui/index.html', 'file:///etc/hosts', 'kaputt']) {
    assert.strictEqual((await holen(adresse)).status, 404, adresse);
  }
});

test('Farben und Schriftstufen kommen aus dem Regelwerk', () => {
  const css = farbenCss(fs.readFileSync(woher.regelwerk, 'utf8'));
  const [hell, dunkel] = css.split('@media (prefers-color-scheme: dark)');
  assert.match(hell, /--grund: #F7F6F3;/);
  assert.match(dunkel, /--grund: #1B1F26;/);
  assert.match(hell, /--auflegen-rot: #B3261E;/);
  assert.match(hell, /--rund-mittel: 16px;/);
  assert.match(hell, /--schrift-body-medium: 600 13\.76px\/18\.92px/);
  // Jede im Stil benutzte Variable gibt es auch.
  const stil = fs.readFileSync(require.resolve('../ui/stil.css'), 'utf8');
  for (const [, name] of stil.matchAll(/var\((--[\w-]+)\)/g)) assert.ok(hell.includes(`${name}:`), name);
});
