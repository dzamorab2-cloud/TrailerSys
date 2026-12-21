-- Anticipo con proforma: proformas por viaje, anticipos (pagos adelantados,
-- con forma de pago, banco y comprobante) y % de anticipo por cliente.
-- En desarrollo el backend crea todo solo (ddl-auto=update y
-- FacturacionAuditoriaInitializer); este script es el equivalente manual para
-- bases con ddl-auto=validate (perfil "privilegiada" / produccion).
-- Idempotente: se puede ejecutar varias veces.
--
-- Migracion cuidadosa: NO crea proformas para los viajes existentes. Los
-- viajes sin proforma (programados, en curso o finalizados antes de esta
-- regla) no se bloquean ni cambian; la regla del anticipo minimo solo aplica
-- a los viajes que se programen con valor del servicio desde ahora.
\connect trailersys

BEGIN;

ALTER TABLE public.clientes
    ADD COLUMN IF NOT EXISTS porcentaje_anticipo integer;
DO $$ BEGIN
    ALTER TABLE public.clientes ADD CONSTRAINT ck_clientes_porcentaje_anticipo
        CHECK (porcentaje_anticipo IS NULL OR porcentaje_anticipo BETWEEN 0 AND 100);
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

CREATE TABLE IF NOT EXISTS public.proformas (
    id                      bigserial PRIMARY KEY,
    numero                  varchar(20) UNIQUE,
    viaje_id                bigint NOT NULL UNIQUE REFERENCES public.viajes (id),
    cliente_id              bigint NOT NULL REFERENCES public.clientes (id),
    subtotal                numeric(12, 2) NOT NULL CHECK (subtotal > 0),
    iva_porcentaje          numeric(5, 2) NOT NULL,
    iva                     numeric(12, 2) NOT NULL,
    total                   numeric(12, 2) NOT NULL,
    estado                  varchar(20) NOT NULL CHECK (estado IN ('VIGENTE', 'FACTURADA', 'ANULADA')),
    factura_id              bigint REFERENCES public.facturas (id),
    fecha_creacion          timestamp NOT NULL,
    creado_por              varchar(60),
    autorizada_sin_anticipo boolean NOT NULL DEFAULT false,
    motivo_autorizacion     varchar(500),
    autorizado_por          varchar(60),
    fecha_autorizacion      timestamp,
    motivo_anulacion        varchar(255),
    fecha_anulacion         timestamp
);
CREATE INDEX IF NOT EXISTS idx_proformas_cliente_estado ON public.proformas (cliente_id, estado);

CREATE TABLE IF NOT EXISTS public.anticipos (
    id                    bigserial PRIMARY KEY,
    numero                varchar(20) UNIQUE,
    proforma_id           bigint NOT NULL REFERENCES public.proformas (id),
    cliente_id            bigint NOT NULL REFERENCES public.clientes (id),
    fecha                 date NOT NULL,
    monto                 numeric(12, 2) NOT NULL CHECK (monto > 0),
    metodo                varchar(20) NOT NULL CHECK (metodo IN ('TRANSFERENCIA', 'DEPOSITO', 'CHEQUE', 'EFECTIVO', 'TARJETA')),
    banco                 varchar(80),
    referencia            varchar(120),
    estado                varchar(20) NOT NULL CHECK (estado IN ('POR_VERIFICAR', 'POR_COBRAR', 'CONFIRMADO', 'RECHAZADO')),
    reportado_por_cliente boolean NOT NULL DEFAULT false,
    tiene_comprobante     boolean NOT NULL DEFAULT false,
    observacion           varchar(500),
    registrado_por        varchar(60),
    fecha_registro        timestamp NOT NULL,
    verificado_por        varchar(60),
    fecha_verificacion    timestamp,
    motivo_rechazo        varchar(255),
    pago_id               bigint REFERENCES public.pagos (id)
);
CREATE INDEX IF NOT EXISTS idx_anticipos_proforma ON public.anticipos (proforma_id);
CREATE INDEX IF NOT EXISTS idx_anticipos_cliente_estado ON public.anticipos (cliente_id, estado);

-- Foto del comprobante: tabla aparte y sin auditoria (para no copiar imagenes
-- en la tabla de auditoria cada vez que cambia el estado del anticipo).
CREATE TABLE IF NOT EXISTS public.anticipo_comprobantes (
    id          bigserial PRIMARY KEY,
    anticipo_id bigint NOT NULL UNIQUE REFERENCES public.anticipos (id),
    imagen      text NOT NULL
);

-- Auditoria (quien registro, verifico, rechazo o autorizo una salida sin anticipo)
CREATE OR REPLACE TRIGGER trg_auditar AFTER INSERT OR DELETE OR UPDATE ON public.proformas
    FOR EACH ROW EXECUTE FUNCTION public.trailersys_registrar_auditoria();
CREATE OR REPLACE TRIGGER trg_auditar AFTER INSERT OR DELETE OR UPDATE ON public.anticipos
    FOR EACH ROW EXECUTE FUNCTION public.trailersys_registrar_auditoria();

-- Permisos de los roles de grupo (ver 01_roles_privileges.sql)
GRANT SELECT ON public.proformas, public.anticipos, public.anticipo_comprobantes TO trailersys_lectura;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.proformas, public.anticipos, public.anticipo_comprobantes TO trailersys_operacion;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO trailersys_operacion;

COMMIT;
