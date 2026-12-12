import type { Page } from '@playwright/test';
import { test, expect } from '../support/fixtures';
import { PERSONNEL_ADMIN_STATE, employeeData } from '../support/env';

/**
 * Handler javascript inline negli attributi HTML (onclick, onchange, onload...): la Content
 * Security Policy non li ammette (direttiva script-src-attr) e in modalità enforce il browser
 * non li eseguirebbe. I selettori del menu usano data-autosubmit, gestito da
 * public/javascripts/script.js (#778).
 */
test.describe('handler inline e Content Security Policy', () => {
  // il cartellino di un dipendente mostra nel menu i selettori di persona e sede
  test.use({ storageState: PERSONNEL_ADMIN_STATE });

  const cartellino = (personId: number) => `/stampings/personStamping?personId=${personId}`;

  /** Elementi della pagina con un attributo on* (handler inline). */
  async function inlineHandlers(page: Page): Promise<string[]> {
    return page.evaluate(() => Array.from(document.querySelectorAll('*')).flatMap((el) =>
      el.getAttributeNames().filter((name) => name.toLowerCase().startsWith('on'))
        .map((name) => `<${el.tagName.toLowerCase()} ${name}="${el.getAttribute(name)}">`)));
  }

  test('il cartellino non contiene handler inline', async ({ page }) => {
    await page.goto(cartellino(employeeData().personId));
    await expect(page.locator('select[name="person.id"][data-autosubmit]')).toHaveCount(1);
    expect(await inlineHandlers(page)).toEqual([]);
  });

  test('il selettore della persona del menu apre il cartellino della persona scelta',
    async ({ page }) => {
      const { personId, chartPersonId } = employeeData();
      const reports: string[] = [];
      page.on('request', (request) => {
        if (request.url().endsWith('/csp/report')) {
          reports.push(request.postData() ?? '');
        }
      });

      await page.goto(cartellino(personId));
      const select = page.locator('select[name="person.id"]');
      await expect(select).toHaveValue(String(personId));

      // select2 notifica il cambio con un evento change di jQuery, come fa qui il test
      await Promise.all([
        page.waitForURL((url) => url.searchParams.get('personId') === String(chartPersonId)),
        page.evaluate((id) => (window as any).jQuery('select[name="person.id"]')
          .val(String(id)).trigger('change'), chartPersonId),
      ]);
      await expect(page.locator('select[name="person.id"]')).toHaveValue(String(chartPersonId));

      expect(reports.filter((r) => r.includes('script-src-attr')),
        'segnalazioni CSP di handler inline').toEqual([]);
    });

  test('la pagina di errore non carica immagini da altri siti', async ({ page }) => {
    const response = await page.goto('/e2epaginainesistente/azione');
    expect(response!.status()).toBe(404);
    await expect(page.getByRole('img', { name: 'Attenzione' })).toBeVisible();
    // img-src della policy ammette solo il sito, data: e blob:
    const external = await page.evaluate(() => Array.from(document.images)
      .map((img) => img.src).filter((src) => !src.startsWith(location.origin)));
    expect(external).toEqual([]);
  });
});
