package com.trailersys.backend.cliente;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Datos de la pantalla de Clientes que no estan en ClienteResponse:
 *
 *  GET /api/clientes/resumen
 *      clientes activos/inactivos, cuantos tienen viajes activos, total
 *      facturado, por cobrar y cuantos clientes deben.
 *
 *  GET /api/clientes/actividad?ids=1,2,3   (maximo 60 ids)
 *      por cliente: viajes (total, activos, del mes), ultimo viaje,
 *      facturado y saldo por cobrar. Las facturas anuladas no cuentan.
 */
@RestController
@RequestMapping("/api/clientes")
@PreAuthorize("hasRole('ADMINISTRADOR')")
public class ClienteResumenController {

    static final int MAX_IDS = 60;

    private final JdbcTemplate jdbc;

    public ClienteResumenController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ClientesResumenResponse(long total, long activos, long inactivos, long conViajesActivos,
            double facturado, double porCobrar, long clientesConDeuda) {
    }

    public record ActividadClienteResponse(Long clienteId, long viajesTotal, long viajesActivos, long viajesMes,
            LocalDateTime ultimoViaje, double facturado, double porCobrar) {
    }

    @GetMapping("/resumen")
    public ClientesResumenResponse resumen() {
        long[] e = new long[2];
        jdbc.query("SELECT estado, count(*) FROM clientes GROUP BY estado", rs -> {
            if ("ACTIVO".equals(rs.getString(1))) {
                e[0] = rs.getLong(2);
            } else if ("INACTIVO".equals(rs.getString(1))) {
                e[1] = rs.getLong(2);
            }
        });
        Long conViajes = jdbc.queryForObject(
                "SELECT count(DISTINCT cliente_id) FROM viajes WHERE estado IN ('EN_CURSO','PROGRAMADO')", Long.class);
        double[] f = new double[3];
        jdbc.query("""
                SELECT COALESCE(SUM(total), 0), COALESCE(SUM(saldo), 0),
                       count(DISTINCT CASE WHEN saldo > 0 THEN cliente_id END)
                FROM facturas WHERE estado <> 'ANULADA'
                """, rs -> {
                    f[0] = rs.getDouble(1);
                    f[1] = rs.getDouble(2);
                    f[2] = rs.getLong(3);
                });
        return new ClientesResumenResponse(e[0] + e[1], e[0], e[1], conViajes == null ? 0 : conViajes,
                redondear(f[0]), redondear(f[1]), (long) f[2]);
    }

    @GetMapping("/actividad")
    public List<ActividadClienteResponse> actividad(@RequestParam(defaultValue = "") String ids) {
        List<Long> lista = Arrays.stream(ids.split(","))
                .map(String::trim)
                .filter(s -> s.matches("\\d{1,18}"))
                .map(Long::valueOf)
                .distinct()
                .limit(MAX_IDS)
                .toList();
        if (lista.isEmpty()) {
            return Collections.emptyList();
        }
        String marcas = String.join(",", Collections.nCopies(lista.size(), "?"));

        Map<Long, double[]> facturas = new HashMap<>();
        jdbc.query("""
                SELECT cliente_id, COALESCE(SUM(total), 0), COALESCE(SUM(saldo), 0) FROM facturas
                WHERE cliente_id IN (%s) AND estado <> 'ANULADA' GROUP BY cliente_id
                """.formatted(marcas), rs -> {
                    facturas.put(rs.getLong(1), new double[] {rs.getDouble(2), rs.getDouble(3)});
                }, lista.toArray());

        Map<Long, Object[]> viajes = new HashMap<>();
        Object[] params = new Object[lista.size() + 1];
        params[0] = Timestamp.valueOf(LocalDate.now().withDayOfMonth(1).atStartOfDay());
        for (int i = 0; i < lista.size(); i++) {
            params[i + 1] = lista.get(i);
        }
        jdbc.query("""
                SELECT cliente_id,
                       SUM(CASE WHEN estado <> 'CANCELADO' THEN 1 ELSE 0 END),
                       SUM(CASE WHEN estado IN ('EN_CURSO','PROGRAMADO') THEN 1 ELSE 0 END),
                       SUM(CASE WHEN fecha_salida >= ? AND estado <> 'CANCELADO' THEN 1 ELSE 0 END),
                       MAX(fecha_salida)
                FROM viajes WHERE cliente_id IN (%s) GROUP BY cliente_id
                """.formatted(marcas), rs -> {
                    Timestamp ultimo = rs.getTimestamp(5);
                    viajes.put(rs.getLong(1), new Object[] {rs.getLong(2), rs.getLong(3), rs.getLong(4),
                            ultimo == null ? null : ultimo.toLocalDateTime()});
                }, params);

        return lista.stream().map(id -> {
            Object[] v = viajes.getOrDefault(id, new Object[] {0L, 0L, 0L, null});
            double[] f = facturas.getOrDefault(id, new double[] {0, 0});
            return new ActividadClienteResponse(id, (Long) v[0], (Long) v[1], (Long) v[2], (LocalDateTime) v[3],
                    redondear(f[0]), redondear(f[1]));
        }).toList();
    }

    private static double redondear(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
