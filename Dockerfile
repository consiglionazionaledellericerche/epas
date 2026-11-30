FROM ghcr.io/criluc/play1:1.9.0-temurin-11-patched@sha256:d7c837e42de27fa1f4914855bcae6b5d8eb0bcb4a2e43e9c057e513a044accfb

ENV user=epas
ENV APP=ePas
ENV APP_HOME=/home/epas/epas

USER root

RUN apt-get update && \
    apt-get upgrade -y && \
    apt-get install -y --no-install-recommends postgresql-client cron && \
    apt-get clean && \
    rm -r /var/lib/apt/lists/* && \
    sed -e '/pam_loginuid.so/ s/^#*/#/' -i /etc/pam.d/cron && \
    useradd -m $user

ADD / ${APP_HOME}

WORKDIR ${APP_HOME}

RUN touch conf/dev.conf && \
    play clean && \
    play deps --sync --forProd && \
    play precompile && \
    # con --forProd le dipendenze sono copiate in lib/ e modules/: la cache ivy
    # non serve a runtime. I moduli di play non usati (testrunner serve solo per
    # play test) sono rimossi perche' includono librerie non aggiornate.
    rm -rf /root/.ivy2 && \
    (cd /opt/play/play-${PLAY_VERSION}/modules && rm -rf testrunner docviewer grizzly crud) && \
    # librerie di play sostituite da versioni aggiornate in lib/ (conf/dependencies.yml)
    # e librerie non usate a runtime: driver mysql, h2 (solo test e console /@db
    # in dev) e c3p0 (il pool di connessioni di play e' HikariCP, db.factory non e'
    # impostato). Per la cache di play c'e' ehcache-core 2.6.11 in lib/: la 2.10.9.2 di
    # play contiene versioni vulnerabili di jackson e jetty (gestione REST, non usata); la
    # cache di secondo livello di hibernate non e' usata e hibernate-ehcache e' rimosso.
    # lib-test (mockito, ant, ...) serve solo alla compilazione di play e non è nel
    # classpath dell'applicazione
    (cd /opt/play/play-${PLAY_VERSION}/framework/lib && \
      rm -f snakeyaml-2.4.jar commons-io-2.19.0.jar commons-codec-1.18.0.jar \
        postgresql-42.7.7.jar c3p0-0.10.2.jar c3p0-oracle-thin-extras-0.9.5.jar \
        mchange-commons-java-0.3.2.jar hibernate-c3p0-5.6.15.Final.jar \
        hibernate-ehcache-5.6.15.Final.jar ehcache-2.10.9.2.jar mysql-connector-j-9.3.0.jar \
        h2-1.4.200.jar bcprov-jdk18on-1.81.jar bcpkix-jdk18on-1.81.jar) && \
    rm -rf /opt/play/play-${PLAY_VERSION}/framework/lib-test && \
    # log4j del modulo pdf: l'API di log4j 1 e' in lib/ (log4j-1.2-api, sopra log4j2)
    rm -f modules/pdf-0.9/lib/log4j-1.2.16.jar && \
    mkdir attachments logs tools backups && \
    chown -R $user:$user ${APP_HOME}

VOLUME ["/home/epas/epas/logs", "/home/epas/epas/data/attachments", "/home/epas/epas/backups"]

ENTRYPOINT ["/home/epas/epas/docker_conf/init"]

CMD ["app:run"]
