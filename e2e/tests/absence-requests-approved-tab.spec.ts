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

test.describe('richieste di ferie da approvare, errori del caricamento', () => {
  const PAGE = '/absencerequests/vacationsToApprove';
  const FRAGMENT = '**/absencerequests/listapproved?**';

  test('dopo un errore la scheda lo segnala e alla riapertura riprova', async ({ page }) => {
    await page.route(FRAGMENT, (route) => route.fulfill({ status: 500, body: 'errore' }));
    await page.goto(PAGE);
    const approved = page.locator('#nonAttivo');
    await page.getByRole('tab', { name: 'Flussi terminati' }).click();
    await expect(approved.locator('.alert-danger')).toContainText('Errore nel caricamento (500)');

    await page.unroute(FRAGMENT);
    await page.getByRole('tab', { name: 'Flussi attivi' }).click();
    await page.getByRole('tab', { name: 'Flussi terminati' }).click();
    await expect(approved.locator('select[name="months"]')).toHaveValue('3');
    await expect(approved.locator('.alert-danger')).toHaveCount(0);
  });

  test('una risposta senza il frammento (sessione scaduta) ricarica la pagina', async ({ page }) => {
    // come la pagina di login restituita dopo la scadenza della sessione
    await page.route(FRAGMENT, (route) => route.fulfill({
      status: 200, contentType: 'text/html', body: '<html><body><form id="login"></form></body></html>',
    }));
    await page.goto(PAGE);
    await page.getByRole('tab', { name: 'Flussi terminati' }).click();
    await page.waitForEvent('load');
    // dopo il ricaricamento la scheda attiva è di nuovo la prima e il login non è nella pagina
    await expect(page.locator('#approvandi')).toHaveClass(/active/);
    await expect(page.locator('#login')).toHaveCount(0);
  });

  test('cambiando periodo vale l\'ultima scelta anche se una risposta precedente arriva dopo', async ({ page }) => {
    await page.goto(PAGE);
    const approved = page.locator('#nonAttivo');
    await page.getByRole('tab', { name: 'Flussi terminati' }).click();
    const months = approved.locator('select[name="months"]');
    await expect(months).toHaveValue('3');

    // la risposta per 12 mesi è trattenuta finché non arriva quella per 1 mese
    let releaseSlow: () => void = () => {};
    const slowHeld = new Promise<void>((resolve) => { releaseSlow = resolve; });
    await page.route('**/absencerequests/listapproved?*months=12*', async (route) => {
      await slowHeld;
      await route.continue().catch(() => {});
    });
    await months.selectOption('12');
    await approved.getByRole('button', { name: 'Aggiorna' }).click();
    await months.selectOption('1');
    const fast = page.waitForResponse((response) => /months=1(&|$)/.test(response.url()));
    await approved.getByRole('button', { name: 'Aggiorna' }).click();
    await fast;
    releaseSlow();
    await expect(months).toHaveValue('1');
    await page.waitForTimeout(500);
    await expect(months).toHaveValue('1');
    await expect(approved.locator('.dataTables_wrapper')).toHaveCount(1);
    // gli altri pulsanti della pagina non sono stati disabilitati dal cambio di periodo
    await expect(page.locator('button[type="submit"]:disabled')).toHaveCount(0);
  });
});
