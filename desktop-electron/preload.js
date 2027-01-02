'use strict';
const { contextBridge, ipcRenderer, webUtils } = require('electron');

contextBridge.exposeInMainWorld('rohrpost', {
  befehl: (name, felder) => ipcRenderer.invoke('kern:befehl', name, felder),
  stand: () => ipcRenderer.invoke('kern:stand'),
  waehlen: (auswahl) => ipcRenderer.invoke('anhang:waehlen', auswahl),
  // Nur echte Dateien haben einen Pfad, von der Seite erzeugte liefern ''.
  dateien: (auswahl, ...dateien) => ipcRenderer.invoke('anhang:dateien', auswahl, dateien.map((d) => webUtils.getPathForFile(d))),
  ohnePfad: (datei) => webUtils.getPathForFile(datei) === '',
  speichern: (konto, kennung) => ipcRenderer.invoke('anhang:speichern', konto, kennung),
  kopieren: (text) => ipcRenderer.invoke('text:kopieren', text),
  oeffnen: (url) => ipcRenderer.invoke('link:oeffnen', url),
  anrufen: (konto, name) => ipcRenderer.send('anruf:starten', konto, name),
  beiEreignis: (f) => ipcRenderer.on('kern:ereignis', (_e, ereignis) => f(ereignis)),
});
