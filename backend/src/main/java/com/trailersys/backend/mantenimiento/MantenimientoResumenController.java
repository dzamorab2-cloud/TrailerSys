package com.trailersys.backend.mantenimiento;

import java.sql.Date;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/mantenimientos/resumen: lo que muestra la cabecera de la
 * pantalla de Mantenimientos.
 *
 *  - Vehiculos con el servicio vencido, que vencen en 7 y en 30 dias, y al
 *    dia (por vehiculo: su "proximo servicio" es el mayor de sus registros).
 *  - Gasto del mes, del año y costo promedio por mantenimiento.
 *  - Gasto por mes de los ultimos 12 meses, preventivo vs correctivo.
 *  - Agenda: los vehiculos cuyo proximo servicio cae en los proximos 7 dias
 *    (los primeros 12 por fecha) y los vencidos mas recientes (hasta 6).
 */
@RestController
@RequestMapping("/api/mantenimientos")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','MANTENIMIENTO')")
public class MantenimientoResumenController {

    static final int MAX_AGENDA = 12;
    static final int MAX_VENCIDOS = 6;

    private final JdbcTemplate jdbc;

    public MantenimientoResumenController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record GastoMes(String etiqueta, double preventivo, double correctivo) {
    }

    public record ServicioAgenda(Long vehiculoId, String placa, String marca, String modelo, String estadoVehiculo,
            LocalDate proximoServicio) {
    }

    public record MantenimientosResumenResponse(long vencidos, long proximos7, long proximos30, long alDia,
            long sinProgramar, double gastoMes, double gastoAnio, double costoPromedio, long registrosMes,
            List<GastoMes> gastoPorMes, List<ServicioAgenda> estaSemana, List<ServicioAgenda> vencidosRecientes) {
    }

    private static final String ULTIMO_SERVICIO = """
            SELECT m.vehiculo_id AS vehiculo_id, MAX(m.proximo_servicio) AS proximo
            FROM mantenimientos m WHERE m.proximo_servicio IS NOT NULL GROUP BY m.vehiculo_id
            """;

    @GetMapping("/resumen")
    public MantenimientosResumenResponse resumen() {
        LocalDate hoy = LocalDate.now();
        Date dHoy = Date.valueOf(hoy);
        long[] c = new long[4];
        jdbc.query("""
                SELECT SUM(CASE WHEN t.proximo < ? THEN 1 ELSE 0 END),
                       SUM(CASE WHEN t.proximo >= ? AND t.proximo <= ? THEN 1 ELSE 0 END),
                       SUM(CASE WHEN t.proximo >= ? AND t.proximo <= ? THEN 1 ELSE 0 END),
                       count(*)
                FROM (%s) t
                """.formatted(ULTIMO_SERVICIO), rs -> {
                    c[0] = rs.getLong(1);
                    c[1] = rs.getLong(2);
                    c[2] = rs.getLong(3);
                    c[3] = rs.getLong(4);
                }, dHoy, dHoy, Date.valueOf(hoy.plusDays(7)), dHoy, Date.valueOf(hoy.plusDays(30)));
        Long vehiculos = jdbc.queryForObject("SELECT count(*) FROM vehiculos", Long.class);
        long conServicio = c[3];
        long sinProgramar = Math.max(0, (vehiculos == null ? 0 : vehiculos) - conServicio);
        long alDia = conServicio - c[0] - c[2];

        LocalDate primerMes = hoy.withDayOfMonth(1).minusMonths(11);
        double[] prev = new double[12];
        double[] corr = new double[12];
        jdbc.query("""
                SELECT EXTRACT(YEAR FROM fecha), EXTRACT(MONTH FROM fecha), tipo, COALESCE(SUM(costo), 0)
                FROM mantenimientos WHERE fecha >= ? AND fecha <= ?
                GROUP BY EXTRACT(YEAR FROM fecha), EXTRACT(MONTH FROM fecha), tipo
                """, rs -> {
                    int i = (rs.getInt(1) - primerMes.getYear()) * 12 + rs.getInt(2) - primerMes.getMonthValue();
                    if (i < 0 || i > 11) {
                        return;
                    }
                    if ("PREVENTIVO".equals(rs.getString(3))) {
                        prev[i] += rs.getDouble(4);
                    } else {
                        corr[i] += rs.getDouble(4);
                    }
                }, Date.valueOf(primerMes), dHoy);
        Locale es = Locale.forLanguageTag("es-EC");
        List<GastoMes> gastoPorMes = new ArrayList<>(12);
        for (int i = 0; i < 12; i++) {
            LocalDate mes = primerMes.plusMonths(i);
            String nombre = mes.getMonth().getDisplayName(TextStyle.SHORT, es).replace(".", "");
            gastoPorMes.add(new GastoMes(nombre.substring(0, 1).toUpperCase(es) + nombre.substring(1) + " " + (mes.getYear() % 100),
                    redondear(prev[i]), redondear(corr[i])));
        }

        double[] g = new double[4];
        jdbc.query("""
                SELECT COALESCE(SUM(CASE WHEN fecha >= ? THEN costo ELSE 0 END), 0),
                       COALESCE(SUM(CASE WHEN fecha >= ? THEN costo ELSE 0 END), 0),
                       COALESCE(AVG(costo), 0),
                       SUM(CASE WHEN fecha >= ? THEN 1 ELSE 0 END)
                FROM mantenimientos WHERE fecha <= ?
                """, rs -> {
                    g[0] = rs.getDouble(1);
                    g[1] = rs.getDouble(2);
                    g[2] = rs.getDouble(3);
                    g[3] = rs.getLong(4);
                }, Date.valueOf(hoy.withDayOfMonth(1)), Date.valueOf(hoy.withDayOfYear(1)),
                Date.valueOf(hoy.withDayOfMonth(1)), dHoy);

        String agenda = """
                SELECT v.id, v.placa, v.marca, v.modelo, v.estado, t.proximo
                FROM (%s) t JOIN vehiculos v ON v.id = t.vehiculo_id
                WHERE t.proximo >= ? AND t.proximo <= ? ORDER BY t.proximo %s, v.id LIMIT ?
                """;
        List<ServicioAgenda> estaSemana = jdbc.query(agenda.formatted(ULTIMO_SERVICIO, "ASC"), (rs, n) -> agenda(rs),
                dHoy, Date.valueOf(hoy.plusDays(7)), MAX_AGENDA);
        List<ServicioAgenda> vencidos = jdbc.query(agenda.formatted(ULTIMO_SERVICIO, "DESC"), (rs, n) -> agenda(rs),
                Date.valueOf(hoy.minusYears(5)), Date.valueOf(hoy.minusDays(1)), MAX_VENCIDOS);

        return new MantenimientosResumenResponse(c[0], c[1], c[2], alDia, sinProgramar, redondear(g[0]), redondear(g[1]),
                redondear(g[2]), (long) g[3], gastoPorMes, estaSemana, vencidos);
    }

    private static ServicioAgenda agenda(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ServicioAgenda(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getDate(6).toLocalDate());
    }

    private static double redondear(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
