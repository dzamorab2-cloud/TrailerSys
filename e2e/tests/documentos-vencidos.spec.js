// @ts-check
const { test, expect } = require('@playwright/test');
const {
  uid, apiLogin, apiPost, apiGet, uiLogin, irAlModulo, evidencia, limpiar, cedulaUnica, placaUnica,
} = require('./helpers');

const API_BASE = process.env.E2E_API_BASE || 'http://localhost:8080/api';

function isoEnDias(dias) {
  const d = new Date();
  d.setDate(d.getDate() + dias);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

test.describe('Documentos vencidos', () => {
  test('CP-24 documentos del conductor en su ficha; un viaje con documentos vencidos solo sale si el administrador lo autoriza con motivo', async ({ page, request }) => {
    const sufijo = uid();
    const adminToken = await apiLogin(request, 'admin', 'admin1234');
    const coordToken = await apiLogin(request, 'coordinador', 'coordinador1234');
    const cliente = await apiPost(request, adminToken, '/clientes', {
      nombre: `Cliente DOCV ${sufijo}`, identificacion: cedulaUnica(), estado: 'Activo', porcentajeAnticipo: 0,
      telefono: '0999999999', direccion: 'Direccion E2E',
    });
    const camion = await apiPost(request, adminToken, '/vehiculos', {
      placa: placaUnica(), marca: 'Volvo Trucks', modelo: 'VNL 860', tipo: 'Tráiler', anio: 2022,
      color: 'Blanco', estado: 'Disponible', kilometraje: 1000, capacidad: 20000,
    });
    const conductor = await apiPost(request, adminToken, '/conductores', {
      nombres: `Conductor DOCV ${sufijo}`, identificacion: cedulaUnica(), telefono: '0999999999',
      licenciaNumero: `LICDV${sufijo}`, licenciaCategoria: 'E', licenciaVencimiento: '2030-01-01', estado: 'Disponible',
    });
    let viaje;

    try {
      // 1) Con todo vigente el viaje se programa (via API, como coordinador).
      viaje = await apiPost(request, coordToken, '/viajes', {
        vehiculoId: camion.id, conductorId: conductor.id, clienteId: cliente.id,
        origen: 'Quito', destino: 'Guayaquil', fechaSalida: `${isoEnDias(3)}T08:00:00`, estado: 'Programado', valorServicio: 500,
      });

      // 2) El administrador registra en la ficha del conductor un certificado medico vencido.
      await uiLogin(page, 'admin', 'admin1234');
      await irAlModulo(page, 'conductores');
      await page.locator('#conductorBuscar').fill(conductor.nombres);
      await page.locator('[data-ficha="conductor"][data-id="' + conductor.id + '"]').click();
      await expect(page.locator('#fichaModalOverlay')).toHaveClass(/open/);
      await expect(page.locator('#fichaCondDocLista')).toContainText('Sin documentos registrados');
      await page.locator('#fichaCondDocNuevo').click();
      await page.locator('#fichaCondDocTipo').selectOption('CERTIFICADO_MEDICO');
      await page.locator('#fichaCondDocVence').fill(isoEnDias(-2));
      await page.locator('#fichaCondDocGuardar').click();
      await expect(page.locator('#fichaCondDocForm')).toBeHidden();
      await expect(page.locator('#fichaCondDocLista .ficha-doc')).toHaveCount(1);
      await expect(page.locator('#fichaCondDocLista .ficha-doc').first()).toContainText('Certificado médico');
      await expect(page.locator('#fichaCondDocLista .ficha-doc').first()).toContainText('Vencido hace 2 días');
      await evidencia(page, 'CP-24-documentos-conductor-ficha');
      await page.locator('#fichaCerrar').click();

      // 3) El coordinador ya no puede moverle la fecha al viaje: se revisan los documentos.
      const rechazo = await request.put(`${API_BASE}/viajes/${viaje.id}`, {
        headers: { Authorization: `Bearer ${coordToken}` },
        data: {
          vehiculoId: camion.id, conductorId: conductor.id, clienteId: cliente.id,
          origen: 'Quito', destino: 'Guayaquil', fechaSalida: `${isoEnDias(5)}T08:00:00`, estado: 'Programado', valorServicio: 500,
        },
      });
      expect(rechazo.status()).toBe(409);
      const mensaje = (await rechazo.json()).message;
      expect(mensaje).toContain('Certificado médico');
      expect(mensaje).toContain('pide al administrador');

      // 4) El administrador cambia la fecha del viaje existente: se le pide el motivo y queda registrado.
      await irAlModulo(page, 'viajes');
      await page.locator('#viajeBuscar').fill(camion.placa);
      const card = page.locator('#viajeGrid .item-card', { hasText: camion.placa });
      await expect(card).toBeVisible();
      await card.locator('button[data-action="editar"]').click();
      await expect(page.locator('#viajeModalOverlay')).toHaveClass(/open/);
      await page.locator('#viajeFechaSalida').fill(`${isoEnDias(4)}T09:30`);
      await page.locator('#viajeForm button[type="submit"]').click();
      const dialogo = page.locator('.modal-dialog', { hasText: 'Autorizar viaje con documentos vencidos' });
      await expect(dialogo).toBeVisible();
      await expect(dialogo).toContainText('Certificado médico');
      await dialogo.locator('textarea').fill('El conductor ya se hizo el examen, el certificado llega mañana');
      await evidencia(page, 'CP-24-autorizar-documentos-vencidos');
      await dialogo.getByRole('button', { name: 'Autorizar y guardar' }).click();
      await expect(page.locator('#viajeModalOverlay')).not.toHaveClass(/open/);

      const guardado = await apiGet(request, adminToken, `/viajes/${viaje.id}`);
      expect(guardado.docsAutorizadoPor).toBe('admin');
      expect(guardado.docsAutorizacionMotivo).toContain('certificado llega mañana');
    } finally {
      await limpiar(request, adminToken, {
        viajes: [viaje?.id], vehiculos: [camion.id], conductores: [conductor.id], clientes: [cliente.id],
      });
    }
  });
});
