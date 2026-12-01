# --- !Ups

-- Il valore predefinito del parametro MEAL_TICKET_BLOCK_TYPE era "false", che non è un tipo
-- di blocchetto. L'evoluzione 198 aveva corretto i valori presenti allora, ma le sedi create
-- dopo hanno ricevuto di nuovo "false" e il riepilogo per Attestati delle loro persone
-- poteva fallire (#771).
UPDATE configurations SET field_value = 'electronic'
  WHERE field_value = 'false' AND epas_param = 'MEAL_TICKET_BLOCK_TYPE';

# --- !Downs

-- non è necessaria una down
