// @ts-check
/**
 * Anticipo con proforma (flujo principal):
 * viaje programado con valor -> no puede iniciar sin el 50% -> la oficina
 * registra pagos mezclados (transferencia + cheque) -> el cheque cuenta al
 * cobrarse -> habilitado para salir; el cliente reporta un pago con
 * comprobante (queda por verificar) y el conductor ve "Habilitado para salir".
 * No finaliza el viaje (no genera facturas) y al final borra todo lo creado.
 */
const { test, expect } = require('@playwright/test');
const {
  API_BASE, uid, apiLogin, authHeaders, apiPost, apiGet, uiLogin, irAlModulo, evidencia, limpiar,
  cedulaUnica, placaUnica, crearClienteConUsuario, crearConductorConUsuario,
} = require('./helpers');

const ADMIN_USER = 'admin';
const ADMIN_PASS = 'admin1234';
const FECHA_FUTURA = '2027-01-01T08:00:00';

test.describe('Anticipo con proforma', () => {
  test('CP-20 El viaje no sale sin el anticipo minimo; pagos mixtos, cheque cobrado y pago del cliente por verificar', async ({ page, request }) => {
    const sufijo = uid();
    const adminToken = await apiLogin(request, ADMIN_USER, ADMIN_PASS);
    const clave = 'clave1234';
    const cliente = await crearClienteConUsuario(request, adminToken, {
      nombreCliente: `Cliente ANT ${sufijo}`, identificacionCliente: cedulaUnica(), username: `e2ecliant${sufijo}`, password: clave,
    });
    const conductor = await crearConductorConUsuario(request, adminToken, {
      nombresConductor: `Conductor ANT ${sufijo}`, identificacionConductor: cedulaUnica(), username: `e2econant${sufijo}`, password: clave,
    });
    const vehiculo = await apiPost(request, adminToken, '/vehiculos', {
      placa: placaUnica(), marca: 'Volvo Trucks', modelo: 'VNL 860', tipo: 'Tráiler', anio: 2022,
      color: 'Blanco', estado: 'Disponible', kilometraje: 1000, capacidad: 20000,
    });
    const datosViaje = {
      vehiculoId: vehiculo.id, conductorId: conductor.id, clienteId: cliente.id,
      origen: 'Quito', destino: 'Guayaquil', fechaSalida: FECHA_FUTURA, estado: 'Programado', valorServicio: 1000,
    };

    let viaje;
    try {
      viaje = await apiPost(request, adminToken, '/viajes', datosViaje);
      const proforma = await apiGet(request, adminToken, `/proformas/por-viaje/${viaje.id}`);
      expect(Number(proforma.total)).toBe(1150);
      expect(Number(proforma.minimoRequerido)).toBe(575);

      // El backend rechaza iniciar el viaje sin anticipo y dice cuanto falta.
      const sinAnticipo = await request.put(`${API_BASE}/viajes/${viaje.id}`, {
        headers: authHeaders(adminToken), data: { ...datosViaje, estado: 'En Curso' },
      });
      expect(sinAnticipo.status()).toBe(409);
      expect((await sinAnticipo.json()).message).toMatch(/falta \$575\.00/);

      // --- Oficina: pagos mezclados desde el modal de la proforma ---
      await uiLogin(page, ADMIN_USER, ADMIN_PASS);
      await irAlModulo(page, 'viajes');
      await page.locator('#viajeBuscar').fill(vehiculo.placa);
      const card = page.locator('#viajeGrid .vj-card', { hasText: vehiculo.placa });
      await expect(card.locator('.anticipo-insignia')).toContainText('Esperando anticipo');
      await card.locator('button[data-action="anticipo"]').click();
      const modal = page.locator('#anticipoOverlay');
      await expect(modal).toHaveClass(/open/);
      await expect(page.locator('#anticipoEstadoSalida')).toContainText('Esperando anticipo');

      await page.locator('#anticipoNuevo').click();
      await page.locator('#anticipoMonto').fill('300');
      await page.locator('#anticipoMetodo').selectOption('Transferencia');
      await page.locator('#anticipoBanco').fill('Banco Pichincha');
      await page.locator('#anticipoReferencia').fill(`TRX${sufijo}`);
      await page.locator('#anticipoGuardar').click();
      await expect(page.locator('.anticipo-fila')).toHaveCount(1);
      await expect(page.locator('#anticipoEstadoSalida')).toContainText('faltan $275');

      await page.locator('#anticipoNuevo').click();
      await page.locator('#anticipoMonto').fill('275');
      await page.locator('#anticipoMetodo').selectOption('Cheque');
      await page.locator('#anticipoBanco').fill('Produbanco');
      await page.locator('#anticipoReferencia').fill(`CH${sufijo}`);
      await page.locator('#anticipoGuardar').click();
      const filaCheque = page.locator('.anticipo-fila', { hasText: 'Cheque' });
      await expect(filaCheque).toContainText('Cheque por cobrar');
      // El cheque todavia no cuenta.
      await expect(page.locator('#anticipoEstadoSalida')).toContainText('Esperando anticipo');

      await filaCheque.locator('button[data-accion="confirmar"]').click();
      await page.locator('#confirmModalAccept').click();
      await expect(filaCheque).toContainText('Confirmado');
      await expect(page.locator('#anticipoEstadoSalida')).toContainText('Habilitado para salir');
      await evidencia(page, 'CP-20-anticipo-habilitado-para-salir');
      // La oficina descarga la proforma en PDF.
      const [pdfOficina] = await Promise.all([page.waitForEvent('download'), page.locator('#anticipoPdf').click()]);
      expect(pdfOficina.suggestedFilename()).toBe(`Proforma-${proforma.numero}.pdf`);
      await page.locator('#anticipoCerrar').click();

      // --- Cliente: reporta un pago con su comprobante ---
      await page.evaluate(() => sessionStorage.clear());
      await uiLogin(page, `e2ecliant${sufijo}`, clave);
      await irAlModulo(page, 'mis-facturas');
      const itemCliente = page.locator('#misProformasLista .proforma-item', { hasText: proforma.numero });
      await expect(itemCliente).toContainText('Habilitado para salir');
      await itemCliente.locator('[data-reportar]').click();
      await expect(page.locator('#anticipoOverlay')).toHaveClass(/open/);
      await page.locator('#anticipoMonto').fill('100');
      await page.locator('#anticipoMetodo').selectOption('Depósito');
      await page.locator('#anticipoBanco').fill('Banco Guayaquil');
      await page.locator('#anticipoReferencia').fill(`DEP${sufijo}`);
      await page.locator('#anticipoGuardar').click();
      await expect(page.locator('.anticipo-fila', { hasText: 'Depósito' })).toContainText('Por verificar');
      await evidencia(page, 'CP-20-cliente-reporta-pago');
      // El cliente tambien descarga su proforma en PDF (con sus propios permisos).
      const [pdfCliente] = await Promise.all([page.waitForEvent('download'), page.locator('#anticipoPdf').click()]);
      expect(pdfCliente.suggestedFilename()).toBe(`Proforma-${proforma.numero}.pdf`);
      // La campana de la oficina avisa del pago que espera verificacion.
      const avisos = await apiGet(request, adminToken, '/notificaciones');
      const porVerificar = avisos.items.find((n) => n.clave === 'pagos-por-verificar');
      expect(porVerificar && porVerificar.modulo).toBe('facturacion');

      // --- Conductor: ve que su proximo viaje esta habilitado (sin montos) ---
      await page.evaluate(() => sessionStorage.clear());
      await uiLogin(page, `e2econant${sufijo}`, clave);
      await expect(page.locator('#conductorEstadoSalida')).toContainText('Habilitado para salir');
      await expect(page.locator('#conductorEstadoSalida')).not.toContainText('$');

      // Con el anticipo confirmado, el backend ya deja iniciar el viaje.
      const conAnticipo = await request.put(`${API_BASE}/viajes/${viaje.id}`, {
        headers: authHeaders(adminToken), data: { ...datosViaje, estado: 'En Curso' },
      });
      expect(conAnticipo.status()).toBe(200);
    } finally {
      // Limpieza: anula los pagos de prueba (asi el viaje se puede borrar con
      // su proforma) y borra todo lo creado.
      if (viaje?.id) {
        const p = await apiGet(request, adminToken, `/proformas/por-viaje/${viaje.id}`).catch(() => null);
        for (const a of p?.anticipos || []) {
          if (a.estado !== 'Rechazado') {
            await request.post(`${API_BASE}/proformas/anticipos/${a.id}/anular`, {
              headers: authHeaders(adminToken), data: { motivo: 'Limpieza de la prueba E2E automatica' },
            });
          }
        }
      }
      await limpiar(request, adminToken, {
        viajes: [viaje?.id],
        usuarios: [cliente.usuarioId, conductor.usuarioId],
        vehiculos: [vehiculo.id],
        conductores: [conductor.id],
        clientes: [cliente.id],
      });
    }
  });
});
