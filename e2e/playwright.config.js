// @ts-check
const { defineConfig, devices } = require('@playwright/test');

/**
 * Suite E2E del login de TrailerSys.
 *
 * Solo levanta el frontend estatico (dev/server.js, el mismo que documenta
 * el README de la raiz) en el puerto 5173. El backend Spring Boot (:8080)
 * y PostgreSQL se asumen corriendo aparte -- esta suite no los arranca ni
 * los detiene.
 */
module.exports = defineConfig({
  testDir: './tests',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  // La suite corre contra un backend real y una base con 250.000+ viajes.
  // Con muchos workers en paralelo, una busqueda contra la tabla grande puede
  // tardar mas que el timeout por defecto y hacer que una prueba falle de
  // forma intermitente (no por un defecto del sistema). Se reintenta 1 vez
  // antes de darla por fallida y se limita la concurrencia para no saturar
  // PostgreSQL.
  retries: 1,
  workers: process.env.CI ? 1 : 4,
  reporter: [['html', { open: 'never' }], ['list']],

  // 10 s (en vez de los 5 s por defecto) para expect(...).toBeVisible() y
  // demas aserciones con espera: da aire a las busquedas paginadas que el
  // backend resuelve sobre toda la tabla.
  expect: { timeout: 10_000 },

  use: {
    // E2E_PUERTO_FRONT lo fija correr-e2e-aislado.ps1 (frontend :5174 que
    // habla con el backend de pruebas). Sin el, la suite usa :5173 como antes.
    baseURL: `http://localhost:${process.env.E2E_PUERTO_FRONT || 5173}`,
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
  },

  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
  ],

  // Arranca "node ../dev/server.js .. 5173" (equivalente al "node dev/server.js . 5173"
  // que documenta el README, ejecutado desde e2e/) antes de correr los tests, y lo
  // reutiliza si ya esta corriendo en vez de fallar por puerto ocupado.
  webServer: {
    command: `node ../dev/server.js .. ${process.env.E2E_PUERTO_FRONT || 5173}`,
    url: `http://localhost:${process.env.E2E_PUERTO_FRONT || 5173}`,
    reuseExistingServer: true,
    timeout: 30_000,
  },
});
