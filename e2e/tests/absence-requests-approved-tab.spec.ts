import { test, expect } from '../support/fixtures';
import { PERSONNEL_ADMIN_STATE } from '../support/env';

/**
 * Richieste di ferie da approvare (issue #713): la scheda dei flussi terminati è caricata
 * da AbsenceRequests.listApproved solo alla sua prima apertura (data-load-on-show in
 * public/javascripts/script.js) e il selettore dei mesi ricarica solo quella scheda.
 *
 * Il test non dipende dalle richieste presenti e non modifica dati: verifica il
 * caricamento, la tabella inizializzata da DataTables e il periodo scelto.
 */
test.use({ storageState: PERSONNEL_ADMIN_STATE });

test.describe('richieste di ferie da approvare', () => {
  test('i flussi terminati sono caricati all\'apertura della scheda', async ({ page }) => {
    const loads: string[] = [];
    page.on('request', (request) => {
      if (request.url().includes('/absencerequests/listapproved')) {
        loads.push(request.url());
      }
    });

    await page.goto('/absencerequests/vacationsToApprove');
    await expect(page).toHaveURL(/\/absencerequests\/listtoapprove\?type=VACATION_REQUEST/);
    const approved = page.locator('#nonAttivo');
    await expect(approved.locator('[data-load-on-show]')).toHaveCount(1);
    expect(loads, 'nessun caricamento prima dell\'apertura della scheda').toEqual([]);

    await page.getByRole('tab', { name: 'Flussi terminati' }).click();
    const months = approved.locator('select[name="months"]');
    await expect(months).toHaveValue('3');
    await expect(approved.locator('.dataTables_wrapper')).toBeVisible();
    expect(loads).toHaveLength(1);

    // riaprire la scheda non ripete il caricamento
    await page.getByRole('tab', { name: 'Flussi attivi' }).click();
    await page.getByRole('tab', { name: 'Flussi terminati' }).click();
    await expect(months).toBeVisible();
    expect(loads).toHaveLength(1);

    await months.selectOption('6');
    const reload = page.waitForResponse((response) =>
      response.url().includes('/absencerequests/listapproved') && response.url().includes('months=6'));
    await approved.getByRole('button', { name: 'Aggiorna' }).click();
    expect((await reload).ok()).toBe(true);
    await expect(months).toHaveValue('6');
    await expect(approved.locator('.dataTables_wrapper')).toBeVisible();
    // il frammento sostituisce solo il contenuto della scheda, la pagina resta la stessa
    await expect(page).toHaveURL(/\/absencerequests\/listtoapprove\?type=VACATION_REQUEST/);
    await expect(approved).toHaveClass(/active/);
  });
});
