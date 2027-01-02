'use strict';
// app://rohrpost/medium/<konto>/<kennung>: eine Sprachnachricht oder ein Video für die Wiedergabe im Fenster. Der Kern
// entschlüsselt in den Arbeitsspeicher und liefert Stücke, auf die Platte kommt nichts (AGENTS.md, Regel 5).
const STUECK = 512 * 1024;
const PFAD = /^\/medium\/([^/]+)\/([0-9a-f]{32})$/;

const nein = (status) => new Response(null, { status });

/** `bytes=a-b`, `bytes=a-` oder `bytes=-n` als [von, bis] (einschließlich), `null` bei Unsinn. */
function bereich(kopf, gesamt) {
  const m = /^bytes=(\d*)-(\d*)$/.exec(kopf);
  if (!m || (!m[1] && !m[2])) return null;
  const von = m[1] ? Number(m[1]) : Math.max(0, gesamt - Number(m[2]));
  const bis = m[1] && m[2] ? Math.min(Number(m[2]), gesamt - 1) : gesamt - 1;
  return von <= bis ? [von, bis] : null;
}

async function medium(anfrage, kern) {
  const url = new URL(anfrage.url);
  const treffer = url.host === 'rohrpost' && PFAD.exec(url.pathname);
  if (!treffer || !kern) return nein(404);
  const ziel = { konto: decodeURIComponent(treffer[1]), kennung: treffer[2] };
  const holen = async (ab, laenge) => {
    const antwort = await kern.befehl('medium', { ...ziel, ab, laenge });
    if (!antwort.ok) throw new Error('medium');
    return { ...antwort.wert, daten: Buffer.from(antwort.wert.daten, 'base64') };
  };
  let kopf;
  try {
    kopf = await holen(0, 0);
  } catch {
    return nein(404);
  }
  // Die Art kommt vom Absender: nur Ton und Video werden als solche ausgeliefert.
  if (!/^(audio|video)\/[\w.+-]+$/.test(kopf.art)) return nein(404);
  const gewuenscht = anfrage.headers.get('range');
  const teil = gewuenscht ? bereich(gewuenscht, kopf.gesamt) : [0, kopf.gesamt - 1];
  if (!teil) return new Response(null, { status: 416, headers: { 'Content-Range': `bytes */${kopf.gesamt}` } });
  const [von, bis] = teil;
  let stelle = von;
  const inhalt = new ReadableStream({
    async pull(strom) {
      if (stelle > bis) return strom.close();
      const { daten } = await holen(stelle, Math.min(STUECK, bis - stelle + 1));
      if (!daten.length) throw new Error('medium');
      stelle += daten.length;
      strom.enqueue(new Uint8Array(daten));
    },
  });
  return new Response(inhalt, {
    status: gewuenscht ? 206 : 200,
    headers: {
      'Content-Type': kopf.art,
      'Content-Length': String(bis - von + 1),
      'Accept-Ranges': 'bytes',
      'Cache-Control': 'no-store',
      'X-Content-Type-Options': 'nosniff',
      ...(gewuenscht && { 'Content-Range': `bytes ${von}-${bis}/${kopf.gesamt}` }),
    },
  });
}

module.exports = { medium, STUECK };
