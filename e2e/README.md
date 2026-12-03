# Test end-to-end

Test di ePAS eseguiti con [Playwright](https://playwright.dev) in un browser vero, contro
l'immagine docker dell'applicazione. Coprono quello che `play autotest` non esegue: i
template nel browser e il javascript (finestre modali, chiamate ajax, cookie).

## Esecuzione

Servono docker e Node 22 o successivo.

```
docker build -t epas:e2e .
e2e/stack.sh up epas:e2e          # postgres vuoto, Attestati finto, ePAS su http://localhost:9000
cd e2e
npm ci
npx playwright install chromium   # solo la prima volta
npx playwright test
cd .. && e2e/stack.sh down
```

Con `npx playwright test --ui` i test si seguono passo per passo. Dopo un errore,
`npx playwright show-trace test-results/<test>/trace.zip` mostra la traccia.

Variabili opzionali:

- `E2E_PORT` (per `stack.sh`): porta locale di ePAS, default 9000;
- `E2E_BASE_URL`: indirizzo di ePAS per i test, default `http://localhost:9000`. Lo
  stack imposta `SESSION_SECURE=true` e i browser accettano i cookie con l'attributo Secure
  in http solo su `localhost`: con un altro host (es. un docker remoto) serve https,
  oppure ePAS avviato con `SESSION_SECURE=false`, altrimenti il login del setup fallisce;
- `E2E_TIME_ZONE`: fuso orario di ePAS, default `Europe/Rome` come in `stack.sh`. I test
  calcolano in questo fuso le date che dipendono da oggi (es. il mese corrente): con un
  ePAS in un altro fuso va indicato il suo;
- `E2E_ADMIN_USERNAME`, `E2E_ADMIN_PASSWORD`: utente con ruolo DEVELOPER usato per
  preparare i dati. Il default è l'utente `admin` creato dal job di bootstrap su un
  database vuoto.

I test sul token anti-CSRF si aspettano ePAS con `CSRF_MODE=enforce`, il default di
`stack.sh`: con `off` o `report` le richieste senza token non sono rifiutate e quei test
falliscono. Se `CSRF_MODE` è impostata anche per Playwright con un valore diverso da
`enforce`, il test sulle richieste rifiutate è saltato.

Non lanciare i test contro un ePAS con dati reali: `global-setup.ts` crea tre persone e i
test modificano la nota di un giorno del cartellino (poi ripristinano il valore precedente),
inseriscono una timbratura (poi la eliminano) e assegnano gli straordinari di un mese al
dipendente dei grafici (poi li azzerano e ne disabilitano il codice: resta la competenza con
zero ore).

## Struttura

- `stack.sh` avvia e ferma i container.
- `fake-attestati/server.mjs` è il server di Attestati finto avviato da `stack.sh` (in un
  container node, senza dipendenze): risponde alle chiamate in lettura della pagina di invio
  degli attestati, con le matricole di `ATTESTATI_MATRICOLE` in `stack.sh`. ePAS è avviato con
  le funzioni di Attestati abilitate; `e2e/stack.sh attestati-logs` mostra le richieste ricevute.
  Con un ePAS diverso da quello di `stack.sh` (`E2E_BASE_URL`) il test della pagina degli
  attestati richiede lo stesso server finto.
- `global-setup.ts` gira una volta prima dei test: con l'utente admin crea il dipendente
  di prova, un amministratore del personale della sede e un dipendente con l'apostrofo nel
  cognome usato nei grafici, tutti con un contratto, e salva in `.auth/` le sessioni
  dell'admin e dei primi due dipendenti.
- `support/fixtures.ts` è il `test` da importare nei test: fa fallire il test se la
  pagina solleva un errore javascript.
- `tests/` contiene i test. Partono autenticati come il dipendente; per usare l'admin:
  `test.use({ storageState: ADMIN_STATE })`. L'admin di bootstrap ha solo il ruolo di
  sistema DEVELOPER: per le pagine che richiedono un ruolo sulla sede (es. lo storico del
  giorno) si usa `PERSONNEL_ADMIN_STATE`.

I test condividono lo stesso database e sono eseguiti in sequenza: un test non deve
dipendere dai dati lasciati da un altro e, se inserisce dei dati, li deve rimuovere.
