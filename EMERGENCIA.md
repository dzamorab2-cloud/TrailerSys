# Plan de emergencia de TrailerSys

Qué hacer si roban una clave, si ves movimientos raros en la app o si
sospechas que alguien entró sin permiso. Los pasos van en orden: primero
se corta el acceso y después se revisa qué pasó. Si tienes poco tiempo, haz
los pasos 1 a 4; con eso ya nadie puede seguir dentro.

> El repositorio de GitHub es **público**: cualquiera puede leer el código.
> Por eso ninguna clave real está en el código. Todas viven como variables
> en Render. Nunca pegues una clave en un archivo del repo, en un issue o en
> un commit.

## Hacer hoy (antes de que pase algo)

- [ ] Activar la verificación en dos pasos (2FA) en GitHub:
      https://github.com/settings/security
- [ ] Activar 2FA en Render: https://dashboard.render.com/settings
- [ ] Activar 2FA en Neon (configuración de la cuenta en
      https://console.neon.tech). Si entras a Neon con tu cuenta de GitHub o
      Google, el 2FA de esa cuenta es el que te protege.
- [ ] Guardar los códigos de recuperación de cada 2FA fuera de la PC (papel
      o gestor de contraseñas).
- [ ] Usar un administrador de la app con nombre distinto de "admin" y una
      clave de 12 caracteres o más que no uses en otro sitio.
- [ ] Tener un respaldo completo reciente guardado fuera del servidor.

## Si roban una clave o sospechas un ataque

### 1. Sacar a todos de la app (1 minuto)

Elige según el caso:

- **Sospecha sobre una cuenta**: en la app, *Configuración > Usuarios y
  acceso*, botón *Cerrar sesiones* (icono de salida) en la fila de esa
  persona. Sale de todos sus dispositivos al instante. Si además la
  desactivas o le cambias la clave, la sesión se cierra sola.
- **No sabes qué cuentas están comprometidas**: botón *Cerrar todas las
  sesiones* en la misma pantalla. Saca a todos menos a ti.
- **No puedes entrar a la app, o crees que robaron el JWT_SECRET**: cambia la
  variable `JWT_SECRET` en Render (paso 2). Eso invalida todas las
  sesiones, incluida la tuya.

### 2. Cambiar JWT_SECRET en Render (2 minutos)

`JWT_SECRET` es la clave con la que la app firma las sesiones. Quien la
tenga puede fabricar una sesión de administrador.

1. Entra a https://dashboard.render.com, abre el servicio **trailersys** y
   ve a *Environment*.
2. En `JWT_SECRET` pulsa *Generate* (o pega un valor nuevo de 64 caracteres
   o más). Para generarlo en tu PC con PowerShell:

   ```powershell
   $b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
   ```

3. Guarda los cambios. Render reinicia la app y todas las sesiones
   anteriores dejan de servir. Cada usuario tendrá que volver a iniciar
   sesión.

### 3. Cambiar la contraseña de la base de datos en Neon (3 minutos)

1. Entra a https://console.neon.tech, abre el proyecto **trailersys**.
2. En la rama principal, sección de roles (*Roles*), busca el usuario de la
   base y usa *Reset password*. Copia la contraseña nueva: Neon la muestra
   una sola vez.
3. En Render, servicio **trailersys** > *Environment*, cambia `DB_PASSWORD`
   por la nueva y guarda. La app se reinicia con la clave nueva.
4. Si usabas la cadena de conexión de Neon en otro lugar (tu PC, un script
   de respaldo), actualízala también.

### 4. Cambiar la clave del administrador (1 minuto)

En la app, *Configuración*, sección para cambiar tu contraseña. Al
cambiarla se cierran tus sesiones en los demás dispositivos.

Si alguien cambió tu clave y ya no puedes entrar, otro administrador puede
ponerte una nueva desde *Usuarios y acceso*. Si eras el único, avisa: hay
que hacerlo desde la base de datos con un respaldo previo.

Las variables `ADMIN_USUARIO` y `ADMIN_PASSWORD` de Render solo se usan la
primera vez que arranca la app con la base vacía. Cambiarlas después no
cambia la clave de nadie.

### 5. Revisar y cerrar sesiones en GitHub, Render y Neon (5 minutos)

- **GitHub**
  - Sesiones abiertas: https://github.com/settings/sessions (cierra las que
    no reconozcas).
  - Registro de seguridad: https://github.com/settings/security-log
  - Cambia tu contraseña: https://github.com/settings/security
- **Render**: cambia tu contraseña y revisa los miembros del equipo y las
  claves de API en https://dashboard.render.com/settings. Si entras con
  GitHub o Google, cambia la clave de esa cuenta.
- **Neon**: cambia tu contraseña y revisa las claves de API en la
  configuración de la cuenta (https://console.neon.tech). Si entras con
  GitHub o Google, cambia la clave de esa cuenta.

### 6. Revocar tokens y claves de despliegue de GitHub (3 minutos)

Con un token o una clave SSH alguien puede subir código al repo, y Render
publica solo lo que llega a `master` (`autoDeploy`).

- Tokens personales: https://github.com/settings/tokens y
  https://github.com/settings/personal-access-tokens. Borra los que no
  uses.
- Claves SSH de tu cuenta: https://github.com/settings/keys
- Aplicaciones con acceso a tu cuenta: https://github.com/settings/applications
- Claves de despliegue del repo:
  https://github.com/dzamorab2-cloud/TrailerSys/settings/keys
- Revisa los últimos commits de `master` en
  https://github.com/dzamorab2-cloud/TrailerSys/commits/master. Si hay uno
  que no hiciste, desactiva el *Auto-Deploy* en Render antes de seguir.

### 7. Revisar qué pasó en la app

En la app, módulo *Auditoría* (solo administrador). Ahí queda cada alta,
cambio y borrado con el usuario que lo hizo y la fecha. Filtra por tabla
(`usuarios`, `facturas`, `pagos`, `viajes`) y busca:

- usuarios creados o con rol cambiado que no reconozcas,
- facturas o pagos anulados o modificados,
- borrados masivos.

Los cierres de sesión también quedan: una fila de `usuarios` por cuenta,
con el nombre del administrador que pulsó el botón.

### 8. Restaurar un respaldo (si hubo daño en los datos)

Haz esto solo si se borraron o cambiaron datos y no se pueden corregir a
mano.

1. Elige el respaldo completo más reciente **anterior** al ataque.
2. Restáuralo primero en una base aparte (por defecto `trailersys_restore`)
   y revisa ahí que los datos estén bien:

   ```powershell
   ./database/restore.ps1 -Backup ./database/backups/trailersys_AAAAMMDD_HHMMSS.dump
   ```

3. Solo cuando estés seguro, reemplaza la base real con `-Replace`. Esto
   borra la base indicada y la recrea desde el respaldo.
4. En Neon también puedes volver la base a un momento anterior (las últimas
   6 horas en el plan gratis) desde la sección de restauración del
   proyecto. Neon guarda el estado de antes de restaurar, así que se puede
   deshacer.

### 9. Después

- Anota qué pasó, cuándo te diste cuenta y qué cambiaste.
- Si la app tiene clientes con datos reales y hubo acceso a ellos, avísales.
- Revisa por dónde entraron (una clave repetida, un token olvidado, una
  librería vieja) y corrígelo antes de volver a la normalidad.

## Dónde está cada secreto

| Secreto | Para qué sirve | Dónde se cambia |
|---|---|---|
| `JWT_SECRET` | Firma las sesiones de la app | Render > trailersys > Environment |
| `DB_PASSWORD` | Contraseña de la base en Neon | Neon (Reset password) y luego Render |
| `DB_USUARIO`, `DB_HOST` | Usuario y servidor de la base | Neon y Render |
| `ADMIN_USUARIO`, `ADMIN_PASSWORD` | Primer administrador, solo con la base vacía | Render (cambiarlas después no afecta) |
| Clave de cada usuario de la app | Entrar a TrailerSys | La app (Configuración) |
| Cuenta de GitHub | Código y despliegue automático | github.com/settings/security |
| Cuentas de Render y Neon | Servidor y base de datos | Su panel de configuración |

En la PC de desarrollo la clave de PostgreSQL local y el `JWT_SECRET` de
desarrollo están en `.env` o en las variables de entorno. Ese archivo nunca
se sube a GitHub (está en `.gitignore`).
