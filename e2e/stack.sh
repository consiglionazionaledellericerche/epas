#!/bin/bash
#
# Avvia o ferma lo stack usato dai test end-to-end: un postgres vuoto, un server di
# Attestati finto (fake-attestati/server.mjs) e l'immagine docker di ePAS, raggiungibile
# su http://localhost:$E2E_PORT.
#
#   docker build -t epas:e2e . && e2e/stack.sh up epas:e2e
#   (cd e2e && npm ci && npx playwright install chromium && npx playwright test)
#   e2e/stack.sh down
#
# Variabili opzionali:
#   E2E_PORT        porta locale di ePAS (default 9000)
#   POSTGRES_IMAGE  immagine di postgres (default postgres:12, come nel docker-compose)
#   NODE_IMAGE      immagine node del server di Attestati finto (default node:22-alpine)
#   E2E_TIMEOUT     secondi di attesa per l'avvio di ePAS (default 300)
#   CSRF_MODE       verifica anti-CSRF di ePAS (default enforce: i test sul token
#                   si aspettano che le richieste senza token siano rifiutate)

set -euo pipefail

E2E_PORT=${E2E_PORT:-9000}
POSTGRES_IMAGE=${POSTGRES_IMAGE:-postgres:12}
NODE_IMAGE=${NODE_IMAGE:-node:22-alpine}
E2E_TIMEOUT=${E2E_TIMEOUT:-300}
CSRF_MODE=${CSRF_MODE:-enforce}

NETWORK=epas-e2e
PG=epas-e2e-pg
APP=epas-e2e-app
ATTESTATI=epas-e2e-attestati
DB_PASS=e2e-test
# Matricole presenti sul server di Attestati finto: il dipendente di prova e quello dei
# grafici creati da global-setup.ts (EMPLOYEE e CHART_EMPLOYEE in support/env.ts) e una
# matricola che non esiste in ePAS. L'amministratore del personale (E2E-0002) non c'è.
ATTESTATI_MATRICOLE=E2E-0001,E2E-0003,E2E-9999

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

log() { echo "[e2e] $*"; }

down() {
  docker rm -f "$APP" "$ATTESTATI" "$PG" >/dev/null 2>&1 || true
  docker network rm "$NETWORK" >/dev/null 2>&1 || true
}

fail() {
  echo "[e2e] ERRORE: $*" >&2
  docker logs "$APP" 2>&1 | tail -n 200 >&2 || true
  exit 1
}

up() {
  local image=${1:?Uso: $0 up <immagine ePAS>}
  down
  docker network create "$NETWORK" >/dev/null

  log "avvio di $POSTGRES_IMAGE"
  docker run -d --name "$PG" --network "$NETWORK" --network-alias postgres \
    -e POSTGRES_PASSWORD="$DB_PASS" -e POSTGRES_DB=epas "$POSTGRES_IMAGE" >/dev/null
  # -h localhost: la connessione TCP. Sul socket unix risponde anche il server
  # temporaneo dell'inizializzazione, che poi viene fermato e riavviato.
  for _ in $(seq 1 60); do
    docker exec "$PG" pg_isready -h localhost -U postgres -q 2>/dev/null && break
    sleep 2
  done
  docker exec "$PG" pg_isready -h localhost -U postgres -q || fail "postgres non risponde"

  log "avvio del server di Attestati finto ($NODE_IMAGE)"
  docker run -d --name "$ATTESTATI" --network "$NETWORK" --network-alias attestati \
    -v "$SCRIPT_DIR/fake-attestati/server.mjs:/srv/server.mjs:ro" \
    -e ATTESTATI_MATRICOLE="$ATTESTATI_MATRICOLE" \
    "$NODE_IMAGE" node /srv/server.mjs >/dev/null
  for _ in $(seq 1 30); do
    docker exec "$ATTESTATI" wget -qO- http://localhost:8080/health >/dev/null 2>&1 && break
    sleep 1
  done
  docker exec "$ATTESTATI" wget -qO- http://localhost:8080/health >/dev/null 2>&1 \
    || { docker logs "$ATTESTATI" >&2; fail "il server di Attestati finto non risponde"; }

  # SESSION_SECURE=true: i cookie hanno l'attributo Secure come dietro https. I
  # browser trattano localhost come contesto sicuro e li accettano anche in http.
  # JOBS_ACTIVE=true serve al job di bootstrap, che crea l'utente admin e la sede
  # iniziale su un database vuoto. CSRF_MODE=enforce: le richieste senza token
  # anti-CSRF sono rifiutate, così i test verificano che il javascript lo invii.
  # URL_ATTESTATI, URL_USER e URL_PASS: il server di Attestati finto; con URL_PASS
  # impostata l'immagine abilita anche le funzioni di Attestati (attestati.active).
  # TZ=Europe/Rome come nel docker-compose.yml: i test calcolano "oggi" in questo fuso
  # (epasCurrentMonth in support/env.ts), indipendentemente da quello del runner.
  log "avvio di $image su http://localhost:$E2E_PORT"
  docker run -d --name "$APP" --network "$NETWORK" -p "127.0.0.1:$E2E_PORT:9000" \
    -e VIRTUAL_HOST=localhost \
    -e DB_PASS="$DB_PASS" \
    -e APPLICATION_SECRET="$(head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')" \
    -e SESSION_SECURE=true \
    -e JOBS_ACTIVE=true \
    -e SKIP_IP_CHECK=true \
    -e CSRF_MODE="$CSRF_MODE" \
    -e TZ=Europe/Rome \
    -e URL_ATTESTATI=http://attestati:8080 \
    -e URL_USER=e2e \
    -e URL_PASS=e2e \
    "$image" >/dev/null

  log "attesa dell'avvio di ePAS (massimo ${E2E_TIMEOUT}s)"
  for _ in $(seq 1 $((E2E_TIMEOUT / 5))); do
    [ "$(docker inspect -f '{{.State.Running}}' "$APP" 2>/dev/null)" = "true" ] \
      || fail "il container ePAS si e' fermato durante l'avvio"
    if [ "$(curl -s -o /dev/null -w '%{http_code}' "http://localhost:$E2E_PORT/login")" = "200" ]; then
      log "OK /login risponde 200"
      return 0
    fi
    sleep 5
  done
  fail "/login non risponde 200 entro ${E2E_TIMEOUT}s"
}

case "${1:-}" in
  up) up "${2:-}" ;;
  down) down ;;
  logs) docker logs "$APP" ;;
  attestati-logs) docker logs "$ATTESTATI" ;;
  *) echo "Uso: $0 up <immagine ePAS> | down | logs | attestati-logs" >&2; exit 2 ;;
esac
