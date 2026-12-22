# Publicar TrailerSys gratis (Render + Neon)

La app queda en internet con una dirección del tipo `https://trailersys.onrender.com`.
Render corre la app (API y pantallas en el mismo dominio) y Neon guarda la base de datos.
Ninguno de los dos pide tarjeta en el plan gratis.

**Límites del plan gratis:**
- Si nadie entra en 15 minutos, la app se duerme. La primera visita después tarda cerca de un minuto.
- Render da 512 MB de memoria. La app ya está ajustada para eso.
- La base de Neon tiene 1 GB, suficiente para una demostración.
- Los respaldos que se generan desde el módulo Respaldos se pierden cuando la app se duerme o se vuelve a desplegar. Para guardar copias, descárgalas desde la app.

La base en línea arranca vacía y en modo producción:
- No existen las cuentas de demostración (`admin/admin1234`, `coordinador/...`).
- Solo se crea el administrador que tú definas en el paso 3.

## 1. Base de datos en Neon

1. Entra a https://neon.com y crea una cuenta. Puedes entrar con tu GitHub.
2. Crea un proyecto llamado `trailersys`, con PostgreSQL 17 o superior. Si te deja elegir región, usa una de Estados Unidos (por ejemplo AWS US East).
3. En **Connect**, desactiva la opción *Connection pooling* y copia la cadena de conexión. Se ve así:

   ```
   postgresql://USUARIO:CLAVE@HOST/BASE?sslmode=require
   ```

   De ahí salen 4 datos para el paso 3:

   | Variable en Render | Parte de la cadena | Ejemplo |
   |---|---|---|
   | `DB_USUARIO` | lo que está antes de `:` | `neondb_owner` |
   | `DB_PASSWORD` | lo que está entre `:` y `@` | (la clave que te dio Neon) |
   | `DB_HOST` | lo que está entre `@` y `/` | `ep-xxxx.us-east-2.aws.neon.tech` |
   | `DB_NOMBRE` | lo que está entre `/` y `?` | `neondb` |

   No pegues la cadena en ningún archivo del proyecto ni en GitHub.

## 2. Servicio en Render

1. Entra a https://render.com y crea una cuenta con tu GitHub.
2. Ve a **New → Blueprint** y elige el repositorio `TrailerSys`. Render lee el archivo `render.yaml` y propone un servicio web llamado `trailersys`, de tipo Docker y en plan *Free*.

## 3. Variables que Render te va a pedir

| Variable | Qué poner |
|---|---|
| `DB_HOST`, `DB_NOMBRE`, `DB_USUARIO`, `DB_PASSWORD` | Los 4 datos de Neon del paso 1 |
| `ADMIN_USUARIO` | Tu usuario de administrador, por ejemplo `diego` (que no sea `admin`) |
| `ADMIN_PASSWORD` | Una clave tuya de al menos 10 caracteres. Guárdala bien: con ella entras la primera vez |

`JWT_SECRET` (la clave de las sesiones) la genera Render solo. Las demás variables ya vienen puestas en `render.yaml`.

Luego pulsa **Apply / Deploy**.

- La primera vez Render construye la imagen, lo que tarda entre 5 y 10 minutos.
- Con la CPU del plan gratis, la app tarda uno o dos minutos más en arrancar.
- Cuando el estado diga **Live**, abre la dirección `https://trailersys.onrender.com` (o la que te muestre Render) y entra con tu usuario y clave.

## 4. Después

- Cada vez que se suben cambios a la rama `master` de GitHub, Render vuelve a desplegar solo.
- Las tablas las crea la app al arrancar. No hay que ejecutar scripts en Neon.
- Los demás usuarios (coordinador, conductores, clientes) los creas desde **Usuarios** dentro de la app, con claves que tú elijas.
- Si la app no arranca, revisa **Logs** en Render. Lo más común es un dato de Neon mal copiado. Corrígelo en **Environment** y pulsa **Manual Deploy**.
