package com.trailersys.backend.ficha;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.trailersys.backend.common.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ficha completa de un camion o de un conductor (la vista "Ver ficha" de
 * Vehiculos y Conductores):
 *
 *  GET /api/vehiculos/{id}/ficha
 *      datos del camion, conductor asignado, viajes y km (total, del año y
 *      por mes), mantenimientos (cantidad, gasto, proximo servicio, gasto por
 *      mes y los ultimos registros) y los ultimos viajes.
 *
 *  GET /api/conductores/{id}/ficha
 *      datos del conductor y su licencia, camion asignado, viajes y km
 *      (total, del año y por mes), clientes con los que mas viaja y los
 *      ultimos viajes.
 *
 * Los "km" son la distancia de la ruta de los viajes Finalizados. Las series
 * por mes cubren los ultimos 12 meses (incluido el actual).
 */
@RestController
public class FichaController {

    static final int ULTIMOS = 10;

    private final JdbcTemplate jdbc;

    public FichaController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Mes(String etiqueta, long viajes, double km, double gasto) {
    }

    public record ViajeFila(Long id, String origen, String destino, String estado, LocalDateTime fechaSalida,
            Double km, String vehiculo, String conductor, String cliente) {
    }

    public record MantenimientoFila(Long id, LocalDate fecha, String tipo, String descripcion, Double costo,
            Integer kilometraje, LocalDate proximoServicio) {
    }

    public record Resumen(long viajes, long finalizados, long cancelados, long enCurso, double km, double kmAnio,
            LocalDateTime ultimoViaje) {
    }

    public record FichaVehiculo(Map<String, Object> vehiculo, Map<String, Object> conductor, Resumen resumen,
            long mantenimientos, long preventivos, long correctivos, double gastoTotal, double gastoAnio,
            LocalDate proximoServicio, long diasProximoServicio, List<Mes> porMes,
            List<MantenimientoFila> ultimosMantenimientos, List<ViajeFila> ultimosViajes) {
    }

    public record ClienteFrecuente(String nombre, long viajes) {
    }

    public record FichaConductor(Map<String, Object> conductor, Long diasLicencia, Map<String, Object> vehiculo,
            Resumen resumen, long vehiculosUsados, List<Mes> porMes, List<ClienteFrecuente> clientesFrecuentes,
            List<ViajeFila> ultimosViajes) {
    }

    @GetMapping("/api/vehiculos/{id}/ficha")
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR','MANTENIMIENTO')")
    public FichaVehiculo vehiculo(@PathVariable Long id) {
        Map<String, Object> v = uno("""
                SELECT id, placa, marca, modelo, tipo, anio, color, estado, kilometraje, capacidad
                FROM vehiculos WHERE id = ?""", id);
        Map<String, Object> conductor = jdbc.queryForList(
                "SELECT id, nombres, telefono, estado FROM conductores WHERE vehiculo_id = ? ORDER BY id LIMIT 1", id)
                .stream().findFirst().map(FichaController::claves).orElse(null);
        if (conductor == null) {
            // Sin asignacion fija: el conductor del viaje activo del camion, si lo hay.
            conductor = jdbc.queryForList("""
                    SELECT c.id, c.nombres, c.telefono, c.estado FROM viajes v JOIN conductores c ON c.id = v.conductor_id
                    WHERE v.vehiculo_id = ? AND v.estado IN ('EN_CURSO','PROGRAMADO')
                    ORDER BY v.fecha_salida DESC LIMIT 1""", id)
                    .stream().findFirst().map(FichaController::claves).orElse(null);
            if (conductor != null) {
                conductor.put("enViaje", true);
            }
        }

        LocalDate hoy = LocalDate.now();
        LocalDate primerMes = hoy.withDayOfMonth(1).minusMonths(11);
        long[] viajesMes = new long[12];
        double[] kmMes = new double[12];
        double[] gastoMes = new double[12];
        Resumen resumen = resumen("vehiculo_id", id, primerMes, viajesMes, kmMes);

        Object[] m = new Object[6];
        jdbc.query("""
                SELECT count(*), SUM(CASE WHEN tipo = 'PREVENTIVO' THEN 1 ELSE 0 END),
                       SUM(CASE WHEN tipo = 'CORRECTIVO' THEN 1 ELSE 0 END), COALESCE(SUM(costo), 0),
                       COALESCE(SUM(CASE WHEN fecha >= ? THEN costo ELSE 0 END), 0), MAX(proximo_servicio)
                FROM mantenimientos WHERE vehiculo_id = ?""", rs -> {
                    m[0] = rs.getLong(1);
                    m[1] = rs.getLong(2);
                    m[2] = rs.getLong(3);
                    m[3] = rs.getDouble(4);
                    m[4] = rs.getDouble(5);
                    m[5] = rs.getDate(6) == null ? null : rs.getDate(6).toLocalDate();
                }, Date.valueOf(hoy.withDayOfYear(1)), id);
        jdbc.query("""
                SELECT EXTRACT(YEAR FROM fecha), EXTRACT(MONTH FROM fecha), COALESCE(SUM(costo), 0)
                FROM mantenimientos WHERE vehiculo_id = ? AND fecha >= ?
                GROUP BY EXTRACT(YEAR FROM fecha), EXTRACT(MONTH FROM fecha)""", rs -> {
                    int i = indiceMes(primerMes, rs.getInt(1), rs.getInt(2));
                    if (i >= 0) {
                        gastoMes[i] += rs.getDouble(3);
                    }
                }, id, Date.valueOf(primerMes));
        List<MantenimientoFila> ultimosMant = jdbc.query("""
                SELECT id, fecha, tipo, descripcion, costo, kilometraje, proximo_servicio
                FROM mantenimientos WHERE vehiculo_id = ? ORDER BY fecha DESC, id DESC LIMIT ?""",
                (rs, n) -> new MantenimientoFila(rs.getLong(1), fecha(rs.getDate(2)), rs.getString(3), rs.getString(4),
                        (Double) rs.getObject(5, Double.class), (Integer) rs.getObject(6, Integer.class), fecha(rs.getDate(7))),
                id, ULTIMOS);
        LocalDate proximo = (LocalDate) m[5];
        return new FichaVehiculo(v, conductor, resumen, (Long) m[0], (Long) m[1], (Long) m[2],
                redondear((Double) m[3]), redondear((Double) m[4]), proximo,
                proximo == null ? 0 : ChronoUnit.DAYS.between(hoy, proximo),
                meses(primerMes, viajesMes, kmMes, gastoMes), ultimosMant, ultimosViajes("v.vehiculo_id", id));
    }

    @GetMapping("/api/conductores/{id}/ficha")
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
    public FichaConductor conductor(@PathVariable Long id) {
        Map<String, Object> c = uno("""
                SELECT id, nombres, identificacion, telefono, correo, estado, licencia_numero, licencia_categoria,
                       licencia_vencimiento, fecha_nacimiento, vehiculo_id
                FROM conductores WHERE id = ?""", id);
        Object vehiculoId = c.get("vehiculo_id");
        Map<String, Object> vehiculo = vehiculoId == null ? null : jdbc.queryForList(
                "SELECT id, placa, marca, modelo, tipo, estado FROM vehiculos WHERE id = ?", vehiculoId)
                .stream().findFirst().map(FichaController::claves).orElse(null);
        if (vehiculo == null) {
            vehiculo = jdbc.queryForList("""
                    SELECT ve.id, ve.placa, ve.marca, ve.modelo, ve.tipo, ve.estado FROM viajes v JOIN vehiculos ve ON ve.id = v.vehiculo_id
                    WHERE v.conductor_id = ? AND v.estado IN ('EN_CURSO','PROGRAMADO')
                    ORDER BY v.fecha_salida DESC LIMIT 1""", id)
                    .stream().findFirst().map(FichaController::claves).orElse(null);
            if (vehiculo != null) {
                vehiculo.put("enViaje", true);
            }
        }
        LocalDate hoy = LocalDate.now();
        Object venc = c.get("licencia_vencimiento");
        LocalDate vence = venc instanceof LocalDate ld ? ld : null;
        Long diasLicencia = vence == null ? null : ChronoUnit.DAYS.between(hoy, vence);

        LocalDate primerMes = hoy.withDayOfMonth(1).minusMonths(11);
        long[] viajesMes = new long[12];
        double[] kmMes = new double[12];
        Resumen resumen = resumen("conductor_id", id, primerMes, viajesMes, kmMes);
        Long usados = jdbc.queryForObject("SELECT count(DISTINCT vehiculo_id) FROM viajes WHERE conductor_id = ?", Long.class, id);
        List<ClienteFrecuente> clientes = jdbc.query("""
                SELECT cl.nombre, count(*) AS n FROM viajes v JOIN clientes cl ON cl.id = v.cliente_id
                WHERE v.conductor_id = ? AND v.estado <> 'CANCELADO'
                GROUP BY cl.id, cl.nombre ORDER BY n DESC, cl.nombre LIMIT 3""",
                (rs, n) -> new ClienteFrecuente(rs.getString(1), rs.getLong(2)), id);
        return new FichaConductor(c, diasLicencia, vehiculo, resumen, usados == null ? 0 : usados,
                meses(primerMes, viajesMes, kmMes, new double[12]), clientes, ultimosViajes("v.conductor_id", id));
    }

    /** Totales de viajes y km, y viajes/km por mes, de un vehiculo o conductor. */
    private Resumen resumen(String columna, Long id, LocalDate primerMes, long[] viajesMes, double[] kmMes) {
        LocalDate hoy = LocalDate.now();
        Object[] r = new Object[7];
        jdbc.query("""
                SELECT count(*), SUM(CASE WHEN estado = 'FINALIZADO' THEN 1 ELSE 0 END),
                       SUM(CASE WHEN estado = 'CANCELADO' THEN 1 ELSE 0 END),
                       SUM(CASE WHEN estado = 'EN_CURSO' THEN 1 ELSE 0 END),
                       COALESCE(SUM(CASE WHEN estado = 'FINALIZADO' THEN ruta_distancia_km ELSE 0 END), 0),
                       COALESCE(SUM(CASE WHEN estado = 'FINALIZADO' AND fecha_salida >= ? THEN ruta_distancia_km ELSE 0 END), 0),
                       MAX(CASE WHEN estado <> 'CANCELADO' THEN fecha_salida END)
                FROM viajes WHERE %s = ?""".formatted(columna), rs -> {
                    r[0] = rs.getLong(1);
                    r[1] = rs.getLong(2);
                    r[2] = rs.getLong(3);
                    r[3] = rs.getLong(4);
                    r[4] = rs.getDouble(5);
                    r[5] = rs.getDouble(6);
                    Timestamp t = rs.getTimestamp(7);
                    r[6] = t == null ? null : t.toLocalDateTime();
                }, Timestamp.valueOf(hoy.withDayOfYear(1).atStartOfDay()), id);
        jdbc.query("""
                SELECT EXTRACT(YEAR FROM fecha_salida), EXTRACT(MONTH FROM fecha_salida), count(*),
                       COALESCE(SUM(CASE WHEN estado = 'FINALIZADO' THEN ruta_distancia_km ELSE 0 END), 0)
                FROM viajes WHERE %s = ? AND estado <> 'CANCELADO' AND fecha_salida >= ?
                GROUP BY EXTRACT(YEAR FROM fecha_salida), EXTRACT(MONTH FROM fecha_salida)""".formatted(columna), rs -> {
                    int i = indiceMes(primerMes, rs.getInt(1), rs.getInt(2));
                    if (i >= 0) {
                        viajesMes[i] += rs.getLong(3);
                        kmMes[i] += rs.getDouble(4);
                    }
                }, id, Timestamp.valueOf(primerMes.atStartOfDay()));
        long total = (Long) r[0] - (Long) r[2];
        return new Resumen(total, (Long) r[1], (Long) r[2], (Long) r[3], redondear((Double) r[4]),
                redondear((Double) r[5]), (LocalDateTime) r[6]);
    }

    private List<ViajeFila> ultimosViajes(String filtro, Long id) {
        return jdbc.query("""
                SELECT v.id, v.origen, v.destino, v.estado, v.fecha_salida, v.ruta_distancia_km,
                       ve.placa, co.nombres, cl.nombre
                FROM viajes v
                LEFT JOIN vehiculos ve ON ve.id = v.vehiculo_id
                LEFT JOIN conductores co ON co.id = v.conductor_id
                LEFT JOIN clientes cl ON cl.id = v.cliente_id
                WHERE %s = ? ORDER BY v.fecha_salida DESC, v.id DESC LIMIT ?""".formatted(filtro),
                (rs, n) -> new ViajeFila(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toLocalDateTime(),
                        (Double) rs.getObject(6, Double.class), rs.getString(7), rs.getString(8), rs.getString(9)),
                id, ULTIMOS);
    }

    private Map<String, Object> uno(String sql, Long id) {
        List<Map<String, Object>> filas = jdbc.queryForList(sql, id);
        if (filas.isEmpty()) {
            throw new ResourceNotFoundException("No existe el registro " + id);
        }
        return claves(filas.get(0));
    }

    /** Nombres de columna en minusculas (H2 los devuelve en mayusculas). */
    private static Map<String, Object> claves(Map<String, Object> fila) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        fila.forEach((k, v) -> m.put(k.toLowerCase(Locale.ROOT), v instanceof Date d ? d.toLocalDate() : v));
        return m;
    }

    private static int indiceMes(LocalDate primerMes, int anio, int mes) {
        int i = (anio - primerMes.getYear()) * 12 + mes - primerMes.getMonthValue();
        return i >= 0 && i < 12 ? i : -1;
    }

    private static List<Mes> meses(LocalDate primerMes, long[] viajes, double[] km, double[] gasto) {
        Locale es = Locale.forLanguageTag("es-EC");
        List<Mes> lista = new ArrayList<>(12);
        for (int i = 0; i < 12; i++) {
            LocalDate mes = primerMes.plusMonths(i);
            String nombre = mes.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, es).replace(".", "");
            lista.add(new Mes(Character.toUpperCase(nombre.charAt(0)) + nombre.substring(1) + " " + (mes.getYear() % 100),
                    viajes[i], redondear(km[i]), redondear(gasto[i])));
        }
        return lista;
    }

    private static LocalDate fecha(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    private static double redondear(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
