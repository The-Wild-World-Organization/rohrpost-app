'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { medium, STUECK } = require('../medium');

const kennung = '0123456789abcdef0123456789abcdef';
const datei = Buffer.from(Array.from({ length: STUECK * 2 + 100 }, (_, i) => i % 251));

function kern(art = 'video/mp4') {
  const rufe = [];
  return {
    rufe,
    befehl: async (name, { ab, laenge, konto }) => {
      rufe.push({ name, ab, laenge, konto });
      return { ok: true, wert: { art, gesamt: datei.length, daten: datei.subarray(ab, ab + laenge).toString('base64') } };
    },
  };
}
const anfrage = (range, pfad = `/medium/a%20b/${kennung}`) => new Request(`app://rohrpost${pfad}`, { headers: range ? { range } : {} });
const bytes = async (antwort) => Buffer.from(await antwort.arrayBuffer());

test('Ohne Bereich kommt die ganze Datei in Stücken', async () => {
  const k = kern();
  const antwort = await medium(anfrage(), k);
  assert.strictEqual(antwort.status, 200);
  assert.strictEqual(antwort.headers.get('content-type'), 'video/mp4');
  assert.strictEqual(antwort.headers.get('cache-control'), 'no-store');
  assert.ok((await bytes(antwort)).equals(datei));
  assert.ok(k.rufe.every((r) => r.laenge <= STUECK && r.konto === 'a b'));
});

test('Ein Bereich liefert genau ihn', async () => {
  for (const [range, von, bis] of [['bytes=10-19', 10, 19], [`bytes=${STUECK - 5}-`, STUECK - 5, datei.length - 1], ['bytes=-7', datei.length - 7, datei.length - 1]]) {
    const antwort = await medium(anfrage(range), kern());
    assert.strictEqual(antwort.status, 206);
    assert.strictEqual(antwort.headers.get('content-range'), `bytes ${von}-${bis}/${datei.length}`);
    assert.strictEqual(antwort.headers.get('content-length'), String(bis - von + 1));
    assert.ok((await bytes(antwort)).equals(datei.subarray(von, bis + 1)), range);
  }
});

test('Unsinn wird abgewiesen', async () => {
  assert.strictEqual((await medium(anfrage(`bytes=${datei.length}-`), kern())).status, 416);
  assert.strictEqual((await medium(anfrage('kaputt'), kern())).status, 416);
  assert.strictEqual((await medium(anfrage(null, '/medium/a/zzz'), kern())).status, 404);
  assert.strictEqual((await medium(anfrage(), kern('text/html'))).status, 404);
  assert.strictEqual((await medium(anfrage(), { befehl: async () => ({ ok: false }) })).status, 404);
  assert.strictEqual((await medium(anfrage(), null)).status, 404);
});
