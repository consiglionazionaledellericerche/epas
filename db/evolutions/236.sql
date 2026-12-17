# --- !Ups

-- Timbratura web: ripristino degli indirizzi IP tolti dall'evoluzione 232 (#839).
-- La 232 aveva tenuto i primi 3 indirizzi validi di ogni sede. Il limite è stato tolto: il
-- parametro ora può essere modificato solo dagli amministratori di sistema.
-- Si ripristinano dallo storico tutti gli indirizzi validi del valore precedente, solo dove il
-- valore attuale è ancora quello scritto dalla 232, cioè:
-- - l'ultima voce dello storico è quella della revisione scritta dalla 232 e coincide con il
--   valore attuale (nessuna modifica dopo, nemmeno senza audit);
-- - il valore attuale è esattamente quello che la 232 ricava dalla voce precedente dello
--   storico (i primi 3 indirizzi validi);
-- - la voce precedente ha più indirizzi validi.
-- Le revisioni della 232 si riconoscono perché sono intorno al giorno della sua applicazione,
-- senza utente e con solo righe di ADDRESSES_ALLOWED: nessun'altra evoluzione scrive questo
-- parametro e i salvataggi dall'applicazione registrano l'utente. Così una lista ridotta a mano
-- ai primi 3 indirizzi prima della 232 non viene ripristinata. Si accettano tutte le revisioni
-- con queste caratteristiche, non solo l'ultima: un job che nello stesso periodo crea il
-- parametro mancante di una sede scrive una revisione simile, che però non ha una voce
-- precedente da ripristinare.
-- Le configurazioni modificate dopo la 232 non si toccano. Le voci che non sono indirizzi IP
-- singoli (sottoreti, caratteri jolly, indirizzi incompleti) restano fuori, come nella 232: la
-- timbratura web confronta l'indirizzo del client per uguaglianza e non le ha mai usate.
-- La normalizzazione è la stessa della 232, senza il limite sul numero di indirizzi.

CREATE FUNCTION pg_temp.epas_is_ipv6(token TEXT) RETURNS BOOLEAN AS $$
BEGIN
  -- un IPv4 incorporato deve essere completo e senza zeri iniziali: inet completerebbe con
  -- zeri gli indirizzi incompleti, che la validazione Java rifiuta
  RETURN token ~ ':' AND token ~ '^[0-9a-fA-F:.]+$'
    AND (token !~ '\.' OR token ~ ':((25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])\.){3}(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])$')
    AND family(token::inet) = 6;;
EXCEPTION WHEN others THEN
  RETURN false;;
END
$$ LANGUAGE plpgsql;

-- Gli indirizzi validi distinti della lista, nell'ordine in cui compaiono, separati come li
-- salva l'applicazione; con max_addresses solo i primi max_addresses.
CREATE FUNCTION pg_temp.epas_ip_list(value TEXT, max_addresses INTEGER) RETURNS TEXT AS $$
  WITH tokens AS (
    SELECT t.token, t.pos
    FROM regexp_split_to_table(
      regexp_replace(COALESCE(value, ''), '<[^>]*>|&#?[a-zA-Z0-9]+;;', ' ', 'g'),
      '[,\u0009-\u000d \u0085   -     　]+') WITH ORDINALITY AS t(token, pos)
  ), valid AS (
    SELECT token, MIN(pos) AS pos FROM tokens
    WHERE token ~ '^((25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])\.){3}(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])$'
      OR pg_temp.epas_is_ipv6(token)
    GROUP BY token
  ), ranked AS (
    SELECT token, pos, ROW_NUMBER() OVER (ORDER BY pos) AS n FROM valid
  )
  SELECT COALESCE(string_agg(token, E',\n' ORDER BY pos), '') FROM ranked
  WHERE max_addresses IS NULL OR n <= max_addresses
$$ LANGUAGE sql;

CREATE TEMPORARY TABLE addresses_allowed_restored AS
WITH evolution_232 AS (
  SELECT r.rev
  FROM revinfo r
    JOIN play_evolutions e ON e.id = 232
  WHERE r.owner_id IS NULL
    AND to_timestamp(r.revtstmp / 1000.0) >= e.applied_at - INTERVAL '1 day'
    AND to_timestamp(r.revtstmp / 1000.0) < e.applied_at + INTERVAL '2 days'
    AND EXISTS (SELECT 1 FROM configurations_history h
      WHERE h._revision = r.rev AND h.epas_param = 'ADDRESSES_ALLOWED')
    AND NOT EXISTS (SELECT 1 FROM configurations_history h
      WHERE h._revision = r.rev AND h.epas_param IS DISTINCT FROM 'ADDRESSES_ALLOWED')
), last_history AS (
  SELECT DISTINCT ON (h.id) h.id, h._revision, h.field_value
  FROM configurations_history h
  WHERE h.epas_param = 'ADDRESSES_ALLOWED'
  ORDER BY h.id, h._revision DESC
), previous_history AS (
  SELECT DISTINCT ON (h.id) h.id, h.field_value
  FROM configurations_history h JOIN last_history l ON l.id = h.id
  WHERE h._revision < l._revision
  ORDER BY h.id, h._revision DESC
), candidates AS (
  SELECT c.id, c.field_value AS current_value,
    pg_temp.epas_ip_list(p.field_value, 3) AS truncated_value,
    pg_temp.epas_ip_list(p.field_value, NULL) AS restored_value
  FROM configurations c
    JOIN last_history l ON l.id = c.id
    JOIN previous_history p ON p.id = c.id
  WHERE c.epas_param = 'ADDRESSES_ALLOWED'
    AND l._revision IN (SELECT rev FROM evolution_232)
    AND l.field_value IS NOT DISTINCT FROM c.field_value
)
SELECT id, restored_value AS field_value FROM candidates
WHERE current_value = truncated_value AND restored_value <> current_value;

INSERT INTO revinfo (revtstmp) VALUES (EXTRACT(EPOCH FROM NOW())::BIGINT*1000);

INSERT INTO configurations_history (id, _revision, _revision_type, office_id, epas_param,
    field_value, begin_date, end_date)
  SELECT c.id, (SELECT MAX(rev) FROM revinfo), 1, c.office_id, c.epas_param,
    r.field_value, c.begin_date, c.end_date
  FROM configurations c JOIN addresses_allowed_restored r ON r.id = c.id;

UPDATE configurations c SET field_value = r.field_value
  FROM addresses_allowed_restored r WHERE r.id = c.id;

DROP TABLE addresses_allowed_restored;
DROP FUNCTION pg_temp.epas_ip_list(TEXT, INTEGER);
DROP FUNCTION pg_temp.epas_is_ipv6(TEXT);

# --- !Downs

-- I valori ripristinati e quelli precedenti restano nello storico della configurazione: non è
-- necessaria una down.
