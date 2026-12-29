# --- !Ups

-- Un trasferimento con decorrenza futura è applicato (ruoli e notifiche) dal job notturno: il flag
-- permette di recuperare quelli saltati, senza riapplicare gli altri.
ALTER TABLE person_offices ADD COLUMN applied BOOLEAN NOT NULL DEFAULT false;
UPDATE person_offices SET applied = true WHERE begin_date <= CURRENT_DATE;

# --- !Downs

ALTER TABLE person_offices DROP COLUMN applied;
