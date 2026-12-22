// @ts-check
const { test, expect } = require('@playwright/test');
const { uiLogin, irAlModulo, evidencia, apiLogin, apiPost, apiGet, limpiar, placaUnica } = require('./helpers');

function isoEnDias(dias) {
  const d = new Date();
  d.setDate(d.getDate() + dias);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

test.describe('Control de combustible', () => {
  test('CP-23 cargas de combustible en la ficha: rendimiento, litros, odometro creciente, recibo y panel de la flota', async ({ page, request }) => {
    const adminToken = await apiLogin(request, 'admin', 'admin1234');
    const placa = placaUnica();
    const vehiculo = await apiPost(request, adminToken, '/vehiculos', {
      placa, marca: 'Volvo Trucks', modelo: 'FH 540', tipo: 'Tráiler', anio: 2022,
      color: 'Blanco', estado: 'Disponible', kilometraje: 1000, capacidad: 20000,
    });

    try {
      await uiLogin(page, 'admin', 'admin1234');
      await irAlModulo(page, 'vehiculos');
      await page.locator('#vehiculoBuscar').fill(placa);
      await page.locator('.vehicle-card', { hasText: placa }).locator('[data-ficha="vehiculo"]').click();
      await expect(page.locator('#fichaModalOverlay')).toHaveClass(/open/);
      await expect(page.locator('#fichaCombLista')).toContainText('Sin cargas registradas');

      async function registrar({ fecha, km, cantidad, unidad = 'GALONES', precio, recibo }) {
        await page.locator('#fichaCombNuevo').click();
        await page.locator('#fichaCombFecha').fill(fecha);
        await page.locator('#fichaCombKm').fill(String(km));
        await page.locator('#fichaCombCantidad').fill(String(cantidad));
        await page.locator('#fichaCombUnidad').selectOption(unidad);
        await page.locator('#fichaCombPrecio').fill(String(precio));
        if (recibo) await page.locator('#fichaCombRecibo').setInputFiles(recibo);
        await page.locator('#fichaCombEstacion').fill('Primax Durán');
      }

      // 1) Primera carga: 50 galones a $2,80 (el total se calcula al escribir).
      await registrar({ fecha: isoEnDias(-3), km: 10000, cantidad: 50, precio: 2.8 });
      await expect(page.locator('#fichaCombTotal')).toHaveText(/140,00/);
      await page.locator('#fichaCombGuardar').click();
      await expect(page.locator('#fichaCombForm')).toBeHidden();
      await expect(page.locator('.ficha-comb-fila')).toHaveCount(1);
      await expect(page.locator('.ficha-comb-fila').first()).toContainText('Primera carga');

      // 2) El odometro no puede bajar: el servidor lo rechaza con un mensaje claro.
      await registrar({ fecha: isoEnDias(-1), km: 9500, cantidad: 50, precio: 2.8 });
      await page.locator('#fichaCombGuardar').click();
      await expect(page.locator('#fichaCombError')).toContainText('no puede bajar');
      // Sin signos: el "-" no entra en la cantidad.
      await page.locator('#fichaCombCantidad').fill('');
      await page.locator('#fichaCombCantidad').pressSequentially('-40');
      await expect(page.locator('#fichaCombCantidad')).toHaveValue('40');
      await page.locator('#fichaCombCancelar').click();

      // 3) Segunda carga en litros (189,271 L = 50 gal) con la foto del recibo: 400 km -> 8 km/gal.
      await registrar({
        fecha: isoEnDias(-1), km: 10400, cantidad: 189.271, unidad: 'LITROS', precio: 0.74,
        recibo: { name: 'recibo.png', mimeType: 'image/png', buffer: Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0]) },
      });
      await expect(page.locator('#fichaCombPrecioLabel')).toHaveText('Precio por litro');
      await page.locator('#fichaCombGuardar').click();
      await expect(page.locator('.ficha-comb-fila')).toHaveCount(2);
      const ultima = page.locator('.ficha-comb-fila').first();
      await expect(ultima).toContainText('8,00 km/gal');
      await expect(ultima).toContainText('189,27 L');
      await expect(ultima.locator('[data-comb-accion="recibo"]')).toBeVisible();
      await expect(page.locator('#fichaCombResumen')).toContainText('8,00 km/gal');
      await evidencia(page, 'CP-23-combustible-ficha');

      const datos = await apiGet(request, adminToken, `/vehiculos/${vehiculo.id}/combustible`);
      expect(datos.cargas[0].rendimiento).toBe(8);
      const camion = await apiGet(request, adminToken, `/vehiculos/${vehiculo.id}`);
      expect(camion.kilometraje).toBe(10400);

      // 4) Mantenimientos muestra el camion en el panel de combustible de la flota.
      await page.locator('#fichaCerrar').click();
      await expect(page.locator('#fichaModalOverlay')).not.toHaveClass(/open/);
      await irAlModulo(page, 'mantenimientos');
      await expect(page.locator('#combFlota')).toBeVisible();
      await expect(page.locator('#combFlotaVehiculos')).toContainText(placa);
      await expect(page.locator('#combFlotaStats')).toContainText('km/gal');
      await page.locator('#combFlota').scrollIntoViewIfNeeded();
      await page.waitForTimeout(600);
      await evidencia(page, 'CP-23-combustible-flota');
    } finally {
      await limpiar(request, adminToken, { vehiculos: [vehiculo.id] });
    }
  });
});
