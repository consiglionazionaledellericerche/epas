FROM ghcr.io/criluc/play1:1.5.3-temurin-11-patched-2@sha256:2ae02f3e5a9ca41bd28cacf43c3bca06aef400de0ea8af6c4ee2a38899e315ef

ENV user=epas
ENV APP=ePas
ENV APP_HOME=/home/epas/epas

USER root

# I layer sono ordinati per la cache delle build in CI (.github/workflows): prima ciò che
# cambia di rado. I workflow di pubblicazione costruiscono sempre senza cache.

RUN useradd -m $user

WORKDIR ${APP_HOME}

# Dipendenze di conf/dependencies.yml (e jar locali in jars/), in un layer che dipende
# solo da questi file: se non cambiano, la CI lo prende dalla cache invece di
# riscaricarle. play deps vuole un'applicazione, per questo l'application.conf vuoto,
# sostituito poi da quello vero. Con --forProd le dipendenze sono copiate in lib/ e
# modules/ (escluse dal contesto in .dockerignore, quindi ADD non le tocca): la cache
# ivy non serve a runtime. play deps esce con 0 anche se non riesce a scaricare qualche
# dipendenza: si cerca il messaggio nel log, perché un layer incompleto finirebbe in
# cache. Il chown è qui perché un chown in un layer successivo duplicherebbe lib/ e
# modules/ nell'immagine.
COPY conf/dependencies.yml conf/
COPY jars/ jars/
RUN set -e; \
    touch conf/application.conf; \
    play deps --sync --forProd > /tmp/deps.log 2>&1 || { cat /tmp/deps.log; exit 1; }; \
    cat /tmp/deps.log; \
    if grep -q "still missing" /tmp/deps.log; then exit 1; fi; \
    rm -rf /tmp/deps.log /root/.ivy2 conf/application.conf; \
    # log4j del modulo pdf: c'e' gia' reload4j in lib/
    rm -f modules/pdf-0.9/lib/log4j-1.2.16.jar; \
    chown -R $user:$user lib modules

# Pacchetti di sistema aggiornati. Cambiando APT_REFRESH il layer viene ricostruito
# anche se è in cache: la scansione Trivy in CI passa un valore sempre diverso, così
# analizza i pacchetti di oggi, come una build da zero.
ARG APT_REFRESH=
RUN apt-get update && \
    apt-get upgrade -y && \
    apt-get install -y --no-install-recommends postgresql-client cron && \
    apt-get clean && \
    rm -r /var/lib/apt/lists/* && \
    sed -e '/pam_loginuid.so/ s/^#*/#/' -i /etc/pam.d/cron

ADD / ${APP_HOME}

RUN touch conf/dev.conf && \
    play clean && \
    play precompile && \
    # I moduli di play non usati (testrunner serve solo per play test) sono rimossi
    # perche' includono librerie non aggiornate.
    (cd /opt/play/play-${PLAY_VERSION}/modules && rm -rf testrunner docviewer grizzly crud) && \
    # librerie di play sostituite da versioni aggiornate in lib/ (conf/dependencies.yml)
    # e librerie non usate a runtime: driver mysql, h2 (solo test e console /@db
    # in dev) e c3p0 (il pool di connessioni di play e' HikariCP, db.factory non e'
    # impostato). Di ehcache resta ehcache-core 2.6.11, sufficiente per la cache di play
    # (la cache di secondo livello di hibernate non e' usata, hibernate-ehcache e' rimosso):
    # la 2.10.6 contiene al suo interno versioni vulnerabili di jackson e jetty (per la
    # gestione REST, non usata). ivy non si può togliere perché play la usa all'avvio per
    # caricare i moduli: la 2.4.0 è sostituita dalla 2.5.2 in lib/. lib-test (mockito, ant,
    # ...) serve solo alla compilazione di play e non è nel classpath dell'applicazione
    (cd /opt/play/play-${PLAY_VERSION}/framework/lib && \
      rm -f log4j-1.2.17.jar commons-fileupload-1.3.2.jar xstream-1.4.9.jar snakeyaml-1.17.jar \
        dom4j-1.6.1.jar commons-io-2.5.jar commons-codec-1.10.jar postgresql-42.2.4.jar \
        commons-beanutils-1.9.2.jar commons-email-1.4.jar mail-1.4.7.jar gson-2.8.5.jar \
        c3p0-0.9.5.2.jar c3p0-oracle-thin-extras-0.9.5.jar mchange-commons-java-0.2.12.jar \
        hibernate-c3p0-5.4.1.Final.jar hibernate-ehcache-5.4.1.Final.jar \
        mysql-connector-java-5.1.46.jar h2-1.4.196.jar ehcache-2.10.6.jar ivy-2.4.0.jar) && \
    rm -rf /opt/play/play-${PLAY_VERSION}/framework/lib-test && \
    mkdir attachments logs tools backups && \
    # lib/ e modules/ sono già dell'utente (vedi sopra): qui solo i file creati dopo,
    # come i commands.pyc dei moduli scritti da play
    chown $user:$user . && \
    find . -mindepth 1 -maxdepth 1 ! -name lib ! -name modules -exec chown -R $user:$user {} + && \
    find lib modules ! -user $user -exec chown -h $user:$user {} +

VOLUME ["/home/epas/epas/logs", "/home/epas/epas/data/attachments", "/home/epas/epas/backups"]

ENTRYPOINT ["/home/epas/epas/docker_conf/init"]

CMD ["app:run"]
