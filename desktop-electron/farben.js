'use strict';
// Macht aus dem Regelwerk (Modul `gestaltung`) CSS-Variablen. Farben und Maße stehen nur dort.

function block(quelle, kopf) {
  const anfang = quelle.indexOf(kopf);
  if (anfang < 0) throw new Error(`Regelwerk: ${kopf} fehlt`);
  const auf = anfang + kopf.length - 1;
  let tiefe = 0;
  for (let i = auf; i < quelle.length; i++) {
    if (quelle[i] === '(' || quelle[i] === '{') tiefe++;
    if (quelle[i] === ')' || quelle[i] === '}') tiefe--;
    if (tiefe === 0) return quelle.slice(auf + 1, i);
  }
  throw new Error(`Regelwerk: ${kopf} endet nicht`);
}

const bindestrich = (name) => name.replace(/_/g, '-').replace(/([a-z])([A-Z])/g, '$1-$2').toLowerCase();

/** ARGB (0xAARRGGBB) als CSS-Farbe #RRGGBBAA. */
const farbe = (argb) => `#${argb.slice(2)}${argb.slice(0, 2).toLowerCase() === 'ff' ? '' : argb.slice(0, 2)}`;

const farben = (text) => [...text.matchAll(/(\w+)\s*=\s*0x([0-9A-Fa-f]{8})\b/g)].map(([, n, w]) => `--${bindestrich(n)}: ${farbe(w)};`);

function farbenCss(quelle) {
  const hell = farben(block(quelle, 'val hell = Farbsatz('));
  const dunkel = farben(block(quelle, 'val dunkel = Farbsatz('));
  const fest = farben(block(quelle, 'object Festwerte {'));
  const rund = [...block(quelle, 'object Rundungen {').matchAll(/const val (\w+) = (\d+)/g)].map(([, n, w]) => `--rund-${bindestrich(n)}: ${w}px;`);
  const abstand = [...block(quelle, 'object Abstaende {').matchAll(/const val (\w+) = (\d+)/g)].map(([, n, w]) => `--abstand-${bindestrich(n)}: ${w}px;`);
  const faktor = Number(/PC_FAKTOR = ([\d.]+)f/.exec(quelle)?.[1]);
  if (!hell.length || !dunkel.length || !faktor) throw new Error('Regelwerk: unerwartete Form');
  const schrift = [...quelle.matchAll(/val (\w+) = Schriftstufe\((\d+), (\d+), (\d+)\)/g)].map(([, n, groesse, zeile, staerke]) =>
    `--schrift-${bindestrich(n)}: ${staerke} ${(groesse * faktor).toFixed(2)}px/${(zeile * faktor).toFixed(2)}px "Nunito", "Segoe UI", sans-serif;`);
  const regel = (zeilen) => `:root {\n${zeilen.map((z) => `  ${z}`).join('\n')}\n}\n`;
  return '@font-face { font-family: "Nunito"; src: url("/schrift/nunito.ttf"); font-weight: 100 1000; }\n'
    + regel([...hell, ...fest, ...rund, ...abstand, ...schrift])
    + `@media (prefers-color-scheme: dark) {\n${regel(dunkel)}}\n`;
}

module.exports = { farbenCss };
