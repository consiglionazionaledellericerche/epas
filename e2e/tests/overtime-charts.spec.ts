import type { Page } from '@playwright/test';
import { test, expect } from '../support/fixtures';
import {
  CHART_EMPLOYEE, PERSONNEL_ADMIN_STATE, employeeData, epasCurrentMonth,
} from '../support/env';

/**
 * Grafici delle ore di straordinario in relazione alle ore in più (Charts/
 * overtimeOnPositiveResidual*.html): i dati sono negli attributi data- della pagina e il
 * grafico è disegnato da public/javascripts/charts-overtime.js. Il nome della persona con
 * l'apostrofo nel cognome, in uno script inline, interrompeva la stringa javascript e il
 * grafico non era disegnato (#764).
 *
 * Google Charts è sostituito da uno stub, per non dipendere da internet: lo stub registra
 * le righe e le opzioni passate al grafico.
 */
test.describe('grafici sugli straordinari', () => {
  // i grafici e l'assegnazione delle competenze richiedono un ruolo sulla sede
  test.use({ storageState: PERSONNEL_ADMIN_STATE });

  /** Ore di straordinario assegnate nel mese, con il codice S1. */
  const OVERTIME_HOURS = 3;
  const PERSON_LABEL = `${CHART_EMPLOYEE.surname} ${CHART_EMPLOYEE.name}`;

  // il mese corrente per ePAS: il contratto della persona, creato da global-setup.ts, inizia
  // il primo gennaio e i riepiloghi mensili arrivano al mese corrente
  const { year, month } = epasCurrentMonth();

  const STUB = `
    window.__e2eCharts = [];
    window.google = {
      charts: {
        load: function () {},
        setOnLoadCallback: function (callback) { setTimeout(callback, 0); },
      },
      visualization: {
        arrayToDataTable: function (rows) { return rows; },
        BarChart: function (element) {
          var chart = this;
          chart.listeners = [];
          chart.getImageURI = function () { return 'data:image/png;base64,iVBORw0KGgo='; };
          chart.draw = function (rows, options) {
            window.__e2eCharts.push({ rows: rows, options: options });
            element.textContent = 'grafico';
            chart.listeners.forEach(function (listener) { listener(); });
          };
        },
        events: {
          addListener: function (chart, event, listener) {
            if (event === 'ready') { chart.listeners.push(listener); }
          },
        },
      },
    };`;

  async function stubGoogleCharts(page: Page) {
    await page.route('https://www.gstatic.com/charts/loader.js', (route) =>
      route.fulfill({ contentType: 'text/javascript', body: STUB }));
  }

  /** Legge da una pagina di ePAS il valore dei campi del form indicati. */
  async function formValues(page: Page, url: string, params: Record<string, string | number>) {
    const response = await page.request.get(url, { params });
    expect(response.ok() && !response.url().includes('/login'), `form ${url}`).toBeTruthy();
    const html = await response.text();
    return page.evaluate((html) => {
      const doc = new DOMParser().parseFromString(html, 'text/html');
      const value = (name: string) =>
        doc.querySelector<HTMLInputElement>(`[name="${name}"]`)?.value ?? '';
      const options = [...doc.querySelectorAll<HTMLOptionElement>('select[name="codeListIds"] option')]
        .map((o) => ({ value: o.value, label: o.textContent?.trim() ?? '' }));
      return { token: value('authenticityToken'), competenceId: value('competence.id'), options };
    }, html);
  }

  async function post(page: Page, url: string, form: Record<string, string>, what: string) {
    const response = await page.request.post(url, { form });
    expect(response.ok() && !response.url().includes('/login'), what).toBeTruthy();
    return response;
  }

  /** Abilita (o disabilita, con codes vuoto) i codici di competenza della persona nel mese. */
  async function setEnabledCodes(page: Page, personId: number, codes: string[]) {
    const params = { personId, year, month };
    const { token } = await formValues(page, '/competences/updatePersonCompetence', params);
    // codeListIds si ripete per ogni codice: per questo il corpo è costruito a mano
    const response = await page.request.post('/competences/saveNewCompetenceConfiguration', {
      data: new URLSearchParams([
        ['authenticityToken', token],
        ['personId', String(personId)], ['year', String(year)], ['month', String(month)],
        ...codes.map((code) => ['codeListIds', code]),
      ]).toString(),
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    });
    expect(response.ok() && !response.url().includes('/login'),
      'configurazione delle competenze della persona').toBeTruthy();
  }

  /** Id del codice di competenza S1, dal form di abilitazione delle competenze. */
  async function overtimeCodeId(page: Page, personId: number): Promise<string> {
    const { options } = await formValues(page, '/competences/updatePersonCompetence',
      { personId, year, month });
    const s1 = options.find((o) => /^S1\b/.test(o.label));
    expect(s1, `codice S1 tra ${options.map((o) => o.label).join(', ')}`).toBeTruthy();
    return s1!.value;
  }

  /** Assegna alla persona le ore di straordinario S1 del mese. */
  async function setOvertime(page: Page, personId: number, codeId: string, hours: number) {
    const params = { personId, competenceCodeId: codeId, year, month };
    const { token, competenceId } = await formValues(page, '/competences/editCompetence', params);
    await post(page, '/competences/saveCompetence', {
      authenticityToken: token,
      officeId: String(employeeData().officeId),
      personId: String(personId),
      valueApproved: String(hours),
      ...(competenceId ? { 'competence.id': competenceId } : {}),
      'competence.month': String(month),
      'competence.year': String(year),
      'competence.person.id': String(personId),
      'competence.competenceCode.id': codeId,
    }, `straordinario di ${hours} ore`);
  }

  test.beforeEach(async ({ page }) => {
    const { chartPersonId } = employeeData();
    const codeId = await overtimeCodeId(page, chartPersonId);
    await setEnabledCodes(page, chartPersonId, [codeId]);
    await setOvertime(page, chartPersonId, codeId, OVERTIME_HOURS);
  });

  test.afterEach(async ({ page }) => {
    const { chartPersonId } = employeeData();
    const codeId = await overtimeCodeId(page, chartPersonId);
    await setOvertime(page, chartPersonId, codeId, 0);
    await setEnabledCodes(page, chartPersonId, []);
  });

  const pages = [
    {
      name: 'mensile',
      url: () => `/charts/overtimeOnPositiveResidual?year=${year}&month=${month}`
        + `&officeId=${employeeData().officeId}`,
      title: 'Ore di straordinario in relazione alle ore in più su base mensile',
      // le ore assegnate dal test nel mese
      overtime: (hours: number) => expect(hours).toBe(OVERTIME_HOURS),
    },
    {
      name: 'annuale',
      url: () => `/charts/overtimeOnPositiveResidualInYear?year=${year}`
        + `&officeId=${employeeData().officeId}`,
      title: `Ore di straordinario in relazione alle ore in più per il ${year}`,
      // la somma dell'anno: comprende le ore di altri mesi rimaste da un'esecuzione
      // interrotta prima di afterEach sullo stesso stack
      overtime: (hours: number) => expect(hours).toBeGreaterThanOrEqual(OVERTIME_HOURS),
    },
  ];

  for (const chartPage of pages) {
    test(`grafico ${chartPage.name}: il nome con l'apostrofo non interrompe il grafico`,
      async ({ page }) => {
        await stubGoogleCharts(page);
        await page.goto(chartPage.url());

        await expect(page.getByRole('link', { name: 'Versione stampabile' })).toBeVisible();
        const charts = await page.evaluate(() => (window as any).__e2eCharts);
        expect(charts, 'grafici disegnati').toHaveLength(1);
        const { rows, options } = charts[0];
        expect(rows[0]).toEqual(['Dipendente', 'Ore di straordinario', 'Ore in più']);
        const row = rows.find((r: unknown[]) => r[0] === PERSON_LABEL);
        expect(row, `riga di ${PERSON_LABEL} tra ${JSON.stringify(rows)}`).toBeTruthy();
        chartPage.overtime(row[1]);
        expect(typeof row[2]).toBe('number');
        expect(options.title).toBe(chartPage.title);

        // il grafico è sostituito dalla sua immagine
        await expect(page.locator('[data-overtime-chart-canvas] img'))
          .toHaveAttribute('src', /^data:image\/png/);
      });
  }
});
