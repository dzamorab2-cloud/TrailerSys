// @ts-check
const { test, expect } = require('@playwright/test');
const { uid, apiLogin, apiPost, uiLogin, irAlModulo, evidencia, limpiar, placaUnica } = require('./helpers');

const ADMIN_USER = 'admin';
const ADMIN_PASS = 'admin1234';

test.describe('Busqueda en catalogos', () => {
  test('CP-10 Buscar un vehiculo que NO esta en las primeras 24 filas igual aparece', async ({ page, request }) => {
    const sufijo = uid();
    const adminToken = await apiLogin(request, ADMIN_USER, ADMIN_PASS);

    const datosVehiculo = (placa) => ({
      placa, marca: 'Volvo Trucks', modelo: 'VNL 860', tipo: 'Tráiler', anio: 2022,
      color: 'Blanco', estado: 'Disponible', kilometraje: 1000, capacidad: 20000,
    });

    // /api/paginas/vehiculos ordena por id descendente (el mas nuevo primero):
    // se crea el vehiculo objetivo PRIMERO y despues 26 mas, de forma que
    // esos 26 (con id mayor) ocupen toda la primera pagina de 24 y el
    // objetivo quede fuera de ella. Este caso es, con diferencia, el que mas
    // filas deja atras (27 vehiculos por corrida) - de ahi que "vehiculoIds"
    // se arme completo desde el inicio, para poder limpiarlos a todos pase
    // lo que pase en el resto del test.
    const placaObjetivo = placaUnica();
    const vehiculoIds = [];
    try {
      const objetivo = await apiPost(request, adminToken, '/vehiculos', datosVehiculo(placaObjetivo));
      vehiculoIds.push(objetivo.id);

      const posteriores = Array.from({ length: 26 }, () => placaUnica()).filter((pl) => pl !== placaObjetivo);
      const creados = await Promise.all(posteriores.map((placa) => apiPost(request, adminToken, '/vehiculos', datosVehiculo(placa))));
      vehiculoIds.push(...creados.map((v) => v.id));

      await uiLogin(page, ADMIN_USER, ADMIN_PASS);
      await irAlModulo(page, 'vehiculos');

      // Sin buscar: la primera pagina (24 filas, orden por id desc) no deberia
      // incluir el objetivo, confirmando que la precondicion del caso es real.
      await expect(page.locator('.vehicle-card', { hasText: placaObjetivo })).toHaveCount(0);

      await page.locator('#vehiculoBuscar').fill(placaObjetivo);
      await expect(page.locator('.vehicle-card', { hasText: placaObjetivo })).toBeVisible();

      await evidencia(page, 'CP-10-busqueda-fuera-de-primeras-24');
    } finally {
      await limpiar(request, adminToken, { vehiculos: vehiculoIds });
    }
  });
});
