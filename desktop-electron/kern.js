'use strict';
// Der Kotlin-Kern als Kindprozess. Eine Zeile JSON je Befehl, Antwort und Ereignis
// (desktop/.../helfer/Kernprotokoll.kt), ohne Netzwerk-Port.
const { spawn } = require('node:child_process');
const path = require('node:path');
const readline = require('node:readline');

const HAUPTKLASSE = 'de.m3n5ch.rohrpost.desktop.helfer.HelferKt';

function javaProgramm(env = process.env, plattform = process.platform) {
  const name = plattform === 'win32' ? 'java.exe' : 'java';
  return env.JAVA_HOME ? path.join(env.JAVA_HOME, 'bin', name) : name;
}

function starteProzess({ beispiel = false } = {}) {
  const lib = process.env.ROHRPOST_KERN_LIB
    || path.join(__dirname, '..', 'desktop', 'build', 'helfer', 'lib');
  const argumente = ['-cp', path.join(lib, '*'), HAUPTKLASSE];
  if (beispiel) argumente.push('--beispiel');
  // Die Fehlerausgabe wird verworfen: In ihr könnten Inhalte stehen (AGENTS.md, Regel 4).
  return spawn(javaProgramm(), argumente, { stdio: ['pipe', 'pipe', 'ignore'], windowsHide: true });
}

class Kern {
  #prozess;
  #offen = new Map();
  #naechste = 1;

  constructor(prozess, beiEreignis) {
    this.#prozess = prozess;
    const zeilen = readline.createInterface({ input: prozess.stdout });
    zeilen.on('line', (zeile) => {
      let nachricht;
      try {
        nachricht = JSON.parse(zeile);
      } catch {
        return;
      }
      if (nachricht.ereignis) {
        beiEreignis(nachricht);
        return;
      }
      const fertig = this.#offen.get(nachricht.id);
      if (!fertig) return;
      this.#offen.delete(nachricht.id);
      fertig({ ok: nachricht.ok === true, wert: nachricht.wert });
    });
    const ende = () => {
      for (const fertig of this.#offen.values()) fertig({ ok: false });
      this.#offen.clear();
      beiEreignis({ ereignis: 'stand', stand: 'fehler', text: 'Der Kern von Rohrpost ist beendet. Bitte Rohrpost neu starten.' });
    };
    prozess.once('exit', ende);
    prozess.once('error', ende);
    prozess.stdin.on('error', () => {});
  }

  befehl(name, felder = {}) {
    if (this.#prozess.exitCode !== null) return Promise.resolve({ ok: false });
    const id = this.#naechste++;
    return new Promise((fertig) => {
      this.#offen.set(id, fertig);
      this.#prozess.stdin.write(`${JSON.stringify({ ...felder, id, befehl: name })}\n`);
    });
  }

  beenden() {
    this.#prozess.stdin.end();
  }
}

module.exports = { Kern, starteProzess, javaProgramm };
