'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const { MODULE, ANGABEN, paketfamilie, manifest, lizenzUebersicht } = require('../bau/paket');
const { startplan } = require('../kern');

const vorlage = fs.readFileSync(path.join(__dirname, '..', 'msix', 'AppxManifest.xml'), 'utf8');

test('Die Paketfamilie stimmt mit der Rechnung von Windows überein', () => {
  const microsoft = 'CN=Microsoft Corporation, O=Microsoft Corporation, L=Redmond, S=Washington, C=US';
  assert.strictEqual(paketfamilie('X', microsoft), 'X_8wekyb3d8bbwe');
});

test('Das Manifest hat keine Lücken und nur freigegebene Fähigkeiten', () => {
  const text = manifest(vorlage, { ...ANGABEN, version: '1.2.0.0' });
  assert.ok(!/\{\{\w+\}\}/.test(text));
  assert.deepStrictEqual([...text.matchAll(/Capability Name="(\w+)"/g)].map((t) => t[1]), ['runFullTrust', 'microphone']);
  assert.throws(() => manifest(vorlage, {}), /ohne Wert/);
});

test('Die Java-Laufzeit hat alle Module, die auch die bisherige App mitnimmt', () => {
  const gradle = fs.readFileSync(path.join(__dirname, '..', '..', 'desktop', 'build.gradle.kts'), 'utf8');
  const genannt = [.../\bmodules\(([^)]*)\)/.exec(gradle)[1].matchAll(/"([^"]+)"/g)].map((t) => t[1]);
  assert.ok(genannt.length > 0);
  for (const modul of genannt) assert.ok(MODULE.includes(modul), modul);
});

test('Im Paket startet der Kern mit der beigelegten Laufzeit', () => {
  const plan = startplan({ paket: path.join('r', 'resources'), plattform: 'win32', beispiel: true });
  assert.strictEqual(plan.programm, path.join('r', 'resources', 'kern', 'laufzeit', 'bin', 'java.exe'));
  assert.deepStrictEqual(plan.argumente.slice(-2), ['de.m3n5ch.rohrpost.desktop.helfer.HelferKt', '--beispiel']);
  assert.strictEqual(plan.argumente[1], path.join('r', 'resources', 'kern', 'lib', '*'));
});

test('Die Lizenzübersicht im Paket verweist auf keine Dateien der bisherigen App', () => {
  const ordner = path.join(__dirname, '..', '..', 'desktop', 'paket-ressourcen', 'common', 'lizenzen');
  const text = lizenzUebersicht(fs.readFileSync(path.join(ordner, 'LIESMICH.md'), 'utf8'));
  assert.ok(!/\.\.\/(ringrtc|whisper)|runtime\\legal/.test(text));
  assert.ok(text.includes('QUELLSTAND.txt') && text.includes('`org.signal`'));
});

test('Das Paket lässt sich nicht über Chromium fernsteuern', () => {
  const haupt = fs.readFileSync(path.join(__dirname, '..', 'main.js'), 'utf8');
  assert.match(haupt, /if \(app\.isPackaged\) \{\s+for \(const schalter of \['remote-debugging-port', 'remote-debugging-pipe'\]\) app\.commandLine\.removeSwitch/);
});
