'use strict';
// Chatfenster. Alles aus Nachrichten geht nur als Text in die Seite (textContent), nie als HTML.
const el = (id) => document.getElementById(id);
let offen = null; // { konto, name, gruppe }
let zumEnde = false; // nach dem Öffnen und Senden ans Ende des Verlaufs, sonst nur, wenn man schon dort ist
const zurueck = new Map(); // Text, der nicht hinausging, während ein anderer Chat offen war, je Konto

// Wie in der bisherigen App (`Chats.kt`). Abmelden kann bis zum Umschalten nur sie.
const HINWEISE = {
  AUS: 'Verbinde …',
  VERBINDET: 'Verbinde …',
  KEIN_NETZ: 'Kein Netz, ich versuche es weiter.',
  ABGEMELDET: 'Der Server kennt diesen PC nicht mehr. Neue Nachrichten kommen hier nicht an. Bitte in der bisherigen PC-App in den Einstellungen abmelden und neu koppeln.',
};

const ARTEN = { ANHANG: 'Anhang', ANRUF: 'Anruf', ABSTIMMUNG: 'Abstimmung' };
const GELOESCHT = { BEI_MIR: 'Du hast diese Nachricht gelöscht', FUER_ALLE: 'Nachricht gelöscht' };
const inhalt = (n) => GELOESCHT[n.geloescht] || n.text || ARTEN[n.art] || 'Nachricht';
const uhrzeit = (ms) => new Date(ms).toLocaleTimeString('de-DE', { hour: '2-digit', minute: '2-digit' });

function baustein(art, klasse, text) {
  const e = document.createElement(art);
  if (klasse) e.className = klasse;
  if (text !== undefined) e.textContent = text;
  return e;
}

function qrZeichnen(zeilen) {
  const canvas = el('qr');
  const zelle = 6;
  const rand = 4 * zelle;
  canvas.width = canvas.height = zeilen.length * zelle + 2 * rand;
  const stift = canvas.getContext('2d');
  stift.fillStyle = '#fff';
  stift.fillRect(0, 0, canvas.width, canvas.height);
  stift.fillStyle = '#000';
  zeilen.forEach((zeile, y) => [...zeile].forEach((z, x) => {
    if (z === '1') stift.fillRect(rand + x * zelle, rand + y * zelle, zelle, zelle);
  }));
}

function verbindungZeigen(verbindung) {
  const text = HINWEISE[verbindung] ?? '';
  el('hinweis').hidden = !text;
  // Nur bei einem Wechsel, sonst läse ein Vorleseprogramm den Hinweis bei jeder Änderung neu.
  if (el('hinweis').textContent !== text) el('hinweis').textContent = text;
}

function standZeigen(e) {
  const bereit = e.stand === 'bereit';
  el('meldung').hidden = bereit;
  el('chats').hidden = !bereit;
  if (bereit) {
    verbindungZeigen(e.verbindung);
    listeLaden();
    return;
  }
  el('qr').width = el('qr').height = 0;
  if (e.stand === 'koppeln') {
    el('meldungstext').textContent = 'Am Handy: Rohrpost öffnen, Zahnrad, „Meine PCs“, „PC koppeln“ und diesen Code scannen.';
    qrZeichnen(e.qr);
  } else {
    el('meldungstext').textContent = e.stand === 'fehler' ? e.text : 'Einen Moment …';
  }
}

async function listeLaden() {
  const antwort = await window.rohrpost.befehl('gespraeche');
  if (!antwort.ok) return;
  el('liste').replaceChildren(...antwort.wert.map((g) => {
    const knopf = baustein('button', offen?.konto === g.konto ? 'gewaehlt' : '');
    knopf.type = 'button';
    knopf.append(
      baustein('strong', '', g.name || 'Unbekannt'),
      baustein('span', 'vorschau', g.letzte ? inhalt(g.letzte) : ''),
    );
    if (g.ungelesen > 0) knopf.append(baustein('span', 'zahl', String(g.ungelesen)));
    knopf.addEventListener('click', () => oeffnen(g));
    return knopf;
  }));
}

async function oeffnen(g) {
  offen = { konto: g.konto, name: g.name || 'Unbekannt', gruppe: g.gruppe };
  el('gespraech').hidden = false;
  el('name').textContent = offen.name;
  el('anrufen').hidden = offen.gruppe;
  zumEnde = true;
  textZurueck(offen.konto, zurueck.get(offen.konto));
  await verlaufLaden();
  el('text').focus();
}

async function verlaufLaden() {
  if (!offen) return;
  const konto = offen.konto;
  const antwort = await window.rohrpost.befehl('nachrichten', { konto });
  if (!antwort.ok || offen?.konto !== konto) return;
  const liste = el('nachrichten');
  const stelle = liste.scrollTop;
  const amEnde = zumEnde || liste.scrollHeight - stelle - liste.clientHeight < 40;
  zumEnde = false;
  liste.replaceChildren(...antwort.wert.map((n) => {
    const zeile = baustein('li', n.aus ? 'aus' : 'ein');
    zeile.append(baustein('p', '', inhalt(n)), baustein('small', '', `${uhrzeit(n.zeit)}${n.aus && !n.geloescht ? ` · ${n.zustand.toLowerCase()}` : ''}`));
    return zeile;
  }));
  if (amEnde) liste.lastElementChild?.scrollIntoView();
  else liste.scrollTop = stelle;
  // Nur bei Neuem: Die Demoansicht meldet nach jedem „gelesen“ eine Änderung, das liefe sonst im Kreis.
  if (document.hasFocus() && antwort.wert.some((n) => !n.aus && n.zustand === 'NEU')) window.rohrpost.befehl('gelesen', { konto });
}

el('eingabe').addEventListener('submit', async (e) => {
  e.preventDefault();
  const text = el('text').value.trim();
  if (!text || !offen) return;
  const konto = offen.konto;
  // Sofort leeren, damit ein zweites Enter nichts doppelt schickt und neu Getipptes stehen bleibt.
  el('text').value = '';
  zumEnde = true;
  const antwort = await window.rohrpost.befehl('schreiben', { konto, text });
  if (!antwort.ok) textZurueck(konto, text);
});

/** Bringt nicht gesendeten Text zurück ins Feld, vor schon neu Getipptes, oder merkt ihn, bis sein Chat offen ist. */
function textZurueck(konto, text) {
  if (!text) return;
  if (offen?.konto !== konto) {
    zurueck.set(konto, [zurueck.get(konto), text].filter(Boolean).join(' '));
    return;
  }
  zurueck.delete(konto);
  el('text').value = [text, el('text').value].filter(Boolean).join(' ');
}
el('anrufen').addEventListener('click', () => offen && window.rohrpost.anrufen(offen.konto, offen.name));
window.addEventListener('focus', verlaufLaden);

window.rohrpost.beiEreignis((e) => {
  if (e.ereignis === 'stand') standZeigen(e);
  if (e.ereignis === 'geaendert') {
    verbindungZeigen(e.verbindung);
    listeLaden();
    verlaufLaden();
  }
});
window.rohrpost.stand().then(standZeigen);
