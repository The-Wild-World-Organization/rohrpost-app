'use strict';
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('rohrpost', {
  befehl: (name, felder) => ipcRenderer.invoke('kern:befehl', name, felder),
  stand: () => ipcRenderer.invoke('kern:stand'),
  anrufen: (konto, name) => ipcRenderer.send('anruf:starten', konto, name),
  beiEreignis: (f) => ipcRenderer.on('kern:ereignis', (_e, ereignis) => f(ereignis)),
});
