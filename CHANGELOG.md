# Changelog
All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [UNRELEASED]
### Added
  - Legge 104 in ore e minuti: nuovi codici a intera giornata 18G, 182G, 183G, 184G e 19G, che
    giustificano l'intera giornata e scalano sempre 6 ore dal limite mensile, anche nel part time
    verticale. Dal 2027 il limite mensile di 18 ore è riproporzionato in base alla percentuale
    del part time; i mesi precedenti restano a 18 ore. Ad Attestati si inviano con il codice
    delle 6 ore (18H6, 182H6, 183H6, 184H6, 19H6) (#591).
  - Legge 104 dal 1° gennaio 2027: i codici a intera giornata in ore sono validi da quella data;
    i codici giornalieri 18, 182, 183, 184 e 19 scadono il 31 dicembre 2026 e i codici in ore
    (18M, 182M, 183M, 184M, 19M) non possono più coprire l'intera giornata. Un codice di
    Attestati scaduto in ePAS alla data si importa con il codice valido che ha lo stesso codice
    attestati, se è uno solo, altrimenti come prima (#591).
  - Legge 104: un codice a intera giornata in ore (18G, ...) non si può inserire in un giorno che
    ha già lo stesso permesso in ore (18M, ...), perché Attestati ne riceverebbe uno solo (#591).
### Fixed
  - 661G: le ore scalate si calcolano sul tipo orario in vigore alla data dell'assenza e non sul
    primo tipo orario dell'anno (#591).
  - Importazione da Attestati: i codici 183H1-183H9 e 184H1-184H9 mancanti in ePAS si importano
    come 183M e 184M, come già avviene per 18, 182 e 19; prima erano ignorati (#591).

## [2.49.3] 2026-12-29
### Security
  - JWT: i token compressi sono rifiutati prima di decomprimerli, perché jjwt li decomprime senza
    limiti di dimensione (CVE-2026-142242, nessuna versione corretta della libreria).

## [2.49.2] 2026-12-22
### Fixed
  - Smartworking: i dipendenti con il solo parametro SMARTWORKING attivo ricevevano "L'utente non
    dispone dei permessi" aprendo l'inserimento delle proprie assenze e non potevano inserirsi
    il codice SMART. Il ripristino del parametro nella 2.49.1 non lo aveva rimesso tra i
    parametri che abilitano l'inserimento delle proprie assenze (#742).
  - Smartworking: il dipendente può inserirsi il codice SMART solo se lo smartworking è
    abilitato nella configurazione generale e il codice non è scaduto, come già valeva per gli
    amministratori; prima bastava il parametro SMARTWORKING della persona (#742).
  - Smartworking: l'evoluzione 238 crea la configurazione generale con lo smartworking abilitato
    nelle installazioni in cui il codice SMART è valido e la configurazione generale non era mai
    stata salvata: lì l'evoluzione 237 non aveva potuto attivare l'opzione (#742).

## [2.49.1] 2026-12-21
### Changed
  - Contratti: dopo il salvataggio di un contratto, delle sue date, dei suoi periodi (tipo orario,
    orario personalizzato, fascia obbligatoria, piano ferie, profilo di timbratura) e dei dati
    iniziali, dopo l'inserimento di una nuova persona e dopo il cambio di tipo orario per tutta la
    sede, il ricalcolo delle giornate e dei riepiloghi avviene dopo la risposta, in un job con una
    propria transazione, invece che nella richiesta. Per ogni persona c'è al più un ricalcolo alla
    volta e i ricalcoli contemporanei sono al più 2 (parametro `recomputation.jobs`).
    Il cartellino avvisa quando il ricalcolo della persona è ancora in corso e quando l'ultimo
    ricalcolo non è riuscito (#794).
  - Parametri: dopo la modifica di un parametro della sede o della persona, e dopo la copia dei
    parametri da un'altra sede, il ricalcolo delle persone avviene dopo la risposta, una persona
    alla volta e ciascuna con una propria transazione, con la stessa coda dei ricalcoli dei
    contratti. La pagina dei parametri della sede indica quante persone hanno ancora un ricalcolo
    in corso (#732).
  - Situazione ferie della sede: l'inserimento, la modifica e la cancellazione delle timbrature
    (dal cartellino, dai lettori badge, dalla timbratura web e via REST) non svuotano più la
    situazione ferie in cache della persona, che una timbratura non può cambiare. La pagina della
    situazione ferie trova in cache molte più persone e si carica più velocemente (#711).
  - Inserimento e richieste di assenza più veloci, con gli stessi risultati (#712):
    - la simulazione di un inserimento su più giorni legge le assenze una sola volta per ogni
      intervallo, invece che a ogni giorno;
    - i gruppi di assenza abilitati per la persona sono letti con una sola query;
    - nelle richieste di ferie la situazione ferie riusa la catena già calcolata, e nelle
      richieste di riposo compensativo i riposi usati sono contati con una query invece di
      costruire il riepilogo del mese.
  - Cartellino mensile: meno query, con gli stessi risultati (#714):
    - le assenze da recuperare sono lette con una sola query insieme a giorno, codice e
      variazioni orarie; prima servivano due query in più per ogni assenza (con 12 assenze da
      recuperare il cartellino passa da 37 a 13 query);
    - viene letto solo il riepilogo del contratto del mese, invece di tutti i riepiloghi del
      contratto;
    - il progressivo di oggi usa il giorno precedente già caricato invece di rileggere i giorni
      del mese.
### Fixed
  - Parametri della persona: ripristinato il parametro per l'auto inserimento del codice SMART
    (SMARTWORKING) con la relativa opzione della configurazione generale, tolti con la 2.47.0.
    Il codice SMART è scaduto solo in alcune installazioni: in altre (INAF) è ancora in uso.
    Evoluzione 237: dove il codice SMART non è scaduto l'opzione della configurazione generale
    torna attiva e il parametro torna attivo per le persone per cui l'aveva disattivato
    l'evoluzione 235 (#742).
    Il valore che l'opzione aveva prima della 235 non è recuperabile: nelle installazioni in cui
    il codice SMART non è scaduto ma l'opzione era spenta va rispenta a mano dalla
    configurazione generale. Rispegnerla non disattiva il parametro delle persone riattivato
    dall'evoluzione 237: per toglierlo bisogna disattivare il parametro per le persone
    interessate con l'opzione ancora accesa, e poi spegnerla.

## [2.49.0] 2026-12-21
### Fixed
  - Ricalcolo della situazione di una persona, per esempio al salvataggio di un contratto con inizio
    molto nel passato: è molto più veloce sui periodi lunghi, con gli stessi risultati. Su una copia
    del database di produzione il ricalcolo di un contratto di 8 anni passa da circa 6 minuti a
    circa 20 secondi (#794).
  - Fascia oraria obbligatoria: nello stesso giorno non vengono più inseriti più permessi brevi (PB)
    quando il controllo della fascia parte più volte insieme; i PB doppi già presenti vengono
    rimossi al successivo controllo del giorno (#647).
  - Menu dei flussi di lavoro: il numero sul menu conta solo le richieste da approvare delle voci
    che l'utente vede; per esempio non conta più le richieste di telelavoro quando i flussi
    informativi della sede sono disattivati (#725).
  - Importazione delle assenze da Attestati: vengono importati anche il lavoro agile (L-AGILE e
    39LA, con il codice con buono pasto se valido alla data) e i codici che in Attestati hanno un
    codice diverso da quello di ePAS (per esempio 245 e VAC-19). I codici che coprono l'intera
    giornata si importano solo nei giorni senza assenze o timbrature in ePAS, e le assenze scartate
    vengono scritte nel log (#864).
  - Competenze: l'inserimento e la modifica di una competenza con anno o mese non validi rispondono
    con un errore 400 invece di un errore 500, e la pagina di inserimento di una nuova competenza
    non va più in errore (#760).
  - Inserimento assenze: un gruppo con tutti i codici scaduti alla data (per esempio la proroga
    delle ferie di un anno passato) non dà più errore 500. L'elenco dei gruppi non propone quelli
    senza codici utilizzabili alla data e, se il gruppo è comunque selezionato, il riepilogo
    dell'inserimento ne segnala la scadenza (#745).
  - Richieste di ferie prorogate: scaduto il codice di proroga non si può più avviare una nuova
    richiesta, e una richiesta con un codice non valido il giorno di inizio non si salva né si
    approva, invece di dare errore (#749).
  - Richieste di assenza: aprire una richiesta incompleta non dà più errore 500. Se mancano la
    persona, il tipo o il gruppo di assenza la risposta è 400; se mancano le date, anche per le
    ferie prorogate, il form viene ripresentato (#843).

## [2.48.0] 2026-12-17
### Changed
  - Timbratura web: gli indirizzi IP abilitati della sede possono essere modificati solo dagli
    amministratori di sistema, al posto del limite di 3 indirizzi per sede introdotto con #839;
    l'amministratore tecnico della sede continua a vederli e a poter abilitare o disabilitare la
    timbratura web. L'evoluzione 236 ripristina dallo storico della configurazione gli indirizzi
    tolti dall'evoluzione 232, solo per le sedi in cui il parametro non è stato modificato dopo; le
    voci che non sono indirizzi IP singoli (sottoreti, caratteri jolly, indirizzi incompleti)
    restano escluse, perché la timbratura web non le ha mai riconosciute.

### Fixed
  - Inserimento assenze: la pagina non va più in errore 500 se il dipendente non ha una
    configurazione valida per i parametri ENABLE_632_CODE o ENABLE_633_CODE; un parametro mancante
    vale come disabilitato (#842).
  - Periodi del contratto: nella fascia oraria obbligatoria, nell'orario di lavoro personalizzato e
    nel tipo orario la data di inizio è obbligatoria. Prima, senza data di inizio, i primi due
    salvataggi davano errore 500 e il terzo riusciva applicando il tipo orario a un intervallo
    sbagliato (#834).
  - Fusione di un contratto con il precedente: non dà più errore se il contratto fuso non è l'ultimo
    della persona e conserva i buoni pasto e gli orari di lavoro del contratto fuso, che prima
    venivano cancellati. L'ultimo orario di lavoro del contratto precedente termina il giorno prima
    dell'inizio del contratto fuso (#862).
  - Dopo il login gli utenti con ruoli amministrativi solo su sedi chiuse ricevevano un errore 500
    su ogni pagina: ora il menu usa la sede della persona collegata all'utente e le pagine con la
    scelta della persona aperte su sé stessi non vanno in errore quando non ci sono persone da
    proporre (#833).
  - Ferie e permessi legge: quando il piano ferie cambia durante l'anno, le assenze che riducono
    la maturazione (ad esempio malattia del figlio senza retribuzione o aspettativa) si imputano
    al piano ferie in cui sono state prese, invece di sommarle tutte a partire dalla fine
    dell'anno. Ogni piano ferie viene ridotto solo dalle sue assenze e i giorni che non bastano
    ad azzerare un periodo di maturazione non passano all'altro piano. Con un solo piano ferie
    nell'anno il calcolo non cambia. L'integrazione al minimo annuale prevista quando il cambio
    di piano fa maturare meno giorni del piano più basso non viene tolta dalle riduzioni, salvo
    che le assenze coprano tutto l'anno. La colonna "Giorni riduzione" del riepilogo ferie
    mostra i giorni imputati a ogni periodo.

## [2.47.0] 2026-12-15
### Changed
  - Timbratura web: ogni sede può abilitare al massimo 3 indirizzi IP. Al salvataggio sono
    accettati solo indirizzi IPv4 o IPv6 singoli (niente sottoreti, caratteri jolly o indirizzi
    incompleti), separati da virgole, spazi o a capo, senza duplicati; il limite non vale per
    gli amministratori di sistema. L'evoluzione 232 normalizza le liste esistenti tenendo i
    primi 3 indirizzi validi di ogni sede; il valore precedente resta nello storico della
    configurazione (#839).
  - Nella pagina dei parametri di configurazione della sede non compaiono più, e non possono
    essere modificati da nessuno, i parametri che non sono più una scelta della singola sede
    (#742):
    - integrazione con la piattaforma Missioni, sempre abilitata;
    - numero di colonne di entrata/uscita da visualizzare, sempre 2;
    - flusso di richiesta assenza e flussi informativi, sempre abilitati, anche per le nuove
      sedi;
    - data di inizio della gestione dei ticket restaurant, che mantiene il valore attuale.
  - I parametri annuali sulla fruizione delle ferie e dei riposi compensativi dell'anno
    precedente (giorno massimo per le ferie, mese massimo per i residui e numero massimo di
    giorni di recupero per i livelli I-III e IV-VIII) restano visibili ma possono essere
    modificati solo dagli amministratori di sistema (#742).
  - Nella pagina dei parametri di configurazione della persona non compaiono più, e non possono
    essere modificati da nessuno, gli auto inserimenti per l'emergenza COVID-19 e per lo
    smartworking, i cui codici sono scaduti nel 2022 e nel 2021: vengono disattivati per tutti.
    Sono state rimosse anche le due opzioni della configurazione generale che ne abilitavano la
    visualizzazione (#742).
### Fixed
  - Buoni pasto: l'evoluzione 233 riporta a `electronic` il tipo di blocchetto predefinito
    delle sedi che avevano "false", il vecchio valore predefinito del parametro, e le nuove
    sedi ricevono `electronic` (#775). La modifica è registrata nello storico delle
    configurazioni. Per gli utenti associati a una persona, in queste sedi la gestione dei
    buoni pasto passa all'interfaccia dei buoni elettronici (report Repas, schede dei buoni
    elettronici), come già avveniva per i buoni inviati ad Attestati; le sedi con buoni
    cartacei devono impostare il parametro "Tipologia blocchetti buoni pasto" della sede.
  - Nelle sedi con il flusso di richiesta assenza attivo la pagina di accesso negato era
    mostrata come semplice testo "Access forbidden": il menu dei flussi falliva quando
    l'utente corrente non era ancora disponibile alla pagina (#742).
  - I dipendenti potevano accedere all'inserimento delle proprie assenze anche senza alcun
    parametro di auto inserimento attivo: alla regola dei permessi bastava che la
    configurazione esistesse. Ora serve almeno un parametro attivo, compresi il lavoro agile
    e i congedi parentali, prima abilitati solo grazie a questo errore (#742).

## [2.46.0] - 2026-12-09
### Changed
  - Aggiornato log4j2 dalla 2.23.1 di Play 1.9 alla 2.26.1 (log4j-api, log4j-core,
    log4j-slf4j2-impl e log4j-1.2-api), per le CVE segnalate da Trivy; i jar di Play sono
    rimossi dall'immagine docker (#763).
  - Lombok è aggiunto come javaagent del compilatore di play dal modulo locale
    jars/lombok-agent, con il jar di lib/ della versione dichiarata in conf/dependencies.yml,
    al posto del modulo play-codeborne/lombok 1.2.5 (fermo a Play 1.4, con lombok 1.16.12,
    scaricato da repo.codeborne.com). Con le classi precompilate dell'immagine docker l'agent
    non viene più caricato; le run configuration di play eclipsify lo includono da sole e la
    riga %dev.jvm.memory di application.conf non serve più (#762).
  - `docker-compose.yml` e installazione con Ansible: l'immagine è
    `consiglionazionalericerche/epas:stable` (ultima release) invece di quella senza tag
    (`latest`, ultimo commit di `main`). Le installazioni esistenti non cambiano finché non si
    modifica il proprio `docker-compose.yml` (#815).
  - Aggiornato Play Framework dalla 1.5.3 alla 1.9.0 (Hibernate 5.6.5, log4j2, Groovy 3, script
    in python3), sempre su Java 11. La nuova immagine docker di base è
    ghcr.io/criluc/play1:1.9.0-temurin-11-patched, con le patch per l'attributo SameSite dei
    cookie e per la copia dei moduli di play deps --forProd: chi sviluppa con un play locale
    deve usare il play-1.9.0.jar dell'immagine (README_DEVELOPERS.md). Il modulo fastergt,
    non più mantenuto, è corretto per Play 1.9 e incluso nel repository (jars/fastergt-patch)
    (#758).
  - La configurazione dei log passa a log4j2 (conf/log4j2.dev.xml, conf/log4j2.prod.xml e il
    template docker_conf/log4j2.prod.xml): le variabili del docker (LOG_LEVEL, APPENDERS,
    GRAYLOG_*) restano le stesse, ma chi usava un file log4j.prod.properties personalizzato deve
    riscriverlo in formato log4j2. L'appender graylog2 usa il GelfLayout di log4j2 al posto di
    gelfj: restano i campi source, environment, tag, logger, thread e user; FATAL ha level 1
    invece di 0, message contiene il testo completo senza stack trace e full_message solo lo
    stack trace delle eccezioni; mancano facility, file, line e timestampMs e il prefisso tcp:
    in GRAYLOG_HOST non è più riconosciuto (docs/sysadmin/configurazioneLog.rst). La nuova
    variabile GRAYLOG_PROTOCOL sceglie UDP (default, come finora) o TCP, che richiede un input
    GELF TCP su graylog; su UDP i messaggi oltre la dimensione di un pacchetto vengono scartati,
    su TCP senza input attivo la scrittura dei log può bloccarsi fino a 30 secondi. Valori non
    validi delle variabili dei log impediscono l'avvio (#758).
  - Immagine Docker `latest` (ultimo commit di `main`): oltre che a ogni push su `main` viene
    ricostruita ogni lunedì, o con l'avvio manuale del workflow, con i pacchetti di sistema
    aggiornati, e ripubblicata solo se sono cambiati i pacchetti o il commit. Prima restava
    con i pacchetti del giorno dell'ultimo push (#816).
  - CI più veloce: nel Dockerfile le dipendenze di Play sono risolte in un layer che dipende
    solo da `conf/dependencies.yml` e `jars/`, preso dalla cache dei layer nei job `e2e` e
    Trivy; la scansione Trivy ricostruisce sempre i pacchetti di sistema (`apt-get upgrade`).
    Il browser di Playwright è in cache e sulle PR che cambiano solo la documentazione
    `autotest` ed `e2e` sono saltati, così come su quelle che aggiornano solo la versione
    (`VERSION`, `publiccode.yml`, `CHANGELOG.md`) (#824).
### Fixed
  - Modifica delle date di un contratto dalla pagina del contratto: la conferma confrontava le
    date inviate con se stesse invece che con quelle salvate, quindi diceva sempre che non
    servivano ricalcoli e il salvataggio ricalcolava solo da oggi, anche spostando l'inizio del
    contratto nel passato. Ora il ricalcolo parte dalla data giusta, compresa la giornata di oggi
    quando l'inizio è spostato a oggi o si proroga un contratto che finiva oggi; se cambiano sia
    l'inizio sia la fine si ricalcola dalla prima delle due date (#770).
  - Riepiloghi mensili e riposi compensativi per chiusura ente (91CE): un ricalcolo che parte
    da un mese passato considerava le ore recuperate solo nel primo mese ricalcolato e
    sovrastimava il residuo dei mesi successivi. Con due contratti nello stesso mese le ore
    recuperate erano addebitate a entrambi invece che al contratto in vigore nel giorno del
    recupero (o, dopo la fine dell'ultimo contratto, a quest'ultimo). Un riepilogo ricostruito
    due volte nella stessa operazione (per esempio dividendo un contratto) sommava di nuovo i
    valori della prima ricostruzione, fra cui le ore recuperate e il saldo del mese (#828).
  - Utente in sessione disattivato o non più presente: ogni pagina dava errore 500
    (NullPointerException nei controlli dei permessi) finché la sessione restava aperta. Ora la
    sessione viene chiusa e il cookie rememberme rimosso; con un accesso SSO si passa dal logout
    del provider e si torna alla pagina di login con il messaggio "Utente non abilitato
    all'accesso a ePAS", negli altri casi (e per le richieste ajax) la risposta è 403. Un nuovo
    login SSO usa l'utente del token appena ricevuto anche se in sessione era rimasto quello
    precedente (#802).

## [2.45.1] - 2026-12-04
### Added
  - Codice 31_2025 "Ferie anno 2025 prorogate" (valido dal 1/12/2026 al 1/7/2027) con il
    relativo gruppo "31_2025 - Proroga ferie 2025".
### Changed
  - Immagine Docker: il tag `stable` (ultima release) è pubblicato anche su Docker Hub, non
    solo su GitHub Container Registry, e non viene aggiornato da una release con versione
    inferiore a un'altra già pubblicata. La documentazione indica `stable` per le
    installazioni in produzione e `latest` (ultimo commit di `main`) per sviluppo e prove;
    avverte di non passare mai a un'immagine più vecchia di quella in uso (#815).
  - La richiesta di ferie prorogate (VACATION_DELAY_REQUEST) usa il codice 31_2025 per le ferie
    2025, richiedibili per i giorni del 2027; le richieste già fatte con il 31_2024 restano
    associate al gruppo della proroga 2024.
  - Al salvataggio di una richiesta di ferie prorogate il server ripete i controlli del
    riepilogo (ferie prorogabili disponibili, anno di fruizione, validità del codice) e, se non
    sono superati, mostra di nuovo il form con gli errori senza salvare la richiesta.
  - Le richieste di ferie prorogate non possono superare i giorni ancora disponibili: si
    contano i giorni della richiesta (esclusi i festivi) e quelli delle richieste di proroga
    ancora in attesa di approvazione.
  - All'approvazione di una richiesta di ferie prorogate si ricontrolla che i giorni da
    inserire siano ancora disponibili; se non lo sono la richiesta non viene approvata e
    l'approvatore vede il motivo.
### Fixed
  - Notifiche: "Archivia tutte" segna come lette le notifiche con un solo aggiornamento sul
    database invece di salvarle una alla volta; per gli utenti con molte notifiche non lette
    poteva durare decine di minuti (#793).
  - Flussi: il salvataggio di una richiesta di assenza non dà più errore 500 se tra i
    destinatari della mail di approvazione c'è un utente senza persona associata (es. un utente
    di servizio) o senza indirizzo email. Questi utenti sono esclusi dall'invio con un
    avviso nel log, anche nelle mail delle richieste di competenza e informative, delle
    comunicazioni di assenza, delle rimozioni da gruppi, turni e reperibilità e delle missioni
    con problemi. Un errore nell'invio non fa più fallire il salvataggio della richiesta (#795).
  - Inserimento assenze con scelta automatica del codice (es. congedi parentali 23 → 25 → 25A):
    se il primo codice della catena era esaurito e l'assenza veniva inserita con il successivo,
    il riepilogo prima dell'inserimento mostrava anche una riga di errore per il codice esaurito
    e contava quel giorno fra quelli esclusi. Le assenze salvate erano già corrette. La causa era
    il confronto fra periodi di assenza, che ignorava il gruppo (#809).

## [2.45.0] - 2026-12-03
### Added
  - Requisiti delle nuove password, uguali in tutti i punti in cui si impostano (cambio e
    recupero password, modifica utente, creazione e cambio password dei lettori badge): almeno
    12 caratteri per gli utenti e 16 per i lettori badge; sotto i 16 caratteri servono tre tipi
    di carattere fra minuscole, maiuscole, cifre e simboli; non sono accettate le password
    comuni (`conf/password-blocklist.txt`), anche con cifre e simboli aggiunti, né quelle che
    contengono username, nome, cognome, email o codice del lettore. Le soglie si configurano
    con `security.password.*` in `application.conf`; le password già salvate restano valide.
    I requisiti sono mostrati sotto i campi della password (#779).
  - Lettori badge: campo di conferma della password e pulsante per generare una password
    casuale (#779).
### Fixed
  - Flussi informativi da approvare: il responsabile di sede e l'amministratore del personale
    vedono, anche nei badge del menu, solo le richieste delle sedi su cui hanno quel ruolo e non
    quelle delle sedi su cui hanno altri ruoli. Le condizioni dei due ruoli non si sommano più
    per chi li ha entrambi (#724).
  - Flussi informativi terminati: il responsabile di sede e l'amministratore del personale
    vedono quelli delle sedi su cui hanno il ruolo, il responsabile di gruppo quelli che ha
    approvato o respinto, di cui può anche aprire il dettaglio. Tra le richieste da approvare, una persona fa parte del gruppo dal
    primo giorno di affiliazione.
  - Selettori di persona, sede e giorno nel menu, scelta dell'attività nei calendari di turni
    e reperibilità e riquadri laterali dei calendari: le richieste sono in GET perché non
    modificano dati. Con una pagina aperta prima di un nuovo login non vengono più segnalate
    (o, con `csrf.mode=enforce`, rifiutate) per il token anti-CSRF non valido (#789).
  - Selettori del menu: tolto l'handler `onChange` dei form, che a ogni cambio di persona,
    sede o giorno dava un errore JavaScript (`this.form` non definito) (#789).
  - Gestione di utenti, persone e lettori badge: le form salvano solo i campi previsti (i
    campi interni dell'utente, l'utente di una persona e quello di un lettore non hanno più
    setter) e i permessi sono verificati sulla sede salvata, non su quella indicata nella
    form; un nuovo lettore badge ha sempre un nuovo utente. Al primo avvio il ruolo DEVELOPER
    dell'utente admin è assegnato da `Bootstrap` invece che da `developer.yml`. Le
    collezioni delle sedi non si impostano dalle form e i campi interni delle entità sono
    ignorati nei parametri delle richieste. Zone di timbratura: i permessi sono verificati
    sul lettore salvato delle zone e le form creano solo zone e collegamenti nuovi.
  - Lettori badge: il cambio password con errori di validazione dava un errore 500 invece di
    mostrare gli errori (#779).
  - Le password inserite (anche quella attuale nel cambio password) non vengono più rimandate
    nella pagina quando il salvataggio non supera la validazione (#779).
  - Modifica di un utente esistente: i permessi sono verificati prima della validazione (#779).
  - Log delle richieste lente: oscurata anche la nuova password dei lettori badge (#779).
  - Cancellazione dell'ultima timbratura in telelavoro di un giorno: la situazione della
    persona viene ricalcolata una sola volta invece di due (#670).
  - Cancellazione delle timbrature: la timbratura cancellata viene tolta anche dalla lista
    delle timbrature del giorno già caricata, che viene poi salvata. Prima il ricalcolo
    successivo poteva fallire con "detached entity passed to persist" (#669).
  - Invio attestati: il riepilogo delle persone senza blocchetti di buoni pasto consegnati
    falliva ("Errore nel caricamento delle informazioni da Attestati") nelle sedi create dopo
    gennaio 2023, che avevano "false" come tipo di blocchetto predefinito. Un valore non
    valido è ora trattato come `electronic`, come già avveniva negli altri calcoli dei buoni
    da inviare ad Attestati, e le nuove sedi hanno `electronic` come valore predefinito
    (#771). Per gli utenti associati a una persona, nelle nuove sedi la gestione dei buoni
    pasto usa quindi l'interfaccia dei buoni elettronici (report Repas, schede dei buoni
    elettronici); con "false" la sede era trattata come cartacea. Le nuove sedi con buoni
    cartacei devono impostare il parametro "Tipologia blocchetti buoni pasto". I valori
    "false" già salvati non sono modificati e quelle sedi restano con l'interfaccia dei
    buoni cartacei.
  - Competenze: il salvataggio di una S2 che non supera la validazione mostra il messaggio di
    errore invece di un errore 500; mese o anno non validi danno 400 (#748).
  - Situazioni ferie in cache: le situazioni dell'anno Y e dell'anno Y-1 condividevano la
    chiave delle ferie dell'anno Y-1, calcolate a oggi nella prima e al 31/12 nella seconda.
    Aprendo una situazione dopo l'altra, le ferie dell'anno precedente potevano risultare non
    scadute e utilizzabili. Ora c'è una sola chiave per contratto e anno, e la situazione in
    cache vale solo per la data in cui è stata calcolata (scade a mezzanotte) (#711).
  - Svuotamento della cache delle ferie: le chiavi vengono cancellate invece di essere
    impostate a null, che in EhCache occupavano elementi della cache per 30 giorni e facevano
    uscire le situazioni valide. La cache del contratto viene svuotata anche al salvataggio di
    un piano ferie e al collegamento o scollegamento del contratto precedente (#711).
  - Orari di lavoro della sede: un orario orizzontale che non supera la validazione (es. nome
    già presente) ripresenta il form con gli errori invece di un errore 500 (#782).
  - Sincronizzazione delle persone con Perseo: il log di debug della richiesta non contiene
    più la password dell'utente usato per Perseo (#784).
  - Login OAuth: i messaggi di log non contengono più id, access e refresh token né la
    chiave jwt.key generata quando non è configurata (#786).
### Changed
  - Cache di Play: `conf/ehcache.xml` porta gli elementi in memoria da 10.000 a 50.000;
    le situazioni ferie in cache non contengono più l'entità del contratto (#711).
  - Content Security Policy: le view non usano più handler javascript inline negli attributi
    (onclick, onchange, onload), che in modalità enforce non sarebbero eseguiti. I selettori di
    giorno, persona e sede del menu e il caricamento degli allegati dei parametri usano
    `data-autosubmit`, i pulsanti Indietro `data-history-back`, le conferme della conversione
    103BP e 103RT `data-confirm`; l'orologio della timbratura web è in `clock.js` (#778).
  - Pagine di errore 403, 404 e 500: l'icona di avviso è un SVG nella pagina invece di
    un'immagine in http da icons.iconarchive.com, che la Content Security Policy non ammette (#778).
### Removed
  - `RemoveInvalidStampingsJob`, mai usato: non calcolava la validità delle timbrature e
    avrebbe cancellato tutte quelle del periodo (#669).
  - Le view `save.html` di Competences, Persons e Stampings, mai mostrate (#778).
### Security
  - Le azioni che modificano dati (cancellazioni, approvazioni, salvataggi, sincronizzazioni)
    non sono più eseguibili con una richiesta GET, cioè con un semplice link anche da un altro
    sito, ma solo in POST con il token anti-CSRF. I link dell'interfaccia che eseguivano
    direttamente queste azioni inviano ora un form POST, che parte una sola volta anche con più
    clic mentre la richiesta è in corso; anche l'invio dei dati ad Attestati
    (di tutta la sede o della singola persona) è fatto in POST. La verifica segue il parametro
    csrf.mode (CSRF_MODE in docker): con report le GET rifiutate sono solo segnalate nel log,
    con enforce sono rifiutate con 403.

## [2.44.0] - 2026-11-30
### Added
  - Statistiche delle query per ogni richiesta e job: alla chiusura della sessione Hibernate
    vengono registrati nel log l'azione, il numero di statement JDBC, il tempo speso a eseguirli
    e la durata. Le sessioni con almeno `jpa.queryStats.threshold` statement (default 100)
    sono registrate a INFO, le altre a DEBUG (#707).
  - Documentazione del reverse proxy: sezione sul server HTTP di ePAS (Netty 3), con le
    vulnerabilità mitigate dal proxy (CVE-2019-20444, CVE-2019-16869) e i limiti di Netty
    sulle richieste (request line fino a 4096 byte, circa 8192 byte di header in tutto):
    oltre i limiti ePAS chiude la connessione e il client riceve un 502 dal proxy.
    Nell'esempio di Apache LimitRequestLine passa da 8190 a 4095 (Apache accetta un byte in
    più quando la riga termina con CRLF), così una request line
    troppo lunga riceve un 414 da Apache; per gli header e con nginx e Traefik il limite è
    documentato (#751).
  - La documentazione è generata e pubblicata su GitHub Pages da un workflow GitHub Actions
    al posto di CircleCI, che non la aggiornava più da settembre (#750).
### Changed
  - Caricamento a blocchi (`@BatchSize`) delle associazioni che generavano una query per
    elemento: anomalie delle assenze, gruppi e comportamenti dei tipi assenza, contratti e
    periodi ferie delle persone, utenti, tipi di giustificazione, tab delle categorie, giorni
    dei tipi orario. Le query diminuiscono da 112 a 67 nel cartellino del dipendente, da 111
    a 64 in quello visto dall'amministratore, da 172 a 70 nella presenza giornaliera e da 349
    a 75 nella lista delle persone. Non si usa `hibernate.default_batch_fetch_size` globale:
    caricava anche configurazioni, ruoli e riepiloghi di altre sedi e rallentava fino a 2
    volte le pagine dell'amministratore (#707).
  - I cookie di Play (sessione, flash, errori) hanno l'attributo SameSite=Lax: il browser non
    li invia nelle richieste che partono da un altro sito, tranne quando l'utente arriva su
    ePAS da un link o da un redirect (come al ritorno dal login OIDC o Shibboleth). Il valore
    si configura con application.session.sameSite (SESSION_SAMESITE nel docker: Lax, Strict o
    None, con le maiuscole; Lax se non è impostata). L'attributo è gestito dalla nuova immagine
    docker di base (ghcr.io/criluc/play1:1.5.3-temurin-11-patched-2): chi sviluppa con un play
    locale deve sostituire il play-1.5.3.jar con quello dell'immagine, altrimenti il parametro
    è ignorato (#700).
  - Il cookie del "Remember me" del login (rememberme) ha gli stessi attributi HttpOnly e Secure
    del cookie di sessione: il modulo secure di Play lo emetteva senza, quindi era leggibile da
    JavaScript, viaggiava anche in http e con SESSION_SAMESITE=None il browser lo rifiutava
    (#700).
  - Aggiornato Drools, il motore delle regole dei permessi, dalla 5.6.0 alla 9.44.0. Insieme a
    Drools 5.6 escono dal classpath antlr 3.3, janino, mvel2 2.1.8 e jaxb-impl 2.2.5; entrano
    istack-commons-runtime e txw2, richieste da jaxb-runtime di Play. In permissions.drl due
    regole sulla cancellazione delle richieste di assenza e di informazioni usano
    isManagerApproved() e simili al posto del confronto della data con null, non più accettato
    (#698).
  - Nei controlli dei permessi un diniego (revoke) prevale sempre sulle concessioni, qualunque
    sia l'ordine in cui il motore esegue le regole: con Drools 9 l'ordine è cambiato e alcune
    concessioni annullavano i dinieghi. Di conseguenza ricercatori e tecnologi (qualifica fino
    al III livello) non vedono più la pagina delle richieste di straordinario: la regola che lo
    prevedeva non aveva mai avuto effetto. Allo stesso modo le azioni negate all'account ADMIN
    non possono più essere concesse da un ruolo di sede (#698).
  - Le segnalazioni di violazione della Content Security Policy (/csp/report) non aprono più
    una transazione e non prendono una connessione dal pool del database. Il loro numero è
    nella metrica csp_reports_total, distinta per esito (logged, duplicate, rate_limited,
    invalid) (#733).
  - Una violazione è scritta nel log una sola volta all'ora anche se arriva da pagine che
    differiscono solo per gli id nel percorso o, per gli script inline, per il numero di riga.
    La policy chiede ai browser l'inizio dello script che viola la policy (report-sample),
    riportato nel log senza cifre per trovare più facilmente il punto da correggere (#733).
### Fixed
  - Gli esiti dei controlli dei permessi condivisi tra le richieste vengono invalidati dopo il
    salvataggio dei dati letti dalle regole (persona, qualifica, sede, utente, configurazioni
    della sede e della persona, impostazioni generali, categorie di turno, turnisti, tipi di
    reperibilità e reperibilità) e al ricaricamento delle regole: prima, ad esempio, chi
    veniva tolto da un turno poteva gestirlo ancora per 60 secondi. Con più istanze
    dell'applicazione le altre vedono la modifica entro la durata della cache. Gli esiti
    calcolati con dati modificati e non ancora salvati restano della sola richiesta, e dopo un
    salvataggio la richiesta stessa ricalcola i controlli già fatti. Un valore non
    numerico di security.checks.cacheSeconds non blocca più tutte le richieste: viene
    ignorato e vale 60 secondi (#737).
  - I dipendenti abilitati a inserirsi i congedi parentali possono inserire anche i codici
    provvisori all'80% (24PROV, 242PROV, 243PROV, 244PROV, 245PROV), quelli del quinto figlio
    (235, 255, 255A, malattia quinto figlio) e del genitore unico (25S, 252S): la form li
    proponeva ma selezionarli dava errore. Con il congedo di paternità abilitato possono
    inserire anche 212P e 213P (#740).
  - La form di inserimento assenze propone solo le tipologie che l'utente può inserire per la
    persona, invece di tutte quelle della tab (es. congedi prenatali o matrimoniali per i
    dipendenti), e aprendo una tab seleziona la prima tipologia permessa (#740).

## [2.43.1] - 2026-11-27
### Changed
  - Modificando un parametro periodico della sede o di una persona, il form propone come inizio
    della validità il primo giorno del mese corrente invece dell'inizio del periodo in corso,
    che spesso coincide con l'attivazione della sede e faceva ricalcolare anni di dati. Una data
    passata resta possibile se scelta esplicitamente (#731).
  - L'inizio della validità di un parametro periodico della sede non può essere precedente al
    primo gennaio dell'anno precedente, salvo per gli amministratori di sistema (#731).
  - La conferma della modifica di un parametro della sede mostra le persone coinvolte e le
    giornate da ricalcolare; se il ricalcolo riguarda più di un anno è evidenziato con un avviso
    e si può applicare il nuovo valore dal mese corrente senza reinserirlo (#731).
  - I controlli dei permessi costano meno e tengono meno a lungo il lock di Drools, condiviso da
    tutte le richieste, che sotto carico rallentava tutte le pagine fino a esaurire il pool di
    connessioni al database (#735):
    - le entità confrontano id e classe in equals/hashCode invece di cercare il campo chiave
      per reflection a ogni chiamata, come faceva JPABase: le regole dei permessi eseguono
      di continuo questi confronti (circa 3 volte meno tempo per controllo in un benchmark);
    - gli esiti dei controlli senza target (le voci dei menu, circa il 90% dei controlli di una
      pagina) sono condivisi tra le richieste dello stesso utente per 60 secondi, configurabili
      con security.checks.cacheSeconds (variabile SECURITY_CHECKS_CACHE_SECONDS nel Docker,
      0 per disattivare). Un cambio di ruoli vale subito; le modifiche alle configurazioni
      della sede o della persona e alle impostazioni generali che abilitano voci di menu
      valgono entro questo tempo.

## [2.43.0] - 2026-11-19
### Changed
  - Gli allegati delle assenze si scaricano con un nome composto da anno, mese, giorno, codice
    di assenza, cognome e nome del dipendente (es. 2026-11-18-111-Rossi-Mario.pdf), sia
    singolarmente sia nello zip mensile per codice, che prima conteneva file senza nome
    leggibile e senza estensione (#703).
  - L'endpoint REST /rest/absences/attachment restituisce l'allegato con lo stesso nome
    (prima era assenza-Nome-Cognome-data.ext): le integrazioni che usano il nome del file
    indicato nel Content-Disposition devono adeguarsi (#703).
  - Il menu dei flussi di lavoro, presente in tutte le pagine, calcola i conteggi delle
    richieste da approvare una sola volta per richiesta HTTP, leggendo una sola volta i ruoli
    dell'utente e i gruppi della sede: per un responsabile di sede sono circa 27 query in meno
    per pagina. Il badge delle richieste di congedo parentale da approvare, prima mai
    valorizzato, mostra il numero di richieste ed è incluso nel totale del menu (#708).
  - Salvando un'assenza (per esempio ferie programmate) a due o più mesi da oggi non vengono più
    ricalcolati tutti i riepiloghi mensili del contratto dall'inizio: i riepiloghi arrivano al
    mese corrente e per i mesi successivi non c'è nulla da costruire (#710).

### Fixed
  - Chiudendo o accorciando un contratto i giorni del cartellino successivi alla fine del
    contratto vengono azzerati e non maturano più residuo. L'evoluzione 231 azzera i giorni
    già presenti fuori da ogni contratto (#693).
  - Le assenze orarie non impediscono più la reperibilità: nel calendario di reperibilità,
    nell'avviso mostrato inserendo un'assenza in un giorno di reperibilità e nel riepilogo
    delle incongruenze sono considerate solo le assenze giornaliere con codice non compatibile
    con la reperibilità (#702).
  - Ricalcolando i riepiloghi mensili da un mese di cui manca il riepilogo precedente, dopo la
    ricostruzione completa il mese richiesto e i successivi venivano ricalcolati di nuovo senza
    riepilogo precedente, azzerando i residui portati avanti (#710).

### Fixed
  - Inserimento delle ferie con errore TwoPeriods per i contratti collegati al precedente
    quando i piani ferie del contratto precedente vanno oltre la sua data di fine: nel calcolo
    sono considerati solo fino alla fine del contratto precedente (#719).
  - Collegando un contratto al precedente, i piani ferie del precedente oltre la sua data di
    fine non sono più considerati: prima un 28+4 rimasto oltre la fine faceva partire il nuovo
    contratto col 28+4 dal primo giorno, invece che dopo tre anni dall'inizio del 26+4 (#719).
  - All'avvio un job limita alla data di fine i piani ferie dei contratti terminati che vanno
    oltre e segnala nel log (WARN) i contratti collegati al precedente senza il piano 28+4 che
    dovrebbero avere per la continuità. Per le persone interessate il riepilogo di ferie e
    permessi può cambiare, perché prima i periodi sovrapposti entravano nel calcolo (#719).

## [2.42.0] - 2026-11-18
### Added
  - Content Security Policy in modalità di sola segnalazione: le pagine sono inviate con
    l'header Content-Security-Policy-Report-Only e le violazioni segnalate dai browser sono
    scritte nel log (WARN), senza bloccare nulla. Il comportamento si configura con csp.mode
    (CSP_MODE nel docker: off, report, enforce) e la policy con csp.policy (#687).
  - Workflow GitHub Actions che analizza con Trivy l'immagine docker (pacchetti del sistema
    operativo e jar) a ogni pull request, su main e ogni settimana. Fallisce con vulnerabilità
    CRITICAL o HIGH non elencate in .trivyignore.yaml, dove ogni eccezione è motivata e ha una
    scadenza (#705).

### Changed
  - Le azioni del vecchio calendario di reperibilità e turni (/reperibility/{type}/... e
    /shift/{type}/..., usate in passato dal portale sistorg) verificano che la reperibilità o
    il turno siano di una sede su cui l'utente ha il ruolo, e registrano ogni chiamata nel log
    a livello INFO ("API del vecchio calendario"). L'interfaccia di ePAS non le usa più: in
    assenza di chiamate saranno rimosse in una prossima versione. Non cambiano le esportazioni
    PDF e i calendari iCal (#696).
  - Gli script e i fogli di stile caricati dai CDN hanno gli attributi integrity (Subresource
    Integrity) e crossorigin: il browser li usa solo se corrispondono all'hash indicato nella
    pagina. Fanno eccezione il loader di Google Charts e il css di Google Fonts, che non hanno
    un contenuto fisso. Gli indirizzi senza protocollo (//...) sono ora in https (#690).
  - ivy 2.4.0 di play è sostituita dalla 2.5.2, usata da play all'avvio per caricare i
    moduli. ant non è più inclusa nell'immagine docker, così come la cartella lib-test di play,
    che serve solo alla sua compilazione (#684).
  - La presenza giornaliera legge in blocco giorni, timbrature, assenze e contratti di tutte
    le persone della sede, invece di qualche query per ogni persona, e per il giorno corrente
    non rilegge più il mese di ogni persona in servizio per calcolare un progressivo che la
    pagina non mostra. Vale anche per la presenza giornaliera del responsabile di gruppo e per
    il sorteggio del controllo green pass (#709).

## [2.41.0] - 2026-11-16
### Added
  - Test end-to-end con Playwright (cartella e2e/), eseguiti in un browser contro l'immagine
    docker: coprono template e javascript, a partire dagli attributi del cookie di sessione e
    dalla finestra di inserimento delle assenze. Sono eseguiti a ogni pull request (#671).
  - Test end-to-end per le schede caricate con data-async, le notifiche, l'escape dei dati
    nella finestra di gestione del giorno e il token anti-CSRF nelle chiamate ajax. Lo stack
    dei test avvia ePAS con CSRF_MODE=enforce (#677).

### Changed
  - Nella modifica di un contratto via REST (/rest/v2/contracts/update) il campo onCertificate
    non è più ignorato: se è passato senza contractType e ha un valore diverso da quello
    attuale, il contratto diventa dipendente strutturato (true) o non strutturato (false). I
    client che inviano sempre onCertificate con un valore fisso devono inviare quello attuale
    del contratto, oppure contractType (#672).
  - La verifica anti-CSRF è ora in modalità report per default (csrf.mode, CSRF_MODE nel
    docker): le richieste senza token valido non sono rifiutate ma segnalate nel log a livello
    WARN. Anche un valore non valido del parametro vale report invece di disattivare la
    verifica. Per tornare al comportamento precedente impostare CSRF_MODE=off (#680).
  - Aggiornate le librerie postgresql (42.7.14), poi (4.1.2), snakeyaml (2.7) e assertj
    (3.27.7). protobuf-java non è più inclusa: drools la usa solo per serializzare le sessioni
    (#682).

  - La verifica anti-CSRF distingue nel log il token assente, il token diverso da quello
    della sessione (di solito di una pagina aperta prima di un nuovo login), il token inviato
    a una sessione appena creata (per esempio dal login automatico OAuth) e la richiesta da un
    altro sito. In modalità enforce le chiamate ajax rifiutate mostrano un avviso e la pagina
    403 spiega il motivo invece di segnalare un problema di permessi: per il token di una
    sessione precedente invitano a ricaricare la pagina, negli altri casi a segnalare il
    problema se si ripete (#689).

### Removed
  - Rimossi i metodi deprecati dal 2020 /stampingsfromclient/absence e
    /stampingsfromclient/absencenotrecompute (ora rispondono 404), non più usati dai client
    ufficiali (epas-client, epas-client-sql). Eventuali client non ufficiali che li usano
    ancora devono passare a /rest/absences/insertAbsence, che accetta parametri diversi: la
    persona si indica con id, eppn, email, perseoId, codice fiscale o matricola, il codice con
    absenceCode, il periodo con begin ed end, l'eventuale durata con hours e minutes al posto di
    inizio e fine.

### Fixed
  - Il responsabile di gruppo può di nuovo respingere le richieste di uscita di servizio: il
    rifiuto non veniva registrato e la pagina rispondeva con un errore inaspettato (#668).
  - La pagina di login e le pagine della timbratura web non impiegano più circa un secondo e
    mezzo per verificare le sedi abilitate dall'indirizzo ip: il controllo confrontava ogni
    configurazione con tutte le sedi e il tempo cresceva con il quadrato del numero di sedi
    (#658).
  - La cancellazione dal cartellino di una timbratura copiata dal telelavoro salva subito il
    giorno: quando restavano altre timbrature, la lista modificata e non salvata faceva fallire
    il salvataggio della transazione (ClassCastException nell'HibernateInterceptor di Play
    durante la scrittura dello storico) (#666).
  - La creazione di un contratto via REST (/rest/v2/contracts/create) non risponde più sempre
    400: la tipologia del contratto, obbligatoria, non si poteva indicare. Ora si passa con il
    nuovo campo contractType (interim, structured_public_administration, unstructured), che
    si può usare anche nella modifica ed è presente nelle risposte. Se manca, il contratto è
    creato come dipendente strutturato, oppure come non strutturato se onCertificate è false.
    Un body con JSON malformato o date non valide risponde 400 invece di 500. La creazione e
    la modifica verificano i permessi sulla persona indicata prima di ogni altra operazione, e
    una persona inesistente risponde 400 invece di 500 (#672).

### Security
  - I lettori badge non possono più inserire assenze tramite i metodi
    /stampingsfromclient/absence e /stampingsfromclient/absencenotrecompute, rimossi (vedi
    Removed).
  - Le timbrature inviate dai lettori badge (/stampings/create, /stampingsfromclient/* e REST
    v3) non possono più risultare inserite da un amministratore o dal dipendente: il flag admin
    e i campi markedByAdmin e markedByEmployee inviati dal client sono ignorati (con un WARN
    nel log se valgono true), e una timbratura aggiornata via REST da un lettore non risulta più
    inserita da un amministratore o dal dipendente. I client ufficiali (epas-client,
    epas-client-sql) non impostano questi flag.
  - I cookie di Play (PLAY_SESSION, PLAY_FLASH, PLAY_ERRORS) hanno l'attributo HttpOnly e non
    sono più leggibili da JavaScript. Nel Docker con PROTOCOL=https hanno anche l'attributo
    Secure e il browser li invia solo in https: se ePAS deve essere raggiunto anche in http
    (es. direttamente sulla porta 9000) impostare SESSION_SECURE=false, altrimenti il login in
    http non funziona. Attenzione all'aggiornamento: le installazioni con PROTOCOL=https
    ricevono questo comportamento senza modificare la configurazione; all'avvio il container
    lo segnala nel log con un WARNING.

## [2.40.0] - 2026-11-12
### Added
  - Workflow GitHub Actions che esegue play autotest su ogni pull request e su ogni push su
    main, con la stessa immagine Docker di Play usata per il build.
  - Documentazione del reverse proxy: formato di X_FORWARDED_SUPPORT con più proxy (in catena
    o in parallelo, solo ip esatti separati da virgola), rimozione dell'header Server di ePAS
    con Apache e Traefik, header di sicurezza (HSTS, nosniff, X-Frame-Options,
    Referrer-Policy) e attributi Secure e HttpOnly sui cookie negli esempi di Apache, nginx e
    Traefik, differenze di percorsi e comandi di Apache su RHEL/AlmaLinux.

### Fixed
  - Un POST /login senza username o senza password non risponde più con un errore 500
    (NullPointerException nel modulo secure di Play), ma come un normale login fallito.
  - Velocizzato l'inserimento delle assenze per i dipendenti con molte assenze negli anni,
    in particolare per i gruppi senza scadenza (es. codice 26) o con periodi lunghi (congedi
    parentali). Durante la simulazione dell'inserimento alcune query venivano ripetute per ogni
    assenza del periodo: l'inserimento del codice 26 su un mese passa da oltre 10 minuti a
    pochi secondi.
  - Il controllo della fascia obbligatoria (permesso breve) e il ricalcolo delle ferie lanciati
    fuori da una richiesta web, ad esempio dai job schedulati, partono solo dopo il salvataggio
    dei dati e li rileggono dal database, invece di girare in parallelo su dati non ancora
    salvati.

### Security
  - Nei template label() restituisce come HTML solo il testo dei messaggi dell'applicazione:
    i testi che non sono chiavi dei messaggi sono codificati, come gli argomenti inseriti nei
    messaggi (tranne numeri, booleani e date).
  - I tag che ricevono testi dai chiamanti (titolo di modalAsync e tabItem, label di b.cancel,
    b.li, secure.li, f.simpleView, f.searchInput e ff.fedit, testo di b.submit e popover di
    bb.b_link) li mostrano con label() invece che con &{}, che non applica l'escape: ad esempio
    il nome della persona nel titolo delle finestre modali era inserito come HTML.
  - Le notifiche PNotify mostrano titolo e testo come testo e non come HTML, e i messaggi flash
    sono codificati nella pagina.
  - Ridotte le vulnerabilità note nelle dipendenze (issue #628): tika-langdetect sostituita
    da tika-core 3.3.3 (eliminate cxf e spring-core), escluse le dipendenze transitive non usate
    di gelfj (amqp-client), dbunit (commons-collections 3.2.1, poi-ooxml, xmlbeans) e
    usertype.core (spring-core). Aggiornate jackson 2.21.8, micrometer 1.15.12, guava 33.7.2,
    commons-beanutils 1.11.0, commons-email 1.6.0 e gson 2.13.2. Dall'immagine docker sono
    rimossi i jar sostituiti di play, h2, c3p0 (non usato: il pool è HikariCP), ehcache 2.10.6
    (contiene versioni vulnerabili di jackson e jetty; la cache di play usa ehcache-core
    2.6.11) e il log4j 1.2.16 del modulo pdf.

## [2.39.2] - 2026-11-10
### Added
  - Nuova utility in Amministrazione > Utility per ricalcolare dal 2 luglio 2026 il buono pasto
    nei giorni con il codice 103RT. Una simulazione mostra i giorni che maturano il buono, con
    tipologia di orario e ore previste, evidenziando quelli con meno di 6 ore previste
    dall'orario; il ricalcolo viene eseguito in background.

### Changed
  - Il codice 103RT (telelavoro ricercatori/tecnologi) non impedisce più il buono pasto: non
    giustifica tempo e il buono matura solo se le timbrature in telelavoro del giorno
    raggiungono la soglia prevista dall'orario di lavoro.

### Fixed
  - Cancellando l'ultima timbratura in telelavoro di un giorno viene rimosso anche il codice
    103RT inserito in automatico, e il giorno viene ricalcolato dopo la rimozione. Prima il
    codice restava nel cartellino senza timbrature.

## [2.39.1] - 2026-11-09
### Added
  - Nuova utility in Amministrazione > Utility per convertire i codici di telelavoro 103 nel
    codice 103BP (telelavoro con maturazione del buono pasto) dal 2 luglio 2026, per i dipendenti
    con orario normale o part time orizzontale di almeno 6 ore in tutti i giorni lavorativi. Una
    simulazione mostra prima i codici da convertire e quelli esclusi con il motivo (altri codici di
    assenza nel giorno, 103 inserito più volte, orario non orizzontale o sotto le 6 ore). La
    conversione gira in background, una per volta, con l'avanzamento mostrato nella pagina, e
    ricalcola la situazione dei dipendenti coinvolti. Il filtro per sede usa la sede attuale del
    dipendente.

### Fixed
  - Le pagine delle timbrature in telelavoro considerano giorni di telelavoro anche quelli con il
    codice 103BP e non più solo quelli con il 103.

## [2.39.0] - 2026-11-06
### Security
  - Aggiornate le librerie con vulnerabilità note: jsoup 1.23.2, postgresql 42.2.29,
    commons-compress 1.28.0, xercesImpl 2.12.2, tika 1.28.5, jjwt 0.11.5, poi 3.16.
  - Sostituite le librerie incluse in play 1.5.3 con versioni aggiornate: log4j 1.2.17 con
    reload4j 1.2.27, commons-fileupload 1.6.0, xstream 1.4.21, snakeyaml 1.33, dom4j 2.1.4,
    commons-io 2.20.0 e commons-codec 1.19.0. Le vecchie versioni e il driver mysql non usato
    sono rimossi dall'immagine docker.
    
### Fixed
  - Le richieste di permesso personale (gruppo 661) che contengono giorni non inseribili, ad
    esempio oltre il limite annuale di 18 ore, non possono più essere inviate. Prima la richiesta
    veniva salvata e approvata per l'intero periodo, ma all'approvazione venivano inseriti solo i
    giorni entro il limite. Il controllo è ripetuto anche al salvataggio della richiesta.
  - Dopo un login fallito la password non viene più salvata nel cookie del flash.
  - Password, token, secret e parametri del callback OAuth sono oscurati nei log delle richieste
    lente.
  - I token OAuth di Attestati (access token e refresh token) non vengono più scritti nei log.
  - I login LDAP e Shibboleth non accettano più redirect verso altri siti tramite il parametro
    return.
  - Il recupero password non rivela più se un indirizzo email è registrato: risposta, errori e
    tempi non dipendono dall'indirizzo, perché la mail è preparata e inviata in un job.
  - Non è più possibile inserire una richiesta di straordinario per un mese con l'attestato già
    validato. Il blocco non veniva mai applicato e il controllo poteva usare un dato vecchio
    fino a 20 minuti: ora legge da Attestati solo il flag di validazione.
    
### Changed
  - Nel docker-compose.yml di esempio la porta 9000 è pubblicata solo su 127.0.0.1: resta
    raggiungibile dal reverse proxy installato sullo stesso server ma non dalla rete. Chi si
    collega direttamente alla 9000 da un'altra macchina deve passare dal proxy o da un tunnel ssh.
  - L'application.secret è obbligatorio in produzione: l'applicazione non si avvia se non è
    impostato, se è più corto di 32 caratteri o se è uno dei valori pubblicati nel repository.
    Nel docker l'avvio si interrompe se manca APPLICATION_SECRET, invece di usare in silenzio il
    secret di application.conf, che è pubblico e permetteva a chiunque di firmare un cookie di
    sessione valido per qualunque utente. Il secret di application.conf è sostituito da un valore
    solo per sviluppo e test. Chi non aveva impostato APPLICATION_SECRET deve impostarlo prima
    dell'aggiornamento (le sessioni aperte andranno rifatte); chi lo aveva impostato non deve fare
    nulla.
  - Le metriche su /metrics/prometheus richiedono un token, da impostare con metrics.token
    (METRICS_TOKEN nel docker) e inviare nell'header Authorization: Bearer. Senza token
    configurato rispondono 403: chi le raccoglie con Prometheus deve aggiornare la configurazione.
  - Gli endpoint REST sullo stato di validazione degli attestati (per sede e per persona) leggono
    da Attestati solo il flag di validazione, senza ricalcolare la situazione mensile né
    aggiornare le certificazioni salvate in ePAS. L'endpoint per sede usa un'unica chiamata
    ad Attestati (/api/ext/dipendenti/statoValida) con il codice della sede richiesta, invece di
    una per dipendente. Se Attestati non è raggiungibile, non risponde correttamente o
    restituisce una risposta in un formato diverso dal previsto, entrambi gli endpoint rispondono
    503 invece di 500 o di considerare le persone non validate.
  - Il codice 58 (aspettativa per funzione pubblica non retribuita) riduce ferie e permessi
    come gli altri codici del gruppo RIDUCE_FERIE_CNR.
  - La descrizione del gruppo G_39LA diventa "Lavoro Agile per dipendenti fragili" e la scheda
    "Assistenza parenti immunodepressi" della form di inserimento assenze diventa "Lavoro agile
    per dipendenti fragili".
  - Il codice 39LA non è più inseribile dal gruppo Altri codici, ma solo dal gruppo G_39LA.
  - Nella scheda "Lavoro agile per dipendenti fragili" il codice 39LABP è proposto prima del 39LA.
### Added
  - Documentazione della configurazione del reverse proxy (docs/sysadmin/reverseProxy.rst):
    porta 9000 non esposta, X_FORWARDED_SUPPORT e PROTOCOL, esempi per Apache con una sola
    istanza e con bilanciamento, nginx e Traefik, verifica della configurazione.
  - Riattivato il codice 103BP "Telelavoro con maturazione buono pasto", valido dal 1° luglio
    2026 come da nota del DG sul buono pasto in telelavoro domiciliare. Il codice è nel gruppo
    Telelavoro accanto al 103, è inviato ad Attestati come 103 e fa maturare il buono pasto.
    Come per LAGILEBP, se lo inseriscono da soli i dipendenti abilitati al telelavoro e lo
    inseriscono gli amministratori del personale; nella form è proposto per primo.
  - Nella modifica del contratto è possibile impostare i giorni di riposo compensativo già
    effettuati alla data di inizializzazione (sourceRecoveryDayUsed), insieme alla data di
    inizializzazione dei riposi compensativi. Entrambi i campi sono modificabili da chi ha il
    permesso di modifica del contratto (amministratori, sviluppatori e gestori dell'anagrafica).

## [2.38.0] - 2026-10-28
### Fixed
  - Rafforzati i controlli sui permessi in alcune azioni e nelle approvazioni dei flussi.
  - Rafforzati i controlli sui permessi nell'inserimento delle assenze, negli allegati, nelle ore
    di formazione, nelle timbrature in telelavoro e nell'esportazione della situazione personale.
  - Il testo inserito dagli utenti nei popover è mostrato come testo.

## [2.37.3] - 2026-10-19
### Added
  - Aggiunta la verifica del token anti-CSRF sulle richieste che modificano dati, attivabile
    con il parametro csrf.mode (CSRF_MODE nel docker): off (default), report, enforce.

## [2.37.2] - 2026-10-19
### Added
  - Smoke test dell'immagine docker (.github/scripts/docker-smoke-test.sh) eseguito dai workflow
    di pubblicazione prima del push, con l'elenco dei pacchetti di sistema cambiati rispetto
    all'immagine precedente.  
  - Aggiunto il parametro di configurazione personale periodico per il limite mensile di giorni
    di lavoro agile (codici LAGILE e LAGILEBP), che sostituisce il limite standard di 10 giorni
    al mese. Per i dipendenti con part time verticale non può superare la soglia inferiore alla
    metà dei giorni lavorativi del mese. Il parametro è modificabile solo da amministratori e
    gestori dell'anagrafica.

### Changed
  - Aggiornata l'immagine docker di base a play 1.5.3 con eclipse-temurin 11 su Ubuntu 24.04
    (criluc/play1:1.5.3-temurin-11-patched), che riceve gli aggiornamenti di sicurezza del
    sistema operativo.
  - Nella build dell'immagine docker vengono aggiornati i pacchetti di sistema e rimossi la cache
    ivy e i moduli di play non usati (testrunner, docviewer, grizzly, crud): l'immagine passa da
    circa 1,6 GB a 1,04 GB.
  - I parametri di configurazione periodici della persona possono avere più periodi di
    validità con valori diversi.
  - Nei parametri di configurazione della persona sono mostrati tutti i periodi (passati, attuale
    e futuri) del limite mensile di lavoro agile.

### Fixed
  - Corretto il backup del database dal container docker quando è impostata DB_PASS: pg_dump
    riceveva utente e password come nome utente e il backup non veniva creato.
  - I periodi di associazione di una persona ad un'attività di turno non possono più
    sovrapporsi: il controllo è fatto in inserimento, modifica e terminazione. L'evoluzione
    elimina i periodi contenuti in altri e accorcia quelli sovrapposti al successivo.
  - Una persona con più periodi consecutivi su un'attività nello stesso mese non è più duplicata
    nel calendario dei turni.
  - Impedita la modifica tramite i parametri della richiesta della persona e dell'attività di
    un'associazione tra persona e attività di turno.
  - Corretta la visualizzazione del riepilogo delle ore di turno nel calendario nel caso di
    competenze di turno notturno/festivo abilitate senza data di fine.
  - Corretto il valore di default restituito per i parametri di configurazione letti fuori dal
    periodo del proprietario, che causava un errore nel calcolo del lavoro agile nel mese di
    attivazione delle persone attivate a metà mese.
  - Impedita la modifica tramite i parametri della richiesta della persona e del parametro di una
    configurazione personale.


## [2.36.0] - 2026-10-13
### Changed
  - Modificato l'ordinamento dei codici nel caso di inserimento di lavoro agile
### Fixed
  - Corretto il salvataggio delle richieste dei flussi informativi.
  - Corretto il salvataggio delle richieste di assenza e di competenza.


## [2.35.0] - 2026-10-09
### Fixed
  - Migliorata la validazione dei token utilizzati per l'autenticazione OAuth.

### Removed
  - Rimosso controller, manager e view relative alla importazione dei dati su epas da altre istanze.
  - Rimossa voce di menu nelle utilities.

## [2.34.2] - 2026-10-08
### Fixed
  - Ripristinata la timbratura web per le installazioni con XForwardedSupport=all (default) e più
    indirizzi nell'header X-Forwarded-For: per compatibilità sono accettati anche gli altri
    indirizzi della catena, segnalandolo nel log. Impostare in XForwardedSupport
    (X_FORWARDED_SUPPORT nel docker) gli ip dei reverse proxy per usare solo l'ip attendibile.

## [2.34.1] - 2026-10-08
### Changed
  - Migliorata la determinazione dell'indirizzo ip del client quando ePAS è dietro uno o più
    reverse proxy (parametro XForwardedSupport, configurabile nel docker con X_FORWARDED_SUPPORT).
  
### Removed
  - Rimossi i vecchi endpoint di integrazione con sist-org (/overtimes/* e /absenceFromJson/*),
    non più utilizzati.
  - Rimossa ogni occorrenza del codice 37 e del suo gruppo.

## [2.34.0] - 2026-10-05
### Changed
  - Modificati i metodi authenticate della classe Security e getByUsernameAndPassword della classe UserDao
    per evitare che il passaggio di una password nulla generasse comunque un'autenticazione.
  - Modificati anche i metodi che permettono l'autenticazione via ldap con la stessa logica.

## [2.33.3] - 2026-09-09
### Added
  - Aggiunto controllo che permette di sapere quali sono le sedi che sono su epas ma che di fatto non lo
    stanno utilizzando.

### Changed
  - Ripristinati i codici LAGILE E 39LA nelle rispettive categorie  
  - Modificato dockerfile con workaround per risoluzione problemi sulla debian bullseye presa per creare
    l'immagine docker patchata del play

## [2.33.2] - 2026-08-24
### Added
  - Aggiunto controllo che limita la festività del 4 ottobre agli anni a partire dal 2026 in poi.
  
### Changed
  - Modificato l'algoritmo che assegna il buono pasto in presenza di codici come LAGILEBP E 39LABP:
    il buono viene assegnato se e solo se nel giorno in questione il workingTime previsto è di almeno 
    6 ore. Quindi sì nell'orario normale, sì nei part time orizzontali che abbiano almeno 6 ore giornaliere
    e sì nei part time verticali nei giorni in cui si fanno almeno 6 ore.

## [2.33.1] - 2026-07-17
### Added
  - Aggiunto codice 39LABP che consente la maturazione del buono pasto in lavoro agile per assistenza
    parenti immunodepressi.
    
### Changed
  - Cambiato il comportamento dell'attribuzione del buono pasto per il LAGILEBP e il 39LABP in presenza
    di un part time orizzontale

## [2.33.0] - 2026-07-16
### Added
  - Aggiunto controllo nell'algoritmo del calcolo del tempo a lavoro che limita il tempo lavorato in un giorno di 
    part time orizzontale alla quantità di orario di lavoro prevista per quel giorno. 
  - Aggiunta possibilità per l'amministratore del personale di modificare il tempo a lavoro del punto precedente
    come già avviene per i casi di orario di lavoro festivo o fuori apertura.
  - Aggiunto giorno festivo al 4 ottobre
  - Aggiunto parametro generale per decidere se impostare la disabilitazione del calcolo del residuo per i part time
    orizzontali in modo che siano le istallazioni a decidere come comportarsi
  - Aggiunto codice LAGILEBP che consente la maturazione del buono pasto e gestito a livello di istallazione

## [2.32.2] - 2026-06-19
### Changed
  - Modificato il periodo di fruizione per i vecchi gruppi 23O, 232O ecc... fino a 14 anni per evitare il rosso
    nel cartellino del dipendente che prende i 23, 232

## [2.32.1] - 2026-04-23
### Added
  - Aggiunto campo descrizione nel dto da inviare al componente che invia le timbrature e assenze al cineca.
  - Aggiunta evoluzione che rimuove gli external_id di tutti i codici di assenza tranne quelli relativi ai codici 
    di missione.

### Changed
  - Rimossi i codici 61, 93, 118 e COMANDO.

## [2.32.0] - 2026-04-14
### Added
  - Aggiunto metodo di copiatura massiva del personale da una sede ad un'altra con trasporto anche dei ruoli.
  
## [2.31.1] - 2026-03-31
### Added
  - Aggiunti i codici antartici di ferie e riposo compensativo

## [2.31.0] - 2026-03-19
### Added
  - Aggiunto codice NO_STAMP a uso interno e che decurta le ferie da utilizzare per i part time ciclici nei periodi
    in cui il dipendente non va a lavoro così da decurtargli correttamente le ferie.
  - Aggiunta la possibilità per gli amministratori in sola lettura di scaricare gli allegati.
  - Aggiunto metodo rest che ritorna la lista delle competenze assegnate in una sede in un anno. 
    Possibile specificare anche solo i tempi determinati.

## [2.30.2] - 2026-02-26
### Changed
  - Risolto il caso in cui un responsabile di gruppo sia un tecnico/amministrativo e non può approvare le richieste
    di lavoro straordinario da parte dei dipendenti del suo gruppo.

## [2.30.1] - 2026-02-20
### Added
  - Aggiunti i codici di congedo parentale per il quinto figlio.
  - Aggiunti i codici 632 e 633 che consentono l'utilizzo di 10 ore di permessi per visite secondo quanto stabilito
    dagli articoli 1 e 2 della legge 18 luglio 2025 n. 106
  - Aggiunti parametri di configurazione personale per l'abilitazione specifica dei singoli codici sul singolo 
    dipendente.
  - Aggiunto codice 184 perm. assis. IV parente aff. handicap 

## [2.30.0] - 2026-02-10

### Added
  - Aggiunto codice 184 perm. assis. IV parente aff. handicap 

### Changed
  - Aggiunte le etichette per le comunicazioni di ferie prorogate per i livelli I-III
  - Modificato il comportamento dei codici 62, 62A e 62D che decurtano le ferie
  - Modificata la prendibilità dei codici 23 e 25 fino a 14 anni come da circolare.

## [2.29.3] - 2025-12-29
### Changed
  - Rivisti controlli date per 31_2024 da richiedere a gennaio 2026.
  - Impedito inserimento richieste 31_2024 con 0 ferie 2024 disponibili.

## [2.29.2] - 2025-12-15
### Changed
  - Modificata vista per risolvere un bug nella richiesta di permesso personale e riposo compensativo.
  
## [2.29.1] - 2025-12-12
### Added
  - Aggiunto flusso per la richiesta dei giorni di 31_2024.

## [2.29.0] - 2025-12-05
### Added
  - Aggiunto codice 31_2024 per la gestione della proroga delle ferie del 2024 nel 2026.
  - Aggiunta voce sulle ore di straordinario residue sia nella tabella per il responsabile di gruppo dove vengono
    assegnate le ore del monte ore del dipendente, sia nella tabella per il responsabile di sede.
  - Aggiunto codice 62S40V per i part time verticali al 40%
  
## [2.28.1] - 2025-12-01
### Added
  - Aggiunto metodo in administration che permette di creare i riepiloghi per tutti i dipendenti attivi
  
### Changed
  - Risolto bug che non permetteva di visualizzare correttamente la lista degli aventi diritto al monte ore personale
    per la richiesta di straordinari.
  - Risolto bug che non permetteva la creazione di riepiloghi il primo giorno del mese

## [2.28.0] - 2025-11-21
### Added
  - Aggiunta crud per la modifica dei gruppi di codici competenza.
  - Aggiunta possibilità di specificare il codice di assenza da inserire nel flusso di richiesta ferie.
  
### Changed
  - Aggiunta respinta della richiesta di straordinario da parte del responsabile di sede.
  - Limitate le possibili pause pranzo durante l'eventuale fascia oraria obbligatoria a max 30 l'orario minimo
    previsto per la pausa pranzo nel giorno.
  - Modificato l'algoritmo di approvazione delle ore di straordinario: nel caso esista già una quantità di ore di straordinario
    inserite manualmente per un certo anno/mese, l'approvazione le aggiorna

## [2.27.1] - 2025-11-10
### Added
  - Aggiunto il permesso per l'utente per vedere quando, nel mese, sono state maturate le ore per gli straordinari
  - Aggiunta la possibilità di fare approvazione simultanea delle ore di straordinario nel caso in cui l'approvatore sia 
    responsabile di gruppo e responsabile di sede e la configurazione preveda la doppia approvazione.

### Changed
  - Corretto il calcolo delle ore di straordinario disponibile nel gruppo nel caso in cui la configurazione della sede dica che
    deve essere presente la doppia approvazione.
  - Resa modificabile la motivazione alla base della richiesta di straordinario da parte dei soggetti approvatori.
  - Modificato PDF del calendario mensile reperibilità per non mostrare le persone non più assegnati al
    servizio di reperibilità nel mese selezionato.
  - Corretto calcolo orario minimo necessario per giorni di lavoro in sede in caso di timbrature con causale Permesso Breve
  - Corretto funzionamento del metodo che verifica la presenza di una richiesta di straordinario per un anno/mese in fase di
    sottomissione.

## [2.27.0] - 2025-10-16
### Added
  - Aggiunta differenziazione nel conteggio del residuo per straordinari tra personale turnista e non turnista.
  - Aggiunto parametro di sede visibile solo ai ruoli di sistema per abilitare la gestione delle informazioni per i flussi
    degli straordinari
  
### Changed
  - Rimossa la presenza del codice 24PROV dal gruppo di codici che decurtano le ferie. 
  - Inserita limitazione a 1 ora per i codici 18M e 19M.
  - Migliorato il controllo per le ore di turno in caso un dipendente abbia avuto in passato assegnato il turno festivo
    ma che nel mese di riferimento non ce l'abbia più.

## [2.26.0] - 2025-08-20
### Added
  - Aggiunto parametro forceInsert nel metodo rest /rest/absences/insertAbsence
  - Aggiunto il codice 62s75v alla lista di quelli che decurtano le ferie.
  - Aggiunto codice 243PROV che permette di inserire il codice di congedo parentale all'80% per il terzo figlio.


## [2.25.2] - 2025-07-09
### Added
  - Aggiunto il controllo di integrity in alcune risorse js importate via CDN

### Changed
  - Rimosso tutorial sul parametro per l'abilitazione del flusso per le richieste ferie dopo il 31/8.
  - Cambiato il meccanismo di controllo della presenza dei file allegati a un'assenza (nel tabellone
    timbrature)

## [2.25.1] - 2025-06-25
### Added
  - Aggiunta schermata di monitoraggio per verificare le casistiche di persone con lavoro agile e timbrature nella stessa giornata.
  - Aggiunto metodo che modifica la data di fine delle ferie anno passato per tutte le sedi.
  
### Changed
  - Rimossa classe che conteneva il job per il controllo delle ore settimanali lavorate.
  - Permessa l'aggiunta delle note nell'inserimento via REST di un'assenza e anche come metodo
    separato per le assenze già esistenti.
  - Rimossa l'intera gestione delle richieste ferie anno passato dopo deadline.
  - Cambiato il comportamento del codice a ore e minuti per assemblea nella maturazione del buono pasto.


## [2.25.0] - 2025-06-09
### Added
  - Aggiunta gestione piani ferie dei dipendenti via REST

### Changed
  - Limitato il nome delle schede Excel nell'esportazione periodica in Excel
  - Aggiornamento delle librerie micrometer alla 1.15
  - Corretta procedura per cessione giorni di reperibilità senza cambio giorni
  
## [2.24.2] - 2025-05-30
### Added
  - Aggiunto job schedulato a cadenza settimanale (il lunedì) che controlla quanti dipendenti, nella settimana appena conclusa, hanno
    superato il limite di 48 ore di lavoro settimanale previsto dalla circolare 12/2004. Per quei dipendenti viene inviata una mail
    al responsabile della sede e all'amministratore del personale della sede di afferenza del dipendente.
  - Aggiunti codici interni 212P e 213P che consentono di inviare ad Attestati il codice 21P per congedo parentale per il padre per il 
    secondo e terzo figlio così da evitare il limite di 10 giorni previsto per il codice 21P del primo figlio.
  - Aggiunto storico delle modifiche sul buono pasto nel giorno.

### Changed
  - Modificata la visibilità dei parametri relativi al mese di fruizione dei residui per i livelli 4-8 e al numero di riposi compensativi
    prendibili in un anno per i livelli 4-8: ora non possono più essere modificati.
  - Modificato il comportamento nei festivi dei codici 24PROV, 242PROV e 39
  - Modificato l'algoritmo che assegna il buono pasto durante le missioni orarie: eliminata la clausola che limitava ai soli livelli 1-3
    di vedersi non assegnato il buono pasto se la missione oraria supera le 4 ore.
  - Risolto il problema della visualizzazione e conteggio dei nuovi piani ferie 25+4 e 27+4

## [2.24.1] - 2025-04-24
### Added
  - Gestiti timezone diversi da Europe/Rome nella creazione delle missioni via REST.
  - Aggiunto il campo ContractType nel Contract che specifica se un dipendente è strutturato, interinale o non strutturato.
  - Aggiunto controllo in fase di modifica della configurazione di una persona che sospende l'operazione se la data di attivazione del
    dipendente e la data di inizio del parametro di configurazione sono diverse.
  
### Changed
  - Modificata interfaccia per specificare quale debba essere la discriminante se far finire un dipendente nella lista del personale che
    va su Attestati. Modificato il comportamento del setter del ContractType garantendo la contestuale modifica del campo "onCertificate"
    che determina la presenza o meno su attestati di quel contratto.
  - Modificato il comportamento del codice 7XR portandolo a ore e minuti come i 7M e 7DM
  - Rimosso codice 65 e modificato comportamento del codice 61.

### Changed
  - Modificata la documentazione aggiornandola alle novità rilasciate nel tempo

## [2.24.0] - 2025-03-10
### Added
  - Aggiunto parametro di configurazione CLEAN_ABSENCE_TYPES_CONFIGURATIONS nel docker-compose.yml per
    disattivare la cancellazione delle configurazioni delle assenze non presenti nel codice sorgente.
  - Aggiunto parametro di configurazione REPORT_ALWAYS_TO_PERSONNEL_ADMINS per inviare le segnalazioni 
    via email sempre agli amministratori del personale (anche quelle dei responsabili di sede e amministratori tecnici).
  - Aggiunti piani ferie 9+1, 25+4, 27+4
  - Abilitate in visualizzazione tutte le funzionalità del menu "amministrazione" per i responsabili di sede

### Changed
  - Modificato il binder per l'integrazione del componente missioni con epas. Consentito di specificare un nuovo nome per il campo
    delle missioni nel comune di residenza. 
  - Modificato algoritmo che calcola i buoni pasto maturati da inviare ad attestati.
  - Rimossa riduzione percentuale al DefaultTakable del gruppo relativo ai codici per 104 a ore e minuti per il primo parente disabile.
  - Modificato il codice orario che deve essere ritornato per il completamento dell'intera giornata del codice 252AM.
  - Nel Pdf mensile delle reperibilità mostrare come direttore tutte le persone con ruolo responsabile di sede

## [2.23.2] - 2025-02-26
### Added
  - Aggiunto algoritmo che controlla le ore di straordinario festivo per assegnare le giuste quantità nell'interfaccia di inserimento
    da parte dell'amministratore del personale
    
### Changed
  - Risolto problema nella vista del returnedMealTicket
  - Modificata la fruibilità dei codici per legge 104: ora i codici giornalieri sono separati da quelli orari che hanno una limitazione in minuti
    e che non supera le 18 ore mensili. A discrezione dell'amministratore usare gli uni o gli altri.

## [2.23.1] - 2025-02-18
### Added
  - Aggiunto nuovo parametro generale che permette di inviare il report giornaliero sui problemi sui giorni che già viene inviato 
    agli amministratori del personale anche ai responsabili di sede.
  - Aggiunto codice 125 per malattia quinto figlio.

### Changed
  - Modificato l'algoritmo che invia il report giornaliero sui problemi sui giorni consentendo di considerare anche di inviarlo 
    ai responsabili di sede nel caso nella loro sede sia stato messo a SI il parametro descritto nella sezione precedente.
  - Modificato il limite di prendibilità del codice 24 a 60 giorni.

## [2.23.0] - 2025-02-07
### Added
  - Introdotta funzionalità per svuoltare la cache del Token OAuth
  - Aggiunta possibilità di doppia approvazione del flusso di richiesta straordinari da parte del responsabile
    di gruppo e del responsabile di sede.
    
### Changed
  - Cambiati defaut scadenza cache token OAuth
  - Corretto salvataggio ExternalId dei gruppi

## [2.22.3] - 2025-02-04
### Added
  - Aggiunta possibilità per l'amministratore tecnico di una sede di modificare l'externalId di una relazione
    persona-gruppo.
  - Aggiunta generazione parametri di configurazione della persona al metodo REST di creazione della persona

### Changed
  - Rimosso il link al nuovo attestati da ogni parte sulla pagina di invio dati ad attestati.

## [2.22.2] - 2025-01-30
### Added
  - Aggiunto parametro di configurazione personale che consente di bypassare il limite delle 200 ore annue di straordinario.
  - Aggiunti codici 25S e 252S relativi ai congedi parentali per primo e secondo figlio per genitore unico.

### Changed
  - Modificato l'algoritmo che assegna le ore di straordinario in funzione del parametro di cui alla sezione Added.
  - Modificati i limiti per i congedi parentali al 30%

## [2.22.1] - 2025-01-23
### Added
  - Aggiunto parametro di configurazione generale per determinare se sia possibile modificare la quantità oraria per la
    maturazione dei buoni pasto durante la creazione degli orari di lavoro
  - Aggiunti i nuovi codici per le ferie e i riposi compensativi per missione in antartide.
    
### Changed
  - Modificato l'algoritmo che crea gli orari di lavoro in funzione del nuovo parametro generale creato.
  - Nel metodo che aggiorna gli orari di lavoro, inserito controllo che disabilita gli orari riscontrati "non corretti" 
    relativamente alla maturazione del buono pasto

## [2.22.0] - 2025-01-20
### Changed
  - Modificato l'algoritmo che carica la lista dei gruppi di codici per i dipendenti
  - Modificato il novero dei permessi per un amministratore tecnico che ora può anche vedere le info generiche sulle persone 
    della lista persone
  

## [2.21.3] - 2025-01-02
### Changed
  - Modificata procedura per impostare la maturazione del buono pasto a 6 ore per gli orari di 7:12

## [2.21.2] - 2024-12-17
### Added
  - Aggiunta procedura per impostare la maturazione del buono pasto a 6 ore per gli orari di 7:12
  - Aggiunto codice di assenza 31_2023 per la fruzione delle ferie 2023 oltre il 31/12/2024
  - Aggiunti metodi per importare/esportare dati da un'istanza di epas ad un'altra

### Changed
  - Rimossa dicitura "assenza" sul tabellone delle timbrature e nelle modali di inserimento/modifica assenza
    oltre che nello storico del giorno. Rimossa anche da viste che riepilogano i codici.
  - Modificato l'algoritmo che calcola il buono pasto per le persone con presenza automatica: ora il buono viene
    assegnato solo se esiste abbastanza tempo a lavoro da timbrature rispetto all'orario di lavoro associato.
  - Rimosso contenuto delle celle della colonna tempo a lavoro per i giorni in cui il dipendente ha la presenza
    automatica abilitata
  - Evitate rimozioni delle associazioni con gruppi, tab, takable, delle tipologie di assenze impostate
    come da non aggiornare

## [2.21.1] - 2024-12-09
### Added
  - Possibilità di configurare il db.pool e il play.pool all'avvio del container docker

## [2.21.0] - 2024-12-05
### Changed
  - Accorparti e resi più efficienti i controlli di sicurezza sul tabellone delle timbrature
  - Semplificati i controlli di sicurezza sulle voci del menu flussi di lavoro
  - Rimossi i pulsanti di approva e rifiuta dai flussi informativi terminati
  - Corretto il permesso per visualizzare la voce di menu per i permessi genitorali
  - Corretta grafica voce di menu Presenza Giornaliera

## [2.20.4] - 2024-12-03
### Changed
  - Semplificati i controlli di sicurezza sulle timbrature modificabili dagli amministratori del personale

## [2.20.3] - 2024-11-22
### Added
   - Aggiunti metodi per l'esportazione dei dati di un'istanza
   
## [2.20.2] - 2024-11-18
### Added
   - Aggiunto codice 54TD - Aspettativa Legge Gelmini
   - Aggiunto flusso di richiesta straordinari
   
### Changed
   - Rimossa validazione dati della persona nell'inserimento di un nuovo badge
   - Aggiunta la possibilità di inserire un codice di assenza al momento scaduto ma non attivo
     alla data dell'assenza.
   - Modificata descrizione del codice 39LA
   - Modificate le form di inserimento e modifica assenza, togliendo la parola assenza dal titolo

## [2.20.1] - 2024-11-13
### Added
   - Inserito job per far scadere le richieste di uscite di servizio non approvate oltre i 3 mesi
   - Introdotto meccanismo per impostare come lette le notifiche non lette più vecchie di 3 mesi

## [2.20.0] - 2024-11-12
### Added
  - Aggiunto un parametro JAVA_OPTIONS per controllare i parametri passati in fase di avvio
    della JVM Java. Impostato di default il parametro -XX:MaxRAMPercentage=50 che assegna il
    50% della memoria disponibile al container docker.
  

### Changed
  - Corretta visualizzazione dei flussi di richiesta uscita di servizio da parte del responsabile
    di sede se è anche responsabile di gruppo

## [2.19.1] - 2024-10-30
### Added
  - Aggiunto codice 183 giornaliero e ore e minuti per terzo parente disabile
  - Aggiunto job che invia agli amministrativi i problemi sui giorni dei dipendenti della sede che
    gestiscono
    
### Changed
  - Il codice 98 è ora inseribile anche nei festivi
  - Corretto typo nella visualizzazione della pagina Categorie gruppi assenze


## [2.19.0] - 2024-10-15
### Added
  - Aggiunti i codici a completamento "H7" per i codici 24PROV e 242PROV in caso di fruizione oraria.
  - Aggiunto codice 105 per convenzione cnr-università che non matura buono pasto
  - Aggiunta procedura per modificare i codici 37 in codici 31 come da disposizione di UGRU per il 2024

### Changed
  - Rimosso vincolo obbligatorietà id missione nell'annullamento missione via REST 
  - Modificato il comportamento in caso di richiesta di approvazione telelavoro rifiutata
  - Rimossi codici non più usati (vac19, 103P, 111FR)

## [2.18.1] - 2024-09-05
### Added
  - Aggiunta possibilità per l'utente che si autoinserisce le assenze per congedo parentale di aggiungere anche l'allegato

### Changed
  - Aggiornata libreria Guava alla 33.3.0
  - Corretto il comportamento del codice 7M e 7DM che non devono maturare buono pasto qualsiasi quantità oraria venga
    inserita

## [2.18.0] - 2024-08-23
### Changed
  - Corretto il redirect dopo l'inserimento di assenze nel proprio cartellino da parte dell'amministratore del
    personale.
  - Modificata interfaccia di inserimento timbrature rimuovendo la causale del lavoro fuori sede da quelle
    inseribili da parte dell'amministratore del personale. Ora rimane la sola form di inserimento fuori sede.
  - Modificato il controllo della sede di appartenenza del dipendente di cui arriva l'ordine/annullamento/rimborso
    di missione per consentire l'integrazione con il nuovo sistema di missioni Cineca

## [2.17.2] - 2024-07-29
### Changed
  - Aggiunta all'evoluzione 215 l'impostazione della sequenza seq_working_time_types per evitare gli errori 
    nel passaggio dalla versione 2.15.0 a quelle successive in alcuni casi

## [2.17.1] - 2024-07-15
### Changed
  - Nel job all'avvio dell'applicazione evitato di chiudere l'ufficio se ne è presente uno solo anche se vuoto.
  - Scartato l'inserimento delle missioni con data di inizio o fine più lontana di 6 mesi.
  - Corretta evoluzione 217 che aggiornava l'orario Allattamento ma aveva problemi in caso di più orari Allattamento presenti

## [2.17.0] - 2024-07-09
### Added
  - Aggiunto orario di lavoro Allattamento che sostituisce il precedente: non si matura mai il buono pasto.

### Changed
  - Modificato il precedente orario Allattamento in 'Allattamento fino al 31-06-2024' e disabilitato. Questo orario 
    non è più da usarsi a causa dell'inserimento del nuovo orario Allattamento.

  - Corretta una vecchia evoluzione del db (la 69.sql) che inseriva i working_time_types senza
    usare la sequenza postgres corretta. Questo rompeva l'evoluzione 215.sql nel caso di nuova
    installazione a partire dalla versione 2.16.0 o di aggiornamento di una installazione esistente
    pre 2.16.0 senza inserimenti effettuati via web di nuovi working_time_types

## [2.16.1] - 2024-06-18
### Added
  - Aggiunto codice 24PROV che manda ad Attestati il codice 24 per recepire la direttiva di consentire l'utilizzo di 30 giorni di congedo 
    all'80%.

### Changed
  - Modificato il comportamento dei codici 62S...per distacchi sindacali part time: adesso non decurtano più le ferie

## [2.16.0] - 2024-05-24
### Changed
  - Modificato il nome dell'orario Maternità CNR in Allattamento per renderlo più generico e usabile in 
    tutte le installazioni di ePAS
  
## [2.15.2] - 2024-05-23
### Added
  - Aggiunto nuovo orario Maternità CNR da utilizzare come orario di lavoro maternità generico per tutti i dipendenti CNR. 

### Changed
  - Disabilitati gli orari Maternità e Maternità gemellare che erano incompleti o sbagliati

## [2.15.1] - 2024-04-23
### Added
  - Aggiunto campo externalId all'enumerato che modella gli absenceTypes e reso disponibile anche 
    nella form di modifica degli absence_types
  - Aggiunta possibilità per il responsabile di sede di verificare lo stato di avanzamento delle assenze
    soggette a limitazione temporale/quantitativa sui cartellini dei dipendenti delle sedi che gestisce
    
### Changed
  - Modificato il valore del campo isRealAbsence per le assenze che sono in realtà specifiche modalità
    di lavoro
  - Aggiornata la procedura di allineamento tra enumerato e absence_types
  - Modificato il valore del campo externalId per assenze per malattia (F) e rimosso dalle missioni orarie
    "H"

## [2.15.0] - 2024-04-04
### Added
  - Aggiunti ruoli di sistema Gestore assenze e Gestore anagrafica a quelli che possono chiamare
    il servizio REST con la lista delle sedi
  - Modificato il calcolo delle ore di turno del pomeriggio per chi utilizza la fascia oraria
    07-14/13.30-19: ora a chi fa il pomeriggio viene conteggiata una mezz'ora in meno

### Changed
  - Nel metodo REST /rest/v2/certifications/getMonthSituationByOffice valorizzate correttamente
    le competenze
  - Nel metodo REST /rest/v3/persondays/getMonthSituationByPerson per il personDay esportati i campi
    stampingsTime e decurtedMeal e per le assenze esportato isRealAbsence
  
## [2.14.1] - 2024-03-15
### Changed
  - Corretto metodo che preleva la lista delle persone attive che aveva un problema
    introdotto nella versione 2.14.0

## [2.14.0] - 2024-03-12
### Added
  - Aggiunto piano ferie 15+2
  - Aggiunto servizio REST per esportazione lista delle sedi
  - Aggiunto campo externalId ai tipi di assenza
  - Aggiunta limitazione di 3 giorni annuali al codice 662

### Changed
  - Corretta lista persone in Straordinario mensili gruppo, filtrando le persone non più affiliate
  - Cambiata la gestione dei codici 71D e seguenti con la stessa logica del 7M
  - Corretta possibilità di inserire più richieste di cambio reperibilità non ancora confermate nello stesso mese
  - Nell'esportazione via REST del riepilogo mensile dei dipendenti aggiunto nuovo campo externalId del tipo di assenza
  - Modificata durata cache del javascript per l'invio delle segnalazioni
  - Rimossi codici 402 e 413

## [2.13.0] - 2024-02-13
### Added
  - Aggiunta possibilità di inserire residenza ed id anagrafica esterna nella creazione di 
    una nuova persona.
  - Inserita in configurazione generale la possibilità di disabilitare l'inserimento del personale
    da parte dei responsabili del personale degli uffici

### Changed
  - Corretta possibilità di azzerare via REST la causale di una timbratura
  - Correzione trattamento OIL categories selected, riduzione logo predefinito CNR
  - Rimossi vecchi file in /public/images/old
  - Limitata la visualizzazione delle ferie residue negli anni futuri

## [2.12.2] - 2024-02-01
### Changed
  - Ripristinato vincolo degli 8 giorni al Lavoro Agile per il mese di febbraio.

## [2.12.1] - 2024-01-30
### Changed
  - Rimosso vincolo degli 8 giorni al Lavoro Agile per il mese di febbraio.
  - Rimossa redirect in caso di cancellazione di un orario di lavoro particolare che generava loop infinito
  - Resi opzionali parametri type e year nel ical dei turni

## [2.12.0] - 2024-01-15
### Added
  - Aggiunto calendario ICS con le assenze di un dipendente
  - Aggiunti codici di ferie e riposo compensativo per missione antartide
  - Aggiunti codici 62S25V e  62S75V
### Changed
  - Rimosso campo personId da calendari ICS per reperibilità e turni
  - Rivisto metodo approvazione ferie con rimozione doppio invio email al dipendente

## [2.11.0] - 2023-12-14
### Added
  - Aggiunto codice di assenza COMANDO
### Changed
  - Permesso l'inserimento delle missioni orarie nei festivi
  - Corretto invio email a responsabile di gruppo per richiesta ferie quando afferenza al gruppo
    è scaduta.
  - Modificata descrizione del codice 442
  - Modificata descrizione del codice 105BP

## [2.10.1] - 2023-11-17
### Changed
  - Nel init docker configurati i parametri relativi al keycloak anche se l'OAuth2 per 
    gli utenti è disabilitato

## [2.10.0] - 2023-11-17
### Added
  - Aggiunta possibilità di comunicazione tra ePAS ed Attestati (CNR) tramite token JWT
    rilascio dall'SSO del CNR.
  - Reso configurabile il timeout alle chiamate REST al servizio Attestati (CNR)

## [2.9.2] - 2023-11-14
### Added
  - Aggiunto il codice 31_2022 per la gestione delle assenze del 2022 nell'anno 2024

## [2.9.1] - 2023-11-07
### Added
  - Fornito permesso di ignorare il calcolo permesso breve ai responsabili del personale


## [2.9.0] - 2023-11-06
### Added
  - Gestione delle richieste di straordinario da parte del personale IV-VIII, con possibilità 
    di configurare richieste preventive e consuntive di straordinario ed approvazione da parte
    del responsabile di gruppo e/o di sede.
  - Aggiornata immagine docker con tag stable su ghcr.io per ogni nuova release
  
### Changed
  - Evitati di caricare tutti i contratti presenti nel sistema nella visualizzazione delle sedi senza personale
  - Permesso al ruolo "ADMIN" di effettuare le operazioni sulle assenze
  - Permesso al ruolo "RO_ADMIN" di scaricare gli allegati delle assenze


## [2.8.0] - 2023-09-15
### Added
 - Gestito invio segnalazioni anonime ad epas-helpdesk-service.
 - Aggiunto campo residenza all'anagrafica delle persone
 - Inserita possibilità di disattivare il calcolo automatico del permesso breve in un 
   giorno
 - Reso configurabile il numero di mesi nel passato per cui è possibile inserire assenze

### Changed
 - Mostrato un messaggio di avvertimento in caso di segnalazione non inviata correttamente
 - Corretta gestione caso JWT necessario ma non presente.
 - Inviata la sessione play al epas-helpdesk-service (se configurato)
 - Risolto bug nello scaricamento dell'allegato per richieste congedo parentale per il padre
 - Gestiti campi data di nascita e residenza nell'interfacce REST di gestione delle persone
 - Corretta gestione di missioni ricevute via REST con date sovrapposte


## [2.7.0] - 2023-08-10
### Added
 - Aggiunta la CRUD per la gestione delle qualifiche del personale
 - Inserita possibilità di configurare l'abilitazione di servizi REST esterni
   per epas-service e epas-helpdesk-service.
 - Aggiunto il piano di maturazione ferie per la tipologia 20+3
 - Possibilità di azzerare una competenza assegnata in mese nel caso si sia 
   superato il limite delle competenze assegnabili
 - Aggiunta funzionalità di rimozione delle quantità di reperibilità feriale e festiva tramite calendario

### Changed
 - Nei metodi rest /rest/v3/persondays/* valorizzato il campo justifiedTime anche per
   le assenze/presenze di tipo giornaliero (come i codici LAGILE, SMART, 32, etc)

## [2.6.8] - 2023-07-06
### Added
 - Aggiunto metodo REST per la configurazione delle decisioni sul buono pasto in un giorno
   specifico
 - Aggiunto codice 54B
 - Aggiunto controllo in fase di invio attestati che verifica la presenza o meno di allegato per i giorni con codice
   appartenente al gruppo dei congedi parentali e malattia figlio
 - Aggiunta gestione delle missioni nel comune di residenza

### Changed
 - corretta gestione di periodi ferie anno precedente non presenti nel metodo rest /rest/v3/vacations/byPersonAndYear
 - ignorata la gestione di turni con slot dispari nel caso di timetable esterna, così da non fornire errore in questo
   specifico caso errore nella gestione dei calendari
 - cambiata regola drools di approvazione delle richieste ferie che non funzionava in alcuni casi per i responsabili di gruppo
 - corretta visualizzazione Presenza giornaliera gruppo e Straordinari mensili gruppi che restituivano errore per gli utenti di servizio (senza persona associata)
 - cambiato comportamento nell'attribuzione dei giorni di reperibilità se i reperibili stanno su più calendari (sede centrale)
 - rimossi i codici 31_2020 e 31_2021 dalla scheda dei codici di ferie inseribili dall'amministratore del personale
 - corretta gestione permessi brevi per personale in turno

## [2.6.7] - 2023-06-05
### Added
 - Aggiunta la possibilità di inserire la zona di timbratura in fase di inserimento timbratura da interfaccia da parte
   dell'amministratore del personale.
 - Aggiunto controllo che impedisce la fruizione del turno in caso di turno con disparità tra slot e eccessiva disparità
   tra questi (2 mattine e 0 pomeriggi o viceversa).
   
### Changed
  - Modificata la creazione del gruppo per correggere bug in caso di externalId nullo
  - Dopo la login utilizzando LDAP effettuato il redirect alla configurazione http.path la quale
    può essere diversa da /
  - Sostituite nei template le stringe CNR con la variabile company.code
  - Sostituito l'utilizzo dell'attributo html popover con custom-popover per compatibilità 
    con nuova specifica html

## [2.6.6] - 2023-05-18
### Added
 - Aggiunto controllo per l'attribuzione del buono pasto nel caso dei dipendenti I-III livello
   che fanno missioni orarie superiori alle 4 ore: in quel caso il buono non deve essere    attribuito.  Negli altri casi sì.
 - Documentazione per clusterizzazione servizio. 
 
 
### Changed
 - Cambiata la modalità di fruizione dei permessi personali tramite flusso: rimosso codice selezionato
   in automatico da ePAS.
 - Cambiata la modellazione del codice LAGILE in "assegna giornata lavorativa"
 - Risolto errore in fase di redirect dopo l'assegnamento dei buoni elettronici sulle tessere
 - Rimosso l'invio della notifica delle information requests agli altri responsabili di gruppo quando una notifica
   deve arrivare ad uno specifico responsabile di gruppo

## [2.6.5] - 2023-04-06
### Added
 - Aggiunto controllo sui giorni di congedo matrimoniale massimi prendibili
 - Aggiunta gestione delle password sha512 per futura rimozione attuale algoritmo hash password
 - Aggiunta l'importazione dei codici di lavoro agile nell'importazione delle assenze

### Changed
 - Rimossa @As sulle entity, utilizzato per i binder NullStringBinder e LocalTimeBinder
 - Corretta creazione dei TimeSlot che utilizzavano la @As nell'entity
 - Corretto cambio di mese nelle richieste di cambio e reperibilità
 - Corretta creazione gruppi quando l'externalId è vuoto ed esiste già un gruppo con externalId
   vuoto per la relativa sede
 - Introdotto ordine alfabetico per cognome al risultato del metodo rest
   rest/v2/certifications/getmonthsituationbyoffice
 - Rimossi i parametri di configurazione che permettevano ai I-III livelli di auto inserirsi le ferie e
   i riposi compensativi. Condizionata la visibilità del parametro di auto inserimento delle timbrature
   per i I-III livelli al fatto che il valore di quel parametro sia "sì"
 - Aggiunto alert configurabile da generalSetting per informare il personale CNR che l'inserimento di una nuova
   persona può comportare rischi di malfunzionamenti e di contattare l'helpdesk CNR
 - Corretto bug nel calcolo dei periodi delle entità collegate al contratto in caso di modifica a date dei 
   contratti scaduti
 - Corretto bug nell'inserimento di tessere per i buoni pasto per dipendenti non facenti parte della sede
   di afferenza del meal ticket manager
 

## [2.6.4] - 2023-02-02
### Added
 - Aggiunto controllo su correttezza codice fiscale
 - Aggiunto campo absenceTypeId ai principali metodi REST che restituiscono informazioni
   sulle assenze.
 - Aggiunta possibilità di visualizzare le tipologie di assenza a partire dal code (oltre che l'id)
 - Aggiunta regola drools per permettere all'amministratore in sola lettura di esportare i timesheet
 - Aggiunto page break nel pdf per separare in nuova pagina i cartellini di tutti i dipendenti 
   nella stampa cartellino
 - Aggiunto controllo che verifica l'owner di una timbratura nella stampa cartellino nel caso di timbrature
   inserite dal sistema a cavallo della mezzanotte
 - Aggiunto controllo che limita a 10 giorni il lavoro agile nel caso di più di 22 giorni lavorativi in un mese
 
 

### Changed
 - Corretto controllo su univocità codice fiscale e eppn
 - Corretto metodo REST /rest/v2/certifications/getMonthSituationByOffice che non restituiva
   tutte le persone della sede
 - Sostituito il logo CNR nel pulsante per attivare autenticazione SSO
 - Corretto funzionamento respingimento richieste di assenza da parte dei responsabili
   di sede per i responsabili di gruppo.
 - Corretto funzionamento della visualizzazione delle tessere per i buoni elettronici e risolto bug
   di visualizzazione per amministratori associati a sedi ormai chiuse
 - Modificata la chiamata della schermata di inserimento buoni pasto usando il contratto al posto della persona

## [2.6.3] - 2023-01-12
### Added
 - Aggiunta modellazione per la gestione completa dei buoni pasto elettronici
 - Aggiunto nuovo codice 31_2021 per la gestione dei codici di ferie del 2021 nell'anno 2023
 - Aggiunto flusso informativo per la comunicazione delle date di congedo parentale per il padre
 - Aggiunta possibilità auto inserimento codici congedo parentale per il padre
 - Aggiunti codici per missione antartica per l'anno 2023
 
### Changed
 - Corretta gestione sincronizzazione personale afferente in una sede nel caso non
   sia presente l'id anagrafica esterno
 - Aggiornamento del logo del CNR
 - Modificato comportamento del codice 98CV che deve decurtare le ferie
 - Corretta richiesta cambio di reperibilità quando non si danno giorni in cambio
 - Modificate le schermate riepilogative dei flussi di congedo parentale conclusi
 - Corretta visualizzazione privacy policy
 - Migliorate le prestazioni del metodo /rest/v2/certifications/getmonthsituationbyoffice
 - Modificato il calcolo della quantità di ore da togliere per i 661G ai part time orizzontali
 - Rimosso codice 26BP

## [2.6.2] - 2022-11-17

### Added
 - Aggiunto metodo REST /rest/v3/personDays/serviceExitByPersonAndMonth
 - Aggiunto campo mealTicketsPreviousMonth e remainingMealTickets alla risposta del metodo
   REST /rest/v2/certifications/getMonthSituation
 - Modificato il modello per una più facile migrazione a Spring. Private tutti i campi del modello 
 - Aggiunta la possibilità di aggiungere motivazione, luogo e note alle timbrature per motivi di servizio

### Changed
 - Corretta associazione contratto precedente per i contratti continuativi

## [2.6.1] - 2022-10-13
### Added
 - Aggiunta la possibilità per i responsabili di gruppo di approvare le richieste di uscite per servizio
 
### Changed
 - Rivista la procedura di merge di contratto con spostamento delle assenze senza effettuare il re-inserimento
 - Cambiato il tipo a text nelle input per la modifica della matricola del personale
 - Aggiunta possibilità di specificare un URL per il recovery della password LDAP

## [2.6.0] - 2022-09-27
### Added
 - Aggiunta possibilità di servire l'applicazione non come root path (per esempio come
   https://mioentediricerca.it/epas).
 - Completata la gestione delle comunicazioni ferie/riposi compensativi per i livelli I-III
   nel caso il parametro generale sia configurato per non permettere approvazioni per i
   livelli I-III 
 - Aggiunti nuovi codici di assenza per congedo parentale per il padre.
 - Modificati i codici d congedo parentale al 30% secondo le linee guida dettate dalle modifiche al 
   regolamento del CNR.

## [2.5.5] - 2022-09-19
### Changed
 - Corretta la rimozione dai gruppi, servizi di reperibità e turno delle persone
   con contratto scaduto. 

## [2.5.4] - 2022-09-16
### Added
 - Aggiunta la possibilità di disabilitare la configurabilità delle approvazioni delle ferie
   e riposi compensati dei livelli I-III. Con l'apposita configurazione generale abilitata 
   i livelli I-III hanno dei flussi solo per comunicare le asssenze, senza autorizzazioni e 
   con le etichette dei flussi modificati da "richiesta" a "comunicazione"
 - Aggiunta la possibilità di disattivare e cancellare gli orari di lavoro predefiniti
   non utilizzati.
 - Aggiunta la possibilità di rinominare gli orari di lavoro predefiniti.
 - Inviata email al dipendente ed all'ufficio opportuno quando ci sono problemi
   nell'inserimento di una richiesta di missione o di rimborso
 - Aggiunto codice 35R ai codici che riducono le ferie
 
### Changed
 - Reso più robusto il cambio di menu in caso di giorno/mese/anno corrente mancante
 - Corretto orrdinamento delle datatable con data e ora in italiano
 - Aggiunti codici LAGILE e LAGILE in esportazione situazione mensile relativo a presenza a
   lavoro e in smart working
 - Corretta generazione form richiesta ferie quando richieste nel passato
 - Cambiato comportamento del codice 26 che non deve far maturare residuo orario
 - Aggiunto organigramma della sede di appartenenza del dipendente
 - Modificata la visualizzazione sui dati contrattuali del tipo di incongruenza sulle inizializzazioni
 - Aggiunto controllo per impedire la visualizzazione del flusso ferie anno passato dopo deadline se il 
   corrispondente parametro in configurazione è a NO
 - Aggiunto controllo che visualizza l'username nel caso un utente che ha ruoli su una sede sia un utente 
   orfano
 - Risolto bug che faceva visualizzare un'erronea lista di attività su cui il turnista aveva diritti 
   di visualizzazione
 - Corrette tabelle flussi competenze e assenze per init datatable e aggiornate le datatable alla 
   ultima versione 1.12.1.

## [2.5.3] - 2022-08-16
### Added
 - Aggiunta email di warning per assenze per missione non inserite a causa di assenze preesistenti
 - Aggiunta possibilità per il responsabile di sede di vedere i flussi di richiesta ferie anche
   di personale non del proprio istituto ma di cui si è responsabile di sede (utile per le Aree di Ricerca)
 - Aggiunte alcune label per gli screenreader per migliorare l'accessibilità
 - Aggiunta possibilità di vedere nel menù la gestione dei telework se questi sono abilitati per
   l'utente
 - Aggiunta possibilità di vedere il menu con i flussi di lavoro al personale che è responsabile di
   sede, anche sulle sedi diversa dalla propria di assegnazione

### Changed 
 - Corretto controllo dei buoni pasto inviati ad Attestati (funzionalità solo per CNR)
 - La cancellazione dei servizi di reperibilità adesso è possibile anche se il servizio
   ha associato delle persone ma non ha nessun giorno di reperibilità assegnato
 - Modificato il comportamento del codice 39LA per l'assegnazione del buono pasto (non lo assegna)
 - Rimosso codice 40LA dalla lista dei codici prendibili
 - Modificata lista dei flussi attivi evitando di mostrare quelli relativi alla propria sede se non
   si hanno gli opportuni permessi
 - Rimossa scritta SSO nella form di login tramite OAuth
 - Modificato messaggio di errore in caso di richiesta riposo compensativo senza ore sufficienti

## [2.5.2] - 2022-07-06

### Added
 - Aggiunta possibilità di vedere il menu con i flussi informativi al personale che è 
   amministratori del personale o responsabile di sede, anche sulle sedi diversa dalla propria
   di assegnazione
 - Aggiunto il campo markedByTelework nella response delle api REST rest/v3/stampings/create e 
   /rest/v3/stampings/show
 - Aggiunta possibilità di cedere un giorno di reperibilità
 - Aggiunto controllo sulla visibilità della presenza giornaliera dei dipendenti appartenenti ad un 
   gruppo da parte del responsabile di gruppo

### Changed
 - Corretto messaggio di errore in caso di attestato di fine mese non calcolato correttamente
 - Modificato il conteggio dei giorni di presenza in sede quando un dipendente è in telelavoro e 
   le sue timbrature finiscono anche sul proprio cartellino mensile.
 - Modificato il permesso da controllare da InformationRequests.teleworksToApprove a
   InformationRequests.revokeValidation per visualizzare la colonna per revocare le approvazioni di
   telework
 - Fix del recap del calendario delle reperibilità che non mostrava i reperibili che avevano iniziato
   la loro presenza nel servizio durante il mese

## [2.5.1] - 2022-04-29
### Added
 - Aggiunto controllo su API rest contracts/byPerson per fornire un messaggio di errore
   quando si tenta di leggere un contratto con previousContract non coerente
 - Aggiunto campo enumerato per la gestione del buono pasto sul modello di absenceType
   Risolve anche la problematica del 103RT che non deve permettere l'attribuzione del buono
   pasto per coloro i quali fanno telelavoro che finisce sul cartellino come orario di lavoro.

### Changed
 - Migliorato messaggio di errore in caso di inserimento via REST di buoni pasto già esistenti
 - Fix bug del permesso breve che non veniva eliminato quando si completava la giornata
 - Modificata procedura di allineamento dei codici di assenza con gli enumerati per risolvere 
   il problema CNR/INAF su alcuni codici.
 - Reinserito il codice 31_2020 per le esigenze INAF

## [2.5.0] - 2022-04-14
### Added
 - Aggiunta possiblità di trattare gli orari in telelavoro inseriti dai livelli I-III
   come timbrature da conteggiare nel monte orario del dipendente
 - Aggiunto controllo della presenza della configurazione dell'orario di lavoro nei giorni
   calcolati dal metodo REST /rest/v2/certifications/getMonthSituationByOffice
 - Inviata email al responsabile per richieste di cambio turno/reperibilità
 - Inviata notifica al collega in caso di revoca di una richiesta di cambio turno/reperibilità
 - Aggiunta verifica nella richiesta di ferie/permesso che il giorno ricada in un contratto
   del dipendente
 - Aggiunta documentazione su parametri di sede e del dipendente

### Changed
 - Condizionate alcune funzioni per l'admin legate ad "Attestati" del CNR
   alla presenza della configurazione specifica di attestati (la password di accesso)
 - Semplificata l'email inviata agli amministratori del personale per le segnalazioni dei 
   dipendenti: rimosse le info sulla sessione utente
 - Rimosso campo quarter da MealTicket perché non più usato.
 - Modificato il calcolo della quantità di giorni di lavoro agile che possono essere usati nel mese.

## [2.4.1] - 2022-04-06 
### Added
 - Aggiunta configurabilità campo del JWT da dove prelevare il campo eppn dell'utente
 - Aggiunti metodi REST per la visualizzazione e gestione dei buoni pasto

### Changed
 - Corretta attivazione pulsante inserimento richieste assenza nel passato quando
   compilato il campo note.
 - Corretta gestione null del campo externalId dei gruppi

## [2.4.0] - 2022-03-09
### Added
 - Aggiunto il supporto all'utenticazione tramite OAuth, test effettuati solo con keycloak.

### Changed
 - Corretta visualizzazione assenze annuali, codice VAC19 non era incolonnato correttamente.
 - Aggiornata la versione del fullcalendar alla 3.10.2 e della query-ui.
 - Inseriti title e aria-label in link per inserimento assenze e ferie in tabellone timbrature
 - Aggiornato tag f.edit per problema quando l'attributo label non è presente 
 - Aggiornate dipendenze jquery e bootstrap-datapicker
 - Rivisti metodi di aggiornamento automatico delle pagine con selezioni di date
   per migliorare l'accessibilità
 - Migliorati i tag per la generazione delle input in modo da aggiungere title e aria-label
   utili per l'accessibiità
 
## [2.3.0] - 2022-01-21
### Added
 - Aggiunta possibilità di lanciare i ricalcoli per personale di una sede.
 - Aggiunti campi externalId e updatedAt nell'esportazione via REST delle assenze
 - Aggiunto campo externalId a crud Gruppi.
 - Inviata notifica a responsabili per eliminazione richiesta di assenza
 - Aggiunto controllo abilitazione Shibboleth per autenticazione tramite SAML
 - Aggiunta interfaccia per la definizione di un orario di lavoro personalizzato per il dipendente
 - Aggiunto controllo nel calcolo del tempo a lavoro che verifica se esiste un orario di lavoro
   personalizzato che sovrascrive quello della sede.

### Changed
 - Rimossa possibilità di lanciare i ricalcoli per tutto il personale presente nel sistema.
 - Aggiornata libreria org.graylog2 -> gelfj per il supporto al GELF 1.1
 - Corretta sostituzione credenziali attestati nel init docker
 - Corretto controllo per visualizzazione richieste di ferie da parte dei responsabili di sede
 - Corretta validazione dell'orario nell'inserimento lavoro fuori sede
 - Corretta validazione tipologia in inserimento orario telelavoro

## [2.2.1] - 2021-12-03
### Added
 - Aggiunta modellazione del codice 31_2020 per la gestione delle ferie 2020 prorogate oltre il 31/12/2021
 - Aggiunti Endpoint REST per la consultazione delle tipologie di codici di assenza

### Changed
 - Corretta visualizzazione delle tab nella form di inserimento delle assenze da parte dell'amministratore del personale
   parametrando la visibilità sulla base del fatto che i codici di quella tab siano expired o meno
 - Le timbrature fuori orario di presenza obbligatoria effettuate nel festivo non generano più permessi brevi
 - Corretto metodo REST personDays/getDaySituationByOffice in caso di riepiloghi giornalieri non presenti

## [2.2.0] - 2021-11-23
### Added
 - Aggiunta parametrizzazione della visibilità della configurazione personale per l'autoinserimento dei codici covid19
 - Aggiunta configurazione per l'auto inserimento dei codici 39LA

### Changed
 - Corretto calcolo buoni pasto maturati quando non sono presenti ne timbrature ne presenze nel mese 
 - Corretta gestione dei parametri luogo e motivazione per il metodo REST /stampingsfromclient/create
 - Corretta gestione del parametro reasonType per il metodo REST /rest/v3/stampings/create e /rest/v3/stampings/update
 - Corretto controllo dei parametri nel metodo REST /rest/absences/deleteAbsencesInPeriod
 - Corrette date riportate nell'email per informare sulla richiesta di cambio reperibilità 
 
## [2.1.5] - 2021-11-09
### Added
 - Aggiunto plugin per ordinamento corretto date in datatable
 - Aggiunto codice 98CV per le giornate senza giustificazione in caso di mancata mostra del green pass
 - Aggiunti codici COV50 giornaliero e a ore e minuti per il congedo parentale al 50% in periodo covid
 - Aggiunto parametro di sede contenente l'informazione su quale sia il tipo di blocchetto di buono pasto utilizzato
 - Aggiunta visualizzazione uscite di servizio per gli amministratori del personale
 - Estrazione random di personale per controllo greenpass (feature specifica IIT)
 - Aggiunti metodi REST per la visualizzazione delle informazioni relative alle competenze
 - Aggiunto controllo di concorrenza su inserimento multiplo via REST della stessa missione
 - Controllo sul parametro personId nella controller.Stampings::insert
 - Messaggio di errore per utente autenticato con Shibboleth ma eppn non presente in ePAS

### Changed
 - Cambiato l'algoritmo che determina con quale tipologia di buoni pasto vengono coperti i buoni maturati nel mese
   prima dell'invio dei dati ad Attestati
 - Corretta la visualizzazione degli orari in telelavoro per gli amministratori del personale
 - Corretta data per inizio secondo anno ferie per i contratti continuativi
 - Portato a 700ms il tempo minimo per log su metodi lenti
 - Corretti riferimenti a istituto e direttore nell'esportazione dei PDF delle reperibilità
 - Condizionato controllo sui permessi di editing delle assenze per funzionare anche quando 
   non è presente un utente in sessione (per esempio nei job)
 - Corretta generazione parametri di configurazione alla creazione di un nuova persona
   tramite il job di sincronizzazione degli uffici
 - La rimozione via REST di una singola assenza adesso rimuove solo quella indicata e non tutte
   quelle con lo stesso tipo nello stesso giorno.

## [2.1.4] - 2021-08-11
### Changed
 - Corretta la query per mostrare le assenza da approvare dei responsabili di più sedi
 - Nel pdf con la lista delle timbrature fuori sede aggiunto l'orario della timbrature
 - Nella lista dei badge di una persona mostrata anche la sorgente timbratura associata al
   numero di badge
 - reso più blando il controllo sulle stringhe valide nei testi inseriti dagli utenti
 - introdotto piano ferie 20+3

## [2.1.3] - 2021-08-05
### Changed
- Rivisti filtri per mostrare flussi terminati a responsabili di più sedi
- Modificata query per flussi da approvare da parte dei responsabili di sede per mostrare
solo quelli della propria sede e non anche di sedi dove si hanno altri ruoli
- Corretti controlli per invio email in reperibilità con codice di riposo compensativo.
- Corretta query per prelevare flussi completati nel caso di presenze gestite da 
personale di un'altra sede
- Inserito parametro e controllo per tempo massimo nel passato per inserimento timbrature
- Corretta query per prelevare lista assenza da approvare in modo da non mostrare duplicati
- Nella disattivazione dei gruppi redirect verso la lista dei gruppi dell'ufficio corrente
- Aggiunta evoluzione per correggere impostazione begin_date dei person_configurations
del parametro TELEWORK_STAMPINGS.
- Aggiunto controllo che le timbrature per motivi di servizi siano modificabili ed
  eliminabili dal dipendente abilitato solo se inserite dal dipendente

## [2.1.2] - 2021-07-01
### Changed
- Modifica query per prelevare le assenze di una persona in un periodo perché la precedente
impattiva in alcuni casi molto negativamente sulle prestazioni del sistema.

## [2.1.1] - 2021-06-23
### Changed
- Ritorno alla versione play 1.5.3 per problemi di compatibilità con le fastergt e la 
play precompile.

## [2.1.0] - 2021-06-04
### Changed
- Utilizzo della versione play 1.6.0 ed aggiornamento dipendenze varie.
- L'endpoint REST /rest/v2/persons/list adesso ritorna solo la lista del personale attivo 
al momento della chiamata, inoltre adesso supporta il parametro *atDate* con cui è possibile
passare una data con cui verificare i contratti attivi a quella data. Inoltre è possibile
utilizzare il parametro *terse* per avere solo informazioni principali del personale.
### Added
- Aggiunta possiblità di cercare le persone per matricola nei metodi REST.
- Aggiunta la configurabilità della visibilità del menu Normativa e migliorata la gestione dei
permessi di questa parte

## [2.0.2] - 2021-04-09
### Fixed
- Corretta gestione campi non obbligatori id_ordine, anno, numero nell'endpoint per inserimento
missioni via REST - /rest/missions/amqpreceiver.
- Corretti controlli di validazione errati sui metodi rest/checkAbsence e rest/insertAbsence.
### Added
- Aggiunta la possibilità di usufruire di flussi informativi relativamente a temi come telelavoro,
uscite di servizio e malattia (comunicazioni al responsabile di sede o all'amministratore del personale
secondo le stesse modalità delle richieste di ferie e riposo compensativo).

## [2.0.1] - 2021-03-16
### Changed
- Modificato comportamento form di richiesta ferie, adesso sposta la data finale impostandola
uguale alla data iniziale se si mette una data iniziale successiva alla data finale
### Fixed
- Corretta drools per l'accesso all'endpoint REST /rest/absences/insertVacation
### Added
- Aggiunto link alla privacy policy (se abilitata) nel footer
- Aggiunta gestione e visualizzazione delle privacy policy con possibilità di
attivare/disattivare la sua visualizzazione
- Aggiunti metodi Rest per la visualizzazione dell'associazione tra contratto
e tipologia di orario di lavoro e aggiornamento del corrispondente externalId

## [2.0.0] - 2021-02-25
### Added
- Prima relaase pubblica open source
