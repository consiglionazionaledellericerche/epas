# --- !Ups

-- Il valore predefinito del parametro MEAL_TICKET_BLOCK_TYPE era "false", che non è un tipo
-- di blocchetto. L'evoluzione 198 aveva corretto i valori presenti allora, ma le sedi create
-- dopo hanno ricevuto di nuovo "false" (#771). Come nella 198 i valori diventano
-- "electronic", il tipo già usato per i buoni inviati ad Attestati (#775).
--
-- La modifica è registrata nello storico delle configurazioni con una nuova revisione (creata
-- solo se ci sono valori da correggere), per le righe effettivamente aggiornate.
WITH rev AS (
  INSERT INTO revinfo (revtstmp)
    SELECT EXTRACT(EPOCH FROM NOW())::BIGINT*1000
    WHERE EXISTS (SELECT 1 FROM configurations
      WHERE field_value = 'false' AND epas_param = 'MEAL_TICKET_BLOCK_TYPE')
  RETURNING rev
), updated AS (
  UPDATE configurations SET field_value = 'electronic'
    WHERE field_value = 'false' AND epas_param = 'MEAL_TICKET_BLOCK_TYPE'
    RETURNING id, office_id, epas_param, field_value, begin_date, end_date
)
INSERT INTO configurations_history
    (id, _revision, _revision_type, office_id, epas_param, field_value, begin_date, end_date)
  SELECT updated.id, rev.rev, 1, updated.office_id, updated.epas_param, updated.field_value,
      updated.begin_date, updated.end_date
    FROM updated, rev;

# --- !Downs

-- non è necessaria una down
