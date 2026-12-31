'use strict';
// Anruffenster (Umbauplan Stufe 1: nur Ton). RingRTC von Signal baut den Anruf auf, die Signale gehen über
// den Kern und damit Ende zu Ende verschlüsselt. Keine Protokollausgaben von RingRTC (AGENTS.md, Regel 4).
const { ipcRenderer } = require('electron');
const ringrtc = require('@signalapp/ringrtc');
const { signaleAus, nachrichtAus, ausgang, tongeraete } = require('./signale');

const { RingRTC, CallState, CallEndReason, DataMode } = ringrtc;
// Befehle an den Kern, deren Antwort noch aussteht. Beim Beenden wartet Rohrpost auf sie.
const unterwegs = new Set();
function befehl(name, felder) {
  const antwort = ipcRenderer.invoke('kern:befehl', name, felder);
  unterwegs.add(antwort);
  const fertig = () => unterwegs.delete(antwort);
  antwort.then(fertig, fertig);
  return antwort;
}
const el = (id) => document.getElementById(id);

const namen = new Map();
let eigenesGeraet = 0;
let gespraech = null; // { call, konto, video, beginn, verbundenSeit, angenommen, vorbei }
let nachAuflegen = () => {}; // gerufen, sobald der Kern ein Auflegen beantwortet hat

function zeigen(konto, text, { klingelt = false } = {}) {
  el('name').textContent = namen.get(konto) ?? 'Rohrpost';
  el('stand').textContent = text;
  el('annehmen').hidden = !klingelt;
  ipcRenderer.send('anruf:zeigen', true);
}

/** Wählt das erste Gerät, das sich wählen lässt. Eine gescheiterte Wahl darf nie den Anruf beenden. */
async function tonWaehlen(liste, waehlen) {
  for (const id of tongeraete(liste)) {
    try {
      await waehlen(id);
      return;
    } catch {
      // Belegt oder gerade abgezogen: das nächste.
    }
  }
}

function beenden(g) {
  const grund = g.call.endedReason === undefined ? '' : CallEndReason[g.call.endedReason];
  const wie = ausgang(g.call.isIncoming, g.verbundenSeit !== null, g.angenommen, grund);
  if (wie) {
    const dauerMs = wie === 'GESPROCHEN' ? Date.now() - g.verbundenSeit : 0;
    befehl('anrufVermerken', { konto: g.konto, eingehend: g.call.isIncoming, ausgang: wie, dauerMs, video: g.video, zeit: g.beginn });
  }
  if (gespraech === g) gespraech = null;
  g.vorbei();
  el('annehmen').hidden = true;
  const woanders = g.call.isIncoming && (grund === 'RemoteHangupAccepted' || grund.endsWith('OnAnotherDevice'));
  el('stand').textContent = woanders ? 'Auf einem anderen Gerät angenommen' : 'Beendet';
  setTimeout(() => { if (!gespraech) ipcRenderer.send('anruf:zeigen', false); }, 2000);
}

function verfolgen(call) {
  const g = { call, konto: call.remoteUserId, video: call.isVideoCall, beginn: Date.now(), verbundenSeit: null, angenommen: false, vorbei: () => {} };
  gespraech = g;
  call.handleStateChanged = () => {
    if (call.state === CallState.Ringing) {
      zeigen(g.konto, call.isIncoming ? 'Ruft an …' : 'Klingelt …', { klingelt: call.isIncoming });
    } else if (call.state === CallState.Accepted) {
      g.verbundenSeit ??= Date.now();
      call.setOutgoingAudioMuted(false);
      zeigen(g.konto, 'Im Gespräch');
    } else if (call.state === CallState.Reconnecting) {
      zeigen(g.konto, 'Verbindet neu …');
    } else if (call.state === CallState.Ended) {
      beenden(g);
    }
  };
}

RingRTC.handleOutgoingSignaling = async (konto, message) => {
  for (const signal of signaleAus(message)) {
    const antwort = await befehl('anrufSignal', { konto, ...signal });
    if (signal.art === 'AUFLEGEN') nachAuflegen();
    if (!antwort.ok) return false;
  }
  return true;
};

RingRTC.handleIncomingCall = async (call) => {
  // Ohne Warten davor, sonst ginge ein sofortiges Ende verloren. „Annehmen“ kommt erst mit `Ringing`, vorher
  // kann RingRTC den Anruf noch nicht annehmen.
  verfolgen(call);
  zeigen(call.remoteUserId, 'Ruft an …');
  return true;
};

RingRTC.handleStartCall = async (call) => {
  const turn = await befehl('turn');
  // Anrufe laufen nie direkt (AGENTS.md, Regel 6): ohne Vermittlungsknoten kein Anruf.
  if (!turn.ok || turn.wert.length === 0) return false;
  await tonWaehlen(RingRTC.getAudioInputs(), (id) => RingRTC.setAudioInputById(id));
  await tonWaehlen(RingRTC.getAudioOutputs(), (id) => RingRTC.setAudioOutputById(id));
  if (call.state === CallState.Ended) return true;
  RingRTC.proceed(call.callId, { iceServers: turn.wert, hideIp: true, dataMode: DataMode.Normal });
  return true;
};

RingRTC.handleRejectedIncomingCallRequest = (_callId, konto, _reason, _alter, video) => {
  befehl('anrufVermerken', { konto, eingehend: true, ausgang: 'VERPASST', dauerMs: 0, video, zeit: Date.now() });
};

ipcRenderer.on('anruf:starten', async (_e, { konto, name }) => {
  if (gespraech || !eigenesGeraet) return;
  namen.set(konto, name);
  zeigen(konto, 'Wählt …');
  verfolgen(RingRTC.startOutgoingCall(konto, false, eigenesGeraet));
});

ipcRenderer.on('anruf:schliessen', () => auflegen());
// Rohrpost endet: auflegen und erst melden, wenn das Signal beim Server und der Anruf im Verlauf ist. Der
// Hauptprozess wartet darauf nur kurz.
ipcRenderer.on('anruf:beenden', async () => {
  const g = gespraech;
  if (g) {
    const aufgelegt = new Promise((f) => { nachAuflegen = f; });
    const vorbei = new Promise((f) => { g.vorbei = f; });
    auflegen();
    await Promise.all([aufgelegt, vorbei]);
  }
  await Promise.allSettled([...unterwegs]);
  ipcRenderer.send('anruf:beendet');
});
ipcRenderer.on('kern:ereignis', (_e, e) => {
  if (e.ereignis === 'stand' && e.stand === 'bereit') eigenesGeraet = e.geraet;
  if (e.ereignis !== 'anrufsignal') return;
  eigenesGeraet = e.eigenesGeraet;
  if (e.name) namen.set(e.konto, e.name);
  const message = nachrichtAus(ringrtc, e);
  if (!message) return;
  const jetzt = Date.now();
  RingRTC.handleCallingMessage(message, {
    remoteUserId: e.konto,
    remoteDeviceId: e.geraet,
    localDeviceId: e.eigenesGeraet,
    ageSec: Math.floor(e.alterMs / 1000),
    receivedAtCounter: jetzt,
    receivedAtDate: jetzt,
    senderIdentityKey: new Uint8Array(Buffer.from(e.identitaet, 'base64')),
    receiverIdentityKey: new Uint8Array(Buffer.from(e.eigeneIdentitaet, 'base64')),
  });
});

// Das Fenster geht sofort zu. Die zwei Sekunden „Beendet“ sind nur für den Fall, dass der andere auflegt.
function auflegen() {
  ipcRenderer.send('anruf:zeigen', false);
  if (gespraech) RingRTC.hangup(gespraech.call.callId);
}

window.addEventListener('DOMContentLoaded', async () => {
  el('annehmen').addEventListener('click', () => {
    if (!gespraech) return;
    gespraech.angenommen = true;
    el('annehmen').hidden = true;
    el('stand').textContent = 'Verbindet …';
    RingRTC.accept(gespraech.call.callId);
  });
  el('auflegen').addEventListener('click', auflegen);
  const stand = await ipcRenderer.invoke('kern:stand');
  if (stand.stand === 'bereit') eigenesGeraet = stand.geraet;
});
