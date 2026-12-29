// @ts-check
const { test, expect } = require('@playwright/test');
const { uid, apiLogin, apiPost, uiLogin, irAlModulo, evidencia, limpiar } = require('./helpers');

const API_BASE = process.env.E2E_API_BASE || 'http://localhost:8080/api';

test.describe('Cierre de sesiones (plan de emergencia)', () => {
  test('CP-25 el administrador cierra las sesiones de un usuario y su token deja de servir al instante', async ({ page, request }) => {
    const sufijo = uid();
    const adminToken = await apiLogin(request, 'admin', 'admin1234');
    const username = `sesion${sufijo}`.toLowerCase();
    const usuario = await apiPost(request, adminToken, '/usuarios', {
      username, password: 'claveSesion123', nombre: `Usuario Sesion ${sufijo}`, rol: 'SUPERVISOR', activo: true,
    });

    try {
      // El usuario inicia sesion (como si fuera desde su celular) y su token funciona.
      const tokenUsuario = await apiLogin(request, username, 'claveSesion123');
      const antes = await request.get(`${API_BASE}/auth/me`, { headers: { Authorization: `Bearer ${tokenUsuario}` } });
      expect(antes.status()).toBe(200);

      await uiLogin(page, 'admin', 'admin1234');
      await irAlModulo(page, 'configuracion');
      await page.locator('[data-view="usuarios"]').click();
      await page.locator('#usuarioBuscar').fill(username);

      // El boton de emergencia existe; se abre y se cancela (pulsarlo sacaria
      // a todos los usuarios de la base local y a las demas pruebas).
      await page.locator('#btnCerrarTodasSesiones').click();
      await expect(page.locator('#confirmModalTitle')).toHaveText('Cerrar todas las sesiones');
      await expect(page.locator('#confirmModalText')).toContainText('Tu sesión sigue abierta');
      await page.locator('#confirmModalCancel').click();
      await expect(page.locator('#confirmModalOverlay')).not.toHaveClass(/\bopen\b/);

      // Cerrar sesiones del usuario desde su fila.
      await page.locator(`[data-close-sessions="${usuario.id}"]`).click();
      await expect(page.locator('#confirmModalText')).toContainText(`@${username} saldrá de la app en todos sus dispositivos`);
      await evidencia(page, 'CP-25-cerrar-sesiones-usuario');
      await page.locator('#confirmModalAccept').click();
      await expect(page.locator('.ui-toast')).toContainText(`Sesiones de @${username} cerradas`);

      // El token viejo ya no sirve; un login nuevo si.
      const despues = await request.get(`${API_BASE}/auth/me`, { headers: { Authorization: `Bearer ${tokenUsuario}` } });
      expect(despues.status()).toBe(401);
      const tokenNuevo = await apiLogin(request, username, 'claveSesion123');
      const otraVez = await request.get(`${API_BASE}/auth/me`, { headers: { Authorization: `Bearer ${tokenNuevo}` } });
      expect(otraVez.status()).toBe(200);

      // La sesion del administrador sigue abierta.
      await expect(page.locator('#usuariosBody')).toContainText(username);
    } finally {
      await limpiar(request, adminToken, { usuarios: [usuario.id] });
    }
  });
});
