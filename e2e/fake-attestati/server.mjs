/**
 * Server di Attestati finto per i test end-to-end: risponde alle chiamate in lettura usate
 * dalla pagina di invio degli attestati (Certifications.certifications e personStatus,
 * vedi manager.attestati.service.CertificationsComunication). Non serve all'invio, che
 * i test non eseguono.
 *
 *   POST /oauth/token                                     token OAuth
 *   GET  /api/ext/listaDipendenti/{sede}/{anno}/{mese}    matricole della sede
 *   GET  /api/ext/attestato/{sede}/{matricola}/{anno}/{mese}
 *                                                         attestato mensile, vuoto e non validato
 *   GET  /health                                          per l'attesa dell'avvio in stack.sh
 *
 * Variabili d'ambiente:
 *   PORT                 porta di ascolto (default 8080)
 *   ATTESTATI_MATRICOLE  matricole presenti su Attestati, separate da virgole, per qualsiasi
 *                        sede e mese
 *
 * Avviato da stack.sh in un container node, senza dipendenze.
 */
import http from 'node:http';

const PORT = Number(process.env.PORT || 8080);
const MATRICOLE = (process.env.ATTESTATI_MATRICOLE || '')
  .split(',').map((m) => m.trim()).filter(Boolean);

function send(res, status, body) {
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(body));
}

const routes = [
  ['POST', /^\/oauth\/token$/, (req, res) => send(res, 200, {
    access_token: 'e2e-access-token',
    token_type: 'bearer',
    refresh_token: 'e2e-refresh-token',
    expires_in: 3600,
    scope: 'read write',
  })],
  ['GET', /^\/api\/ext\/listaDipendenti\/([^/]+)\/(\d+)\/(\d+)$/, (req, res, [sede, anno, mese]) =>
    send(res, 200, {
      codiceSede: sede,
      anno: Number(anno),
      mese: Number(mese),
      dipendenti: MATRICOLE.map((matricola) => ({ matricola })),
    })],
  ['GET', /^\/api\/ext\/attestato\/([^/]+)\/([^/]+)\/(\d+)\/(\d+)$/,
    (req, res, [sede, matricola, anno, mese]) => {
      if (!MATRICOLE.includes(matricola)) {
        return send(res, 404, { error: `matricola ${matricola} non presente` });
      }
      return send(res, 200, {
        codiceSede: Number(sede) || 0,
        anno: Number(anno),
        mese: Number(mese),
        dipendenti: [{
          matricola,
          validato: false,
          numBuoniPasto: 0,
          numBuoniPastoElettronici: 0,
          righeAssenza: [],
          righeCompetenza: [],
          righeFormazione: [],
        }],
      });
    }],
  ['GET', /^\/health$/, (req, res) => send(res, 200, { status: 'ok' })],
];

http.createServer((req, res) => {
  const path = new URL(req.url, 'http://localhost').pathname;
  const authorized = path === '/health' || path === '/oauth/token'
    || req.headers.authorization === 'Bearer e2e-access-token';
  for (const [method, pattern, handler] of routes) {
    const match = path.match(pattern);
    if (match && req.method === method) {
      // il corpo delle POST (credenziali del token) non è usato
      req.resume();
      if (!authorized) {
        return send(res, 401, { error: 'token non valido' });
      }
      console.log(`${req.method} ${path}`);
      return handler(req, res, match.slice(1).map(decodeURIComponent));
    }
  }
  console.log(`404 ${req.method} ${path}`);
  return send(res, 404, { error: 'not found' });
}).listen(PORT, () => console.log(`Attestati finto in ascolto sulla porta ${PORT}`));
