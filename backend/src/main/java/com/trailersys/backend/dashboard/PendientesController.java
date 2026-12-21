package com.trailersys.backend.dashboard;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lo que espera a alguien hoy, para el panel "Pendientes" del Dashboard de
 * Coordinador y Supervisor (y Administrador):
 *  - Entregas por validar: el conductor confirmo la llegada y nadie la valido
 *    todavia (las mas antiguas primero). Antes el Supervisor solo veia el
 *    numero y tenia que buscarlas una por una en Seguimiento.
 *  - Viajes atrasados: En Curso y ya debieron llegar (salida + duracion
 *    estimada de la ruta con un margen; 8 h si la ruta no tiene duracion).
 *  - Cargas por asignar: cargas Pendientes sin viaje (las mas antiguas
 *    primero), para que el Coordinador planifique.
 * Mantenimiento, Conductor y Cliente no lo ven: expone viajes y cargas de
 * toda la operacion.
 */
@RestController
@RequestMapping("/api/dashboard")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR')")
public class PendientesController {
    static final int MAX_LISTA = 8;
    /** Duracion supuesta de un viaje cuya ruta no trae duracion estimada. */
    static final double DURACION_POR_DEFECTO_MIN = 8 * 60;
    /** Margen sobre la duracion estimada antes de marcar un viaje como atrasado. */
    static final double FACTOR_MARGEN = 1.25;
    static final long MINUTOS_MARGEN = 60;

    private final JdbcTemplate jdbc;

    public PendientesController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ViajePendiente(Long id, String origen, String destino, String placa, String conductor,
            String cliente, LocalDateTime fecha, long minutos) {
    }

    public record CargaPendiente(Long id, String descripcion, String cliente, String origen, String destino,
            Integer peso, LocalDateTime fechaCreacion) {
    }

    public record PendientesResponse(long porValidarTotal, List<ViajePendiente> porValidar,
            long atrasadosTotal, List<ViajePendiente> atrasados,
            long cargasPorAsignarTotal, List<CargaPendiente> cargasPorAsignar,
            long reclamosAbiertos) {
    }

    @GetMapping("/pendientes")
    public PendientesResponse pendientes() {
        LocalDateTime ahora = LocalDateTime.now();

        long porValidarTotal = contar("SELECT count(*) FROM viajes WHERE entrega_confirmada = TRUE"
                + " AND (entrega_validada IS NULL OR entrega_validada = FALSE)");
        List<ViajePendiente> porValidar = jdbc.query("""
                SELECT v.id, v.origen, v.destino, ve.placa, c.nombres, cl.nombre, v.fecha_entrega_confirmada, v.fecha_salida
                FROM viajes v JOIN vehiculos ve ON ve.id = v.vehiculo_id
                JOIN conductores c ON c.id = v.conductor_id JOIN clientes cl ON cl.id = v.cliente_id
                WHERE v.entrega_confirmada = TRUE AND (v.entrega_validada IS NULL OR v.entrega_validada = FALSE)
                ORDER BY COALESCE(v.fecha_entrega_confirmada, v.fecha_salida) ASC, v.id ASC LIMIT ?
                """, (rs, n) -> {
                    var confirmada = rs.getTimestamp(7);
                    LocalDateTime fecha = confirmada != null ? confirmada.toLocalDateTime() : rs.getTimestamp(8).toLocalDateTime();
                    return new ViajePendiente(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), fecha, Math.max(0, Duration.between(fecha, ahora).toMinutes()));
                }, MAX_LISTA);

        // Los viajes En Curso son pocos (uno por camion en ruta): se calcula
        // el atraso aqui y no en SQL, que haria falta aritmetica de fechas
        // distinta en PostgreSQL y en H2 (pruebas).
        List<ViajePendiente> atrasados = new ArrayList<>();
        jdbc.query("""
                SELECT v.id, v.origen, v.destino, ve.placa, c.nombres, cl.nombre, v.fecha_salida, v.ruta_duracion_min
                FROM viajes v JOIN vehiculos ve ON ve.id = v.vehiculo_id
                JOIN conductores c ON c.id = v.conductor_id JOIN clientes cl ON cl.id = v.cliente_id
                WHERE v.estado = 'EN_CURSO' AND v.fecha_salida <= ?
                ORDER BY v.fecha_salida ASC LIMIT 5000
                """, rs -> {
                    LocalDateTime salida = rs.getTimestamp(7).toLocalDateTime();
                    Double duracion = rs.getObject(8, Double.class);
                    double minutosEsperados = (duracion != null && duracion > 0 ? duracion : DURACION_POR_DEFECTO_MIN) * FACTOR_MARGEN
                            + MINUTOS_MARGEN;
                    LocalDateTime llegadaLimite = salida.plusMinutes(Math.round(minutosEsperados));
                    if (llegadaLimite.isBefore(ahora)) {
                        atrasados.add(new ViajePendiente(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                                rs.getString(5), rs.getString(6), salida, Duration.between(llegadaLimite, ahora).toMinutes()));
                    }
                }, java.sql.Timestamp.valueOf(ahora));
        atrasados.sort(Comparator.comparingLong(ViajePendiente::minutos).reversed());

        long cargasTotal = contar("SELECT count(*) FROM cargas WHERE estado = 'PENDIENTE'");
        List<CargaPendiente> cargas = jdbc.query("""
                SELECT ca.id, ca.descripcion, cl.nombre, ca.origen, ca.destino, ca.peso, ca.fecha_creacion
                FROM cargas ca JOIN clientes cl ON cl.id = ca.cliente_id
                WHERE ca.estado = 'PENDIENTE'
                ORDER BY ca.fecha_creacion ASC, ca.id ASC LIMIT ?
                """, (rs, n) -> {
                    var creada = rs.getTimestamp(7);
                    return new CargaPendiente(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getInt(6), creada == null ? null : creada.toLocalDateTime());
                }, MAX_LISTA);

        long reclamos = contar("SELECT count(*) FROM viajes WHERE estado_reclamo_cliente = 'ABIERTO'");

        return new PendientesResponse(porValidarTotal, porValidar, atrasados.size(),
                atrasados.subList(0, Math.min(MAX_LISTA, atrasados.size())), cargasTotal, cargas, reclamos);
    }

    private long contar(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }
}
