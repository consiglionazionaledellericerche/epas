import fs from 'node:fs';
import path from 'node:path';

export const BASE_URL = process.env.E2E_BASE_URL ?? 'http://localhost:9000';

export const AUTH_DIR = path.join(__dirname, '..', '.auth');
/** Sessione dell'utente admin creato dal job di bootstrap. */
export const ADMIN_STATE = path.join(AUTH_DIR, 'admin.json');
/** Sessione del dipendente di prova creato da global-setup.ts. */
export const EMPLOYEE_STATE = path.join(AUTH_DIR, 'employee.json');
/** Sessione del dipendente di prova con il ruolo di amministratore del personale. */
export const PERSONNEL_ADMIN_STATE = path.join(AUTH_DIR, 'personnel-admin.json');
/** Dati preparati da global-setup.ts: id della sede e delle persone di prova. */
export const EMPLOYEE_DATA = path.join(AUTH_DIR, 'employee-data.json');

/**
 * Fuso orario di ePAS: Europe/Rome nello stack dei test (TZ in stack.sh, come nel
 * docker-compose.yml), da indicare con E2E_TIME_ZONE per un ePAS in un altro fuso.
 * Le date che dipendono da "oggi" vanno calcolate in questo fuso e non in quello del
 * runner: a cavallo della mezzanotte il giorno, e il primo del mese anche il mese, sarebbero
 * diversi da quelli del server.
 */
export const EPAS_TIME_ZONE = process.env.E2E_TIME_ZONE || 'Europe/Rome';

/** Anno e mese correnti per ePAS (nel fuso EPAS_TIME_ZONE). */
export function epasCurrentMonth(): { year: number; month: number } {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: EPAS_TIME_ZONE, year: 'numeric', month: 'numeric',
  }).formatToParts(new Date());
  const part = (type: string) => Number(parts.find((p) => p.type === type)?.value);
  return { year: part('year'), month: part('month') };
}

export const ADMIN_USERNAME = process.env.E2E_ADMIN_USERNAME ?? 'admin';

/**
 * Password dell'utente admin di bootstrap. Su un database vuoto è quella iniziale
 * documentata nel README: è letta da lì per non ripeterla in un altro file.
 */
export function adminPassword(): string {
  if (process.env.E2E_ADMIN_PASSWORD) {
    return process.env.E2E_ADMIN_PASSWORD;
  }
  const readme = fs.readFileSync(path.join(__dirname, '..', '..', 'README.md'), 'utf8');
  const match = readme.match(/username: _admin_ password _([^_\s]+)_/);
  if (!match) {
    throw new Error('Password iniziale di admin non trovata nel README: impostare E2E_ADMIN_PASSWORD');
  }
  return match[1];
}

/** Dipendente di prova: la matricola lo identifica tra un'esecuzione e l'altra. */
export const EMPLOYEE = {
  name: 'Mario',
  surname: 'Rossi',
  email: 'mario.rossi@example.com',
  number: 'E2E-0001',
  qualification: 4,
};

/**
 * Amministratore del personale della sede di prova. Alcune pagine, come lo storico del
 * giorno nel cartellino, richiedono un ruolo sulla sede: l'utente admin di bootstrap ha
 * solo il ruolo di sistema DEVELOPER.
 */
export const PERSONNEL_ADMIN = {
  name: 'Anna',
  surname: 'Bianchi',
  email: 'anna.bianchi@example.com',
  number: 'E2E-0002',
  qualification: 4,
};

/**
 * Dipendente con l'apostrofo nel cognome, mostrato nei grafici sugli straordinari: il nome
 * finisce negli attributi data- delle pagine e da lì nel javascript del grafico.
 */
export const CHART_EMPLOYEE = {
  name: 'Lucia',
  surname: "D'Angelo",
  email: 'lucia.dangelo@example.com',
  number: 'E2E-0003',
  qualification: 4,
};

/** Ruolo assegnato a PERSONNEL_ADMIN, con l'etichetta mostrata nel form. */
export const PERSONNEL_ADMIN_ROLE = 'Amministratore Personale';
/** Titolo della sezione con gli utenti di PERSONNEL_ADMIN_ROLE nella pagina della sede. */
export const PERSONNEL_ADMIN_ROLE_SECTION = 'Amministratore del personale';

export function employeeData(): { personId: number; officeId: number; chartPersonId: number } {
  return JSON.parse(fs.readFileSync(EMPLOYEE_DATA, 'utf8'));
}
