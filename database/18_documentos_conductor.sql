-- Documentos con vencimiento de cada conductor (certificado medico, examen
-- psicosensometrico, record policial, curso de manejo u otro), con su archivo
-- escaneado. Tambien guarda en viajes quien autorizo salir con documentos
-- vencidos (camion o conductor) y por que.
-- En desarrollo el backend crea todo solo (ddl-auto=update y
-- FacturacionAuditoriaInitializer); este script es el equivalente manual para
-- bases con ddl-auto=validate (perfil "privilegiada" / produccion).
-- Idempotente: se puede ejecutar varias veces. Solo crea tablas nuevas: no
-- toca ni cambia los datos existentes de conductores ni viajes.
\connect trailersys

BEGIN;

CREATE TABLE IF NOT EXISTS public.conductor_documentos (
    id                  bigserial PRIMARY KEY,
    conductor_id         bigint       NOT NULL REFERENCES public.conductores (id),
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
    ALTER TABLE public.conductor_documentos ADD CONSTRAINT ck_conductor_documentos_fechas
        CHECK (fecha_emision IS NULL OR fecha_vencimiento > fecha_emision);
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

CREATE INDEX IF NOT EXISTS idx_conductor_documentos_conductor ON public.conductor_documentos (conductor_id);
CREATE INDEX IF NOT EXISTS idx_conductor_documentos_vencimiento ON public.conductor_documentos (fecha_vencimiento);
-- Un certificado medico, un examen... por conductor ("Otro documento" se puede repetir).
CREATE UNIQUE INDEX IF NOT EXISTS ux_conductor_documentos_tipo
    ON public.conductor_documentos (conductor_id, tipo) WHERE tipo <> 'OTRO';

-- Archivo escaneado: tabla aparte y sin auditoria (para no copiar PDFs en la
-- tabla de auditoria cada vez que se renueva un documento).
CREATE TABLE IF NOT EXISTS public.conductor_documento_archivos (
    id           bigserial PRIMARY KEY,
    documento_id bigint NOT NULL UNIQUE REFERENCES public.conductor_documentos (id),
    contenido    bytea  NOT NULL
);

-- Autorizacion del administrador para salir con documentos vencidos
ALTER TABLE public.viajes ADD COLUMN IF NOT EXISTS docs_autorizacion_motivo varchar(300);
ALTER TABLE public.viajes ADD COLUMN IF NOT EXISTS docs_autorizado_por varchar(80);
ALTER TABLE public.viajes ADD COLUMN IF NOT EXISTS docs_autorizado_en timestamp(6);

-- Auditoria (quien registro o renovo cada documento y con que fechas)
CREATE OR REPLACE TRIGGER trg_auditar AFTER INSERT OR DELETE OR UPDATE ON public.conductor_documentos
    FOR EACH ROW EXECUTE FUNCTION public.trailersys_registrar_auditoria();

-- Permisos de los roles de grupo (ver 01_roles_privileges.sql)
GRANT SELECT ON public.conductor_documentos, public.conductor_documento_archivos TO trailersys_lectura;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.conductor_documentos, public.conductor_documento_archivos
    TO trailersys_operacion;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO trailersys_operacion;

COMMIT;
