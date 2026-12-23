# --- !Ups

-- Ripristino del parametro della persona SMARTWORKING (#742).
-- La 235 lo aveva disattivato per tutti ed eliminato l'opzione della configurazione generale
-- che ne abilitava la visualizzazione, considerando scaduto il codice SMART. Il codice è
-- scaduto solo in alcune installazioni (CNR, dal 01/11/2021): in altre (INAF) è ancora in uso.
-- Il ripristino si fa solo dove il codice SMART esiste e non è scaduto:
-- - l'opzione della configurazione generale torna attiva;
-- - il parametro torna attivo per le persone per cui l'aveva disattivato la 235, solo se il
--   valore attuale è ancora quello scritto dalla 235 (l'ultima voce dello storico è quella della
--   sua revisione e coincide con il valore attuale). La 235 cambiava solo i valori diversi da
--   'false', cioè quelli attivi: il valore da ripristinare è sempre 'true'.
-- Le revisioni della 235 si riconoscono perché sono intorno al giorno della sua applicazione,
-- senza utente e con solo righe di COVID_19 e SMARTWORKING: i salvataggi dall'applicazione
-- registrano l'utente e modificano un parametro alla volta.

ALTER TABLE general_setting ADD COLUMN enable_autoconfig_smartworking BOOLEAN DEFAULT FALSE;
ALTER TABLE general_setting_history ADD COLUMN enable_autoconfig_smartworking BOOLEAN DEFAULT FALSE;

CREATE TEMPORARY TABLE smartworking_installation AS
SELECT EXISTS (SELECT 1 FROM absence_types
  WHERE code = 'SMART' AND (valid_to IS NULL OR valid_to >= CURRENT_DATE)) AS enabled;

UPDATE general_setting SET enable_autoconfig_smartworking = TRUE
  WHERE (SELECT enabled FROM smartworking_installation);

CREATE TEMPORARY TABLE smartworking_restored AS
WITH evolution_235 AS (
  SELECT r.rev
  FROM revinfo r
    JOIN play_evolutions e ON e.id = 235
  WHERE r.owner_id IS NULL
    AND to_timestamp(r.revtstmp / 1000.0) >= e.applied_at - INTERVAL '1 day'
    AND to_timestamp(r.revtstmp / 1000.0) < e.applied_at + INTERVAL '2 days'
    AND EXISTS (SELECT 1 FROM person_configurations_history h
      WHERE h._revision = r.rev AND h.epas_param = 'SMARTWORKING')
    AND NOT EXISTS (SELECT 1 FROM person_configurations_history h
      WHERE h._revision = r.rev AND h.epas_param NOT IN ('COVID_19', 'SMARTWORKING'))
), last_history AS (
  SELECT DISTINCT ON (h.id) h.id, h._revision, h.field_value
  FROM person_configurations_history h
  WHERE h.epas_param = 'SMARTWORKING'
  ORDER BY h.id, h._revision DESC
)
SELECT pc.id
FROM person_configurations pc JOIN last_history l ON l.id = pc.id
WHERE pc.epas_param = 'SMARTWORKING'
  AND pc.field_value = 'false'
  AND l.field_value = 'false'
  AND l._revision IN (SELECT rev FROM evolution_235)
  AND (SELECT enabled FROM smartworking_installation);

INSERT INTO revinfo (revtstmp) VALUES (EXTRACT(EPOCH FROM NOW())::BIGINT*1000);

INSERT INTO person_configurations_history
  (id, _revision, _revision_type, person_id, epas_param, field_value, begin_date, end_date)
SELECT pc.id, (SELECT MAX(rev) FROM revinfo), 1, pc.person_id, pc.epas_param, 'true',
  pc.begin_date, pc.end_date
FROM person_configurations pc JOIN smartworking_restored t ON t.id = pc.id;

UPDATE person_configurations pc SET field_value = 'true'
FROM smartworking_restored t WHERE pc.id = t.id;

DROP TABLE smartworking_restored;
DROP TABLE smartworking_installation;

# --- !Downs

-- I valori ripristinati e quelli precedenti restano nello storico della configurazione della
-- persona: si elimina solo l'opzione della configurazione generale.

ALTER TABLE general_setting DROP COLUMN enable_autoconfig_smartworking;
ALTER TABLE general_setting_history DROP COLUMN enable_autoconfig_smartworking;
