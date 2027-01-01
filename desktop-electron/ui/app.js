'use strict';
// Chatfenster. Alles aus Nachrichten geht nur als Text in die Seite (textContent), nie als HTML.
const el = (id) => document.getElementById(id);
let offen = null; // { konto, name, gruppe }
let zumEnde = false; // nach dem Öffnen und Senden ans Ende des Verlaufs, sonst nur, wenn man schon dort ist
const zurueck = new Map(); // Text, der nicht hinausging, während ein anderer Chat offen war, je Konto
let auswahl = null; // { nummer, konto }: was zum Senden bereitliegt
const bilder = new Map(); // geladene Bilder des offenen Chats als data:-Adresse, nur im Arbeitsspeicher
const angefordert = new Set(); // Fotos, die schon von selbst angefordert wurden
const fortschritte = new Map(); // Kennung -> Fortschrittsbalken im offenen Verlauf
const meldungen = new Map(); // Meldung für einen Chat, der gerade nicht offen ist, je Konto
let planend = Promise.resolve(); // Kette der Planungen
let planungen = 0; // wie viele davon noch laufen
let verworfen = 0; // zählt jedes Verwerfen, ältere Planungen gelten dann nicht mehr

// Wie in der bisherigen App (`Chats.kt`). Abmelden kann bis zum Umschalten nur sie.
const HINWEISE = {
  AUS: 'Verbinde …',
  VERBINDET: 'Verbinde …',
  KEIN_NETZ: 'Kein Netz, ich versuche es weiter.',
  ABGEMELDET: 'Der Server kennt diesen PC nicht mehr. Neue Nachrichten kommen hier nicht an. Bitte in der bisherigen PC-App in den Einstellungen abmelden und neu koppeln.',
};

const ARTEN = { ANRUF: 'Anruf', ABSTIMMUNG: 'Abstimmung' };
const GELOESCHT = { BEI_MIR: 'Du hast diese Nachricht gelöscht', FUER_ALLE: 'Nachricht gelöscht' };
const inhalt = (n) => GELOESCHT[n.geloescht] || n.text || n.anhang?.zeile || ARTEN[n.art] || 'Nachricht';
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
  if (offen?.konto !== g.konto) {
    auswahlVerwerfen();
    bilder.clear();
    angefordert.clear();
    melden(meldungen.get(g.konto) ?? '');
    meldungen.delete(g.konto);
  }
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
  fortschritte.clear();
  liste.replaceChildren(...antwort.wert.map((n) => blase(n, konto)));
  if (amEnde) liste.lastElementChild?.scrollIntoView();
  else liste.scrollTop = stelle;
  // Nur bei Neuem: Die Demoansicht meldet nach jedem „gelesen“ eine Änderung, das liefe sonst im Kreis.
  if (document.hasFocus() && antwort.wert.some((n) => !n.aus && n.zustand === 'NEU')) window.rohrpost.befehl('gelesen', { konto });
}

/** Nur die Balken ändern. Neu gezeichnet wird erst, wenn einer fehlt, sonst gingen Klicks und Fokus verloren. */
async function fortschrittLaden() {
  if (!offen) return;
  const konto = offen.konto;
  const antwort = await window.rohrpost.befehl('nachrichten', { konto });
  if (!antwort.ok || offen?.konto !== konto) return;
  for (const n of antwort.wert) {
    if (n.anhang?.prozent === undefined) continue;
    const balken = fortschritte.get(n.kennung);
    if (!balken) return verlaufLaden();
    balken.value = n.anhang.prozent;
  }
}

el('eingabe').addEventListener('submit', async (e) => {
  e.preventDefault();
  const text = el('text').value.trim();
  if (!offen) return;
  // Erst wenn alles bereitliegt, sonst ginge die Hälfte ohne den Rest hinaus.
  if (planungen) {
    melden('Die Dateien werden noch vorbereitet. Gleich noch einmal Enter.');
    return;
  }
  if (auswahl?.konto === offen.konto) {
    auswahlSenden(text);
    return;
  }
  if (!text) return;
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
function blase(n, konto) {
  const zeile = baustein('li', n.aus ? 'aus' : 'ein');
  if (n.von) zeile.append(baustein('strong', '', n.von));
  const a = n.anhang;
  if (a?.bild) zeile.append(bild(konto, n.kennung, a.art));
  else if (a) zeile.append(baustein('p', 'datei', a.zeile));
  if (!a || n.text) zeile.append(baustein('p', '', inhalt(n)));
  if (a?.prozent !== undefined) {
    const balken = baustein('progress', '');
    balken.max = 100;
    balken.value = a.prozent;
    fortschritte.set(n.kennung, balken);
    zeile.append(balken);
  }
  if (a?.laden) {
    const knopf = knopfZu('Laden', () => window.rohrpost.befehl('anhangLaden', { konto, kennung: n.kennung }));
    if (a.nachladen && !angefordert.has(n.kennung)) {
      knopf.dataset.nachladen = 'ja';
      knopf.dataset.konto = konto;
      knopf.dataset.kennung = n.kennung;
      sichtbar.observe(knopf);
    }
    zeile.append(knopf);
  }
  if (a?.speichern) {
    zeile.append(knopfZu('Speichern …', async () => {
      const antwort = await window.rohrpost.speichern(konto, n.kennung);
      if (!antwort.ok && !antwort.abgebrochen) melden('Das Speichern hat nicht geklappt. Es wurde nichts abgelegt.');
    }));
  }
  zeile.append(baustein('small', n.fehler ? 'fehler' : '', [uhrzeit(n.zeit), n.stand].filter(Boolean).join(' · ')));
  if (n.warnung) zeile.append(baustein('small', 'fehler', n.warnung));
  return zeile;
}

function knopfZu(text, tun) {
  const knopf = baustein('button', '', text);
  knopf.type = 'button';
  knopf.addEventListener('click', tun);
  return knopf;
}

/** Ein Bild aus dem Kern. Geladen wird erst, wenn es in die Nähe des Sichtbaren kommt. */
function bild(konto, kennung, art) {
  const e = baustein('img', 'foto');
  e.alt = 'Foto';
  const fertig = bilder.get(kennung);
  if (fertig) e.src = fertig;
  else {
    e.dataset.konto = konto;
    e.dataset.kennung = kennung;
    e.dataset.art = art;
    sichtbar.observe(e);
  }
  return e;
}

const sichtbar = new IntersectionObserver((eintraege) => {
  for (const { isIntersecting, target } of eintraege) {
    if (!isIntersecting) continue;
    sichtbar.unobserve(target);
    if (target.dataset.nachladen) nachladen(target.dataset);
    else bildLaden(target);
  }
}, { root: el('nachrichten'), rootMargin: '600px' });

/** Je Foto nur ein Versuch von selbst. Scheitert er, bleibt der Knopf „Laden“. */
function nachladen({ konto, kennung }) {
  if (angefordert.has(kennung)) return;
  angefordert.add(kennung);
  window.rohrpost.befehl('anhangLaden', { konto, kennung });
}

async function bildLaden(e) {
  const { konto, kennung, art } = e.dataset;
  const antwort = await window.rohrpost.befehl('anhangBild', { konto, kennung });
  if (!antwort.ok || offen?.konto !== konto) return;
  const adresse = `data:${art};base64,${antwort.wert}`;
  bilder.set(kennung, adresse);
  const liste = el('nachrichten');
  const amEnde = liste.scrollHeight - liste.scrollTop - liste.clientHeight < 40;
  e.addEventListener('load', () => { if (amEnde) liste.scrollTop = liste.scrollHeight; });
  e.src = adresse;
}

function melden(text) {
  el('meldezeile').textContent = text;
  el('meldezeile').hidden = !text;
}

/** Nimmt eine Antwort von `planen` an und zeigt, was bereitliegt. */
function auswahlZeigen(antwort, konto) {
  if (antwort.abgebrochen) return;
  if (!antwort.ok) {
    melden('Die Dateien ließen sich nicht vorbereiten.');
    return;
  }
  const { auswahl: nummer, teile, uebergangen } = antwort.wert;
  if (offen?.konto !== konto) {
    window.rohrpost.befehl('verwerfen', { auswahl: nummer });
    return;
  }
  melden(uebergangen ? 'Nicht alles ließ sich übernehmen (nicht lesbar oder mehr als 30).' : '');
  auswahl = teile.length ? { nummer, konto } : null;
  el('auswahl').hidden = !auswahl;
  el('text').placeholder = auswahl ? 'Text dazu (wer mag)' : 'Nachricht';
  el('teile').replaceChildren(...teile.map((t) => {
    const teil = baustein('li', '');
    if (t.bild) {
      const vorschau = baustein('img', '');
      vorschau.src = `data:image/jpeg;base64,${t.bild}`;
      vorschau.alt = t.name;
      teil.append(vorschau);
    } else teil.append(baustein('span', '', t.name));
    return teil;
  }));
  el('text').focus();
}

function auswahlLeeren() {
  auswahl = null;
  el('auswahl').hidden = true;
  el('teile').replaceChildren();
  el('text').placeholder = 'Nachricht';
}

function auswahlVerwerfen() {
  verworfen++;
  if (!auswahl) return;
  const { nummer } = auswahl;
  auswahlLeeren();
  window.rohrpost.befehl('verwerfen', { auswahl: nummer });
}

async function auswahlSenden(text) {
  const { nummer, konto } = auswahl;
  auswahlLeeren();
  el('text').value = '';
  zumEnde = true;
  const antwort = await window.rohrpost.befehl('anhangSenden', { konto, auswahl: nummer, text });
  if (!antwort.ok || antwort.wert.textOffen) textZurueck(konto, text);
  if (!antwort.ok || antwort.wert.gescheitert) meldenIn(konto, 'Nicht alles ließ sich senden (zu groß, nicht lesbar oder kein Platz).');
}

/** Die Meldung gehört zu ihrem Chat und wartet, bis er offen ist. */
function meldenIn(konto, text) {
  if (offen?.konto === konto) melden(text);
  else meldungen.set(konto, text);
}

/**
 * Planungen laufen nacheinander, jede baut auf der Nummer der vorigen auf. Wurde inzwischen verworfen oder der Chat
 * gewechselt, gilt ihr Ergebnis nicht mehr.
 */
function planen(arbeit) {
  if (!offen) return;
  const konto = offen.konto;
  const stand = verworfen;
  planungen++;
  planend = planend.then(async () => {
    if (stand !== verworfen) return;
    const antwort = await arbeit(auswahl?.konto === konto ? auswahl.nummer : undefined);
    if (stand === verworfen) auswahlZeigen(antwort, konto);
    else if (antwort.ok) window.rohrpost.befehl('verwerfen', { auswahl: antwort.wert.auswahl });
  }).catch(() => melden('Die Dateien ließen sich nicht vorbereiten.')).finally(() => { planungen--; });
}

/** Gezogene oder eingefügte Dateien. Ein Bild ohne Datei (Bildschirmfoto) geht als Inhalt an den Kern. */
function uebernehmen(dateien) {
  const bildInhalt = (d) => d.type.startsWith('image/') && window.rohrpost.ohnePfad(d);
  const echte = dateien.filter((d) => !bildInhalt(d));
  if (echte.length) planen((nummer) => window.rohrpost.dateien(nummer, ...echte));
  for (const bild of dateien.filter(bildInhalt)) {
    planen(async (nummer) => {
      const bytes = new Uint8Array(await bild.arrayBuffer());
      let binaer = '';
      for (let i = 0; i < bytes.length; i += 0x8000) binaer += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
      return window.rohrpost.befehl('planenBild', { auswahl: nummer, bild: btoa(binaer) });
    });
  }
}

el('anhang').addEventListener('click', () => planen((nummer) => window.rohrpost.waehlen(nummer)));
el('verwerfen').addEventListener('click', auswahlVerwerfen);
el('text').addEventListener('paste', (e) => {
  const dateien = [...(e.clipboardData?.files ?? [])];
  if (!dateien.length) return;
  // Word und Excel legen neben den Text ein Bild davon. Dann gilt der Text, wie in der bisherigen App.
  if (e.clipboardData.types?.includes('text/plain') && dateien.every((d) => window.rohrpost.ohnePfad(d))) return;
  e.preventDefault();
  uebernehmen(dateien);
});
el('gespraech').addEventListener('dragover', (e) => e.preventDefault());
el('gespraech').addEventListener('drop', (e) => {
  e.preventDefault();
  uebernehmen([...(e.dataTransfer?.files ?? [])]);
});
el('anrufen').addEventListener('click', () => offen && window.rohrpost.anrufen(offen.konto, offen.name));
window.addEventListener('focus', verlaufLaden);

window.rohrpost.beiEreignis((e) => {
  if (e.ereignis === 'stand') standZeigen(e);
  if (e.ereignis === 'fortschritt') fortschrittLaden();
  if (e.ereignis === 'geaendert') {
    verbindungZeigen(e.verbindung);
    listeLaden();
    verlaufLaden();
  }
});
window.rohrpost.stand().then(standZeigen);
