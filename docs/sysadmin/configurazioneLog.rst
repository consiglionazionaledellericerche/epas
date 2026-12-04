Configurazione dei log di ePAS
==============================

I log in ePAS sono gestiti tramite Log4j 2 e la loro configurazione può essere
 effettuata tramite alcuni parametri impostabili nel *docker_compose.yml*.
 
 È possibile utilizzare quattro tipo di appender diversi a cui inviare i log:
 *stdout*, *stderr*, *file* e *graylog2*.

Tramite il docker compose è possibile configurare il livello dei log, gli
appender da utilizzare e gli eventuali parametri per l'invio dei log ad un
`graylog <https://www.graylog.org/>`_ server esterno.

.. code-block:: yaml

  #  [...]
   - environment:
  #  [...]
  #      - LOG_LEVEL=                            # Opzionale. default: INFO   -- (OFF,FATAL,ERROR,WARN,INFO,DEBUG,TRACE,ALL)
         - APPENDERS=file                        # Opzionale. default: stdout, stderr -- (stdout, stderr, file, graylog2). Abilita i log sulla console, file e server graylog
  #      - GRAYLOG_HOST=                         # Obbligatorio se attivato log sull'appender graylog2. default: null
  #      - GRAYLOG_PORT=                         # Opzionale. default: 3514
  #      - GRAYLOG_ORIGIN_HOST=                  # Opzionale. default: valore in VIRTUAL_HOST
  #      - GRAYLOG_PROTOCOL=                     # Opzionale. default: UDP -- (UDP, TCP). Protocollo dell'input GELF di graylog

Se non specificato tramite la variabile APPENDERS gli appender abilitati 
di default sono *stdout* e *stderr* che inviano i log sullo standard output e
standard error a seconda del livello di log (ERROR e FATAL vanno su *stderr*).

Gli appender possono essere combinati tra di loro, nel senso che possono essere
abilitati più appender contemporanemente, per utilizzare più appender scrivere
i nomi degli appender separati da virgola (es.: APPENDERS=file, graylog2).

All'avvio del container il file **docker_conf/log4j2.prod.xml** è copiato in
**conf/log4j2.prod.xml** sostituendo i valori delle variabili; gli appender non
elencati in *APPENDERS* sono tolti dalla configurazione. Un valore non valido di
*LOG_LEVEL*, *APPENDERS* o *GRAYLOG_PROTOCOL*, o l'appender *graylog2* senza
*GRAYLOG_HOST*, impedisce l'avvio del container.


Aggiornamento dalle versioni con Play 1.5.3
-------------------------------------------

Fino alla versione con Play 1.5.3 i log erano gestiti da Log4j 1 e configurati nel file
**log4j.prod.properties**. Dalla versione con Play 1.9.0 (#758):

- le variabili *LOG_LEVEL*, *APPENDERS*, *GRAYLOG_HOST*, *GRAYLOG_PORT* e
  *GRAYLOG_ORIGIN_HOST* restano le stesse, ma i valori sono controllati all'avvio:
  *APPENDERS* accetta solo *stdout*, *stderr*, *file* e *graylog2*; con *graylog2*
  *GRAYLOG_HOST* deve essere un nome host o un indirizzo IP, *GRAYLOG_PORT* un numero e
  *GRAYLOG_ORIGIN_HOST* non può contenere i caratteri ``" ' < > & # \`` né caratteri di
  controllo (es. a capo);
- un template **docker_conf/log4j.prod.properties** personalizzato non è più letto: va
  riscritto nel formato xml di Log4j 2 come **docker_conf/log4j2.prod.xml**, mantenendo i
  segnaposto ``{{...}}``, i commenti ``<!-- appender:nome -->`` che delimitano gli appender
  e i loro quattro nomi. Il file **conf/log4j2.prod.xml** è rigenerato dal template a ogni
  avvio del container: non va modificato né montato al suo posto;
- l'appender *graylog2* non usa più la libreria gelfj ma il *GelfLayout* di Log4j 2.
  Restano *source* (da *GRAYLOG_ORIGIN_HOST*) e i campi aggiuntivi *environment*, *tag*,
  *logger*, *thread* e *user* (l'utente della richiesta, ``anonymous`` se non autenticato):
  stream, ricerche, dashboard e alert basati su questi campi continuano a funzionare.
  Cambia invece:

  - *level*: i livelli syslog restano gli stessi (3 per ERROR, 4 per WARN, 6 per INFO, 7
    per DEBUG) tranne FATAL, che passa da 0 a 1;
  - *message*: gelfj lo troncava a 250 caratteri e, nei log con un'eccezione, poteva
    contenere l'inizio dello stack trace; ora contiene il testo completo del log, senza
    stack trace. Le ricerche su una frase del testo (es. ``message:"Inserita timbratura"``)
    continuano a funzionare, quelle sul nome di un'eccezione vanno spostate su
    *full_message*;
  - *full_message*: con gelfj conteneva il testo del log seguito dall'eventuale stack
    trace; ora c'è solo quando il log ha un'eccezione e contiene solo lo stack trace. Il
    testo del log è in *message*;
  - non ci sono più i campi di gelfj *facility* (sempre ``gelf-java``), *file*, *line* e
    *timestampMs* (l'ora del messaggio resta in *timestamp*).

  Vanno verificati gli stream, le ricerche, le dashboard e gli alert che usano i campi e i
  valori cambiati;
- la porta di default resta la 3514 su UDP, come l'input GELF UDP usato finora: con
  *GRAYLOG_HOST* senza prefisso non serve cambiare nulla su graylog. I messaggi UDP non
  sono più suddivisi in *chunk* (vedi sotto). gelfj accettava il protocollo come prefisso
  dell'host (es. ``GRAYLOG_HOST=tcp:graylog``): il prefisso non è più riconosciuto, va
  tolto e, per un input GELF TCP, va impostato *GRAYLOG_PROTOCOL=TCP*. *GRAYLOG_PROTOCOL=TCP*
  funziona solo se su graylog c'è un input GELF TCP sulla porta indicata in
  *GRAYLOG_PORT*: altrimenti i log non arrivano a graylog e gli errori di connessione
  compaiono solo nell'output del container, come messaggi di stato di Log4j 2 con livello
  ``ERROR``. Inoltre, finché la connessione TCP non riesce, la scrittura di un log può
  restare bloccata fino al tentativo di riconnessione successivo (30 secondi), rallentando
  l'avvio o le richieste in corso.

Appender di tipo stdout e stderr
--------------------------------

Gli appender di tipo *stdout* e *stderr* inviano i log sullo standard output e
standard error a seconda del livello di log (ERROR e FATAL vanno su *stderr*).

La configurazione di questi appender nel file **log4j2.prod.xml** è la seguente:

.. code-block:: xml

  <Console name="stdout" target="SYSTEM_OUT">
    <PatternLayout pattern="${pattern}"/>
    <ThresholdFilter level="ERROR" onMatch="DENY" onMismatch="ACCEPT"/>
  </Console>
  <Console name="stderr" target="SYSTEM_ERR">
    <PatternLayout pattern="${pattern}"/>
    <ThresholdFilter level="ERROR" onMatch="ACCEPT" onMismatch="DENY"/>
  </Console>


Appender di tipo file
----------------------
 
Nel caso si utilizzi l'appender di tipo file i log vengono salvati all'interno
del container nel file log/epas.log, si consiglia quindi di effettuare all'interno
del **docker-compose.yml** un mapping del volume tipo:

.. code-block:: yaml

  # [...]
  volumes:
    - ${PWD}/logs:/home/epas/epas/logs

I log sono scritti da un RollingFile con rotazione giornaliera: il file del
giorno precedente è rinominato in *epas.log.AAAA-MM-GG*.

La configurazione di questo appender nel file **log4j2.prod.xml** è la seguente:

.. code-block:: xml

  <RollingFile name="file" fileName="logs/epas.log" filePattern="logs/epas.log.%d{yyyy-MM-dd}">
    <PatternLayout pattern="${pattern}"/>
    <TimeBasedTriggeringPolicy/>
  </RollingFile>


Appender di tipo Graylog
------------------------

Le informazioni sull'host graylog a cui inviare i log sono configurabili tramite
i parametri: *GRAYLOG_HOST*, *GRAYLOG_PORT*, *GRAYLOG_ORIGIN_HOST* e
*GRAYLOG_PROTOCOL*, vedere i commenti nel *docker-compose.yml* per maggiori
informazioni.

I log sono inviati in formato GELF tramite il *GelfLayout* di Log4j 2. Su UDP
(il default) i messaggi sono compressi con gzip: Log4j 2 non li suddivide in
*chunk*, quindi un messaggio che anche compresso supera la dimensione massima di
un datagramma viene perso: se supera il limite di UDP (circa 64 KB) l'invio
fallisce e l'errore compare solo nell'output del container, se supera quello
dell'input di graylog è scartato da graylog senza errori. Il limite dell'input
dipende dalla versione di graylog; per stare sul sicuro si consideri
quello di un *chunk* GELF, 8192 byte compressi. Con la compressione uno stack
trace di ePAS, anche di decine di KB, occupa di norma pochi KB. Per inviare
messaggi di qualsiasi dimensione creare su graylog un input GELF TCP e impostare
*GRAYLOG_PROTOCOL=TCP* e *GRAYLOG_PORT* con la sua porta: i messaggi sono
inviati non compressi e terminati dal carattere nullo, come richiesto
dall'input.

Oltre ai campi standard ogni messaggio contiene i campi aggiuntivi
*_environment* (PROD), *_tag* (epas), *_logger* (la classe che scrive il log),
*_thread* e, nei log scritti durante le richieste ai controller che usano
``LogEnhancer``, *_user* (lo username o ``anonymous`` se l'utente non è
autenticato); altri log, ad esempio quelli dei job o dei login falliti, non hanno
il campo. In graylog i
campi compaiono senza il carattere ``_`` iniziale (es. *tag*, *user*).

La configurazione di questo appender nel file **log4j2.prod.xml** è la seguente:

.. code-block:: xml

  <Socket name="graylog2" host="{{GRAYLOG_HOST}}" port="{{GRAYLOG_PORT}}"
      protocol="{{GRAYLOG_PROTOCOL}}" immediateFail="false" ignoreExceptions="true">
    <GelfLayout host="{{GRAYLOG_ORIGIN_HOST}}" compressionType="{{GRAYLOG_COMPRESSION}}"
        includeNullDelimiter="{{GRAYLOG_NULL_DELIMITER}}" includeStacktrace="true"
        includeThreadContext="true">
      <KeyValuePair key="environment" value="PROD"/>
      <KeyValuePair key="tag" value="epas"/>
    </GelfLayout>
  </Socket>
