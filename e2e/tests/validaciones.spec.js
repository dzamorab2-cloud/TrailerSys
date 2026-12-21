// @ts-check
const { test, expect } = require('@playwright/test');
const { uiLogin, irAlModulo, evidencia } = require('./helpers');

/**
 * Validaciones de los formularios en pantalla. Estos casos no guardan nada:
 * cada test bloquea cualquier escritura hacia la API (POST/PUT/PATCH/DELETE)
 * y comprueba que, con datos invalidos, la pantalla avisa y ni siquiera
 * intenta enviar.
 */
const ADMIN_USER = 'admin';
const ADMIN_PASS = 'admin1234';

async function bloquearEscrituras(page) {
  const intentos = [];
  await page.route('**/api/**', (route) => {
    const req = route.request();
    if (req.method() !== 'GET' && !req.url().endsWith('/auth/login')) {
      intentos.push(`${req.method()} ${req.url()}`);
      return route.abort();
    }
    return route.continue();
  });
  return intentos;
}

async function escribir(page, selector, texto) {
  await page.locator(selector).fill('');
  await page.locator(selector).click();
  await page.keyboard.type(texto);
}

const errorDe = (page, fieldId) => page.locator(`#${fieldId} .field-error`);

test.describe('Validaciones de formularios', () => {
  test('CP-11 Cliente: teléfono e identificación solo aceptan números y con el largo correcto', async ({ page }) => {
    const intentos = await bloquearEscrituras(page);
    await uiLogin(page, ADMIN_USER, ADMIN_PASS);
    await irAlModulo(page, 'clientes');
    await page.locator('#btnNuevoCliente').click();
    await expect(page.locator('#clienteModalOverlay')).toHaveClass(/open/);

    await escribir(page, '#clienteTelefono', '09ab12-34567890');
    await expect(page.locator('#clienteTelefono')).toHaveValue('0912345678');
    await escribir(page, '#clienteIdentificacion', '17x9001122330019');
    await expect(page.locator('#clienteIdentificacion')).toHaveValue('1790011223300');

    await page.locator('#clienteNombre').fill('Cliente Validación');
    await page.locator('#clienteDireccion').fill('Av. Prueba');
    await page.locator('#clienteIdentificacion').fill('17900112');
    await page.locator('#clienteTelefono').fill('0991234');
    await page.locator('#clienteCorreo').fill('correo-sin-arroba');
    await page.locator('#clienteForm button[type="submit"]').click();

    await expect(errorDe(page, 'fieldClienteIdentificacion')).toContainText('cédula de 10');
    await expect(errorDe(page, 'fieldClienteTelefono')).not.toBeEmpty();
    await expect(errorDe(page, 'fieldClienteCorreo')).not.toBeEmpty();
    await evidencia(page, 'CP-11-validacion-cliente');
    expect(intentos).toEqual([]);
  });

  test('CP-12 Conductor: celular debe empezar con 09, cédula de 10 dígitos y mayor de edad', async ({ page }) => {
    const intentos = await bloquearEscrituras(page);
    await uiLogin(page, ADMIN_USER, ADMIN_PASS);
    await irAlModulo(page, 'conductores');
    await page.locator('#btnNuevoConductor').click();
    await expect(page.locator('#conductorModalOverlay')).toHaveClass(/open/);

    await escribir(page, '#conductorIdentificacion', '09x123456789');
    await expect(page.locator('#conductorIdentificacion')).toHaveValue('0912345678');

    const hace15 = new Date();
    hace15.setFullYear(hace15.getFullYear() - 15);
    await page.locator('#conductorNombres').fill('Conductor Validación');
    await page.locator('#conductorIdentificacion').fill('091234');
    await page.locator('#conductorTelefono').fill('0221234567');
    await page.locator('#conductorLicenciaNumero').fill('LIC-VAL');
    await page.locator('#conductorLicenciaVencimiento').fill('2030-01-01');
    await page.locator('#conductorFechaNacimiento').fill(hace15.toLocaleDateString('en-CA'));
    await page.locator('#conductorForm button[type="submit"]').click();

    await expect(errorDe(page, 'fieldConductorIdentificacion')).toContainText('10 dígitos');
    await expect(errorDe(page, 'fieldConductorTelefono')).toContainText('09');
    await expect(errorDe(page, 'fieldConductorFechaNacimiento')).toContainText('18 años');
    await evidencia(page, 'CP-12-validacion-conductor');
    expect(intentos).toEqual([]);
  });

  test('CP-13 Vehículo: placa ABC-1234, sin kilometraje negativo y capacidad mayor a 0', async ({ page }) => {
    const intentos = await bloquearEscrituras(page);
    await uiLogin(page, ADMIN_USER, ADMIN_PASS);
    await irAlModulo(page, 'vehiculos');
    await page.locator('#btnNuevoVehiculo').click();
    await expect(page.locator('#vehiculoModalOverlay')).toHaveClass(/open/);

    await escribir(page, '#vehiculoKilometraje', '-150');
    await expect(page.locator('#vehiculoKilometraje')).toHaveValue('150');

    await page.locator('#vehiculoPlaca').fill('PBA1234');
    await page.locator('#vehiculoMarca').selectOption('Volvo Trucks');
    await page.locator('#vehiculoModelo').selectOption({ index: 1 });
    await page.locator('#vehiculoTipo').selectOption('Tráiler');
    await page.locator('#vehiculoAnio').fill('2022');
    await page.locator('#vehiculoColor').selectOption('Blanco');
    await page.locator('#vehiculoCapacidad').fill('0');
    await page.locator('#vehiculoForm button[type="submit"]').click();

    await expect(errorDe(page, 'fieldVehiculoPlaca')).toContainText('ABC-1234');
    await expect(errorDe(page, 'fieldVehiculoCapacidad')).toContainText('mayor a 0');
    await evidencia(page, 'CP-13-validacion-vehiculo');
    expect(intentos).toEqual([]);
  });

  test('CP-14 Factura: sin valores negativos ni en cero, IVA hasta 100% y crédito hasta 365 días', async ({ page }) => {
    const intentos = await bloquearEscrituras(page);
    await uiLogin(page, ADMIN_USER, ADMIN_PASS);
    await irAlModulo(page, 'facturacion');
    const primerCliente = page.locator('#facPorFacturar .fc-facturar-item').first();
    await expect(primerCliente).toBeVisible({ timeout: 30000 });
    await primerCliente.click();
    await expect(page.locator('#facturaModalOverlay')).toHaveClass(/open/);
    const montos = page.locator('#facturaViajesLista .factura-viaje input[type="number"]');
    await expect(montos.first()).toBeEnabled({ timeout: 20000 });

    await montos.first().click();
    await page.keyboard.press('Control+A');
    await page.keyboard.type('-200');
    await expect(montos.first()).not.toHaveValue(/-/);

    await montos.first().fill('0');
    await page.locator('#facturaGuardar').click();
    await expect(page.locator('#facturaViajesError')).toContainText('mayor a 0');

    await montos.evaluateAll((els) => els.forEach((el) => {
      el.value = '100';
      el.dispatchEvent(new Event('input', { bubbles: true }));
    }));
    await page.locator('#facturaIva').fill('150');
    await page.locator('#facturaDiasCredito').fill('400');
    await page.locator('#facturaGuardar').click();
    await expect(page.locator('#facturaIva').locator('xpath=ancestor::div[contains(@class,"field")][1]').locator('.field-error')).toContainText('entre 0 y 100');
    await expect(page.locator('#facturaDiasCredito').locator('xpath=ancestor::div[contains(@class,"field")][1]').locator('.field-error')).toContainText('365');
    await evidencia(page, 'CP-14-validacion-factura');
    expect(intentos).toEqual([]);
  });

  test('CP-15 Abono: no acepta monto negativo ni guardar sin cliente', async ({ page }) => {
    const intentos = await bloquearEscrituras(page);
    await uiLogin(page, ADMIN_USER, ADMIN_PASS);
    await irAlModulo(page, 'facturacion');
    await page.locator('#btnRegistrarAbono').click();
    await expect(page.locator('#abonoModalOverlay')).toHaveClass(/open/);

    await escribir(page, '#abonoMonto', '-40');
    await expect(page.locator('#abonoMonto')).toHaveValue('40');
    await page.locator('#abonoForm').evaluate((f) => /** @type {HTMLFormElement} */ (f).requestSubmit());
    await expect(errorDe(page, 'fieldAbonoCliente')).not.toBeEmpty();
    await evidencia(page, 'CP-15-validacion-abono');
    expect(intentos).toEqual([]);
  });
});
