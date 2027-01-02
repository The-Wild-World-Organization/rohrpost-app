'use strict';
// Sprachnachrichten und Videos: abspielen aus dem Speicher (app://rohrpost/medium/…), aufnehmen im Kern.
// Läuft im selben Bereich wie app.js und zusaetze.js.

// Je Nachricht bleibt derselbe Spieler bestehen, sonst finge er bei jedem Neuzeichnen von vorn an.
const spieler = new Map(); // Kennung -> <audio> oder <video>
const unspielbar = new Set();
let aufnahme = null; // { konto }

const AUFNAHME_GRUENDE = {
  KEIN_MIKROFON: 'Kein Mikrofon gefunden. Bitte eins anschließen.',
  ZU_KURZ: 'Zu kurz, nichts gesendet.',
  FEHLER: 'Das Mikrofon ist ausgefallen, nichts gesendet.',
};

const spielzeit = (ms) => `${Math.floor(ms / 60000)}:${String(Math.floor(ms / 1000) % 60).padStart(2, '0')}`;

// So viele Videos je Chat zeigen ihr erstes Bild von selbst, mehr merkt sich der Kern nicht zugleich.
const VORAB_MAX = 4;

/** Lässt nur die neuesten Videos in [liste] vorab laden. */
function vorabBegrenzen(liste) {
  for (const n of liste.filter((m) => m.anhang?.vorab).slice(0, -VORAB_MAX)) n.anhang.vorab = false;
}

function allesAnhalten(ausser) {
  for (const s of spieler.values()) if (s !== ausser) s.pause?.();
}

/** Die Bausteine einer abspielbaren Nachricht (`anhang.medium` ist `sprache` oder `video`). */
function mediumTeile(konto, n) {
  const a = n.anhang;
  const sprache = a.medium === 'sprache';
  const teile = sprache ? [baustein('p', 'datei', `Sprachnachricht · ${spielzeit(a.dauer)}`)] : [];
  if (unspielbar.has(n.kennung)) {
    return [...teile, baustein('p', 'datei', `${sprache ? 'Das' : `${a.zeile} Das`} lässt sich hier nicht abspielen.`)];
  }
  let e = spieler.get(n.kennung);
  if (!e) {
    e = baustein(sprache ? 'audio' : 'video', sprache ? 'ton' : 'film');
    e.controls = true;
    e.controlsList = 'nodownload noremoteplayback nofullscreen';
    e.disablePictureInPicture = true;
    e.preload = a.vorab ? 'metadata' : 'none';
    e.src = `app://rohrpost/medium/${encodeURIComponent(konto)}/${n.kennung}`;
    e.addEventListener('play', () => allesAnhalten(e));
    // Gehört ist eine Sprachnachricht, sobald wirklich Ton kommt.
    if (sprache && !n.aus) {
      e.addEventListener('playing', () => window.rohrpost.befehl('angehoert', { konto, kennung: n.kennung }), { once: true });
    }
    e.addEventListener('error', () => {
      unspielbar.add(n.kennung);
      spieler.delete(n.kennung);
      verlaufLaden();
    });
    spieler.set(n.kennung, e);
  }
  return [...teile, e];
}

/** Beim Wechsel des Chats: Ton aus, Aufnahme vergessen, der Kern überschreibt den Klartext. */
function medienZuruecksetzen() {
  aufnahmeVerwerfen();
  unspielbar.clear();
  for (const s of spieler.values()) {
    s.pause?.();
    s.removeAttribute?.('src');
    s.load?.();
  }
  spieler.clear();
  // Immer: Auch ein Spieler, der am Abspielen gescheitert ist, hat den Kern schon entschlüsseln lassen.
  window.rohrpost.befehl('medienVergessen');
}

function pegelZeigen(ms, pegel) {
  el('aufnahmezeit').textContent = spielzeit(ms);
  el('pegel').value = pegel;
}

function aufnahmeZu() {
  aufnahme = null;
  el('aufnahme').hidden = true;
  eingabeZeigen();
}

async function aufnahmeStarten() {
  if (!offen || aufnahme) return;
  if (bezug?.art === 'bearbeiten') {
    melden('Beim Bearbeiten geht keine Sprachnachricht.');
    return;
  }
  allesAnhalten();
  melden('');
  const konto = offen.konto;
  aufnahme = { konto };
  pegelZeigen(0, 0);
  eingabeZeigen();
  el('aufnahme').hidden = false;
  const antwort = await window.rohrpost.befehl('aufnahmeStarten', { konto });
  if (!antwort.ok && aufnahme?.konto === konto) {
    aufnahmeZu();
    melden('Die Aufnahme ließ sich nicht starten.');
  }
}

function aufnahmeVerwerfen() {
  if (!aufnahme) return;
  aufnahmeZu();
  window.rohrpost.befehl('aufnahmeVerwerfen');
}

async function aufnahmeSenden() {
  if (!aufnahme) return;
  const { konto } = aufnahme;
  const auf = bezug?.art === 'antwort' ? bezug.kennung : undefined;
  aufnahmeZu();
  if (auf) bezugBeenden();
  zumEnde = true;
  const antwort = await window.rohrpost.befehl('aufnahmeSenden', auf ? { auf } : {});
  if (!antwort.ok) meldenIn(konto, 'Die Sprachnachricht ließ sich nicht senden.');
  else if (antwort.wert.grund) meldenIn(konto, AUFNAHME_GRUENDE[antwort.wert.grund] ?? AUFNAHME_GRUENDE.FEHLER);
}

/** Ereignisse der laufenden Aufnahme aus dem Kern. */
function aufnahmeEreignis(e) {
  if (!aufnahme) return;
  if (e.zustand === 'laeuft') pegelZeigen(e.ms, e.pegel);
  if (e.zustand === 'voll') aufnahmeSenden();
  if (e.zustand === 'fehler') {
    aufnahmeZu();
    melden(AUFNAHME_GRUENDE[e.grund] ?? AUFNAHME_GRUENDE.FEHLER);
  }
}

el('sprechen').addEventListener('click', aufnahmeStarten);
el('aufnahmeweg').addEventListener('click', aufnahmeVerwerfen);
el('aufnahmesenden').addEventListener('click', aufnahmeSenden);
