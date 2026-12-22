-- Documentos con vencimiento de cada camion (SOAT, matricula, revision tecnica,
-- permiso de operacion, poliza de seguro u otro), con su archivo escaneado.
-- En desarrollo el backend crea todo solo (ddl-auto=update y
-- FacturacionAuditoriaInitializer); este script es el equivalente manual para
-- bases con ddl-auto=validate (perfil "privilegiada" / produccion).
-- Idempotente: se puede ejecutar varias veces. Solo crea tablas nuevas: no
-- toca ni cambia los datos existentes de vehiculos.
\connect trailersys

BEGIN;

CREATE TABLE IF NOT EXISTS public.vehiculo_documentos (
    id                  bigserial PRIMARY KEY,
    vehiculo_id         bigint       NOT NULL REFERENCES public.vehiculos (id),
    tipo                varchar(30)  NOT NULL,
    nombre              varchar(80),
    numero              varchar(60),
    fecha_emision       date,
    fecha_vencimiento   date         NOT NULL,
    observacion         varchar(300),
    archivo_nombre      varchar(200),
    archivo_tipo        varchar(60),
    archivo_tamano      bigint,
    registrado_por      varchar(80),
    fecha_registro      timestamp(6) NOT NULL DEFAULT now(),
    actualizado_por     varchar(80),
    fecha_actualizacion timestamp(6)
);

DO $$ BEGIN
    ALTER TABLE public.vehiculo_documentos ADD CONSTRAINT ck_vehiculo_documentos_fechas
        CHECK (fecha_emision IS NULL OR fecha_vencimiento > fecha_emision);
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

CREATE INDEX IF NOT EXISTS idx_vehiculo_documentos_vehiculo ON public.vehiculo_documentos (vehiculo_id);
CREATE INDEX IF NOT EXISTS idx_vehiculo_documentos_vencimiento ON public.vehiculo_documentos (fecha_vencimiento);
-- Un SOAT, una matricula... por camion ("Otro documento" se puede repetir).
CREATE UNIQUE INDEX IF NOT EXISTS ux_vehiculo_documentos_tipo
    ON public.vehiculo_documentos (vehiculo_id, tipo) WHERE tipo <> 'OTRO';

-- Archivo escaneado: tabla aparte y sin auditoria (para no copiar PDFs en la
-- tabla de auditoria cada vez que se renueva un documento).
CREATE TABLE IF NOT EXISTS public.vehiculo_documento_archivos (
    id           bigserial PRIMARY KEY,
    documento_id bigint NOT NULL UNIQUE REFERENCES public.vehiculo_documentos (id),
    contenido    bytea  NOT NULL
);

-- Auditoria (quien registro o renovo cada documento y con que fechas)
CREATE OR REPLACE TRIGGER trg_auditar AFTER INSERT OR DELETE OR UPDATE ON public.vehiculo_documentos
    FOR EACH ROW EXECUTE FUNCTION public.trailersys_registrar_auditoria();

-- Permisos de los roles de grupo (ver 01_roles_privileges.sql)
GRANT SELECT ON public.vehiculo_documentos, public.vehiculo_documento_archivos TO trailersys_lectura;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.vehiculo_documentos, public.vehiculo_documento_archivos
    TO trailersys_operacion;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO trailersys_operacion;

COMMIT;
