// @ts-check
const { test, expect } = require('@playwright/test');
const { uiLogin } = require('./helpers');

/**
 * CP-26 Content-Security-Policy: con la politica activa (dev/server.js
 * pone la misma que el backend en produccion), cada rol recorre todos sus
 * modulos y el navegador no debe reportar ninguna violacion de CSP (un
 * script, estilo, fuente, imagen o conexion bloqueada).
 */
const ROLES = [
  ['admin', 'admin1234'],
  ['coordinador', 'coordinador1234'],
  ['mantenimiento', 'mantenimiento1234'],
  ['supervisor', 'supervisor1234'],
  ['conductor', 'conductor1234'],
  ['cliente', 'cliente1234'],
];

test.describe('Seguridad del navegador (CSP)', () => {
  for (const [usuario, clave] of ROLES) {
    test(`CP-26 ${usuario}: todos sus modulos cargan sin violaciones de CSP`, async ({ page }) => {
      test.setTimeout(120_000);
      const violaciones = [];
      page.on('console', (msg) => {
        if (/Content Security Policy|Refused to (load|execute|apply|connect|frame)/i.test(msg.text())) {
          violaciones.push(msg.text());
        }
      });

      const respuesta = await page.goto('/index.html');
      expect(respuesta?.headers()['content-security-policy']).toContain("script-src 'self'");

      await uiLogin(page, usuario, clave);
      const modulos = await page.locator('.nav-link[data-module]:visible').evaluateAll(
        (links) => links.map((a) => a.getAttribute('data-module')));
      expect(modulos.length).toBeGreaterThan(0);

      for (const modulo of modulos) {
        await page.locator(`.nav-link[data-module="${modulo}"]:visible`).first().click();
        await page.locator(`#module-${modulo}`).waitFor({ state: 'visible' });
        // Da tiempo a mapas (tiles), graficos y fuentes
        await page.waitForLoadState('networkidle').catch(() => {});
      }

      // Los iconos de Bootstrap (jsDelivr con SRI) y la fuente Inter local cargaron
      const fuentes = await page.evaluate(async () => {
        await document.fonts.ready;
        return [...document.fonts].filter((f) => f.status === 'loaded').map((f) => f.family.replace(/"/g, ''));
      });
      expect(fuentes).toEqual(expect.arrayContaining(['Inter', 'bootstrap-icons']));

      expect(violaciones, violaciones.join('\n')).toEqual([]);
    });
  }
});
