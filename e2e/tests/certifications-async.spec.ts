import type { Request } from '@playwright/test';
import { test, expect } from '../support/fixtures';
import {
  CHART_EMPLOYEE, EMPLOYEE, PERSONNEL_ADMIN, PERSONNEL_ADMIN_STATE, employeeData,
  epasCurrentMonth,
} from '../support/env';

/**
 * Pagina di invio degli attestati (Certifications/certifications.html): per ogni persona
 * presente anche su Attestati mostra un segnaposto con data-load-async, che
 * public/javascripts/script.js sostituisce con il riepilogo della persona caricato via
 * ajax (Certifications.personStatus). Il riepilogo contiene uno script inline che fa
 * avanzare la barra di caricamento.
 *
 * Attestati è il server finto avviato da stack.sh (fake-attestati/server.mjs): elenca le
 * matricole E2E-0001 (EMPLOYEE), E2E-0003 (CHART_EMPLOYEE) ed E2E-9999, che non esiste in
 * ePAS; l'amministratore del personale non c'è. La pagina legge soltanto: nessun dato è
 * inviato ad Attestati.
 */
test.describe('pagina di invio degli attestati', () => {
  // la pagina richiede un ruolo sulla sede
  test.use({ storageState: PERSONNEL_ADMIN_STATE });

  const IN_ATTESTATI = [EMPLOYEE, CHART_EMPLOYEE];

  test('i riepiloghi delle persone sono caricati con data-load-async', async ({ page }) => {
    const { year, month } = epasCurrentMonth();
    const statusRequests: Request[] = [];
    page.on('request', (request) => {
      if (/\/certifications\/personstatus/i.test(request.url())) {
        statusRequests.push(request);
      }
    });

    await page.goto(`/certifications/certifications?officeId=${employeeData().officeId}`
      + `&year=${year}&month=${month}`);

    // un segnaposto per ogni persona presente su ePAS e su Attestati
    const placeholders = page.locator('[data-load-async]');
    await expect(placeholders).toHaveCount(IN_ATTESTATI.length);

    for (const person of IN_ATTESTATI) {
      const item = placeholders.filter({ hasText: `matricola: ${person.number}` });
      await expect(item, `riepilogo di ${person.number}`).toHaveCount(1);
      // il segnaposto è stato sostituito dal riepilogo caricato via ajax
      await expect(item).not.toContainText('Caricamento dati in corso');
      await expect(item.locator('strong').first())
        .toHaveText(`${person.surname} ${person.name}`);
      await expect(item.getByRole('link', { name: /Invia ad attestati/i })).toBeVisible();
    }

    // le richieste dei riepiloghi sono GET ajax, una per persona
    expect(statusRequests).toHaveLength(IN_ATTESTATI.length);
    for (const request of statusRequests) {
      expect(request.method()).toBe('GET');
      expect(request.headers()['x-requested-with']).toBe('XMLHttpRequest');
    }

    // lo script inline di ogni riepilogo fa avanzare la barra fino al 100%, poi
    // l'indicatore di caricamento scompare
    await expect(page.locator('.progress-bar')).toHaveAttribute('aria-valuenow', '100');
    await expect(page.locator('#loading')).toBeHidden();

    // chi non è su Attestati è elencato senza caricamento, e la matricola presente solo su
    // Attestati è segnalata
    const missing = page.locator('li.list-group-item.disabled')
      .filter({ hasText: `matricola: ${PERSONNEL_ADMIN.number}` });
    await expect(missing).toContainText('Non presente su Attestati');
    await expect(page.locator('.alert').filter({ hasText: 'non inserite in ePAS' }))
      .toContainText('E2E-9999');
  });
});
