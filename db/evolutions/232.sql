# --- !Ups

-- Il valore predefinito del parametro MEAL_TICKET_BLOCK_TYPE era "false", che non è un tipo
-- di blocchetto. L'evoluzione 198 aveva corretto i valori presenti allora, ma le sedi create
-- dopo hanno ricevuto di nuovo "false" e il riepilogo per Attestati delle loro persone
-- poteva fallire (#771). La modifica è registrata anche nello storico delle configurazioni.

INSERT INTO revinfo (revtstmp) VALUES (EXTRACT(EPOCH FROM NOW())::BIGINT*1000);

INSERT INTO configurations_history
    (id, _revision, _revision_type, office_id, epas_param, field_value, begin_date, end_date)
  SELECT id, (SELECT MAX(rev) FROM revinfo), 1, office_id, epas_param, 'electronic',
      begin_date, end_date
    FROM configurations
    WHERE field_value = 'false' AND epas_param = 'MEAL_TICKET_BLOCK_TYPE';

UPDATE configurations SET field_value = 'electronic'
  WHERE field_value = 'false' AND epas_param = 'MEAL_TICKET_BLOCK_TYPE';

# --- !Downs

-- non è necessaria una down
