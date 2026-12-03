#!/bin/bash
# Analisi Trivy di un'immagine salvata con docker save, usata da .github/workflows/trivy.yml.
#
#   trivy-scan.sh <archivio dell'immagine> <file delle eccezioni> <titolo del riepilogo>
#
# Il file delle eccezioni è il .trivyignore.yaml del commit o della release analizzati
# (i percorsi dei jar dipendono dalla versione di Play).
#
# Scrive nella directory corrente trivy-report.json (tutte le severità, eccezioni
# comprese) e trivy-gate.txt (CRITICAL e HIGH al netto delle eccezioni), aggiunge la
# tabella del gate al riepilogo del job ed esce con 1 se il gate trova vulnerabilità.
# Richiede TRIVY_IMAGE; il database di Trivy è in .trivy-cache.
set -euo pipefail

tar=$1
ignorefile=$2
title=$3

mkdir -p .trivy-cache

trivy() {
  docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" -w /work "$TRIVY_IMAGE" image \
    --cache-dir /work/.trivy-cache --cache-backend memory --skip-version-check "$@"
}

# Report completo da archiviare: non fa fallire il job. Aggiorna anche il database.
# La cache dei layer analizzati resta in memoria (--cache-backend memory), così
# .trivy-cache contiene solo i database e non cresce con le immagini analizzate.
trivy --input "$tar" --scanners vuln --format json --output trivy-report.json || exit $?

# Il gate: CRITICAL e HIGH al netto delle eccezioni. Il database è già aggiornato.
# L'esito è letto senza pipe, così non dipende da pipefail: il riepilogo è scritto
# anche se il gate fallisce.
trivy --skip-db-update --skip-java-db-update --quiet --input "$tar" \
  --scanners vuln --severity CRITICAL,HIGH --ignorefile "$ignorefile" \
  --exit-code 1 --format table --table-mode detailed --show-suppressed \
  --output trivy-gate.txt \
  && status=0 || status=$?
touch trivy-gate.txt
cat trivy-gate.txt
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo "## $title"
    echo
    echo "Le eccezioni (Suppressed) sono motivate in \`.trivyignore.yaml\`; il report completo, con tutte le severità, è negli artifact del job."
    echo
    echo '```'
    cat trivy-gate.txt
    echo '```'
  } >> "$GITHUB_STEP_SUMMARY"
fi
exit "$status"
