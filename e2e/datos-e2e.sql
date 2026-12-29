-- =====================================================================
-- Datos minimos para la suite E2E en la base de PRUEBAS trailersys_e2e.
-- Lo aplica correr-e2e-aislado.ps1 despues de que el backend creo las
-- tablas y las cuentas demo. Nunca se corre en "trailersys".
-- Se puede correr varias veces: solo agrega lo que falta.
-- =====================================================================
\set ON_ERROR_STOP on

DO $$
BEGIN
    IF current_database() NOT LIKE '%\_e2e' THEN
        RAISE EXCEPTION 'datos-e2e.sql solo se aplica en una base *_e2e (actual: %)', current_database();
    END IF;
END $$;

-- Bitacora de auditoria (la pantalla Auditoria y las pruebas la leen).
\ir ../database/02_auditoria_indices.sql
\ir ../database/13_auditoria_indice_fecha.sql

-- Un viaje FINALIZADO sin facturar: lo usa CP-14 (validaciones de la
-- factura). La prueba no guarda nada (bloquea las escrituras), asi que
-- este viaje sigue disponible para la proxima corrida.
INSERT INTO clientes (nombre, identificacion, telefono, direccion, estado)
SELECT 'Cliente E2E Facturacion', '0990000001001', '0990000001', 'Direccion E2E', 'ACTIVO'
WHERE NOT EXISTS (SELECT 1 FROM clientes WHERE identificacion = '0990000001001');

INSERT INTO vehiculos (placa, marca, modelo, tipo, anio, color, estado, kilometraje, capacidad)
SELECT 'EEE-0001', 'Volvo Trucks', 'VNL 860', 'Tráiler', 2022, 'Blanco', 'DISPONIBLE', 1000, 20000
WHERE NOT EXISTS (SELECT 1 FROM vehiculos WHERE placa = 'EEE-0001');

INSERT INTO conductores (nombres, identificacion, telefono, licencia_numero, licencia_categoria, licencia_vencimiento, estado)
SELECT 'Conductor E2E Facturacion', '0990000002', '0990000002', 'LICE2E0001', 'E', DATE '2030-01-01', 'DISPONIBLE'
WHERE NOT EXISTS (SELECT 1 FROM conductores WHERE identificacion = '0990000002');

INSERT INTO viajes (origen, destino, fecha_salida, estado, cliente_id, vehiculo_id, conductor_id,
                    entrega_confirmada, entrega_validada, entrega_confirmada_cliente,
                    fecha_entrega_confirmada, confirmado_por)
SELECT 'Quito', 'Guayaquil', now() - interval '10 days', 'FINALIZADO',
       (SELECT id FROM clientes WHERE identificacion = '0990000001001'),
       (SELECT id FROM vehiculos WHERE placa = 'EEE-0001'),
       (SELECT id FROM conductores WHERE identificacion = '0990000002'),
       true, true, true, now() - interval '9 days', 'admin'
WHERE NOT EXISTS (SELECT 1 FROM viajes v JOIN clientes c ON c.id = v.cliente_id
                  WHERE c.identificacion = '0990000001001' AND v.estado = 'FINALIZADO');
