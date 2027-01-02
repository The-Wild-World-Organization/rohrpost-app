'use strict';
// Hauptprozess: startet den Kern, zeigt das Chatfenster und das Anruffenster und vermittelt zwischen ihnen.
const { app, BrowserWindow, dialog, ipcMain, protocol, session, clipboard, shell } = require('electron');
const path = require('node:path');
const { Kern, starteProzess } = require('./kern');
const { URSPRUNG, quellen, antworten } = require('./seite');
const { medium } = require('./medium');

const beispiel = process.argv.includes('--beispiel');
// Was jedes Fenster beim Kern darf. Alles andere wird abgelehnt.
// Befehle mit Dateipfaden (planen, anhangSpeichern) stehen nicht dabei: Pfade kommen nur aus diesem Prozess.
const CHAT_BEFEHLE = new Set(['gespraeche', 'nachrichten', 'schreiben', 'gelesen', 'planenBild', 'verwerfen', 'anhangSenden', 'anhangLaden', 'anhangBild',
  'aktionen', 'reagieren', 'bearbeiten', 'loeschen', 'weiterleiten', 'abstimmen', 'antippen', 'beenden', 'suchen',
  'schluessel', 'schluesselAnnehmen', 'schluesselGesehen', 'einstellungen', 'linkvorschau',
  'medienVergessen', 'angehoert', 'aufnahmeStarten', 'aufnahmeSenden', 'aufnahmeVerwerfen']);
const ANRUF_BEFEHLE = new Set(['turn', 'anrufSignal', 'anrufVermerken']);

// Eigener Ordner für Chromium, getrennt vom Datenordner des Kerns (%APPDATA%\Rohrpost).
app.setPath('userData', path.join(app.getPath('appData'), 'Rohrpost-Oberflaeche'));

// Vor `ready`: Die eigene Seite zählt als sichere Herkunft, mehr Rechte bekommt das Protokoll nicht.
protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, stream: true } }]);

// Im Paket keine Fernsteuerung durch Chromium: Weder die Fuses noch `devTools: false` schalten sie ab.
if (app.isPackaged) {
  for (const schalter of ['remote-debugging-port', 'remote-debugging-pipe']) app.commandLine.removeSwitch(schalter);
}

if (!app.requestSingleInstanceLock()) app.quit();
// Ein zweiter Start endet, das offene Fenster kommt dafür nach vorn.
app.on('second-instance', () => {
  if (!chat) return;
  if (chat.isMinimized()) chat.restore();
  chat.show();
  chat.focus();
});

let chat = null;
let anruf = null;
let kern = null;
let stand = { ereignis: 'stand', stand: 'start' };

const FENSTER = {
  contextIsolation: true,
  nodeIntegration: false,
  spellcheck: false,
  webSecurity: true,
  webviewTag: false,
  devTools: !app.isPackaged,
};

function absichern(fenster) {
  fenster.removeMenu();
  fenster.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  fenster.webContents.on('will-navigate', (e) => e.preventDefault());
  fenster.webContents.on('will-attach-webview', (e) => e.preventDefault());
}

/** Eine IPC-Nachricht zählt nur vom genannten Fenster, und nur solange dort die eigene Seite steht. */
function von(e, fenster) {
  return !!fenster && !fenster.isDestroyed() && e.sender === fenster.webContents
    && e.senderFrame?.url.startsWith(`${URSPRUNG}/`) === true;
}

function fensterOeffnen() {
  chat = new BrowserWindow({
    width: 1000,
    height: 700,
    title: 'Rohrpost',
    webPreferences: { ...FENSTER, sandbox: true, preload: path.join(__dirname, 'preload.js') },
  });
  absichern(chat);
  chat.loadURL(`${URSPRUNG}/ui/index.html`);
  chat.on('closed', () => {
    // Nach dem Schließen wirft jeder Zugriff auf das Fenster, auch in `kern:befehl` beim Auflegen.
    chat = null;
    app.quit();
  });

  // RingRTC ist ein natives Modul und braucht einen Preload ohne Sandbox. Dieses Fenster lädt nur die
  // eigene, feste Seite und zeigt keine Inhalte aus Nachrichten außer dem Namen (als Text).
  anruf = new BrowserWindow({
    width: 360,
    height: 260,
    show: false,
    alwaysOnTop: true,
    title: 'Rohrpost: Anruf',
    webPreferences: { ...FENSTER, sandbox: false, preload: path.join(__dirname, 'anruf', 'preload.js'), backgroundThrottling: false },
  });
  absichern(anruf);
  anruf.loadURL(`${URSPRUNG}/anruf/index.html`);
  anruf.on('close', (e) => {
    // Schließen legt auf, das Fenster bleibt für den nächsten Anruf.
    e.preventDefault();
    anruf.webContents.send('anruf:schliessen');
    anruf.hide();
  });
}

function anAlle(kanal, inhalt) {
  for (const f of [chat, anruf]) if (f && !f.isDestroyed()) f.webContents.send(kanal, inhalt);
}

function ereignis(e) {
  if (e.ereignis === 'stand') stand = e;
  if (e.ereignis === 'geaendert' && stand.stand === 'bereit') stand = { ...stand, verbindung: e.verbindung };
  if (e.ereignis === 'anrufsignal') {
    if (anruf && !anruf.isDestroyed()) anruf.webContents.send('kern:ereignis', e);
    return;
  }
  anAlle('kern:ereignis', e);
}

app.whenReady().then(() => {
  // Die Oberfläche braucht weder Netz noch Berechtigungen (AGENTS.md, Regel 6). Nur eigene Dateien.
  // Chromium lädt sonst Wörterbücher von Google nach. Abschalten allein genügt nicht, erst die leere Sprachliste
  // verhindert den Abruf beim Start.
  session.defaultSession.setSpellCheckerEnabled(false);
  session.defaultSession.setSpellCheckerLanguages([]);
  session.defaultSession.setPermissionRequestHandler((_w, _p, erlaubt) => erlaubt(false));
  session.defaultSession.setPermissionCheckHandler(() => false);
  session.defaultSession.webRequest.onBeforeRequest((details, weiter) => {
    weiter({ cancel: !/^(app|devtools):/.test(details.url) });
  });
  const woher = quellen(app.isPackaged, process.resourcesPath);
  protocol.handle('app', (anfrage) => (anfrage.url.startsWith(`${URSPRUNG}/medium/`)
    ? medium(anfrage, kern) : antworten(anfrage.url, woher)));

  ipcMain.handle('kern:befehl', (e, name, felder) => {
    const erlaubt = von(e, chat) ? CHAT_BEFEHLE : von(e, anruf) ? ANRUF_BEFEHLE : null;
    if (!erlaubt?.has(name) || !kern) return { ok: false };
    // Ein eingefügtes Bild: nur der Inhalt, nie ein Pfad.
    if (name === 'planenBild') return kern.befehl('planen', { auswahl: felder?.auswahl, bild: String(felder?.bild ?? '') });
    return kern.befehl(name, felder);
  });
  ipcMain.handle('anhang:waehlen', async (e, auswahl) => {
    if (!von(e, chat) || !kern) return { ok: false };
    const wahl = await dialog.showOpenDialog(chat, { title: 'Anhang senden', properties: ['openFile', 'multiSelections'] });
    if (wahl.canceled || !wahl.filePaths.length) return { ok: false, abgebrochen: true };
    return kern.befehl('planen', { auswahl, pfade: wahl.filePaths });
  });
  // Gezogene oder eingefügte Dateien. Die Pfade liest der Preload aus den Dateien selbst, die Seite kennt sie nicht.
  ipcMain.handle('anhang:dateien', (e, auswahl, pfade) => {
    if (!von(e, chat) || !kern || !Array.isArray(pfade)) return { ok: false };
    return kern.befehl('planen', { auswahl, pfade: pfade.filter((p) => typeof p === 'string' && path.isAbsolute(p)) });
  });
  ipcMain.handle('anhang:speichern', async (e, konto, kennung) => {
    if (!von(e, chat) || !kern) return { ok: false };
    const anhang = { konto: String(konto), kennung: String(kennung) };
    const name = await kern.befehl('speichername', anhang);
    if (!name.ok) return { ok: false };
    const wahl = await dialog.showSaveDialog(chat, { title: 'Speichern', defaultPath: path.join(app.getPath('downloads'), path.basename(name.wert)) });
    if (wahl.canceled || !wahl.filePath) return { ok: false, abgebrochen: true };
    return kern.befehl('anhangSpeichern', { ...anhang, ziel: wahl.filePath });
  });
  // Die Seite hat keine Rechte, auch nicht an der Zwischenablage. Hinein geht nur Text.
  ipcMain.handle('text:kopieren', (e, text) => {
    if (!von(e, chat) || typeof text !== 'string' || !text) return { ok: false };
    clipboard.writeText(text);
    return { ok: true };
  });
  // Eine Vorschaukarte geht im Browser auf. Die Adresse kam mit der Nachricht, darum nur https.
  ipcMain.handle('link:oeffnen', async (e, adresse) => {
    if (!von(e, chat) || typeof adresse !== 'string' || !URL.canParse(adresse)) return { ok: false };
    const url = new URL(adresse);
    if (url.protocol !== 'https:' || url.username || url.password) return { ok: false };
    await shell.openExternal(url.href);
    return { ok: true };
  });
  ipcMain.handle('kern:stand', (e) => (von(e, chat) || von(e, anruf) ? stand : null));
  ipcMain.on('anruf:zeigen', (e, an) => {
    if (!von(e, anruf)) return;
    if (an) anruf.show(); else anruf.hide();
  });
  ipcMain.on('anruf:starten', (e, konto, name) => {
    if (!von(e, chat) || beispiel) return;
    anruf.webContents.send('anruf:starten', { konto: String(konto), name: String(name) });
  });

  ipcMain.on('anruf:beendet', (e) => {
    if (von(e, anruf)) schluss();
  });

  fensterOeffnen();
  kern = new Kern(starteProzess({ beispiel, paket: app.isPackaged ? process.resourcesPath : null }), ereignis);
});

// Erst auflegen, dann beenden: Sonst klingelt es beim anderen weiter. Meldet sich das Anruffenster nicht, geht es
// nach kurzer Zeit trotzdem zu Ende.
const AUFLEGEN_MS = 2_500;
let abschied = null; // null, 'wartet', 'fertig'

let kernEnde = null; // null, 'wartet', 'fertig'

function schluss() {
  if (abschied !== 'wartet') return;
  abschied = 'fertig';
  app.quit();
}

app.on('before-quit', (e) => {
  if (abschied !== 'fertig' && anruf && kern) {
    e.preventDefault();
    if (abschied) return;
    abschied = 'wartet';
    anruf.webContents.send('anruf:beenden');
    setTimeout(schluss, AUFLEGEN_MS);
    return;
  }
  if (kern && kernEnde !== 'fertig') {
    e.preventDefault();
    if (kernEnde) return;
    kernEnde = 'wartet';
  }
  const fenster = anruf;
  anruf = null;
  fenster?.destroy();
  if (kernEnde !== 'wartet') return;
  if (chat && !chat.isDestroyed()) chat.hide();
  kern.beenden().then(() => {
    kernEnde = 'fertig';
    app.quit();
  });
});
