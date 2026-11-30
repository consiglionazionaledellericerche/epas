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
- l'appender *graylog2* non usa più la libreria gelfj ma il *GelfLayout* di Log4j 2: i
  messaggi hanno i campi standard GELF più *_environment*, *_tag*, *_logger* e *_thread*,
  quindi stream, ricerche e dashboard di graylog basati su campi specifici di gelfj (es.
  *facility*) vanno verificati; i messaggi UDP non sono più suddivisi in *chunk* (vedi
  sotto).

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
un pacchetto UDP (8192 byte per graylog) viene scartato. Per inviare messaggi
di qualsiasi dimensione usare un input GELF TCP di graylog con
*GRAYLOG_PROTOCOL=TCP*.

Oltre ai campi standard ogni messaggio contiene i campi aggiuntivi
*_environment* (PROD) e *_tag* (epas).

La configurazione di questo appender nel file **log4j2.prod.xml** è la seguente:

.. code-block:: xml

  <Socket name="graylog2" host="{{GRAYLOG_HOST}}" port="{{GRAYLOG_PORT}}"
      protocol="{{GRAYLOG_PROTOCOL}}" immediateFail="false" ignoreExceptions="true">
    <GelfLayout host="{{GRAYLOG_ORIGIN_HOST}}" compressionType="{{GRAYLOG_COMPRESSION}}"
        includeNullDelimiter="{{GRAYLOG_NULL_DELIMITER}}" includeStacktrace="true">
      <KeyValuePair key="environment" value="PROD"/>
      <KeyValuePair key="tag" value="epas"/>
    </GelfLayout>
  </Socket>
