'use strict';
// Der Kotlin-Kern als Kindprozess. Eine Zeile JSON je Befehl, Antwort und Ereignis
// (desktop/.../helfer/Kernprotokoll.kt), ohne Netzwerk-Port.
const { spawn } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const readline = require('node:readline');

const HAUPTKLASSE = 'de.m3n5ch.rohrpost.desktop.helfer.HelferKt';

function javaProgramm(env = process.env, plattform = process.platform) {
  const name = plattform === 'win32' ? 'java.exe' : 'java';
  return env.JAVA_HOME ? path.join(env.JAVA_HOME, 'bin', name) : name;
}

/** Womit der Kern startet: aus dem Quelltext, oder im Paket mit der beigelegten Java-Laufzeit aus `resources/kern`. */
function startplan({ beispiel = false, paket = null, env = process.env, plattform = process.platform } = {}) {
  let programm;
  let lib;
  const argumente = [];
  if (paket) {
    programm = path.join(paket, 'kern', 'laufzeit', 'bin', plattform === 'win32' ? 'java.exe' : 'java');
    lib = path.join(paket, 'kern', 'lib');
    // Im MSIX-Paket hat der Kern einen eigenen Datenordner (Storepaket.kt), dafür braucht er die Paketfamilie.
    const angaben = path.join(paket, 'kern', 'paket.json');
    if (fs.existsSync(angaben)) argumente.push(`-Drohrpost.paketfamilie=${JSON.parse(fs.readFileSync(angaben, 'utf8')).familie}`);
  } else {
    programm = javaProgramm(env, plattform);
    lib = env.ROHRPOST_KERN_LIB || path.join(__dirname, '..', 'desktop', 'build', 'helfer', 'lib');
  }
  argumente.push('-cp', path.join(lib, '*'), HAUPTKLASSE);
  if (beispiel) argumente.push('--beispiel');
  return { programm, argumente };
}

function starteProzess(wahl) {
  const { programm, argumente } = startplan(wahl);
  // Die Fehlerausgabe wird verworfen: In ihr könnten Inhalte stehen (AGENTS.md, Regel 4).
  return spawn(programm, argumente, { stdio: ['pipe', 'pipe', 'ignore'], windowsHide: true });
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

  /**
   * Schließt die Eingabe und wartet, bis der Kern fertig ist: Was zum Senden angenommen war, geht noch in den Ausgang.
   * Unter Windows endet ein Kindprozess mit uns, darum darf die App erst danach enden.
   */
  beenden(fristMs = 65_000) {
    this.#prozess.stdin.end();
    if (this.#prozess.exitCode !== null) return Promise.resolve();
    return new Promise((fertig) => {
      const uhr = setTimeout(fertig, fristMs);
      this.#prozess.once('exit', () => { clearTimeout(uhr); fertig(); });
      this.#prozess.once('error', () => { clearTimeout(uhr); fertig(); });
    });
  }
}

module.exports = { Kern, starteProzess, startplan, javaProgramm };
