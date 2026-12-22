ePAS - Electronic Personnel Attendance System
==============================================

ePAS è un'applicazione java basata su Play Framework versione 1.9.x e
database postgresql.
Per il setup dell'ambiente di sviluppo è necessario aver installato sul 
proprio PC java 11, python 3, il [play framework 1.9.0](https://github.com/playframework/play1/releases/tag/1.9.0)
ed avere accesso ad un dabatase postgresql (dalla versione 9.5 in poi).

Di seguito alcune istruzioni per poter eseguire il debug o aggiungere nuove
funzionalità avviando un'istanza di ePAS in locale sulla proprio workstation.

Le configurazioni successive non sono necessarie se si sta semplicemente
utilizzando ePAS con l'immagine docker pubblica.

Avvio da Eclipse
----------------

Per il setup del repository come progetto Eclipse è possibile 
utilizzare il comando play

```
play eclipsify --%dev
```

e poi importare il progetto come progetto eclipse esistente.

Il comando _play eclipsify --%dev_ genera anche una _run configuration_ di Eclipse,
all'interno della quale è necessario rimuovere dagli _arguments_ questa opzione
```
 -Djava.endorsed.dirs="/home/cristian/java/play-1.5.3/framework/endorsed"
```
visto che non più compatibile con Java 11 (naturalmente verificate il path corretto della vostra home).

Lombok è usato come javaagent del compilatore di play: il modulo locale _jars/lombok-agent_
lo aggiunge ai comandi di play (_run_, _test_, _autotest_, _precompile_, ...) e alle _run
configuration_ generate da _play eclipsify_, usando il jar di _lib/_ della versione dichiarata
in _conf/dependencies.yml_. Per questo _play eclipsify_ va eseguito dopo _play deps_, e
rieseguito dopo un aggiornamento di Lombok.

L'immagine docker di ePAS usa un play 1.9.0 con alcune correzioni (attributo SameSite dei
cookie, copia dei moduli con _play deps --forProd_). Per avere lo stesso comportamento in
locale il _play-1.9.0.jar_ dell'installazione di play va sostituito con quello dell'immagine
indicata nella riga FROM del _Dockerfile_:

```
docker run --rm --entrypoint cat ghcr.io/criluc/play1:1.9.0-temurin-11-patched \
  /opt/play/play-1.9.0/framework/play-1.9.0.jar > play-1.9.0.jar
cp play-1.9.0.jar <installazione di play>/framework/
```

Con il jar originale il parametro _application.session.sameSite_ è ignorato.

Il modulo fastergt usato da ePAS è una versione corretta per play 1.9 inclusa nel
repository (_jars/fastergt-1.10-epas1.zip_, vedi _jars/fastergt-patch/README.md_).

La configurazione per l'accesso al db e per sovrascriscrivere i paremetri tipici
dello sviluppo è nel file _conf/dev.conf_.


Inizializzazione ed aggiornamento database
------------------------------------------

L'applicazione utilizza un sistema di versione del database.
Al primo avvio (a database vuoto) è necessario lanciare il comando 

```
play evolutions:apply
```

Questo comando si occupa di applicare tutte le evoluzioni del database contenute 
nella directory db/evolutions le quali si occupano di creare tutte le tabelle 
necessarie.

Al primo avvio a db vuoto di ePAS, è necessario nel file *dev.conf* impostare il 
paramentro *jobs.active* a *true*, questo per attivare i job che si occupano di popolare
il database vuoto con alcuni da utili per il setup e la configurazione di ePAS a db vuoto.

Il camando ```play evolutions:apply``` dovrà essere lanciato ogni qual volta ci sono
delle nuove evoluzioni del db.


Generazione della documentazione
--------------------------------

Tutta la documentazione è presente nella cartella docs ed è scritta in formato restructuredText.
Per poter generare la documentazione è necessario installare le dipendente python tramite il comando

```
pip install -r requirements.txt
``` 

La generazione della documentazione è possibile tramite il comando 

```
make html
```

La documentazione in formato html sarà generata nella cartella *_build*.


Test
----

Strumenti utilizzati:
 - jailer- http://jailer.sourceforge.net/ per l'estrazione dei dati dalla base di dati di produzione
   - la base di dati per i test è stata creata a partire dai dati delle "Person" admin e Cristian Lucchesi al 28 febbraio 2014

 - dbUnit - http://dbunit.sourceforge.net/
  - i dati sono importati e disponibili per i test tramite l'importazione del dataset db unit fatto dalla procedura Startup dentro il
    package dei test

 - junit
   - alcuni test di base sono fatti tramite l'integrazione in play della junit

Per lanciare tutti i test presente utilizzare il comando
```
play autotest
```

I test end-to-end con Playwright (template e javascript in un browser vero) sono nella
cartella `e2e/`: vedi [e2e/README.md](e2e/README.md).

Il workflow `.github/workflows/trivy.yml` analizza l'immagine docker con Trivy e fallisce con
vulnerabilità CRITICAL o HIGH non elencate in `.trivyignore.yaml`. Per ripetere il controllo in
locale:

```
docker build -t epas:trivy . && docker save epas:trivy -o epas.tar
docker run --rm -v "$PWD:/work" -w /work aquasec/trivy:0.76.1 image --input epas.tar \
  --scanners vuln --severity CRITICAL,HIGH --ignorefile .trivyignore.yaml --show-suppressed
```

Una nuova eccezione in `.trivyignore.yaml` va motivata (perché ePAS non è esposto, o quale issue
la risolve) e legata al percorso del jar, con una data di scadenza.

QueryDSL
--------
Per ricompilare i Q<model>:

$ ant build -Dplay.path=<il-path-del-play>

Esempio di query sulle person:

        SearchResults<?> results = PersonDao.list(Optional.of(""),
                ImmutableSet.of(Office.<Office>findById(1L)), true)
                .paginated(page);
        ...


Restore del db con fabric
------------------------

Il fabric si può installare in una virtualenv apposita (vedere virtualenvwrapper). 
Il comando tipico è:

	pip install fabric

Volendo, a prescindere dalla virtualenv corrente, è possibile inserire nel path
un link al comando fab, che comunque riporta il python path corretto.

Inoltre c'è un comando per recuperare l'ultimo backup del database di
produzione di Pisa, eliminare la copia locale e sostituirla con quella prelevata.
Ad esempio:

 $ fab -H epas.tools.iit.cnr.it copybackup epas-devel
