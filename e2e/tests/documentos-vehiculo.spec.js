// @ts-check
const { test, expect } = require('@playwright/test');
const { uiLogin, irAlModulo, evidencia, apiLogin, apiPost, apiGet, limpiar, placaUnica } = require('./helpers');

const ADMIN_USER = 'admin';
const ADMIN_PASS = 'admin1234';

function isoEnDias(dias) {
  const d = new Date();
  d.setDate(d.getDate() + dias);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

test.describe('Documentos del camion', () => {
  test('CP-21 SOAT y matricula con vencimiento y archivo en la ficha del camion; avisan cuando vencen', async ({ page, request }) => {
    const adminToken = await apiLogin(request, ADMIN_USER, ADMIN_PASS);
    const placa = placaUnica();
    const vehiculo = await apiPost(request, adminToken, '/vehiculos', {
      placa, marca: 'Volvo Trucks', modelo: 'VNL 860', tipo: 'Tráiler', anio: 2022,
      color: 'Blanco', estado: 'Disponible', kilometraje: 1000, capacidad: 20000,
    });

    try {
      await uiLogin(page, ADMIN_USER, ADMIN_PASS);
      await irAlModulo(page, 'vehiculos');
      await page.locator('#vehiculoBuscar').fill(placa);
      const card = page.locator('.vehicle-card', { hasText: placa });
      await card.locator('[data-ficha="vehiculo"]').click();
      await expect(page.locator('#fichaModalOverlay')).toHaveClass(/open/);
      await expect(page.locator('#fichaDocLista')).toContainText('Sin documentos registrados');

      // 1) SOAT que vence en 10 dias, con el PDF escaneado.
      await page.locator('#fichaDocNuevo').click();
      await page.locator('#fichaDocTipo').selectOption('SOAT');
      await page.locator('#fichaDocNumero').fill('SOAT-778899');
      await page.locator('#fichaDocVence').fill(isoEnDias(10));
      await page.locator('#fichaDocArchivo').setInputFiles({
        name: 'soat.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.4\n% SOAT de prueba\n%%EOF'),
      });
      await page.locator('#fichaDocGuardar').click();
      const soat = page.locator('.ficha-doc', { hasText: 'SOAT' });
      await expect(soat).toContainText('Vence en 10 días');
      await expect(soat.locator('[data-doc-accion="ver"]')).toBeVisible();

      // 2) Matricula ya vencida (sin archivo).
      await page.locator('#fichaDocNuevo').click();
      // El SOAT ya registrado no se puede elegir otra vez.
      await expect(page.locator('#fichaDocTipo option[value="SOAT"]')).toBeDisabled();
      await page.locator('#fichaDocTipo').selectOption('MATRICULA');
      await page.locator('#fichaDocEmision').fill(isoEnDias(-370));
      await page.locator('#fichaDocVence').fill(isoEnDias(-5));
      await page.locator('#fichaDocGuardar').click();
      await expect(page.locator('.ficha-doc', { hasText: 'Matrícula' })).toContainText('Vencido hace 5 días');
      await evidencia(page, 'CP-21-documentos-del-camion');

      // 3) Se descarga el archivo adjunto del SOAT.
      const [descarga] = await Promise.all([page.waitForEvent('download'), soat.locator('[data-doc-accion="ver"]').click()]);
      expect(descarga.suggestedFilename()).toBe('soat.pdf');

      // 4) Renovar la matricula: se editan las fechas y queda vigente.
      await page.locator('.ficha-doc', { hasText: 'Matrícula' }).locator('[data-doc-accion="editar"]').click();
      await page.locator('#fichaDocEmision').fill(isoEnDias(-1));
      await page.locator('#fichaDocVence').fill(isoEnDias(364));
      await page.locator('#fichaDocGuardar').click();
      await expect(page.locator('.ficha-doc', { hasText: 'Matrícula' })).toContainText('Vigente');

      // 5) La campana avisa del SOAT por vencer y lo lista la API de alertas.
      const notificaciones = await apiGet(request, adminToken, '/notificaciones');
      const porVencer = notificaciones.items.find((n) => n.clave === 'documentos-por-vencer');
      expect(porVencer && porVencer.cantidad).toBeGreaterThanOrEqual(1);
      const alertas = await apiGet(request, adminToken, '/vehiculos-documentos/alertas');
      expect(alertas.some((d) => d.placa === placa && d.tipo === 'SOAT')).toBeTruthy();
      expect(alertas.some((d) => d.placa === placa && d.tipo === 'MATRICULA')).toBeFalsy();
    } finally {
      // Al borrar el camion se van sus documentos y archivos.
      await limpiar(request, adminToken, { vehiculos: [vehiculo.id] });
    }
  });
});
