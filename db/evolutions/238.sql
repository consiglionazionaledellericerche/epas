# --- !Ups

-- Smartworking (#742): la 237 attiva l'opzione enable_autoconfig_smartworking con un UPDATE, che
-- non ha effetto dove la configurazione generale non è mai stata salvata e la tabella è vuota.
-- In quelle installazioni il parametro SMARTWORKING delle persone era tornato attivo, ma senza
-- l'opzione né i dipendenti né gli amministratori possono inserire il codice SMART.
-- Dove il codice SMART esiste e non è scaduto e la tabella è vuota, si crea la configurazione
-- generale con l'opzione attiva. Gli altri valori sono quelli predefiniti dell'entità
-- GeneralSetting, cioè quelli usati finora in mancanza della riga: i default delle colonne non
-- sempre coincidono (es. only_meal_ticket e gli orari dei turni).

CREATE TEMPORARY TABLE general_setting_238 AS
SELECT NOT EXISTS (SELECT 1 FROM general_setting)
  AND EXISTS (SELECT 1 FROM absence_types
    WHERE code = 'SMART' AND (valid_to IS NULL OR valid_to >= CURRENT_DATE)) AS create_row;

INSERT INTO general_setting (sync_badges_enabled, sync_offices_enabled, sync_persons_enabled,
  created_at, updated_at, version, only_meal_ticket, start_daily_shift, end_daily_shift,
  start_nightly_shift, end_nightly_shift, handle_groups_by_institute, saturday_holiday_shift,
  rounding_shift_quantity, cookie_policy_enabled, cookie_policy_content, enable_illness_flow,
  enable_unique_daily_shift, regulations_enabled, max_days_in_past_for_rest_stampings,
  enable_daily_presence_for_manager, holiday_shift_in_night_too,
  enable_absence_top_level_authorization, warning_insert_person, epas_service_enabled,
  epas_service_url, epas_helpdesk_service_enabled, epas_helpdesk_service_url,
  max_months_in_past_for_absences, show_overtime_request, enable_sso_for_attestati,
  timeout_attestati, person_creation_enabled, enable_overtime_per_person,
  enable_overtime_request_in_advance, disable_meal_time_in_working_time_creation,
  disable_check_part_time_working_time, enable_autoconfig_smartworking)
SELECT false, false, false,
  NOW(), NOW(), 0, false, '6:00', '19:00',
  '19:00', '6:00', true, true,
  false, false, NULL, false,
  true, false, 90,
  true, false,
  true, true, false,
  'http://epas-service:8080/', false, 'http://epas-helpdesk-service:8080/',
  12, false, false,
  60, true, true,
  false, false,
  false, true
WHERE (SELECT create_row FROM general_setting_238);

INSERT INTO revinfo (revtstmp)
SELECT EXTRACT(EPOCH FROM NOW())::BIGINT*1000
WHERE (SELECT create_row FROM general_setting_238);

INSERT INTO general_setting_history (id, _revision, _revision_type, sync_badges_enabled,
  sync_offices_enabled, sync_persons_enabled, only_meal_ticket, start_daily_shift,
  end_daily_shift, start_nightly_shift, end_nightly_shift, handle_groups_by_institute,
  saturday_holiday_shift, rounding_shift_quantity, cookie_policy_enabled, cookie_policy_content,
  enable_illness_flow, enable_unique_daily_shift, regulations_enabled,
  max_days_in_past_for_rest_stampings, enable_daily_presence_for_manager,
  holiday_shift_in_night_too, enable_absence_top_level_authorization, warning_insert_person,
  epas_service_enabled, epas_service_url, epas_helpdesk_service_enabled,
  epas_helpdesk_service_url, max_months_in_past_for_absences, show_overtime_request,
  enable_sso_for_attestati, timeout_attestati, person_creation_enabled,
  enable_overtime_per_person, enable_overtime_request_in_advance,
  disable_meal_time_in_working_time_creation, disable_check_part_time_working_time,
  enable_autoconfig_smartworking)
SELECT gs.id, (SELECT MAX(rev) FROM revinfo), 0, gs.sync_badges_enabled,
  gs.sync_offices_enabled, gs.sync_persons_enabled, gs.only_meal_ticket, gs.start_daily_shift,
  gs.end_daily_shift, gs.start_nightly_shift, gs.end_nightly_shift, gs.handle_groups_by_institute,
  gs.saturday_holiday_shift, gs.rounding_shift_quantity, gs.cookie_policy_enabled,
  gs.cookie_policy_content, gs.enable_illness_flow, gs.enable_unique_daily_shift,
  gs.regulations_enabled, gs.max_days_in_past_for_rest_stampings,
  gs.enable_daily_presence_for_manager, gs.holiday_shift_in_night_too,
  gs.enable_absence_top_level_authorization, gs.warning_insert_person, gs.epas_service_enabled,
  gs.epas_service_url, gs.epas_helpdesk_service_enabled, gs.epas_helpdesk_service_url,
  gs.max_months_in_past_for_absences, gs.show_overtime_request, gs.enable_sso_for_attestati,
  gs.timeout_attestati, gs.person_creation_enabled, gs.enable_overtime_per_person,
  gs.enable_overtime_request_in_advance, gs.disable_meal_time_in_working_time_creation,
  gs.disable_check_part_time_working_time, gs.enable_autoconfig_smartworking
FROM general_setting gs
WHERE (SELECT create_row FROM general_setting_238);

DROP TABLE general_setting_238;

# --- !Downs

-- La configurazione generale creata resta: ha i valori usati in mancanza della riga, salvo
-- l'opzione dello smartworking, che la Downs della 237 elimina insieme alla colonna.

SELECT 1;
