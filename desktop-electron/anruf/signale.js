'use strict';
// Übersetzt zwischen den Anrufsignalen des Kerns und den Nachrichten von RingRTC. Ohne Electron, damit es
// sich prüfen lässt. `ringrtc` ist das Modul `@signalapp/ringrtc` (in Tests ein Nachbau).
const MAX_ICE = 32;

const b64 = (bytes) => Buffer.from(bytes).toString('base64');
const roh = (text) => new Uint8Array(Buffer.from(text, 'base64'));
// Der Kern führt die Kennung eines Anrufs mit Vorzeichen (Kotlin Long), RingRTC ohne. Die Bits sind dieselben.
const zumKern = (id) => BigInt.asIntN(64, id).toString();
const zuRingRtc = (text) => BigInt.asUintN(64, BigInt(text));

/** Eine ausgehende Nachricht von RingRTC als Signale für den Kern. */
function signaleAus(message) {
  const ziel = message.destinationDeviceId;
  const signal = (art, id, daten = [], mehr = {}) => ({ art, anruf: zumKern(id), daten, ziel, ...mehr });
  const liste = [];
  if (message.offer) liste.push(signal('ANGEBOT', message.offer.callId, [b64(message.offer.opaque)], { video: message.offer.type === 1 }));
  if (message.answer) liste.push(signal('ANTWORT', message.answer.callId, [b64(message.answer.opaque)]));
  const ice = message.iceCandidates ?? [];
  for (let i = 0; i < ice.length; i += MAX_ICE) {
    liste.push(signal('ICE', ice[0].callId, ice.slice(i, i + MAX_ICE).map((c) => b64(c.opaque))));
  }
  if (message.hangup) {
    liste.push(signal('AUFLEGEN', message.hangup.callId, [], {
      auflegen: message.hangup.type, auflegenGeraet: message.hangup.deviceId || 0,
    }));
  }
  if (message.busy) liste.push(signal('BESETZT', message.busy.callId));
  return liste;
}

/** Ein angekommenes Signal des Kerns als Nachricht für RingRTC, `null`, wenn es nicht passt. */
function nachrichtAus(ringrtc, e) {
  const id = zuRingRtc(e.anruf);
  const daten = (e.daten ?? []).map(roh);
  const m = new ringrtc.CallingMessage();
  switch (e.art) {
    case 'ANGEBOT':
      if (daten.length !== 1) return null;
      m.offer = new ringrtc.OfferMessage(id, e.video ? 1 : 0, daten[0]);
      break;
    case 'ANTWORT':
      if (daten.length !== 1) return null;
      m.answer = new ringrtc.AnswerMessage(id, daten[0]);
      break;
    case 'ICE':
      m.iceCandidates = daten.map((d) => new ringrtc.IceCandidateMessage(id, d));
      break;
    case 'AUFLEGEN':
      m.hangup = new ringrtc.HangupMessage(id, e.auflegen, e.auflegenGeraet);
      break;
    case 'BESETZT':
      m.busy = new ringrtc.BusyMessage(id);
      break;
    default:
      return null;
  }
  return m;
}

/** Was ein Anruf im Verlauf war, wie am Handy (`Anrufregeln.ausgang`). `null`: kein Vermerk. */
function ausgang(eingehend, verbunden, angenommen, grund) {
  if (verbunden) return 'GESPROCHEN';
  if (eingehend) {
    if (grund === 'RemoteHangupAccepted') return null;
    if (angenommen) return 'GESCHEITERT';
    return grund === 'LocalHangup' || grund === 'RemoteHangupDeclined' ? 'ABGELEHNT' : 'VERPASST';
  }
  if (grund === 'RemoteBusy' || grund === 'RemoteHangupBusy') return 'BESETZT';
  const offen = ['LocalHangup', 'RemoteHangup', 'RemoteHangupDeclined', 'RemoteHangupAccepted', 'RemoteHangupNeedPermission', 'Timeout'];
  return offen.includes(grund) ? 'NICHT_ANGENOMMEN' : 'GESCHEITERT';
}

/** Mikrofone oder Lautsprecher in der Reihenfolge der Wahl: Windows-Gerät für Gespräche, Standard, dann der Rest. */
function tongeraete(liste) {
  if (!liste) return [];
  const d = liste.defaults ?? {};
  const alle = liste.devices.map((g) => g.uniqueId);
  const wunsch = [d.communicationsDevice, d.consoleDevice, d.device].map((g) => g?.uniqueId);
  return [...new Set([...wunsch.filter((id) => alle.includes(id)), ...alle])];
}

module.exports = { signaleAus, nachrichtAus, ausgang, tongeraete, zumKern, zuRingRtc, MAX_ICE };
