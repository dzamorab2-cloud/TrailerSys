package com.trailersys.backend.vehiculo;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Datos de la pantalla de Vehiculos que no estan en VehiculoResponse:
 *
 *  GET /api/vehiculos/resumen
 *      cuantos vehiculos hay por estado, kilometraje promedio y cuantos
 *      tienen el proximo servicio vencido o dentro de los proximos 30 dias.
 *
 *  GET /api/vehiculos/mantenimiento?ids=1,2,3   (maximo 60 ids)
 *      para cada vehiculo de la pagina visible: fecha y tipo del ultimo
 *      mantenimiento y la fecha del proximo servicio.
 *
 * El "proximo servicio" de un vehiculo es el mayor proximo_servicio de sus
 * mantenimientos (el ultimo programado). Consultas agregadas con
 * JdbcTemplate, que funcionan igual en PostgreSQL y en H2.
 */
@RestController
@RequestMapping("/api/vehiculos")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR','MANTENIMIENTO','SUPERVISOR')")
public class VehiculoResumenController {

    static final int MAX_IDS = 60;

    private final JdbcTemplate jdbc;

    public VehiculoResumenController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record VehiculosResumenResponse(long total, long disponibles, long enRuta, long mantenimiento,
            long fueraServicio, long kilometrajePromedio, long serviciosVencidos, long serviciosProximos) {
    }

    public record MantenimientoVehiculoResponse(Long vehiculoId, LocalDate ultimoMantenimiento,
            String ultimoTipo, LocalDate proximoServicio, long mantenimientos) {
    }

    @GetMapping("/resumen")
    public VehiculosResumenResponse resumen() {
        long[] estados = new long[4];
        long[] kmSuma = new long[1];
        jdbc.query("SELECT estado, count(*), COALESCE(SUM(kilometraje), 0) FROM vehiculos GROUP BY estado", rs -> {
            switch (rs.getString(1)) {
                case "DISPONIBLE" -> estados[0] = rs.getLong(2);
                case "EN_RUTA" -> estados[1] = rs.getLong(2);
                case "MANTENIMIENTO" -> estados[2] = rs.getLong(2);
                case "FUERA_DE_SERVICIO" -> estados[3] = rs.getLong(2);
                default -> { }
            }
            kmSuma[0] += rs.getLong(3);
        });
        long total = estados[0] + estados[1] + estados[2] + estados[3];

        LocalDate hoy = LocalDate.now();
        long[] servicios = new long[2];
        jdbc.query("""
                SELECT
                  SUM(CASE WHEN t.proximo < ? THEN 1 ELSE 0 END),
                  SUM(CASE WHEN t.proximo >= ? AND t.proximo < ? THEN 1 ELSE 0 END)
                FROM (SELECT m.vehiculo_id, MAX(m.proximo_servicio) AS proximo
                      FROM mantenimientos m WHERE m.proximo_servicio IS NOT NULL
                      GROUP BY m.vehiculo_id) t
                """, rs -> {
                    servicios[0] = rs.getLong(1);
                    servicios[1] = rs.getLong(2);
                }, Date.valueOf(hoy), Date.valueOf(hoy), Date.valueOf(hoy.plusDays(30)));

        return new VehiculosResumenResponse(total, estados[0], estados[1], estados[2], estados[3],
                total == 0 ? 0 : Math.round((double) kmSuma[0] / total), servicios[0], servicios[1]);
    }

    @GetMapping("/mantenimiento")
    public List<MantenimientoVehiculoResponse> mantenimiento(@RequestParam(defaultValue = "") String ids) {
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
        List<MantenimientoVehiculoResponse> salida = new ArrayList<>();
        jdbc.query("""
                SELECT m.vehiculo_id, MAX(m.fecha), MAX(m.proximo_servicio), count(*)
                FROM mantenimientos m WHERE m.vehiculo_id IN (%s)
                GROUP BY m.vehiculo_id
                """.formatted(marcas), rs -> {
                    Long id = rs.getLong(1);
                    Date ultima = rs.getDate(2);
                    Date proximo = rs.getDate(3);
                    salida.add(new MantenimientoVehiculoResponse(id,
                            ultima == null ? null : ultima.toLocalDate(),
                            ultima == null ? null : tipoDe(id, ultima),
                            proximo == null ? null : proximo.toLocalDate(),
                            rs.getLong(4)));
                }, lista.toArray());
        return salida;
    }

    private String tipoDe(Long vehiculoId, Date fecha) {
        List<String> tipos = jdbc.queryForList(
                "SELECT tipo FROM mantenimientos WHERE vehiculo_id=? AND fecha=? ORDER BY id DESC",
                String.class, vehiculoId, fecha);
        return tipos.stream().filter(Objects::nonNull).findFirst().orElse(null);
    }
}
