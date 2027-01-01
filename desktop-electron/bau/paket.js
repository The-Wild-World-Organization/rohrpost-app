'use strict';
// Baut den Ordner des Pakets: Electron mit der App als asar, Kotlin-Kern mit eigener Java-Laufzeit, gehärtete
// Fuses und das MSIX-Manifest. Vorher `gradlew :desktop:helferOrdner` und `npm ci` (tools/paket-electron.ps1).
//   node bau/paket.js [--plattform=win32|linux]
const { execFileSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');

const APP = path.join(__dirname, '..');
const WURZEL = path.join(APP, '..');
const AUS = path.join(__dirname, 'aus');

// Wie in desktop/build.gradle.kts (`modules`), dazu was Compose von sich aus mitnimmt.
const MODULE = ['java.base', 'java.desktop', 'java.logging', 'jdk.crypto.ec',
  'java.instrument', 'java.management', 'java.net.http', 'jdk.unsupported'];

const ANGABEN = {
  name: 'Rohrpost.Test.Electron',
  herausgeber: 'CN=Rohrpost-Test',
  herausgeberName: 'Rohrpost-Test',
  titel: 'Rohrpost Electron Test',
};

/** Paketfamilie = Name und die ersten 64 Bit von SHA-256 des Herausgebers (UTF-16LE) in Crockfords Base32. */
function paketfamilie(name, herausgeber) {
  const kopf = createHash('sha256').update(Buffer.from(herausgeber, 'utf16le')).digest().subarray(0, 8);
  const bits = `${[...kopf].map((b) => b.toString(2).padStart(8, '0')).join('')}0`;
  const kuerzel = bits.match(/.{5}/g).map((f) => '0123456789abcdefghjkmnpqrstvwxyz'[parseInt(f, 2)]).join('');
  return `${name}_${kuerzel}`;
}

function manifest(vorlage, werte) {
  const text = vorlage.replace(/\{\{(\w+)\}\}/g, (_t, name) => {
    if (!(name in werte)) throw new Error(`AppxManifest.xml: Platzhalter ${name} ohne Wert`);
    return werte[name].replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;');
  });
  return text;
}

/** Aus VERSION „0.138“ wird 1.138.0, für MSIX mit vierter Stelle 0. */
const fassung = () => `1.${fs.readFileSync(path.join(WURZEL, 'VERSION'), 'utf8').trim().split('.')[1]}.0`;

/** Die Übersicht der bisherigen App, ohne deren Abschnitt „Sonstiges“: Er nennt Dateien, die es hier nicht gibt. */
function lizenzUebersicht(text) {
  const bisher = '`../ringrtc/QUELLSTAND.txt`';
  const ende = text.indexOf('## Sonstiges');
  if (!text.includes(bisher) || ende < 0) throw new Error('LIESMICH.md: unerwartete Form');
  return `${text.slice(0, ende).replace(bisher, '`QUELLSTAND.txt`')}## Sonstiges

- Die Tabelle nennt die Bibliotheken des Kerns (\`resources/kern/lib\`).
- RingRTC (Anrufe, npm \`@signalapp/ringrtc\`): AGPL-3.0, \`AGPL-3.0.txt\`. Die Hinweise seiner Bestandteile (WebRTC, Rust)
  liegen dem Testpaket noch nicht bei. Vor einer Weitergabe ergänzen.
- Electron und Chromium: \`LICENSE\` und \`LICENSES.chromium.html\` im Programmordner.
- Schrift Nunito (SIL OFL 1.1): \`nunito.md\`.
- Java-Laufzeit (OpenJDK, GPL-2.0 mit Classpath-Ausnahme): Texte im Ordner \`resources/kern/laufzeit/legal\`.
`;
}

/** Aus welchem Stand das Paket gebaut ist (AGPL). */
function quellstand() {
  const git = (...argumente) => execFileSync('git', argumente, { cwd: WURZEL, encoding: 'utf8' }).trim();
  const geaendert = git('status', '--porcelain') ? ' (mit lokalen Änderungen)' : '';
  return `rohrpost ${git('rev-parse', 'HEAD')}${geaendert}\n`;
}

function beilagen(ordner) {
  const kern = path.join(ordner, 'kern');
  const lib = path.join(WURZEL, 'desktop', 'build', 'helfer', 'lib');
  if (!fs.existsSync(lib)) throw new Error('Kern fehlt: zuerst gradlew :desktop:helferOrdner');
  fs.cpSync(lib, path.join(kern, 'lib'), { recursive: true });
  const jlink = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, 'bin', 'jlink') : 'jlink';
  execFileSync(jlink, ['--add-modules', MODULE.join(','), '--strip-debug', '--no-header-files', '--no-man-pages',
    '--output', path.join(kern, 'laufzeit')], { stdio: 'inherit' });
  fs.writeFileSync(path.join(kern, 'paket.json'),
    JSON.stringify({ familie: paketfamilie(ANGABEN.name, ANGABEN.herausgeber) }));

  const { quellen } = require('../seite');
  const woher = quellen(false);
  const gestaltung = path.join(ordner, 'gestaltung');
  fs.mkdirSync(gestaltung, { recursive: true });
  fs.copyFileSync(woher.regelwerk, path.join(gestaltung, 'Regelwerk.kt'));
  fs.copyFileSync(woher.schrift, path.join(gestaltung, 'nunito.ttf'));

  const lizenzen = path.join(ordner, 'lizenzen');
  fs.cpSync(path.join(WURZEL, 'desktop', 'paket-ressourcen', 'common', 'lizenzen'), lizenzen, { recursive: true });
  fs.copyFileSync(path.join(WURZEL, 'android', 'src', 'main', 'assets', 'acknowledgments', 'nunito.md'),
    path.join(lizenzen, 'nunito.md'));
  const uebersicht = path.join(lizenzen, 'LIESMICH.md');
  fs.writeFileSync(uebersicht, lizenzUebersicht(fs.readFileSync(uebersicht, 'utf8')));
  fs.writeFileSync(path.join(lizenzen, 'QUELLSTAND.txt'), quellstand());
  return [kern, gestaltung, lizenzen];
}

async function bauen(plattform) {
  // Die Java-Laufzeit entsteht mit dem jlink dieses Rechners und passt nur zu seiner Plattform.
  if (plattform !== process.platform) throw new Error(`Nur auf ${plattform} selbst baubar (Java-Laufzeit)`);
  const { packager } = await import('@electron/packager');
  const { flipFuses, FuseVersion, FuseV1Options } = await import('@electron/fuses');
  fs.rmSync(AUS, { recursive: true, force: true });
  const [ordner] = await packager({
    dir: APP,
    out: AUS,
    name: 'Rohrpost',
    executableName: 'Rohrpost',
    appVersion: fassung(),
    platform: plattform,
    arch: 'x64',
    // Native Module und ihre DLLs lassen sich nicht aus dem Archiv laden.
    asar: { unpack: '**/*.{node,dll,so}' },
    prune: true,
    // Von RingRTC nur die Bibliothek für diese Plattform.
    ignore: [/^\/(bau|msix|test)($|\/)/, new RegExp(`^/node_modules/@signalapp/ringrtc/build/(?!${plattform}($|/))[^/]+`)],
    extraResource: beilagen(path.join(AUS, 'beilagen')),
    icon: path.join(WURZEL, 'desktop', 'msix', 'rohrpost.ico'),
    win32metadata: { CompanyName: ANGABEN.herausgeberName, ProductName: 'Rohrpost', FileDescription: 'Rohrpost' },
  });
  fs.rmSync(path.join(AUS, 'beilagen'), { recursive: true, force: true });

  // Electron-Sicherheit: kein Node-Modus, keine Debug-Schalter, nur die geprüfte App aus dem asar.
  await flipFuses(path.join(ordner, plattform === 'win32' ? 'Rohrpost.exe' : 'Rohrpost'), {
    version: FuseVersion.V1,
    strictlyRequireAllFuses: false,
    [FuseV1Options.RunAsNode]: false,
    [FuseV1Options.EnableNodeOptionsEnvironmentVariable]: false,
    [FuseV1Options.EnableNodeCliInspectArguments]: false,
    [FuseV1Options.EnableEmbeddedAsarIntegrityValidation]: true,
    [FuseV1Options.OnlyLoadAppFromAsar]: true,
    [FuseV1Options.GrantFileProtocolExtraPrivileges]: false,
  });

  if (plattform === 'win32') {
    fs.cpSync(path.join(WURZEL, 'desktop', 'msix', 'bilder'), path.join(ordner, 'Bilder'), { recursive: true });
    fs.writeFileSync(path.join(ordner, 'AppxManifest.xml'),
      manifest(fs.readFileSync(path.join(APP, 'msix', 'AppxManifest.xml'), 'utf8'), { ...ANGABEN, version: `${fassung()}.0` }));
  }
  return ordner;
}

if (require.main === module) {
  const wahl = process.argv.find((a) => a.startsWith('--plattform='))?.split('=')[1] ?? process.platform;
  bauen(wahl).then((ordner) => console.log(`Fertig: ${ordner}`), (fehler) => {
    console.error(fehler.message);
    process.exitCode = 1;
  });
}

module.exports = { MODULE, ANGABEN, paketfamilie, manifest, lizenzUebersicht };
