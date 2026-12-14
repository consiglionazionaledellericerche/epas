# --- !Ups

-- Timbratura web: al massimo 3 indirizzi IP singoli per sede (#839).
-- Ogni lista viene normalizzata come la nuova validazione al salvataggio: si tolgono i resti di
-- HTML, si separano gli indirizzi su virgole e spazi o a capo, si scartano le voci che non
-- sono indirizzi IP singoli (sottoreti, caratteri jolly, indirizzi incompleti), si tolgono i
-- duplicati e si tengono i primi 3 nell'ordine in cui compaiono.
-- Gli spazi sono elencati uno per uno, gli stessi di CharMatcher.whitespace() usato dal
-- salvataggio, perché [:space:] dipende dalla collation del database.
-- Gli IPv4 sono verificati in modo stretto (niente zeri iniziali, come la validazione Java);
-- gli IPv6 con il tipo inet, escludendo sottoreti, zone e IPv4 incorporati incompleti o con
-- zeri iniziali.
-- Il valore precedente resta nello storico della configurazione.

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

CREATE TEMPORARY TABLE addresses_allowed_normalized AS
WITH tokens AS (
  SELECT c.id, t.token, t.pos
  FROM configurations c,
    regexp_split_to_table(
      regexp_replace(COALESCE(c.field_value, ''), '<[^>]*>|&#?[a-zA-Z0-9]+;;', ' ', 'g'),
      '[,\u0009-\u000d\u0020\u0085\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]+') WITH ORDINALITY AS t(token, pos)
  WHERE c.epas_param = 'ADDRESSES_ALLOWED'
), valid AS (
  SELECT id, token, MIN(pos) AS pos FROM tokens
  WHERE token ~ '^((25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])\.){3}(25[0-5]|2[0-4][0-9]|1[0-9][0-9]|[1-9]?[0-9])$'
    OR pg_temp.epas_is_ipv6(token)
  GROUP BY id, token
), ranked AS (
  SELECT id, token, pos, ROW_NUMBER() OVER (PARTITION BY id ORDER BY pos) AS n FROM valid
)
SELECT c.id,
  COALESCE((SELECT string_agg(r.token, E',\n' ORDER BY r.pos) FROM ranked r
    WHERE r.id = c.id AND r.n <= 3), '') AS field_value
FROM configurations c
WHERE c.epas_param = 'ADDRESSES_ALLOWED';

DELETE FROM addresses_allowed_normalized n USING configurations c
  WHERE c.id = n.id AND c.field_value IS NOT DISTINCT FROM n.field_value;

-- Se lo storico non riporta già il valore attuale (righe scritte senza audit), lo si registra
-- prima della modifica, così il valore precedente resta comunque consultabile.
INSERT INTO revinfo (revtstmp) VALUES (EXTRACT(EPOCH FROM NOW())::BIGINT*1000);

INSERT INTO configurations_history (id, _revision, _revision_type, office_id, epas_param,
    field_value, begin_date, end_date)
  SELECT c.id, (SELECT MAX(rev) FROM revinfo), 1, c.office_id, c.epas_param,
    c.field_value, c.begin_date, c.end_date
  FROM configurations c JOIN addresses_allowed_normalized n ON n.id = c.id
  WHERE c.field_value IS DISTINCT FROM (SELECT h.field_value FROM configurations_history h
    WHERE h.id = c.id ORDER BY h._revision DESC LIMIT 1);

INSERT INTO revinfo (revtstmp) VALUES (EXTRACT(EPOCH FROM NOW())::BIGINT*1000);

INSERT INTO configurations_history (id, _revision, _revision_type, office_id, epas_param,
    field_value, begin_date, end_date)
  SELECT c.id, (SELECT MAX(rev) FROM revinfo), 1, c.office_id, c.epas_param,
    n.field_value, c.begin_date, c.end_date
  FROM configurations c JOIN addresses_allowed_normalized n ON n.id = c.id;

UPDATE configurations c SET field_value = n.field_value
  FROM addresses_allowed_normalized n WHERE n.id = c.id;

DROP TABLE addresses_allowed_normalized;
DROP FUNCTION pg_temp.epas_is_ipv6(TEXT);

# --- !Downs

-- Le liste originali restano nello storico della configurazione: non è necessaria una down.
