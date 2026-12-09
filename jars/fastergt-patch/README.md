# fastergt 1.10 per Play 1.9

ePAS usa il modulo fastergt di codeborne (versione
1.10, l'ultima pubblicata, del 2018), che sostituisce il motore dei template groovy di Play
con [gt-engine](https://github.com/mbknor/gt-engine). Il modulo non è più mantenuto e con Play 1.9 non funziona:

1. **Groovy 3**: `GTGroovyCompileToClass` legge per riflessione il campo interno
   `CompilationUnit.phaseOperations` come `LinkedList[]`, che in Groovy 3 è un `Deque[]`
   (`ClassCastException`, "Not supposed to happen"). Il sorgente corretto
   (`GTGroovyCompileToClass.java`) compila fino a `Phases.CLASS_GENERATION` e legge le classi
   generate con `getClasses()`.
2. **ecj 3.33**: il compilatore chiede se il nome della classe del template in compilazione è
   un package; `GTJavaCompileToClass` risponde di sì perché la classe non è ancora caricabile
   e la compilazione fallisce con "The type ... collides with a package".
   `PatchGTJavaCompileToClass.java` modifica con ASM la classe del jar originale (i sorgenti
   pubblicati di gt-engine non coincidono con il jar distribuito) registrando la classe in
   compilazione come "non package" all'inizio di `compile()`.
3. **python3**: lo script `commands.py` del modulo usa la sintassi python2 di `print`.

Inoltre `conf/dependencies.yml` e `manifest` del modulo dichiarano la versione `1.10-epas1`
e Play 1.9.

gt-engine (`GTJavaExtensionsInvoker`) e il plugin (`GTJavaBase1xImpl`) usano ancora
commons-lang 2, che Play 1.9 non include più: è dichiarato in `conf/dependencies.yml`.

## Ricostruire lo zip

```shell
PLAY_HOME=~/bin/play-1.9.0 jars/fastergt-patch/build.sh
```

Lo script scarica lo zip originale da repo.codeborne.com (ne verifica lo sha256), applica le
correzioni e scrive `jars/fastergt-1.10-epas1.zip`, risolto da `play deps` tramite il
repository locale `localModules` di `conf/dependencies.yml`. Serve un JDK 11 nel `PATH`; il
risultato non dipende dal momento in cui si esegue lo script (date fisse nello zip).

Il modulo originale non dichiara una licenza; gt-engine è di Morten Kjetland, il modulo
fastergt di codeborne.
