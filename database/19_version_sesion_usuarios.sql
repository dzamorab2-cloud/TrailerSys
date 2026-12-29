-- Cierre de sesiones: version de sesion por usuario.
-- Cada token (JWT) lleva la version con la que se emitio; el backend lo
-- rechaza si la version de la cuenta ya cambio. Subirla cierra en el acto
-- todas las sesiones abiertas de esa cuenta (al desactivarla, cambiarle la
-- contraseña o el rol, o con los botones "Cerrar sesiones" / "Cerrar todas
-- las sesiones" de Configuracion > Usuarios y acceso).
-- En desarrollo el backend agrega la columna solo (ddl-auto=update); este
-- script es el equivalente manual para bases con ddl-auto=validate.
-- Idempotente y sin perdida de datos: solo agrega una columna con valor 0.
\connect trailersys

BEGIN;

ALTER TABLE public.usuarios
    ADD COLUMN IF NOT EXISTS version_sesion integer NOT NULL DEFAULT 0;

COMMENT ON COLUMN public.usuarios.version_sesion IS
    'Sube en 1 para invalidar todos los JWT emitidos antes a esta cuenta.';

COMMIT;
