package com.trailersys.backend.viaje;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Indicadores de la pantalla de Viajes (GET /api/viajes/resumen): cuantos
 * viajes hay en cada estado, cuantos En Curso ya debieron llegar (salida +
 * duracion estimada en el pasado) y cuantos Programados salen hoy.
 *
 * Consultas agregadas con JdbcTemplate: con la base grande (250 mil viajes)
 * armar las entidades para contarlas tardaria demasiado. Los En Curso se
 * leen fila por fila porque son pocos y asi el calculo de "atrasado"
 * (fecha + minutos) funciona igual en PostgreSQL y en H2.
 */
@RestController
@RequestMapping("/api/viajes")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR')")
public class ViajeResumenController {

    private final JdbcTemplate jdbc;

    public ViajeResumenController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ViajesResumenResponse(long total, long programados, long enCurso, long finalizados,
            long cancelados, long atrasados, long salenHoy) {
    }

    @GetMapping("/resumen")
    public ViajesResumenResponse resumen() {
        long[] estados = new long[4];
        jdbc.query("SELECT estado, count(*) FROM viajes GROUP BY estado", rs -> {
            switch (rs.getString(1)) {
                case "PROGRAMADO" -> estados[0] = rs.getLong(2);
                case "EN_CURSO" -> estados[1] = rs.getLong(2);
                case "FINALIZADO" -> estados[2] = rs.getLong(2);
                case "CANCELADO" -> estados[3] = rs.getLong(2);
                default -> { }
            }
        });

        LocalDateTime ahora = LocalDateTime.now();
        long[] atrasados = new long[1];
        jdbc.query("SELECT fecha_salida, ruta_duracion_min FROM viajes WHERE estado='EN_CURSO'", rs -> {
            Timestamp salida = rs.getTimestamp(1);
            double minutos = rs.getDouble(2);
            if (!rs.wasNull() && salida != null && minutos > 0
                    && salida.toLocalDateTime().plusSeconds(Math.round(minutos * 60)).isBefore(ahora)) {
                atrasados[0]++;
            }
        });

        LocalDate hoy = LocalDate.now();
        Long salenHoy = jdbc.queryForObject(
                "SELECT count(*) FROM viajes WHERE estado='PROGRAMADO' AND fecha_salida >= ? AND fecha_salida < ?",
                Long.class, Timestamp.valueOf(hoy.atStartOfDay()), Timestamp.valueOf(hoy.plusDays(1).atStartOfDay()));

        long total = estados[0] + estados[1] + estados[2] + estados[3];
        return new ViajesResumenResponse(total, estados[0], estados[1], estados[2], estados[3],
                atrasados[0], salenHoy == null ? 0 : salenHoy);
    }
}
