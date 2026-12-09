# Aggiunge Lombok come javaagent ai comandi di play che compilano l'applicazione con ecj.
#
# Il jar è quello di lib/, scaricato da play deps secondo la versione di
# org.projectlombok -> lombok dichiarata in conf/dependencies.yml: agent e libreria sono
# sempre della stessa versione. Sostituisce il modulo play-codeborne -> lombok, fermo a
# lombok 1.16.12 e a Play 1.4 (#762).

import glob
import os
import re
import sys

MODULE = 'lombok-agent'

COMMANDS = []

# Comandi che avviano una JVM con l'applicazione (app.java_cmd): run, start, test,
# autotest, precompile ed evolutions (che carica i plugin dell'applicazione, in app/)
# compilano i sorgenti se non sono precompilati. Non c'è war: legge le proprie opzioni con
# getopt e rifiuterebbe -javaagent.
JAVA_COMMANDS = {
    '', 'run', 'new,run', 'clean,run', 'start', 'restart', 'test', 'autotest', 'auto-test',
    'precompile', 'evolutions', 'ev', 'evolutions:apply', 'ev:apply',
    'evolutions:markApplied', 'ev:markApplied', 'evolutions:resolve', 'ev:resolve',
}

ECLIPSE_COMMANDS = {'eclipsify', 'ec'}

# Il jar della libreria, senza gli eventuali -sources.jar e -javadoc.jar
LOMBOK_JAR = re.compile(r'^lombok-\d+(\.\d+)*\.jar$')


def lombok_jar(app):
    """Il jar di Lombok in lib/, None se play deps non l'ha ancora scaricato."""
    lib = os.path.join(app.path, 'lib')
    if not os.path.isdir(lib):
        return None
    jars = sorted(os.path.join(lib, f) for f in os.listdir(lib) if LOMBOK_JAR.match(f))
    if len(jars) > 1:
        print('~ ERROR: more than one Lombok jar in lib/: %s' % ', '.join(jars))
        print('~ Run play deps --sync')
        sys.exit(-1)
    return jars[0] if jars else None


def is_lombok_agent(arg):
    """True se arg è un -javaagent con un jar di Lombok (passato a mano sulla riga di comando)."""
    if not arg.startswith('-javaagent:'):
        return False
    path = arg[len('-javaagent:'):].split('=', 1)[0].strip('"')
    return os.path.basename(path).startswith('lombok')


def before(**kargs):
    command = kargs.get('command')
    app = kargs.get('app')
    args = kargs.get('args')
    if app is None or command not in JAVA_COMMANDS:
        return
    # Con le classi precompilate (immagine docker) ecj non viene usato.
    if '-Dprecompiled=true' in args:
        return
    if any(is_lombok_agent(arg) for arg in args):
        return
    jar = lombok_jar(app)
    if jar is None:
        print('~ WARNING: Lombok jar not found in lib/, run play deps')
        return
    # Le opzioni dell'agent seguono il primo '=': un path che lo contiene va passato relativo
    if '=' in jar:
        jar = os.path.relpath(jar)
        if '=' in jar:
            print('~ ERROR: the path of the Lombok jar contains "=": %s' % jar)
            sys.exit(-1)
    args.append('-javaagent:%s=ECJ' % jar)


def after(**kargs):
    command = kargs.get('command')
    app = kargs.get('app')
    if app is None or command not in ECLIPSE_COMMANDS:
        return
    jar = lombok_jar(app)
    if jar is None:
        print('~ WARNING: Lombok jar not found in lib/, run play deps before eclipsify')
        return
    # Le run configuration generate da eclipsify (eclipse/*.launch) avviano play con ecj:
    # serve lo stesso agent dei comandi di play.
    agent = '-javaagent:&quot;%s&quot;=ECJ ' % jar
    key = 'key="org.eclipse.jdt.launching.VM_ARGUMENTS" value="'
    for launch in glob.glob(os.path.join(glob.escape(app.path), 'eclipse', '*.launch')):
        with open(launch, 'r') as f:
            content = f.read()
        if key not in content or agent in content:
            continue
        with open(launch, 'w') as f:
            f.write(content.replace(key, key + agent, 1))
