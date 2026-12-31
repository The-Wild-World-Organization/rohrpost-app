'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { EventEmitter } = require('node:events');
const { PassThrough } = require('node:stream');
const { Kern, javaProgramm } = require('../kern');
const { signaleAus, nachrichtAus, ausgang, tongeraete, MAX_ICE } = require('../anruf/signale');

function nachbau() {
  const p = new EventEmitter();
  Object.assign(p, { stdin: new PassThrough(), stdout: new PassThrough(), exitCode: null });
  return p;
}

test('Antworten finden ihren Befehl, Ereignisse gehen weiter, das Ende beantwortet Offenes', async () => {
  const p = nachbau();
  const ereignisse = [];
  const kern = new Kern(p, (e) => ereignisse.push(e));
  const eins = kern.befehl('gespraeche');
  const zwei = kern.befehl('turn');
  p.stdout.write('{"ereignis":"geaendert"}\nkaputt\n{"id":1,"ok":true,"wert":[1]}\n');
  assert.deepStrictEqual(await eins, { ok: true, wert: [1] });
  p.emit('exit');
  assert.deepStrictEqual(await zwei, { ok: false });
  assert.deepStrictEqual(ereignisse.map((e) => e.ereignis), ['geaendert', 'stand']);
});

test('JAVA_HOME geht vor dem Suchpfad', () => {
  assert.strictEqual(javaProgramm({}, 'linux'), 'java');
  assert.match(javaProgramm({ JAVA_HOME: '/opt/jdk' }, 'linux'), /opt.jdk.bin.java$/);
});

const klasse = (...felder) => class { constructor(...w) { felder.forEach((f, i) => { this[f] = w[i]; }); } };
const ringrtc = {
  CallingMessage: class {},
  OfferMessage: klasse('callId', 'type', 'opaque'),
  AnswerMessage: klasse('callId', 'opaque'),
  IceCandidateMessage: klasse('callId', 'opaque'),
  HangupMessage: klasse('callId', 'type', 'deviceId'),
  BusyMessage: klasse('callId'),
};

test('Signale gehen hin und zurück, auch Kennungen mit gesetztem obersten Bit', () => {
  const angebot = nachrichtAus(ringrtc, { art: 'ANGEBOT', anruf: '-5', daten: ['AQID'], video: false });
  assert.strictEqual(angebot.offer.callId, 2n ** 64n - 5n);
  const [signal] = signaleAus({ ...angebot, destinationDeviceId: 1 });
  assert.deepStrictEqual(signal, { art: 'ANGEBOT', anruf: '-5', daten: ['AQID'], ziel: 1, video: false });
  const ice = Array.from({ length: MAX_ICE + 1 }, () => ({ callId: 7n, opaque: new Uint8Array([1]) }));
  assert.deepStrictEqual(signaleAus({ iceCandidates: ice }).map((s) => s.daten.length), [MAX_ICE, 1]);
  assert.strictEqual(nachrichtAus(ringrtc, { art: 'UNBEKANNT', anruf: '1', daten: [] }), null);
});

test('Ausgang eines Anrufs wie am Handy', () => {
  assert.strictEqual(ausgang(true, false, false, 'RemoteHangup'), 'VERPASST');
  assert.strictEqual(ausgang(true, false, false, 'LocalHangup'), 'ABGELEHNT');
  assert.strictEqual(ausgang(true, false, false, 'RemoteHangupAccepted'), null);
  assert.strictEqual(ausgang(false, false, false, 'RemoteBusy'), 'BESETZT');
  assert.strictEqual(ausgang(false, true, true, 'RemoteHangup'), 'GESPROCHEN');
});

test('Tongeräte: Gespräche vor Standard vor den übrigen, jedes einmal', () => {
  const devices = [{ uniqueId: 'a' }, { uniqueId: 'b' }, { uniqueId: 'c' }];
  const defaults = { communicationsDevice: { uniqueId: 'c' }, consoleDevice: { uniqueId: 'b' }, device: { uniqueId: 'weg' } };
  assert.deepStrictEqual(tongeraete({ devices, defaults }), ['c', 'b', 'a']);
  assert.deepStrictEqual(tongeraete({ devices, defaults: {} }), ['a', 'b', 'c']);
  assert.deepStrictEqual(tongeraete(undefined), []);
});
