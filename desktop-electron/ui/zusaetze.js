'use strict';
// Suche, Weiterleiten, Abstimmungen, Link-Vorschau und Schlüsselhinweis. Läuft nach app.js im selben Fenster und
// nutzt dessen Bausteine. Was vom Kern kommt, geht auch hier nur als Text in die Seite.

let gespraeche = []; // die zuletzt gezeichnete Liste, für die Ziele beim Weiterleiten
let chatTreffer = []; // Kennungen der Treffer im offenen Chat, älteste zuerst
let chatWahl = null; // Kennung des gewählten Treffers, er bleibt markiert und im Verlauf
let springZu = null; // Kennung, zu der der nächste Verlauf rollt
let entwurfFuer = null; // { konto, ersetzt }: für welchen Chat die Abstimmung im Formular ist
let waehlerOffen = null; // Kennung der Abstimmung, bei der die Namen stehen
let schluesselStand = null; // { konto, wechsel, neu, gesperrt }
const MAX_ANTWORTEN = 10; // wie `Inhalt.MAX_ANTWORTEN` im Kern
let antwortfelder = []; // die Eingabefelder der Antworten im Formular

// --- Suche in allen Chats ------------------------------------------------------------------------------------

async function ueberallSuchen() {
  const text = el('suchealle').value.trim();
  const an = text.length > 0;
  el('liste').hidden = an;
  el('treffer').hidden = !an;
  if (!an) {
    // Ohne Suche bleibt auch keine Nachricht markiert.
    if (chatWahl && el('chatsuche').hidden) {
      chatWahl = springZu = null;
      verlaufLaden();
    }
    return el('treffer').replaceChildren();
  }
  if (text.length < 2) return el('treffer').replaceChildren(baustein('p', 'leise', 'Mindestens 2 Buchstaben eingeben.'));
  const antwort = await window.rohrpost.befehl('suchen', { text });
  // Inzwischen weitergetippt: Die Antwort auf das neue Wort kommt noch.
  if (!antwort.ok || el('suchealle').value.trim() !== text) return;
  if (!antwort.wert.length) return el('treffer').replaceChildren(baustein('p', 'leise', 'Nichts gefunden.'));
  el('treffer').replaceChildren(...antwort.wert.map((t) => {
    const knopf = knopfZu('', () => trefferOeffnen(t));
    const stueck = baustein('span', 'vorschau');
    stueck.append(baustein('span', '', t.vor), baustein('mark', '', t.treffer), baustein('span', '', t.nach));
    const datum = new Date(t.zeit).toLocaleDateString('de-DE', { day: '2-digit', month: '2-digit', year: '2-digit' });
    knopf.append(baustein('strong', '', `${t.name || 'Unbekannt'} · ${datum} ${uhrzeit(t.zeit)}`), stueck);
    return knopf;
  }));
}

function trefferOeffnen(t) {
  const g = gespraeche.find((x) => x.konto === t.konto);
  if (!g) return;
  // Im offenen Chat bliebe sonst dessen eigene Suche mit altem Wort und Zähler stehen.
  chatsucheZu();
  oeffnen(g, t.kennung);
}

// --- Suche im offenen Chat -----------------------------------------------------------------------------------

function chatsucheOeffnen() {
  el('chatsuche').hidden = false;
  el('suchtext').focus();
}

function chatsucheZu() {
  el('chatsuche').hidden = true;
  el('suchtext').value = '';
  el('suchstand').textContent = '';
  chatTreffer = [];
  chatWahl = springZu = null;
}

/** Mit [behalten] nach Änderungen: Der gewählte Treffer bleibt, solange es ihn gibt, und nichts rollt. */
async function imChatSuchen(behalten) {
  if (!offen) return;
  const konto = offen.konto;
  const text = el('suchtext').value.trim();
  const antwort = text ? await window.rohrpost.befehl('suchen', { konto, text }) : { ok: true, wert: [] };
  if (!antwort.ok || offen?.konto !== konto || el('suchtext').value.trim() !== text) return;
  chatTreffer = antwort.wert;
  const bisher = chatTreffer.indexOf(chatWahl);
  if (behalten && bisher >= 0) return trefferStand(bisher, text);
  // Ein neues Suchwort wählt den neuesten Treffer.
  trefferWaehlen(chatTreffer.length - 1, text);
}

function trefferWaehlen(nr, text = el('suchtext').value.trim()) {
  chatWahl = springZu = chatTreffer[nr] ?? null;
  trefferStand(nr, text);
  verlaufLaden();
}

function trefferStand(nr, text) {
  el('suchstand').textContent = !text ? '' : chatTreffer.length ? `${nr + 1} von ${chatTreffer.length}` : 'Keine Treffer';
}

function trefferWeiter(schritt) {
  const n = chatTreffer.length;
  if (n) trefferWaehlen((chatTreffer.indexOf(chatWahl) + schritt + n) % n);
}

// --- Weiterleiten --------------------------------------------------------------------------------------------

function weiterleitenFragen(konto, n) {
  const ziele = gespraeche.filter((g) => g.schreibbar && g.konto !== konto);
  el('weiterleer').hidden = ziele.length > 0;
  el('ziele').replaceChildren(...ziele.map((g) => knopfZu(`${g.name || 'Unbekannt'}${g.gruppe ? ' (Gruppe)' : ''}`, async () => {
    weiterZu();
    const antwort = await window.rohrpost.befehl('weiterleiten', { konto, kennung: n.kennung, an: g.konto });
    meldenIn(konto, antwort.ok
      ? `Weitergeleitet an ${g.name || 'Unbekannt'}${g.gruppe ? ' (Gruppe)' : ''}.`
      : 'Das Weiterleiten hat nicht geklappt (zu groß, nicht mehr da oder Schlüssel geändert).');
  })));
  el('weiter').hidden = false;
}

function weiterZu() {
  el('weiter').hidden = true;
  el('ziele').replaceChildren();
}

// --- Abstimmungen --------------------------------------------------------------------------------------------

function antwortfeld(wert) {
  const feld = baustein('input');
  feld.autocomplete = 'off';
  feld.maxLength = 256;
  feld.value = wert;
  feld.addEventListener('input', () => antwortzeilen(antwortfelder));
  return feld;
}

/** Am Ende steht immer genau eine leere Zeile, mindestens sind es zwei (wie `antwortzeilen` in der bisherigen App). */
function antwortzeilen(felder) {
  let voll = felder.length;
  while (voll && !felder[voll - 1].value.trim()) voll--;
  const soll = Math.max(2, Math.min(MAX_ANTWORTEN, voll + 1));
  // Nur hinten und nur, was sich ändert: Ein neu eingehängtes Feld verlöre den Fokus.
  while (felder.length > soll) felder.pop().remove();
  while (felder.length < soll) {
    felder.push(antwortfeld(''));
    el('antworten').append(felder[felder.length - 1]);
  }
  felder.forEach((feld, i) => { feld.placeholder = `Antwort ${i + 1}`; });
}

function abstimmungOeffnen(n) {
  if (!offen || anhaengeWarten()) return;
  bezugBeenden();
  entwurfFuer = { konto: offen.konto, ersetzt: n?.kennung };
  el('frage').value = n?.text ?? '';
  el('mehrere').checked = n?.abstimmung.mehrere ?? false;
  antwortfelder = (n?.abstimmung.antworten ?? []).map((a) => antwortfeld(a.text));
  el('antworten').replaceChildren(...antwortfelder);
  antwortzeilen(antwortfelder);
  el('abstimmung').hidden = false;
  el('frage').focus();
}

function abstimmungZu() {
  entwurfFuer = null;
  el('abstimmung').hidden = true;
  antwortfelder = [];
  el('antworten').replaceChildren();
}

async function abstimmungSenden() {
  // Während eines großen Anhangs wartet die Antwort, ein zweites Absenden legte sonst eine zweite an.
  if (!entwurfFuer || entwurfFuer.unterwegs) return;
  entwurfFuer.unterwegs = true;
  const { konto, ersetzt } = entwurfFuer;
  const entwurf = entwurfFuer;
  const antwort = await window.rohrpost.befehl('abstimmen', {
    konto, frage: el('frage').value, antworten: antwortfelder.map((f) => f.value), mehrere: el('mehrere').checked, ...(ersetzt && { ersetzt }),
  });
  entwurf.unterwegs = false;
  // Das Formular bleibt bei einem Fehler, damit nichts neu getippt werden muss.
  if (!antwort.ok) {
    meldenIn(konto, ersetzt
      ? 'Die Abstimmung lässt sich nicht mehr bearbeiten (beendet oder gelöscht).'
      : 'Die Abstimmung ließ sich nicht senden. Sie braucht eine Frage und mindestens zwei Antworten.');
    return;
  }
  if (entwurfFuer === entwurf) abstimmungZu();
  zumEnde = true;
}

function abstimmungKarte(konto, n) {
  const a = n.abstimmung;
  const karte = baustein('div', 'umfrage');
  karte.append(
    baustein('p', 'frage', n.text),
    baustein('small', '', a.beendet ? 'Abstimmung beendet' : a.mehrere ? 'Abstimmung, mehrere Antworten möglich' : 'Abstimmung'),
  );
  a.antworten.forEach((antwort, i) => {
    const knopf = knopfZu('', () => auftrag('antippen', { konto, kennung: n.kennung, nummer: i }, 'Die Stimme ließ sich nicht senden.'));
    if (antwort.gewaehlt) knopf.className = 'meine';
    knopf.disabled = !a.kann;
    knopf.ariaPressed = String(antwort.gewaehlt);
    const balken = baustein('progress');
    balken.max = Math.max(1, a.stimmen);
    balken.value = antwort.wer.length;
    knopf.append(baustein('span', '', antwort.text), baustein('span', 'anzahl', String(antwort.wer.length)), balken);
    karte.append(knopf);
    if (waehlerOffen === n.kennung) karte.append(baustein('small', '', antwort.wer.length ? antwort.wer.join(', ') : 'Niemand'));
  });
  return karte;
}

// --- Link-Vorschau -------------------------------------------------------------------------------------------

/** Nur die Karte ist anklickbar, und geöffnet wird im Hauptprozess nur https. */
function linkKarte(v) {
  const karte = knopfZu('', () => window.rohrpost.oeffnen(v.url));
  karte.className = 'linkkarte';
  karte.title = v.url;
  if (v.bild) {
    const bild = baustein('img');
    bild.src = `data:image/jpeg;base64,${v.bild}`;
    bild.alt = '';
    karte.append(bild);
  }
  if (v.titel) karte.append(baustein('strong', '', v.titel));
  if (v.beschreibung) karte.append(baustein('span', '', v.beschreibung));
  karte.append(baustein('small', '', v.rechner));
  return karte;
}

async function einstellungenLaden() {
  const antwort = await window.rohrpost.befehl('einstellungen');
  if (antwort.ok) el('linkvorschau').checked = !!antwort.wert?.linkvorschau;
}

// --- Schlüsselhinweis ----------------------------------------------------------------------------------------

async function schluesselLaden() {
  if (!offen) return;
  const konto = offen.konto;
  const antwort = await window.rohrpost.befehl('schluessel', { konto });
  if (!antwort.ok || offen?.konto !== konto) return;
  schluesselStand = { konto, ...antwort.wert };
  kastenZeigen('wechsel', antwort.wert?.wechsel);
  kastenZeigen('neu', antwort.wert?.neu);
  eingabeZeigen();
}

/** Das Feld weicht der laufenden Aufnahme. Und zu zweit ginge bei geändertem Schlüssel nichts hinaus, der Hinweis steht an seiner Stelle. */
function eingabeZeigen() {
  el('eingabe').hidden = !!aufnahme || !!schluesselStand?.gesperrt;
}

function kastenZeigen(art, k) {
  el(`${art}kasten`).hidden = !k;
  el(`${art}titel`).textContent = k?.titel ?? '';
  el(`${art}text`).textContent = k?.text ?? '';
}

function kaestenZu() {
  schluesselStand = null;
  kastenZeigen('wechsel');
  kastenZeigen('neu');
  eingabeZeigen();
}

async function schluesselBestaetigen(art, befehl, fehler) {
  const wer = schluesselStand?.[art]?.wer;
  if (!wer) return;
  const konto = schluesselStand.konto;
  // Genau die Marken, die gezeigt wurden: Ein noch neuerer Schlüssel wird nicht mit angenommen.
  const antwort = await window.rohrpost.befehl(befehl, { wer });
  if (!antwort.ok) meldenIn(konto, fehler);
  schluesselLaden();
}

// --- Verdrahtung ---------------------------------------------------------------------------------------------

/** Beim Wechsel des Chats: nichts vom alten bleibt stehen. */
function zusaetzeZuruecksetzen() {
  chatsucheZu();
  weiterZu();
  abstimmungZu();
  kaestenZu();
  waehlerOffen = null;
}

/** Escape: schließt das Oberste, `false`, wenn hier nichts offen ist. */
function zusaetzeSchliessen() {
  if (!el('weiter').hidden) weiterZu();
  else if (!el('abstimmung').hidden) abstimmungZu();
  else if (!el('chatsuche').hidden) {
    chatsucheZu();
    verlaufLaden();
  } else if (el('suchealle').value) {
    el('suchealle').value = '';
    ueberallSuchen();
  } else return false;
  return true;
}

el('suchealle').addEventListener('input', ueberallSuchen);
el('imchat').addEventListener('click', chatsucheOeffnen);
el('suchtext').addEventListener('input', () => imChatSuchen());
el('suchtext').addEventListener('keydown', (e) => {
  if (e.key === 'Enter') trefferWeiter(e.shiftKey ? -1 : 1);
});
el('suchvor').addEventListener('click', () => trefferWeiter(-1));
el('suchnach').addEventListener('click', () => trefferWeiter(1));
el('suchzu').addEventListener('click', () => {
  chatsucheZu();
  verlaufLaden();
});
el('weiterzu').addEventListener('click', weiterZu);
el('umfrage').addEventListener('click', () => abstimmungOeffnen());
el('abstimmungzu').addEventListener('click', abstimmungZu);
el('abstimmung').addEventListener('submit', (e) => {
  e.preventDefault();
  abstimmungSenden();
});
el('wechselja').addEventListener('click', () => schluesselBestaetigen('wechsel', 'schluesselAnnehmen', 'Der neue Schlüssel ließ sich nicht annehmen.'));
el('neuja').addEventListener('click', () => schluesselBestaetigen('neu', 'schluesselGesehen', 'Der Hinweis ließ sich nicht schließen.'));
el('linkvorschau').addEventListener('change', async () => {
  const antwort = await window.rohrpost.befehl('linkvorschau', { an: el('linkvorschau').checked });
  // Was der Kern nicht gemerkt hat, steht auch nicht im Kästchen.
  if (!antwort.ok) einstellungenLaden();
});
