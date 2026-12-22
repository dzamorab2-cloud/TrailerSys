-- Control de combustible: cargas por camion (fecha, odometro, galones, precio,
-- total, estacion y conductor) con la foto del recibo opcional.
-- En desarrollo el backend crea todo solo (ddl-auto=update y
-- FacturacionAuditoriaInitializer); este script es el equivalente manual para
-- bases con ddl-auto=validate (perfil "privilegiada" / produccion).
-- Idempotente: se puede ejecutar varias veces. Solo crea tablas nuevas: no
-- toca los datos existentes de vehiculos ni conductores.
\connect trailersys

BEGIN;

CREATE TABLE IF NOT EXISTS public.vehiculo_combustible (
    id                  bigserial PRIMARY KEY,
    vehiculo_id         bigint         NOT NULL REFERENCES public.vehiculos (id),
    conductor_id        bigint         REFERENCES public.conductores (id) ON DELETE SET NULL,
    fecha               date           NOT NULL,
    kilometraje         integer        NOT NULL,
    galones             numeric(10, 3) NOT NULL,
    unidad_registro     varchar(10)    NOT NULL DEFAULT 'GALONES',
    precio_galon        numeric(10, 3) NOT NULL,
    total               numeric(12, 2) NOT NULL,
    estacion            varchar(120),
    observacion         varchar(300),
    recibo_nombre       varchar(200),
    recibo_tipo         varchar(60),
    registrado_por      varchar(80),
    fecha_registro      timestamp(6)   NOT NULL DEFAULT now(),
    actualizado_por     varchar(80),
    fecha_actualizacion timestamp(6)
);

-- Sin negativos ni ceros (el backend valida lo mismo con mensajes claros).
DO $$ BEGIN
    ALTER TABLE public.vehiculo_combustible ADD CONSTRAINT ck_vehiculo_combustible_valores
        CHECK (kilometraje >= 0 AND galones > 0 AND precio_galon > 0 AND total > 0);
EXCEPTION WHEN duplicate_object THEN NULL; END $$;
DO $$ BEGIN
    ALTER TABLE public.vehiculo_combustible ADD CONSTRAINT ck_vehiculo_combustible_unidad
        CHECK (unidad_registro IN ('GALONES', 'LITROS'));
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

CREATE INDEX IF NOT EXISTS idx_vehiculo_combustible_vehiculo ON public.vehiculo_combustible (vehiculo_id, kilometraje);
CREATE INDEX IF NOT EXISTS idx_vehiculo_combustible_fecha ON public.vehiculo_combustible (fecha);
-- Dos cargas del mismo camion no pueden marcar el mismo odometro.
CREATE UNIQUE INDEX IF NOT EXISTS ux_vehiculo_combustible_odometro
    ON public.vehiculo_combustible (vehiculo_id, kilometraje);

-- Recibo: tabla aparte y sin auditoria.
CREATE TABLE IF NOT EXISTS public.vehiculo_combustible_recibos (
    id        bigserial PRIMARY KEY,
    carga_id  bigint NOT NULL UNIQUE REFERENCES public.vehiculo_combustible (id),
    contenido bytea  NOT NULL
);

CREATE OR REPLACE TRIGGER trg_auditar AFTER INSERT OR DELETE OR UPDATE ON public.vehiculo_combustible
    FOR EACH ROW EXECUTE FUNCTION public.trailersys_registrar_auditoria();

GRANT SELECT ON public.vehiculo_combustible, public.vehiculo_combustible_recibos TO trailersys_lectura;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.vehiculo_combustible, public.vehiculo_combustible_recibos
    TO trailersys_operacion;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO trailersys_operacion;

COMMIT;
