package com.trailersys.backend.conductor;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Datos de la pantalla de Conductores que no estan en ConductorResponse:
 *
 *  GET /api/conductores/resumen
 *      conductores por estado y licencias vencidas o por vencer (30 dias).
 *
 *  GET /api/conductores/actividad?ids=1,2,3   (maximo 60 ids)
 *      viajes del mes, km recorridos en el mes, total de viajes, fecha del
 *      ultimo viaje y el viaje activo (En Curso o Programado), si tiene.
 */
@RestController
@RequestMapping("/api/conductores")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
public class ConductorResumenController {

    static final int MAX_IDS = 60;
    static final int DIAS_AVISO_LICENCIA = 30;

    private final JdbcTemplate jdbc;

    public ConductorResumenController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ConductoresResumenResponse(long total, long disponibles, long enRuta, long descanso, long inactivos,
            long licenciasVencidas, long licenciasPorVencer) {
    }

    public record ViajeActivo(Long id, String origen, String destino, String estado, LocalDateTime fechaSalida) {
    }

    public record ActividadConductorResponse(Long conductorId, long viajesMes, double kmMes, long viajesTotal,
            LocalDateTime ultimoViaje, ViajeActivo viajeActivo) {
    }

    @GetMapping("/resumen")
    public ConductoresResumenResponse resumen() {
        long[] e = new long[4];
        jdbc.query("SELECT estado, count(*) FROM conductores GROUP BY estado", rs -> {
            switch (rs.getString(1)) {
                case "DISPONIBLE" -> e[0] = rs.getLong(2);
                case "EN_RUTA" -> e[1] = rs.getLong(2);
                case "DESCANSO" -> e[2] = rs.getLong(2);
                case "INACTIVO" -> e[3] = rs.getLong(2);
                default -> { }
            }
        });
        LocalDate hoy = LocalDate.now();
        long[] lic = new long[2];
        jdbc.query("""
                SELECT SUM(CASE WHEN licencia_vencimiento < ? THEN 1 ELSE 0 END),
                       SUM(CASE WHEN licencia_vencimiento >= ? AND licencia_vencimiento <= ? THEN 1 ELSE 0 END)
                FROM conductores WHERE estado <> 'INACTIVO'
                """, rs -> {
                    lic[0] = rs.getLong(1);
                    lic[1] = rs.getLong(2);
                }, Date.valueOf(hoy), Date.valueOf(hoy), Date.valueOf(hoy.plusDays(DIAS_AVISO_LICENCIA)));
        return new ConductoresResumenResponse(e[0] + e[1] + e[2] + e[3], e[0], e[1], e[2], e[3], lic[0], lic[1]);
    }

    @GetMapping("/actividad")
    public List<ActividadConductorResponse> actividad(@RequestParam(defaultValue = "") String ids) {
        List<Long> lista = parsearIds(ids);
        if (lista.isEmpty()) {
            return Collections.emptyList();
        }
        String marcas = String.join(",", Collections.nCopies(lista.size(), "?"));
        Timestamp inicioMes = Timestamp.valueOf(LocalDate.now().withDayOfMonth(1).atStartOfDay());

        Map<Long, ViajeActivo> activos = new LinkedHashMap<>();
        jdbc.query("""
                SELECT conductor_id, id, origen, destino, estado, fecha_salida FROM viajes
                WHERE conductor_id IN (%s) AND estado IN ('EN_CURSO','PROGRAMADO')
                ORDER BY CASE WHEN estado = 'EN_CURSO' THEN 0 ELSE 1 END, fecha_salida
                """.formatted(marcas), rs -> {
                    activos.putIfAbsent(rs.getLong(1), new ViajeActivo(rs.getLong(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getTimestamp(6).toLocalDateTime()));
                }, lista.toArray());

        Object[] params = new Object[lista.size() + 2];
        params[0] = inicioMes;
        params[1] = inicioMes;
        for (int i = 0; i < lista.size(); i++) {
            params[i + 2] = lista.get(i);
        }
        return jdbc.query("""
                SELECT conductor_id,
                       SUM(CASE WHEN fecha_salida >= ? AND estado <> 'CANCELADO' THEN 1 ELSE 0 END),
                       SUM(CASE WHEN fecha_salida >= ? AND estado = 'FINALIZADO' THEN COALESCE(ruta_distancia_km, 0) ELSE 0 END),
                       SUM(CASE WHEN estado <> 'CANCELADO' THEN 1 ELSE 0 END),
                       MAX(fecha_salida)
                FROM viajes WHERE conductor_id IN (%s) GROUP BY conductor_id
                """.formatted(marcas), (rs, n) -> {
                    Long id = rs.getLong(1);
                    Timestamp ultimo = rs.getTimestamp(5);
                    return new ActividadConductorResponse(id, rs.getLong(2), Math.round(rs.getDouble(3) * 10) / 10.0,
                            rs.getLong(4), ultimo == null ? null : ultimo.toLocalDateTime(), activos.get(id));
                }, params);
    }

    static List<Long> parsearIds(String ids) {
        return Arrays.stream(ids.split(","))
                .map(String::trim)
                .filter(s -> s.matches("\\d{1,18}"))
                .map(Long::valueOf)
                .distinct()
                .limit(MAX_IDS)
                .toList();
    }
}
