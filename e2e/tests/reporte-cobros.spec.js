// @ts-check
// Solo lee: abre el reporte de cobros y descarga Excel y PDF, sin crear datos.
const { test, expect } = require('@playwright/test');
const fs = require('fs');
const { uiLogin, irAlModulo, evidencia } = require('./helpers');

test.describe('Reporte de cobros', () => {
  test('CP-22 la oficina ve lo cobrado y los pendientes, filtra por fecha y exporta a Excel y PDF', async ({ page }) => {
    await uiLogin(page, 'admin', 'admin1234');
    await irAlModulo(page, 'facturacion');
    await page.locator('#btnReporteCobros').click();
    const modal = page.locator('#reporteCobrosOverlay');
    await expect(modal).toHaveClass(/open/);
    await expect(page.locator('#repCobrosCuerpo')).toContainText('Cobrado en el período');
    await expect(page.locator('#repCobrosCuerpo')).toContainText('Cheques por cobrar');
    await expect(page.locator('#repCobrosCuerpo')).toContainText('Cartera pendiente');

    // Un rango invertido muestra el error del servidor y deshabilita las descargas.
    await page.locator('#repCobrosDesde').fill('2026-12-31');
    await page.locator('#repCobrosHasta').fill('2026-01-01');
    await page.locator('#repCobrosHasta').dispatchEvent('change');
    await expect(page.locator('#repCobrosError')).toBeVisible();
    await expect(page.locator('#repCobrosExcel')).toBeDisabled();

    await modal.locator('[data-rango="anio"]').click();
    await expect(page.locator('#repCobrosError')).toBeHidden();
    await expect(page.locator('#repCobrosExcel')).toBeEnabled();
    await evidencia(page, 'CP-22-reporte-cobros');

    const [excel] = await Promise.all([page.waitForEvent('download'), page.locator('#repCobrosExcel').click()]);
    expect(excel.suggestedFilename()).toMatch(/^reporte-cobros-\d{4}-\d{2}-\d{2}\.xlsx$/);
    const contenido = fs.readFileSync(await excel.path()).toString('latin1');
    // Una hoja por seccion: resumen, mes, forma, banco, cheques, por verificar, saldo a favor y cartera.
    expect(contenido).toContain('xl/worksheets/sheet8.xml');
    expect(contenido).toContain('Cheques por cobrar');

    const [pdf] = await Promise.all([page.waitForEvent('download'), page.locator('#repCobrosPdf').click()]);
    expect(pdf.suggestedFilename()).toMatch(/^Reporte-cobros-\d{4}-\d{2}-\d{2}\.pdf$/);
    expect(fs.readFileSync(await pdf.path()).subarray(0, 5).toString()).toBe('%PDF-');
  });
});
