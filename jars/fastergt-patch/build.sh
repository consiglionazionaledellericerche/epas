#!/usr/bin/env bash
#
# Costruisce jars/fastergt-1.10-epas1.zip: il modulo fastergt 1.10 di codeborne corretto per
# Play 1.9 (Groovy 3, ecj 3.33, script python3). Vedi README.md.
#
# Uso: PLAY_HOME=/percorso/play-1.9.0 jars/fastergt-patch/build.sh
# Richiede un JDK 11 (javac, java) nel PATH, zip, unzip, curl e sha256sum.
set -euo pipefail

ORIG_VERSION=1.10
VERSION=1.10-epas1
ORIG_URL=https://repo.codeborne.com/play-fastergt/fastergt-${ORIG_VERSION}.zip
ORIG_SHA256=fa4766c91721f33d4f0b3e5c90dc494643b7087dfe2dce098bb8c7dee38238a2
# data fissa per i file degli zip: lo zip prodotto è sempre lo stesso
FIXED_DATE=2026-11-30T00:00:00Z

: "${PLAY_HOME:?impostare PLAY_HOME alla cartella di play 1.9.0}"
PATCH_DIR=$(cd "$(dirname "$0")" && pwd)
OUT=$(cd "${PATCH_DIR}/.." && pwd)/fastergt-${VERSION}.zip
FW_LIB=${PLAY_HOME}/framework/lib
GROOVY_JAR=$(ls "${FW_LIB}"/groovy-3.*.jar | grep -v groovy-xml)
ASM_JAR=$(ls "${FW_LIB}"/asm-[0-9]*.jar)

WORK=$(mktemp -d)
trap 'rm -rf "${WORK}"' EXIT

# zip con date fisse ed elementi in ordine
make_zip() {
  local dir=$1 out=$2
  find "${dir}" -exec touch -h -d "${FIXED_DATE}" {} +
  rm -f "${out}"
  (cd "${dir}" && find . -type f | sed 's|^\./||' | LC_ALL=C sort | TZ=UTC zip -X -q -D "${out}" -@)
}

echo "Scarico ${ORIG_URL}"
curl -sfL -o "${WORK}/orig.zip" "${ORIG_URL}"
echo "${ORIG_SHA256}  ${WORK}/orig.zip" | sha256sum -c --quiet -
mkdir "${WORK}/module"
unzip -q "${WORK}/orig.zip" -d "${WORK}/module"
MODULE=${WORK}/module

# gt-engine: classi corrette per Groovy 3 ed ecj 3.33
GT_JAR=${MODULE}/lib/gt-engine-1.1.jar
mkdir "${WORK}/gt" "${WORK}/classes" "${WORK}/tool"
unzip -q "${GT_JAR}" -d "${WORK}/gt"
javac -nowarn --release 11 -encoding UTF-8 -d "${WORK}/classes" \
  -cp "${GT_JAR}:${GROOVY_JAR}" "${PATCH_DIR}/GTGroovyCompileToClass.java"
javac -nowarn --release 11 -d "${WORK}/tool" -cp "${ASM_JAR}" \
  "${PATCH_DIR}/PatchGTJavaCompileToClass.java"
COMPILE_DIR=play/template2/compile
java -cp "${WORK}/tool:${ASM_JAR}" PatchGTJavaCompileToClass \
  "${WORK}/gt/${COMPILE_DIR}/GTJavaCompileToClass.class" \
  "${WORK}/classes/${COMPILE_DIR}/GTJavaCompileToClass.class"
# classi annidate dell'originale non piu' usate dalla versione corretta
rm "${WORK}/gt/${COMPILE_DIR}/GTGroovyCompileToClass\$GTCompilationUnit.class" \
  "${WORK}/gt/${COMPILE_DIR}/GTGroovyCompileToClass\$1.class"
cp "${WORK}/classes/${COMPILE_DIR}/"*.class "${WORK}/gt/${COMPILE_DIR}/"
make_zip "${WORK}/gt" "${GT_JAR}"

# script del modulo per python3; il .pyc python2 non serve
sed -i 's/print "~ Hello"/print("~ Hello")/' "${MODULE}/commands.py"
rm -f "${MODULE}/commands.pyc"

# versione del modulo e versioni di play supportate
cat > "${MODULE}/conf/dependencies.yml" <<EOF
self: play -> fastergt ${VERSION}

require:
    - play
EOF
cat > "${MODULE}/manifest" <<EOF
version=${VERSION}
frameworkVersions=[1.9]
EOF
cp "${PATCH_DIR}/README.md" "${MODULE}/EPAS-PATCH.md"

make_zip "${MODULE}" "${OUT}"
echo "Creato ${OUT}"
sha256sum "${OUT}"
