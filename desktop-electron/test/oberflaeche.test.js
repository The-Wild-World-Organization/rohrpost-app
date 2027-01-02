'use strict';
// Prüft die drei Skripte, die sonst nur in Electron laufen, gegen Nachbauten von Electron, RingRTC und Seite.
const test = require('node:test');
const assert = require('node:assert');
const { EventEmitter } = require('node:events');
const fs = require('node:fs');
const Module = require('node:module');
const path = require('node:path');
const vm = require('node:vm');

const ruhe = async () => { for (let i = 0; i < 20; i++) await new Promise((f) => setImmediate(f)); };

/** Lädt `datei` frisch, `ersatz` steht dabei für die genannten Module. */
function laden(datei, ersatz) {
  const voll = path.join(__dirname, '..', datei);
  const echt = Module._load;
  delete require.cache[voll];
  Module._load = (name, ...rest) => (name in ersatz ? ersatz[name] : echt(name, ...rest));
  try {
    require(voll);
  } finally {
    Module._load = echt;
  }
}

class Element {
  constructor() {
    Object.assign(this, { hidden: false, textContent: '', value: '', kinder: [], hoerer: {}, scrollTop: 0, scrollHeight: 0, clientHeight: 100, dataset: {} });
  }
  addEventListener(art, f) { this.hoerer[art] = f; }
  append(...k) {
    for (const kind of k) if (kind instanceof Element) kind.eltern = this;
    this.kinder.push(...k);
  }
  remove() { this.eltern?.kinder.splice(this.eltern.kinder.indexOf(this), 1); }
  replaceChildren(...k) {
    for (const kind of k) if (kind instanceof Element) kind.eltern = this;
    this.kinder = k;
    this.scrollHeight = k.length * 50;
    this.scrollTop = 0;
  }
  get lastElementChild() {
    return this.kinder.length ? { scrollIntoView: () => { this.scrollTop = Math.max(0, this.scrollHeight - this.clientHeight); } } : null;
  }
  getContext() { return { fillRect() {} }; }
  focus() {}
}

function seite() {
  const elemente = new Map();
  return {
    getElementById: (id) => elemente.get(id) ?? elemente.set(id, new Element()).get(id),
    createElement: () => new Element(),
    hasFocus: () => true,
    hoerer: {},
    addEventListener(art, f) { this.hoerer[art] = f; },
  };
}

// --- Anruffenster -------------------------------------------------------------------------------------------

function anruffenster({ befehl = () => ({ ok: true }), eingang, ausgang, setzen = async () => {} } = {}) {
  const ipc = new EventEmitter();
  const gesendet = [];
  const befehle = [];
  const electron = {
    ipcRenderer: {
      on: (k, f) => ipc.on(k, f),
      send: (...a) => gesendet.push(a),
      invoke: async (kanal, name, felder) => {
        if (kanal === 'kern:stand') return { stand: 'bereit', geraet: 2 };
        befehle.push({ name, ...felder });
        if (name === 'turn') return befehl(name, felder) ?? { ok: true, wert: [] };
        return befehl(name, felder);
      },
    },
  };
  const rtc = { aufgelegt: [], weiter: [], angenommen: [] };
  const RingRTC = {
    getAudioInputs: () => eingang,
    getAudioOutputs: () => ausgang,
    setAudioInputById: setzen,
    setAudioOutputById: setzen,
    proceed: (id) => rtc.weiter.push(id),
    accept: (id) => rtc.angenommen.push(id),
    hangup: (id) => { rtc.aufgelegt.push(id); rtc.beimAuflegen?.(); },
    handleCallingMessage() {},
  };
  const CallState = { Prering: 'idle', Ringing: 'ringing', Accepted: 'connected', Reconnecting: 'connecting', Ended: 'ended' };
  const leer = class {};
  const ringrtc = {
    RingRTC, CallState, CallEndReason: ['LocalHangup', 'RemoteHangup'], DataMode: { Normal: 1 },
    CallingMessage: leer, OfferMessage: leer, AnswerMessage: leer, IceCandidateMessage: leer, HangupMessage: leer, BusyMessage: leer,
  };
  globalThis.document = seite();
  let geladen;
  globalThis.window = { addEventListener: (_n, f) => { geladen = f; } };
  laden('anruf/preload.js', { electron, '@signalapp/ringrtc': ringrtc });
  geladen();
  const el = globalThis.document.getElementById;
  const anruf = (mehr = {}) => ({
    callId: 7n, remoteUserId: 'k', isIncoming: true, isVideoCall: false, state: CallState.Prering, setOutgoingAudioMuted() {},
    wird(state, endedReason) { Object.assign(this, { state, endedReason }); this.handleStateChanged?.(); }, ...mehr,
  });
  return { ipc, gesendet, befehle, RingRTC, rtc, el, anruf };
}
const TURN = (name) => ({ ok: true, wert: name === 'turn' ? [{ urls: ['turn:beispiel.invalid'] }] : undefined });
const angebot = { ereignis: 'anrufsignal', art: 'ANGEBOT', anruf: '7', daten: ['AQID'], konto: 'k', name: 'Mia', eigenesGeraet: 2, alterMs: 0, identitaet: '', eigeneIdentitaet: '' };

test('Ein eingehender Anruf zeigt den Namen aus dem Signal, annehmen geht erst, wenn es klingelt', async () => {
  const f = anruffenster({ befehl: TURN });
  f.ipc.emit('kern:ereignis', {}, angebot);
  const call = f.anruf();
  const fertig = f.RingRTC.handleIncomingCall(call);
  assert.strictEqual(f.el('name').textContent, 'Mia');
  assert.strictEqual(f.el('annehmen').hidden, true);
  assert.strictEqual(await fertig, true);
  call.wird('ringing');
  assert.strictEqual(f.el('annehmen').hidden, false);
});

test('Endet ein Anruf sofort wieder, bleibt nichts hängen und der nächste eigene Anruf geht', async () => {
  const f = anruffenster({ befehl: TURN });
  await ruhe();
  const call = f.anruf();
  const fertig = f.RingRTC.handleIncomingCall(call);
  call.wird('ended', 1);
  await fertig;
  await f.RingRTC.handleStartCall(call);
  assert.deepStrictEqual(f.rtc.weiter, [], 'Ein beendeter Anruf geht nicht weiter');
  assert.strictEqual(f.befehle.find((b) => b.name === 'anrufVermerken')?.ausgang, 'VERPASST');
  let gestartet = 0;
  f.RingRTC.startOutgoingCall = () => { gestartet++; return f.anruf({ isIncoming: false }); };
  f.ipc.emit('anruf:starten', {}, { konto: 'k', name: 'Mia' });
  assert.strictEqual(gestartet, 1);
});

test('Ein Gerät, das sich nicht wählen lässt, beendet den Anruf nicht, das nächste kommt dran', async () => {
  const versucht = [];
  const liste = { devices: [{ uniqueId: 'a' }, { uniqueId: 'b' }], defaults: { communicationsDevice: { uniqueId: 'b' } } };
  const f = anruffenster({ befehl: TURN, eingang: liste, ausgang: liste, setzen: async (id) => { versucht.push(id); if (id === 'b' || versucht.length > 2) throw new Error('belegt'); } });
  assert.strictEqual(await f.RingRTC.handleStartCall(f.anruf()), true);
  assert.deepStrictEqual(versucht, ['b', 'a', 'b', 'a']);
  assert.deepStrictEqual(f.rtc.weiter, [7n]);
});

test('Beim Beenden legt das Fenster auf und meldet sich erst nach Signal und Vermerk', async () => {
  const offen = {};
  const f = anruffenster({ befehl: (name) => new Promise((ok) => { offen[name] = () => ok({ ok: true }); }) });
  const call = f.anruf();
  f.RingRTC.handleIncomingCall(call);
  f.rtc.beimAuflegen = () => {
    call.wird('ended', 0);
    f.RingRTC.handleOutgoingSignaling('k', { hangup: { callId: 7n, type: 0 } });
  };
  const gemeldet = () => f.gesendet.some(([k]) => k === 'anruf:beendet');
  f.ipc.emit('anruf:beenden');
  await ruhe();
  assert.deepStrictEqual(f.rtc.aufgelegt, [7n]);
  offen.anrufSignal();
  await ruhe();
  assert.strictEqual(gemeldet(), false, 'Der Vermerk steht noch aus');
  offen.anrufVermerken();
  await ruhe();
  assert.strictEqual(gemeldet(), true);
});

test('Ohne Anruf meldet sich das Fenster beim Beenden sofort', async () => {
  const f = anruffenster();
  f.ipc.emit('anruf:beenden');
  await ruhe();
  assert.ok(f.gesendet.some(([k]) => k === 'anruf:beendet'));
  assert.deepStrictEqual(f.rtc.aufgelegt, []);
});

// --- Hauptprozess -------------------------------------------------------------------------------------------

async function hauptprozess() {
  const fenster = [];
  class BrowserWindow extends EventEmitter {
    #zu = false;
    #web = Object.assign(new EventEmitter(), { gesendet: [], setWindowOpenHandler() {}, send(...a) { this.gesendet.push(a); } });
    constructor() { super(); this.gerufen = []; fenster.push(this); }
    // Wie in Electron: Nach dem Zerstören wirft jeder Zugriff.
    get webContents() { if (this.#zu) throw new TypeError('Object has been destroyed'); return this.#web; }
    isDestroyed() { return this.#zu; }
    destroy() { this.#zu = true; this.emit('closed'); }
    isMinimized() { return true; }
    removeMenu() {}
    loadURL(adresse) { this.adresse = adresse; }
    show() { this.gerufen.push('show'); }
    hide() {}
    restore() { this.gerufen.push('restore'); }
    focus() { this.gerufen.push('focus'); }
  }
  const app = new EventEmitter();
  const lauf = { beendet: 0, kernBeendet: 0, befehle: [], felder: [], geoeffnet: [] };
  const dialog = { showSaveDialog: async (_f, wahl) => ({ canceled: false, filePath: wahl.defaultPath }) };
  Object.assign(app, {
    setPath() {}, getPath: () => '/x', requestSingleInstanceLock: () => true, whenReady: () => Promise.resolve(),
    quit() {
      let gehalten = false;
      app.emit('before-quit', { preventDefault: () => { gehalten = true; } });
      if (!gehalten) lauf.beendet++;
    },
  });
  const ipcMain = new EventEmitter();
  const griffe = {};
  ipcMain.handle = (k, f) => { griffe[k] = f; };
  let netzfilter;
  const session = { defaultSession: {
    setSpellCheckerEnabled() {}, setSpellCheckerLanguages() {}, setPermissionRequestHandler() {}, setPermissionCheckHandler() {},
    webRequest: { onBeforeRequest(f) { netzfilter = f; } },
  } };
  const protocol = { registerSchemesAsPrivileged() {}, handle() {} };
  let ereignis;
  class Kern {
    constructor(_p, f) { ereignis = f; }
    befehl(name, felder) {
      lauf.befehle.push(name);
      lauf.felder.push(felder);
      return Promise.resolve(name === 'speichername' ? { ok: true, wert: '../bericht.pdf' } : { ok: true });
    }
    beenden() { lauf.kernBeendet++; return Promise.resolve(); }
  }
  laden('main.js', { electron: { app, BrowserWindow, dialog, ipcMain, protocol, session, shell: { openExternal: async (a) => { lauf.geoeffnet.push(a); } } }, './kern': { Kern, starteProzess: () => null } });
  await ruhe();
  const [chat, anruf] = fenster;
  const von = (f, url = f.adresse) => ({ sender: f.webContents, senderFrame: { url } });
  return { app, chat, anruf, ipcMain, griffe, lauf, von, netzfilter: (url) => { let a; netzfilter({ url }, (w) => { a = w; }); return !a.cancel; }, ereignis: (e) => ereignis(e) };
}

test('Schließt man das Chatfenster, wartet das Beenden auf das Auflegen', async () => {
  const h = await hauptprozess();
  const web = h.anruf.webContents;
  const vom = h.von(h.anruf);
  h.chat.destroy();
  assert.deepStrictEqual(web.gesendet, [['anruf:beenden']]);
  assert.deepStrictEqual([h.lauf.beendet, h.lauf.kernBeendet], [0, 0]);
  assert.deepStrictEqual(await h.griffe['kern:befehl'](vom, 'anrufSignal', {}), { ok: true }, 'Das Auflegen geht noch hinaus');
  h.ipcMain.emit('anruf:beendet', vom);
  assert.strictEqual(h.lauf.beendet, 0, 'Erst muss der Kern fertig sein');
  await ruhe();
  assert.deepStrictEqual([h.lauf.beendet, h.lauf.kernBeendet, h.anruf.isDestroyed()], [1, 1, true]);
});

test('Antwortet das Anruffenster nicht, endet Rohrpost nach kurzer Zeit trotzdem', async (t) => {
  const h = await hauptprozess();
  t.mock.timers.enable({ apis: ['setTimeout'] });
  h.app.quit();
  assert.strictEqual(h.lauf.beendet, 0);
  t.mock.timers.tick(2_500);
  await ruhe();
  assert.deepStrictEqual([h.lauf.beendet, h.lauf.kernBeendet], [1, 1]);
});

test('Ein zweiter Start holt das offene Fenster nach vorn', async () => {
  const h = await hauptprozess();
  h.app.emit('second-instance');
  assert.deepStrictEqual(h.chat.gerufen, ['restore', 'show', 'focus']);
});

test('Der gemerkte Stand trägt die neueste Verbindung', async () => {
  const h = await hauptprozess();
  h.ereignis({ ereignis: 'stand', stand: 'bereit', verbindung: 'AUS', geraet: 2 });
  h.ereignis({ ereignis: 'geaendert', verbindung: 'VERBUNDEN' });
  assert.deepStrictEqual(h.griffe['kern:stand'](h.von(h.chat)), { ereignis: 'stand', stand: 'bereit', verbindung: 'VERBUNDEN', geraet: 2 });
});

test('Befehle zählen nur vom richtigen Fenster mit der eigenen Seite', async () => {
  const h = await hauptprozess();
  const befehl = h.griffe['kern:befehl'];
  assert.deepStrictEqual(await befehl(h.von(h.chat), 'gespraeche', {}), { ok: true });
  assert.deepStrictEqual(await befehl(h.von(h.anruf), 'gespraeche', {}), { ok: false });
  assert.deepStrictEqual(await befehl(h.von(h.chat), 'turn', {}), { ok: false });
  assert.deepStrictEqual(await befehl(h.von(h.chat, 'https://beispiel.invalid/'), 'gespraeche', {}), { ok: false });
  assert.deepStrictEqual(await befehl({ sender: h.chat.webContents, senderFrame: null }, 'gespraeche', {}), { ok: false });
  assert.strictEqual(h.griffe['kern:stand'](h.von(h.chat, 'file:///x.html')), null);
  assert.deepStrictEqual(h.lauf.befehle, ['gespraeche']);
});

test('Aus den Fenstern geht nichts ins Netz und nichts an Dateien', async () => {
  const h = await hauptprozess();
  assert.strictEqual(h.netzfilter('app://rohrpost/ui/index.html'), true);
  for (const url of ['https://beispiel.invalid/', 'http://127.0.0.1/', 'file:///etc/hosts', 'wss://beispiel.invalid/']) {
    assert.strictEqual(h.netzfilter(url), false, url);
  }
});

test('Dateipfade kommen nie aus der Seite', async () => {
  const h = await hauptprozess();
  const vom = h.von(h.chat);
  for (const name of ['planen', 'anhangSpeichern', 'speichername']) {
    assert.deepStrictEqual(await h.griffe['kern:befehl'](vom, name, {}), { ok: false }, name);
  }
  assert.deepStrictEqual(h.lauf.befehle, []);
  await h.griffe['kern:befehl'](vom, 'planenBild', { bild: 'AA==', pfade: ['/etc/hosts'] });
  assert.deepStrictEqual(h.lauf.felder[0], { auswahl: undefined, bild: 'AA==' });
  await h.griffe['anhang:dateien'](vom, 'n', ['', 'relativ.txt', '/tmp/a.txt', 7]);
  assert.deepStrictEqual(h.lauf.felder[1], { auswahl: 'n', pfade: ['/tmp/a.txt'] });
  assert.deepStrictEqual(await h.griffe['anhang:dateien'](h.von(h.anruf), 'n', ['/tmp/a.txt']), { ok: false });
});

test('Im Browser geht nur eine https-Adresse aus dem Chatfenster auf', async () => {
  const h = await hauptprozess();
  const oeffnen = h.griffe['link:oeffnen'];
  for (const adresse of ['http://beispiel.invalid/', 'file:///etc/hosts', 'https://wer:was@beispiel.invalid/', 'kaputt', 7]) {
    assert.deepStrictEqual(await oeffnen(h.von(h.chat), adresse), { ok: false }, String(adresse));
  }
  assert.deepStrictEqual(await oeffnen(h.von(h.anruf), 'https://beispiel.invalid/'), { ok: false });
  assert.deepStrictEqual(await oeffnen(h.von(h.chat), 'https://beispiel.invalid/a'), { ok: true });
  assert.deepStrictEqual(h.lauf.geoeffnet, ['https://beispiel.invalid/a']);
});

test('Speichern fragt im Hauptprozess nach dem Ziel', async () => {
  const h = await hauptprozess();
  await h.griffe['anhang:speichern'](h.von(h.chat), 'konto', 'kennung');
  assert.deepStrictEqual(h.lauf.befehle, ['speichername', 'anhangSpeichern']);
  assert.deepStrictEqual(h.lauf.felder[1], { konto: 'konto', kennung: 'kennung', ziel: path.join('/x', 'bericht.pdf') });
});

// --- Chatfenster --------------------------------------------------------------------------------------------

async function chatfenster({ dateien = null, nachrichten = [], schreiben = async () => ({ ok: true }), senden = { ok: true, wert: { gescheitert: 0, textOffen: false } }, sehen = false, aktionen = {}, bearbeiten = { ok: true }, mehr = {} } = {}) {
  const document = seite();
  const rufe = [];
  const befehle = [];
  const gesendet = [];
  let ereignis;
  const rohrpost = {
    stand: async () => ({ ereignis: 'stand', stand: 'bereit', verbindung: 'VERBUNDEN' }),
    beiEreignis: (f) => { ereignis = f; },
    anrufen() {},
    oeffnen: async (url) => { rufe.push({ name: 'oeffnen', url }); return { ok: true }; },
    ohnePfad: (d) => !d.pfad,
    dateien: async (nummer, ...d) => {
      befehle.push('dateien');
      return dateien(nummer, d);
    },
    waehlen: async () => ({ ok: true, wert: { auswahl: 'n1', uebergangen: 0, teile: [{ name: 'a.jpg', groesse: 1, bild: 'AA==' }] } }),
    befehl: async (name, felder) => {
      befehle.push(name);
      rufe.push({ name, felder: felder && JSON.parse(JSON.stringify(felder)) });
      if (name in mehr) return typeof mehr[name] === 'function' ? mehr[name](felder) : mehr[name];
      if (name === 'aktionen') return { ok: true, wert: aktionen };
      if (name === 'bearbeiten') return bearbeiten;
      if (name === 'anhangSenden') {
        gesendet.push({ ...felder });
        return senden;
      }
      if (name === 'gespraeche') return { ok: true, wert: ['a', 'b'].map((konto) => ({ konto, name: konto, ungelesen: 0, gruppe: false, schreibbar: true, letzte: null })) };
      if (name === 'nachrichten') return { ok: true, wert: nachrichten };
      if (name === 'schreiben') return schreiben(felder);
      if (name === 'planenBild') return { ok: true, wert: { auswahl: felder.auswahl ?? 'n2', uebergangen: 0, teile: [{ name: 'a.jpg', groesse: 1 }, { name: 'Bild', groesse: 1 }] } };
      return { ok: true };
    },
  };
  const window = { rohrpost, addEventListener() {} };
  const welt = vm.createContext({ window, document, console, btoa, IntersectionObserver: class { constructor(melden) { this.melden = melden; } observe(e) { if (sehen && e.dataset?.nachladen) this.melden([{ isIntersecting: true, target: e }]); } unobserve() {} } });
  // Beide Skripte teilen sich wie im Fenster den obersten Geltungsbereich.
  for (const datei of ['app.js', 'zusaetze.js', 'medien.js']) vm.runInContext(fs.readFileSync(path.join(__dirname, '..', 'ui', datei), 'utf8'), welt);
  await ruhe();
  const el = document.getElementById;
  const oeffnen = async (i) => { el('liste').kinder[i].hoerer.click(); await ruhe(); };
  const absenden = (text) => { if (text !== undefined) el('text').value = text; el('eingabe').hoerer.submit({ preventDefault() {} }); };
  const ablegen = (...d) => el('gespraech').hoerer.drop({ preventDefault() {}, dataTransfer: { files: d } });
  const taste = (key) => document.hoerer.keydown({ key });
  return { taste, el, befehle, rufe, gesendet, oeffnen, absenden, ablegen, ereignis: async (e) => { ereignis(e); await ruhe(); } };
}
const nachricht = (zustand, aus = false) => ({ kennung: 'x', aus, art: 'TEXT', text: 'Hallo', zeit: 0, zustand });

test('„Gelesen“ geht nur hinaus, wenn etwas Neues da ist', async () => {
  const nachrichten = [nachricht('NEU')];
  const c = await chatfenster({ nachrichten });
  await c.oeffnen(0);
  assert.strictEqual(c.befehle.filter((b) => b === 'gelesen').length, 1);
  nachrichten[0] = nachricht('GELESEN');
  await c.ereignis({ ereignis: 'geaendert', verbindung: 'VERBUNDEN' });
  assert.strictEqual(c.befehle.filter((b) => b === 'gelesen').length, 1);
});

test('Der Verlauf bleibt beim Nachladen stehen, wo man liest, und folgt nur am Ende', async () => {
  const nachrichten = Array.from({ length: 20 }, () => nachricht('GELESEN'));
  const c = await chatfenster({ nachrichten });
  const liste = c.el('nachrichten');
  const neu = async () => { nachrichten.push(nachricht('GELESEN')); await c.ereignis({ ereignis: 'geaendert', verbindung: 'VERBUNDEN' }); };
  await c.oeffnen(0);
  assert.strictEqual(liste.scrollTop, 900);
  await neu();
  assert.strictEqual(liste.scrollTop, 950);
  liste.scrollTop = 300;
  await neu();
  assert.strictEqual(liste.scrollTop, 300);
  await c.oeffnen(1);
  assert.strictEqual(liste.scrollTop, 1000);
});

test('Zweimal Enter schickt einmal, und was danach getippt wird, bleibt stehen', async () => {
  let antworten;
  const c = await chatfenster({ schreiben: () => new Promise((f) => { antworten = f; }) });
  await c.oeffnen(0);
  c.absenden('Hallo');
  c.absenden();
  assert.strictEqual(c.befehle.filter((b) => b === 'schreiben').length, 1);
  c.el('text').value = 'Noch was';
  antworten({ ok: true });
  await ruhe();
  assert.strictEqual(c.el('text').value, 'Noch was');
});

test('Scheitert das Senden, kommt der Text zurück, auch nach einem Chatwechsel', async () => {
  let antworten;
  const c = await chatfenster({ schreiben: () => new Promise((f) => { antworten = f; }) });
  await c.oeffnen(0);
  c.absenden('Hallo');
  antworten({ ok: false });
  await ruhe();
  assert.strictEqual(c.el('text').value, 'Hallo');
  c.absenden();
  await c.oeffnen(1);
  antworten({ ok: false });
  await ruhe();
  assert.strictEqual(c.el('text').value, '');
  await c.oeffnen(0);
  assert.strictEqual(c.el('text').value, 'Hallo');
});

test('Der Hinweis sagt, wenn der PC abgemeldet oder ohne Netz ist', async () => {
  const c = await chatfenster();
  assert.strictEqual(c.el('hinweis').hidden, true);
  await c.ereignis({ ereignis: 'geaendert', verbindung: 'ABGEMELDET' });
  assert.strictEqual(c.el('hinweis').hidden, false);
  assert.match(c.el('hinweis').textContent, /kennt diesen PC nicht mehr/);
  await c.ereignis({ ereignis: 'geaendert', verbindung: 'KEIN_NETZ' });
  assert.match(c.el('hinweis').textContent, /Kein Netz/);
  await c.ereignis({ ereignis: 'geaendert', verbindung: 'VERBUNDEN' });
  assert.strictEqual(c.el('hinweis').hidden, true);
});

test('Liegt eine Auswahl bereit, geht der Text mit ihr hinaus', async () => {
  const c = await chatfenster();
  await c.oeffnen(0);
  c.el('anhang').hoerer.click();
  await ruhe();
  assert.strictEqual(c.el('auswahl').hidden, false);
  c.absenden(' Urlaub ');
  await ruhe();
  assert.deepStrictEqual(c.gesendet, [{ konto: 'a', auswahl: 'n1', text: 'Urlaub' }]);
  assert.strictEqual(c.el('auswahl').hidden, true);
  assert.ok(!c.befehle.includes('schreiben'));
});

test('Scheitert das Senden der Auswahl, kommt der Text zurück', async () => {
  const c = await chatfenster({ senden: { ok: true, wert: { gescheitert: 1, textOffen: true } } });
  await c.oeffnen(0);
  c.el('anhang').hoerer.click();
  await ruhe();
  c.absenden('Urlaub');
  await ruhe();
  assert.strictEqual(c.el('text').value, 'Urlaub');
  assert.strictEqual(c.el('meldezeile').hidden, false);
});

test('Ein Chatwechsel verwirft die Auswahl', async () => {
  const c = await chatfenster();
  await c.oeffnen(0);
  c.el('anhang').hoerer.click();
  await ruhe();
  await c.oeffnen(1);
  assert.strictEqual(c.el('auswahl').hidden, true);
  assert.ok(c.befehle.includes('verwerfen'));
});

test('Fotos aus dem alten Verlauf laden beim Hinscrollen von selbst, je einmal', async () => {
  const foto = (nachladen) => ({ ...nachricht('GELESEN'), text: '', art: 'ANHANG', anhang: { zeile: 'Foto', laden: true, nachladen } });
  const c = await chatfenster({ nachrichten: [foto(true)], sehen: true });
  await c.oeffnen(0);
  await c.ereignis({ ereignis: 'geaendert' });
  assert.equal(c.befehle.filter((b) => b === 'anhangLaden').length, 1);
  const d = await chatfenster({ nachrichten: [foto(false)], sehen: true });
  await d.oeffnen(0);
  assert.equal(d.befehle.filter((b) => b === 'anhangLaden').length, 0);
});

const geplant = (nummer) => ({ ok: true, wert: { auswahl: nummer, uebergangen: 0, teile: [{ name: 'a.jpg', groesse: 1 }] } });
const bildschirmfoto = { type: 'image/png', arrayBuffer: async () => new ArrayBuffer(1) };

test('Ein Bildschirmfoto kommt auch zu einer schon liegenden Auswahl dazu', async () => {
  const c = await chatfenster({ dateien: async () => geplant('n1') });
  await c.oeffnen(0);
  c.ablegen({ pfad: '/a.jpg', type: 'image/jpeg' });
  c.ablegen(bildschirmfoto);
  await ruhe();
  assert.ok(c.befehle.includes('planenBild'));
  assert.equal(c.el('teile').kinder.length, 2);
});

test('Während geplant wird, geht nichts hinaus, und Planungen laufen nacheinander', async () => {
  const offen = [];
  const nummern = [];
  const c = await chatfenster({ dateien: (nummer) => { nummern.push(nummer); return new Promise((f) => offen.push(f)); } });
  await c.oeffnen(0);
  c.ablegen({ pfad: '/a', type: '' });
  c.ablegen({ pfad: '/b', type: '' });
  await ruhe();
  c.absenden('Hallo');
  await ruhe();
  assert.deepStrictEqual([c.gesendet.length, c.befehle.includes('schreiben'), c.el('text').value], [0, false, 'Hallo']);
  assert.equal(offen.length, 1);
  offen[0](geplant('n1'));
  await ruhe();
  assert.deepStrictEqual(nummern, [undefined, 'n1']);
});

test('Nach einem Chatwechsel gilt eine noch laufende Planung nicht mehr', async () => {
  let fertig;
  const c = await chatfenster({ dateien: () => new Promise((f) => { fertig = f; }) });
  await c.oeffnen(0);
  c.ablegen({ pfad: '/a', type: '' });
  await ruhe();
  await c.oeffnen(1);
  fertig(geplant('n1'));
  await ruhe();
  assert.equal(c.el('teile').kinder.length, 0);
  assert.ok(c.befehle.includes('verwerfen'));
});

test('Text mit Bild in der Zwischenablage (Word, Excel) wird als Text eingefügt', async () => {
  const c = await chatfenster();
  await c.oeffnen(0);
  let verhindert = false;
  c.el('text').hoerer.paste({ preventDefault: () => { verhindert = true; }, clipboardData: { files: [bildschirmfoto], types: ['text/plain', 'Files'] } });
  await ruhe();
  assert.deepStrictEqual([verhindert, c.befehle.includes('planenBild')], [false, false]);
});

// --- Aktionen an Nachrichten --------------------------------------------------------------------------------

const alles = { antworten: true, reagieren: true, meine: '👍', kopieren: true, bearbeiten: true, beiMir: true, fuerAlle: true };

/** Chat a ist offen, das Menü der einen Nachricht aufgeklappt. `klick` drückt einen seiner Knöpfe. */
async function menueOffen(mehr = {}) {
  const c = await chatfenster({ nachrichten: [nachricht('GESENDET', true)], aktionen: alles, ...mehr });
  await c.oeffnen(0);
  const zeile = () => c.el('nachrichten').kinder[0];
  const oeffnen = async () => { zeile().kinder.find((k) => k.textContent === '⋯').hoerer.click(); await ruhe(); };
  await oeffnen();
  const knoepfe = () => zeile().kinder.find((k) => k.className === 'menue')?.kinder ?? [];
  const klick = async (text) => { knoepfe().find((k) => k.textContent === text).hoerer.click(); await ruhe(); };
  return { ...c, knoepfe, klick, nochmal: oeffnen };
}
const ruf = (c, name) => c.rufe.filter((r) => r.name === name).map((r) => r.felder);

test('Das Menü bietet nur an, was der Kern erlaubt, und die eigene Reaktion nimmt sich zurück', async () => {
  const c = await menueOffen({ aktionen: { ...alles, bearbeiten: false, beiMir: false, fuerAlle: false } });
  assert.deepStrictEqual(c.knoepfe().map((k) => k.textContent), ['❤️', '👍', '😂', '😮', '😢', '🙏', 'Antworten', 'Text kopieren']);
  await c.klick('👍');
  assert.deepStrictEqual(ruf(c, 'reagieren'), [{ konto: 'a', kennung: 'x', emoji: '' }]);
  assert.equal(c.knoepfe().length, 0);
});

test('Antworten schickt die Kennung mit, einmal', async () => {
  const c = await menueOffen();
  await c.klick('Antworten');
  assert.equal(c.el('bezugtext').textContent, 'Antwort auf: Hallo');
  c.absenden('Ja');
  await ruhe();
  c.absenden('Noch was');
  await ruhe();
  assert.deepStrictEqual(ruf(c, 'schreiben'), [{ konto: 'a', text: 'Ja', auf: 'x' }, { konto: 'a', text: 'Noch was' }]);
  assert.equal(c.el('bezug').hidden, true);
});

test('Bearbeiten ersetzt den Text und gibt den Entwurf zurück', async () => {
  const c = await menueOffen();
  await c.nochmal();
  c.el('text').value = 'halb getippt';
  await c.nochmal();
  await c.klick('Bearbeiten');
  assert.equal(c.el('text').value, 'Hallo');
  c.absenden('Hallo!');
  await ruhe();
  assert.deepStrictEqual(ruf(c, 'bearbeiten'), [{ konto: 'a', kennung: 'x', text: 'Hallo!' }]);
  assert.deepStrictEqual([c.el('text').value, c.el('bezug').hidden, ruf(c, 'schreiben').length], ['halb getippt', true, 0]);
});

test('Lehnt der Kern die Bearbeitung ab, bleibt der neue Text stehen', async () => {
  const c = await menueOffen({ bearbeiten: { ok: false } });
  await c.klick('Bearbeiten');
  c.absenden('Neu');
  await ruhe();
  assert.deepStrictEqual([c.el('text').value, c.el('bezug').hidden], ['Neu', false]);
  assert.ok(c.el('meldezeile').textContent.includes('nicht mehr bearbeiten'));
  await c.oeffnen(1);
  assert.equal(c.el('bezug').hidden, true);
});

test('Gelöscht wird erst nach der Rückfrage', async () => {
  const c = await menueOffen();
  await c.klick('Löschen …');
  assert.deepStrictEqual([c.el('loeschfrage').hidden, ruf(c, 'loeschen').length], [false, 0]);
  c.el('loeschenFuerAlle').hoerer.click();
  await ruhe();
  assert.deepStrictEqual(ruf(c, 'loeschen'), [{ konto: 'a', kennung: 'x', fuerAlle: true }]);
  assert.equal(c.el('loeschfrage').hidden, true);
});

test('Mit wartenden Anhängen gehen weder Antworten noch Bearbeiten, die Auswahl bleibt', async () => {
  for (const punkt of ['Antworten', 'Bearbeiten']) {
    const c = await menueOffen();
    c.el('anhang').hoerer.click();
    await ruhe();
    await c.nochmal();
    if (!c.knoepfe().length) await c.nochmal();
    await c.klick(punkt);
    assert.equal(c.el('bezug').hidden, true);
    assert.equal(c.el('auswahl').hidden, false);
    assert.ok(c.el('meldezeile').textContent.includes('Anhänge'));
  }
});

test('Nicht Gesendetes landet beim Bearbeiten im Entwurf, nicht in der bearbeiteten Nachricht', async () => {
  let scheitern;
  const c = await menueOffen({ schreiben: () => new Promise((f) => { scheitern = f; }) });
  c.absenden('A');
  await c.klick('Bearbeiten');
  scheitern({ ok: false });
  await ruhe();
  assert.equal(c.el('text').value, 'Hallo');
  c.el('bezugweg').hoerer.click();
  assert.equal(c.el('text').value, 'A');
});

test('Escape schließt das Menü, auch wenn der Fokus verloren ist', async () => {
  const c = await menueOffen();
  c.taste('Escape');
  await ruhe();
  assert.equal(c.knoepfe().length, 0);
});

test('Eine gescheiterte Antwort wird gemeldet und behält ihr Zitat auch über einen Chatwechsel', async () => {
  let scheitern;
  const c = await menueOffen({ schreiben: () => new Promise((f) => { scheitern = f; }) });
  await c.klick('Antworten');
  c.absenden('Ja');
  await c.oeffnen(1);
  scheitern({ ok: false });
  await ruhe();
  await c.oeffnen(0);
  assert.deepStrictEqual([c.el('text').value, c.el('bezugtext').textContent, c.el('bezug').hidden], ['Ja', 'Antwort auf: Hallo', false]);
  assert.ok(c.el('meldezeile').textContent.includes('Antwort'));
});

test('Dateien beim Bearbeiten werden gemeldet statt still verschluckt', async () => {
  const c = await menueOffen();
  await c.klick('Bearbeiten');
  c.ablegen({ pfad: 'a', type: '' });
  assert.ok(c.el('meldezeile').textContent.includes('Anhänge'));
});

test('Während eine Bearbeitung unterwegs ist, ist das Feld gesperrt', async () => {
  let fertig;
  const c = await menueOffen({ bearbeiten: new Promise((f) => { fertig = f; }) });
  await c.klick('Bearbeiten');
  c.absenden('Neu');
  assert.equal(c.el('text').readOnly, true);
  fertig({ ok: true });
  await ruhe();
  assert.equal(c.el('text').readOnly, false);
});

// --- Suche, Weiterleiten, Abstimmen, Link-Vorschau, Schlüsselhinweis ----------------------------------------

/** Alle Knöpfe unterhalb von `e`. */
const alle = (e) => [e, ...(e.kinder ?? []).flatMap(alle)];
const finde = (e, text) => alle(e).find((k) => k.textContent === text);

test('Die Suche im Chat zählt die Treffer, springt mit Enter und hält den gewählten im Verlauf', async () => {
  const nachrichten = ['x', 'y'].map((kennung) => ({ ...nachricht('GELESEN'), kennung }));
  const c = await chatfenster({ nachrichten, mehr: { suchen: { ok: true, wert: ['x', 'y'] } } });
  await c.oeffnen(0);
  c.el('imchat').hoerer.click();
  c.el('suchtext').value = 'Hallo';
  await c.el('suchtext').hoerer.input();
  await ruhe();
  assert.strictEqual(c.el('suchstand').textContent, '2 von 2');
  c.el('suchtext').hoerer.keydown({ key: 'Enter' });
  await ruhe();
  assert.strictEqual(c.el('suchstand').textContent, '1 von 2', 'Vom neuesten geht es im Kreis weiter');
  assert.strictEqual(c.rufe.filter((r) => r.name === 'nachrichten').at(-1).felder.mit, 'x');
  assert.match(c.el('nachrichten').kinder[0].className, /gefunden/);
  c.taste('Escape');
  await ruhe();
  assert.strictEqual(c.el('chatsuche').hidden, true);
  assert.strictEqual(c.rufe.filter((r) => r.name === 'nachrichten').at(-1).felder.mit, undefined);
});

test('Die Suche in allen Chats zeigt Treffer als Text und öffnet den Chat an der Stelle', async () => {
  const treffer = { konto: 'b', name: 'b', gruppe: false, kennung: 'k9', zeit: 0, vor: '<b>', treffer: 'Kuchen', nach: '' };
  const c = await chatfenster({ mehr: { suchen: { ok: true, wert: [treffer] } } });
  c.el('suchealle').value = 'K';
  await c.el('suchealle').hoerer.input();
  assert.strictEqual(c.el('treffer').kinder[0].textContent, 'Mindestens 2 Buchstaben eingeben.');
  c.el('suchealle').value = 'Ku';
  await c.el('suchealle').hoerer.input();
  await ruhe();
  assert.strictEqual(c.el('liste').hidden, true);
  assert.ok(finde(c.el('treffer'), '<b>') && finde(c.el('treffer'), 'Kuchen'));
  c.el('treffer').kinder[0].hoerer.click();
  await ruhe();
  assert.strictEqual(c.rufe.filter((r) => r.name === 'nachrichten').at(-1).felder.mit, 'k9');
});

test('Weiterleiten bietet nur andere Chats an, in die man schreiben kann, und meldet das Ziel', async () => {
  const c = await chatfenster({
    nachrichten: [nachricht('GELESEN')],
    aktionen: { weiterleiten: true },
    mehr: { gespraeche: { ok: true, wert: [{ konto: 'a', name: 'Lena', schreibbar: true }, { konto: 'g', name: 'Chor', gruppe: true, schreibbar: false }, { konto: 'b', name: 'Mia', schreibbar: true }] } },
  });
  await c.oeffnen(0);
  finde(c.el('nachrichten'), '⋯').hoerer.click();
  await ruhe();
  finde(c.el('nachrichten'), 'Weiterleiten …').hoerer.click();
  await ruhe();
  assert.deepStrictEqual(c.el('ziele').kinder.map((k) => k.textContent), ['Mia']);
  c.el('ziele').kinder[0].hoerer.click();
  await ruhe();
  assert.deepStrictEqual(c.rufe.find((r) => r.name === 'weiterleiten').felder, { konto: 'a', kennung: 'x', an: 'b' });
  assert.strictEqual(c.el('meldezeile').textContent, 'Weitergeleitet an Mia.');
  assert.strictEqual(c.el('weiter').hidden, true);
});

test('Das Formular der Abstimmung hält eine leere Zeile bereit und bleibt bei einem Fehler stehen', async () => {
  let antwort = { ok: false };
  const c = await chatfenster({ mehr: { abstimmen: () => antwort } });
  await c.oeffnen(0);
  c.el('umfrage').hoerer.click();
  const felder = () => c.el('antworten').kinder;
  assert.strictEqual(felder().length, 2);
  const tippen = (i, wert) => { felder()[i].value = wert; felder()[i].hoerer.input(); };
  tippen(0, 'Heute');
  tippen(1, 'Morgen');
  assert.strictEqual(felder().length, 3);
  tippen(1, '');
  assert.strictEqual(felder().length, 2);
  c.el('frage').value = 'Wann?';
  const senden = async () => { c.el('abstimmung').hoerer.submit({ preventDefault() {} }); await ruhe(); };
  await senden();
  assert.strictEqual(c.el('abstimmung').hidden, false);
  assert.match(c.el('meldezeile').textContent, /ließ sich nicht senden/);
  antwort = { ok: true };
  await senden();
  assert.strictEqual(c.el('abstimmung').hidden, true);
  assert.deepStrictEqual(c.rufe.filter((r) => r.name === 'abstimmen').at(-1).felder, { konto: 'a', frage: 'Wann?', antworten: ['Heute', ''], mehrere: false });
});

test('Eine Abstimmung lässt sich antippen, und eine Vorschaukarte öffnet nur über den Hauptprozess', async () => {
  const abstimmung = { mehrere: false, beendet: false, kann: true, stimmen: 1, antworten: [{ text: 'Ja', gewaehlt: false, wer: ['Mia'] }, { text: 'Nein', gewaehlt: false, wer: [] }] };
  const vorschau = { url: 'https://beispiel.invalid/a', titel: 'Titel', beschreibung: '', rechner: 'beispiel.invalid' };
  const c = await chatfenster({ nachrichten: [{ ...nachricht('GELESEN'), art: 'ABSTIMMUNG', abstimmung }, { ...nachricht('GELESEN'), kennung: 'y', vorschau }] });
  await c.oeffnen(0);
  const [umfrage, mitKarte] = c.el('nachrichten').kinder;
  alle(umfrage).find((k) => k.kinder?.[0]?.textContent === 'Nein').hoerer.click();
  await ruhe();
  assert.deepStrictEqual(c.rufe.find((r) => r.name === 'antippen').felder, { konto: 'a', kennung: 'x', nummer: 1 });
  alle(mitKarte).find((k) => k.className === 'linkkarte').hoerer.click();
  assert.strictEqual(c.rufe.at(-1).url, vorschau.url);
});

test('Ein geänderter Schlüssel sperrt das Feld und geht nur mit der gezeigten Marke durch', async () => {
  const wer = [{ konto: 'a', marke: 'm1' }];
  let stand = { wechsel: { titel: 'Neues Handy bei a?', text: 'Text', wer }, neu: null, gesperrt: true };
  const c = await chatfenster({ mehr: { schluessel: () => ({ ok: true, wert: stand }) } });
  await c.oeffnen(0);
  assert.strictEqual(c.el('eingabe').hidden, true);
  assert.strictEqual(c.el('wechseltitel').textContent, 'Neues Handy bei a?');
  stand = { wechsel: null, neu: null, gesperrt: false };
  c.el('wechselja').hoerer.click();
  await ruhe();
  assert.deepStrictEqual(c.rufe.find((r) => r.name === 'schluesselAnnehmen').felder, { wer });
  assert.strictEqual(c.el('eingabe').hidden, false);
  assert.strictEqual(c.el('wechselkasten').hidden, true);
});

test('Der Schalter der Link-Vorschau wird geladen, sobald der Kern bereit ist', async () => {
  let bereit = false;
  const c = await chatfenster({ mehr: { einstellungen: () => (bereit ? { ok: true, wert: { linkvorschau: true } } : { ok: false }) } });
  bereit = true;
  await c.ereignis({ ereignis: 'stand', stand: 'bereit', verbindung: 'VERBUNDEN' });
  assert.strictEqual(c.el('linkvorschau').checked, true);
});

test('Zweimal Absenden legt nur eine Abstimmung an, nach einem Fehler geht es noch einmal', async () => {
  const offene = [];
  const c = await chatfenster({ mehr: { abstimmen: () => new Promise((f) => offene.push(f)) } });
  await c.oeffnen(0);
  c.el('umfrage').hoerer.click();
  const senden = async () => { c.el('abstimmung').hoerer.submit({ preventDefault() {} }); await ruhe(); };
  await senden();
  await senden();
  assert.strictEqual(offene.length, 1);
  offene[0]({ ok: false });
  await ruhe();
  await senden();
  assert.strictEqual(offene.length, 2);
});

test('Die Suche im Chat zählt neue Treffer mit und behält den gewählten', async () => {
  let treffer = ['x', 'y'];
  const c = await chatfenster({ mehr: { suchen: () => ({ ok: true, wert: treffer }) } });
  await c.oeffnen(0);
  c.el('imchat').hoerer.click();
  c.el('suchtext').value = 'Hallo';
  await c.el('suchtext').hoerer.input();
  await ruhe();
  c.el('suchvor').hoerer.click();
  await ruhe();
  treffer = ['x', 'y', 'z'];
  await c.ereignis({ ereignis: 'geaendert', verbindung: 'VERBUNDEN' });
  assert.strictEqual(c.el('suchstand').textContent, '1 von 3');
  treffer = ['y', 'z'];
  await c.ereignis({ ereignis: 'geaendert', verbindung: 'VERBUNDEN' });
  assert.strictEqual(c.el('suchstand').textContent, '2 von 2', 'Ist der gewählte weg, gilt der neueste');
});

test('Ein Treffer aus allen Chats schließt die Suche im offenen Chat', async () => {
  const treffer = { konto: 'a', name: 'a', gruppe: false, kennung: 'k9', zeit: 0, vor: '', treffer: 'Kuchen', nach: '' };
  const c = await chatfenster({ mehr: { suchen: { ok: true, wert: [treffer] } } });
  await c.oeffnen(0);
  c.el('imchat').hoerer.click();
  c.el('suchealle').value = 'Ku';
  await c.el('suchealle').hoerer.input();
  await ruhe();
  c.el('treffer').kinder[0].hoerer.click();
  await ruhe();
  assert.strictEqual(c.el('chatsuche').hidden, true);
  assert.strictEqual(c.rufe.filter((r) => r.name === 'nachrichten').at(-1).felder.mit, 'k9');
});

const sprachnachricht = { ...nachricht('NEU'), kennung: 's', anhang: { zeile: 'Sprachnachricht', medium: 'sprache', dauer: 65_000, art: 'audio/aac' } };
const spielerVon = (c) => c.el('nachrichten').kinder[0].kinder.find((k) => k.className === 'ton');

test('Der Spieler einer Sprachnachricht bleibt beim Neuzeichnen derselbe, gehört zählt erst mit Ton', async () => {
  const c = await chatfenster({ nachrichten: [sprachnachricht] });
  await c.oeffnen(0);
  const spieler = spielerVon(c);
  assert.match(spieler.src, /^app:\/\/rohrpost\/medium\/[^/]+\/s$/);
  assert.strictEqual(spieler.preload, 'none');
  await c.ereignis({ ereignis: 'geaendert', verbindung: 'VERBUNDEN' });
  assert.strictEqual(spielerVon(c), spieler);
  assert.ok(!c.befehle.includes('angehoert'));
  spieler.hoerer.playing();
  assert.deepStrictEqual(c.rufe.find((r) => r.name === 'angehoert').felder.kennung, 's');
  await c.oeffnen(1);
  assert.ok(c.befehle.includes('medienVergessen'));
});

test('Aufnehmen: verwerfen mit Escape, bei voller Länge geht es von selbst hinaus, zu kurz wird gesagt', async () => {
  const c = await chatfenster({ mehr: { aufnahmeSenden: { ok: true, wert: { grund: 'ZU_KURZ' } } } });
  await c.oeffnen(0);
  const aufnehmen = async () => { c.el('sprechen').hoerer.click(); await ruhe(); };
  await aufnehmen();
  assert.strictEqual(c.el('aufnahme').hidden, false);
  assert.strictEqual(c.el('eingabe').hidden, true);
  await c.ereignis({ ereignis: 'aufnahme', zustand: 'laeuft', ms: 61_000, pegel: 0.5 });
  assert.strictEqual(c.el('aufnahmezeit').textContent, '1:01');
  c.taste('Escape');
  await ruhe();
  assert.ok(c.befehle.includes('aufnahmeVerwerfen'));
  assert.strictEqual(c.el('aufnahme').hidden, true);
  assert.ok(!c.befehle.includes('aufnahmeSenden'));
  await aufnehmen();
  await c.ereignis({ ereignis: 'aufnahme', zustand: 'voll' });
  assert.strictEqual(c.befehle.filter((b) => b === 'aufnahmeSenden').length, 1);
  assert.strictEqual(c.el('meldezeile').textContent, 'Zu kurz, nichts gesendet.');
});

test('Während der Aufnahme bleibt das Feld weg, auch wenn sich etwas ändert', async () => {
  const c = await chatfenster();
  await c.oeffnen(0);
  c.el('sprechen').hoerer.click();
  await ruhe();
  await c.ereignis({ ereignis: 'geaendert', verbindung: 'VERBUNDEN' });
  assert.strictEqual(c.el('eingabe').hidden, true);
  c.taste('Escape');
  await ruhe();
  assert.strictEqual(c.el('eingabe').hidden, false);
});

test('Ein Chatwechsel während der Aufnahme schickt nichts', async () => {
  const c = await chatfenster();
  await c.oeffnen(0);
  c.el('sprechen').hoerer.click();
  await ruhe();
  await c.oeffnen(1);
  assert.ok(c.befehle.includes('aufnahmeVerwerfen'));
  assert.ok(!c.befehle.includes('aufnahmeSenden'));
});

test('Die Seite bekommt keine Medienstücke über die Befehle, nur über das eigene Protokoll', async () => {
  const h = await hauptprozess();
  assert.deepStrictEqual(await h.griffe['kern:befehl'](h.von(h.chat), 'medium', {}), { ok: false });
});
