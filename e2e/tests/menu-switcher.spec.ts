import { test, expect } from '../support/fixtures';
import { ADMIN_STATE, employeeData } from '../support/env';

/**
 * Selettori del menu (persona, sede, giorno): cambiano solo la scelta in sessione e
 * reindirizzano alla pagina corrente, quindi sono in GET e non portano il token anti-CSRF.
 * Con una pagina aperta prima di un nuovo login il cambio di persona funziona invece di
 * essere rifiutato (stack.sh avvia ePAS con CSRF_MODE=enforce).
 */
test.describe('selettori del menu', () => {
  test.use({ storageState: ADMIN_STATE });

  test('il cambio di persona funziona anche con il token di una sessione precedente', async ({ page }) => {
    const { personId, chartPersonId } = employeeData();
    await page.goto(`/stampings/personStamping?personId=${personId}`);

    const select = page.locator('select[name="person.id"]');
    await expect(select).toHaveValue(String(personId));
    expect(await select.locator('xpath=ancestor::form').getAttribute('method')).toBe('get');

    // token di un'altra sessione, sia nel tag meta sia nei campi dei form
    await page.evaluate(() => {
      document.querySelector('meta[name="csrf-token"]')!.setAttribute('content', 'e2e-token-scaduto');
      document.querySelectorAll<HTMLInputElement>('input[name="authenticityToken"]')
        .forEach((input) => { input.value = 'e2e-token-scaduto'; });
    });

    // il select è sostituito da select2 (3.5): si sceglie la persona dal suo menu
    const name = (await select.locator(`option[value="${chartPersonId}"]`).textContent())!.trim();
    await select.locator('xpath=preceding-sibling::div[contains(@class, "select2-container")][1]')
      .locator('.select2-choice').click();
    const [request] = await Promise.all([
      page.waitForRequest((r) => r.url().toLowerCase().includes('/switchtemplate/updateperson')),
      page.locator('.select2-drop-active .select2-result-label', { hasText: name }).click(),
    ]);
    expect(request.method()).toBe('GET');
    expect(request.url()).not.toContain('authenticityToken');

    // la pagina di partenza ha già lo stesso percorso: si aspetta quella della persona scelta
    await page.waitForURL((url) => url.pathname.toLowerCase().endsWith('/stampings/personstamping')
      && url.searchParams.get('personId') === String(chartPersonId));
    await expect(page.locator('select[name="person.id"]')).toHaveValue(String(chartPersonId));
  });
});
