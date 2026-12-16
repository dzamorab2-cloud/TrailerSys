package com.trailersys.backend.dashboard;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.trailersys.backend.viaje.RutaPathCodec;
import com.trailersys.backend.viaje.dto.PuntoRuta;

/**
 * "isAuthenticated()" bastaba mientras todos los roles autenticados eran
 * personal interno. Ahora que CLIENTE y CONDUCTOR tambien inician sesion
 * (autoservicio, paquetes "pedido" y "operaciones") hay que excluirlos
 * explicitamente: este resumen expone origen/destino/placa/conductor de los
 * proximos viajes de TODA la operacion, no solo los propios. El conductor
 * tiene su propio resumen personalizado en GET /api/mis-viajes/resumen.
 */
@RestController
@RequestMapping("/api/dashboard")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR','MANTENIMIENTO','SUPERVISOR')")
public class DashboardController {
    private final JdbcTemplate jdbc;

    public DashboardController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/resumen")
    public DashboardResponse resumen() {
        // "estado='PROGRAMADO'" solo no basta: un viaje puede seguir en ese
        // estado aunque su fecha_salida ya haya pasado (el propio panel de
        // Alertas operativas de Seguimiento marca justamente ese caso como
        // alerta). Sin el filtro de fecha, ese viaje atrasado ordenaba
        // primero (fecha_salida ASC) y aparecia como el "proximo viaje" en
        // vez de uno realmente futuro.
        List<DashboardResponse.ProximoViaje> proximos = jdbc.query("""
                SELECT v.id, v.origen, v.destino, ve.placa, c.nombres, v.fecha_salida
                FROM viajes v JOIN vehiculos ve ON ve.id=v.vehiculo_id
                JOIN conductores c ON c.id=v.conductor_id
                WHERE v.estado='PROGRAMADO' AND v.fecha_salida >= NOW() ORDER BY v.fecha_salida ASC LIMIT 5
                """, (rs, row) -> new DashboardResponse.ProximoViaje(rs.getLong(1), rs.getString(2),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getTimestamp(6).toLocalDateTime()));
        return new DashboardResponse(count("vehiculos", null), count("vehiculos", "estado='DISPONIBLE'"),
                count("conductores", null), count("conductores", "estado IN ('DISPONIBLE','EN_RUTA')"),
                count("viajes", "estado='EN_CURSO'"), count("viajes", "estado='PROGRAMADO'"),
                count("mantenimientos", "proximo_servicio < CURRENT_DATE"),
                count("viajes", "entrega_confirmada=true AND entrega_validada=false"), proximos);
    }

    private long count(String table, String condition) {
        String sql = "SELECT count(*) FROM " + table + (condition == null ? "" : " WHERE " + condition);
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    /**
     * Viajes por periodo para la grafica de tendencia del Dashboard (por
     * fecha_salida):
     *   periodo=7d  (por defecto) -> 7 puntos, uno por dia, hoy incluido
     *   periodo=30d               -> 30 puntos, uno por dia
     *   periodo=12m               -> 12 puntos, uno por mes, el actual incluido
     * Un valor desconocido se trata como 7d. Una consulta por punto
     * (parametrizada, no un "date_trunc" especifico de Postgres) para que
     * funcione igual en la suite de pruebas (H2) y en produccion.
     */
    @GetMapping("/tendencia")
    public TendenciaResponse tendencia(@RequestParam(defaultValue = "7d") String periodo) {
        Locale es = new Locale("es", "EC");
        List<TendenciaResponse.Punto> puntos = new ArrayList<>();
        String periodoUsado;

        if ("12m".equals(periodo)) {
            periodoUsado = "12m";
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("MMM yy", es);
            LocalDate mesActual = LocalDate.now().withDayOfMonth(1);
            for (int i = 11; i >= 0; i--) {
                LocalDate mes = mesActual.minusMonths(i);
                long cantidad = contarViajesEntre(mes.atStartOfDay(), mes.plusMonths(1).atStartOfDay());
                puntos.add(new TendenciaResponse.Punto(capitalizar(mes.format(fmt).replace(".", "")), cantidad));
            }
        } else {
            int dias = "30d".equals(periodo) ? 30 : 7;
            periodoUsado = dias + "d";
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern(dias == 7 ? "EEE d" : "d MMM", es);
            for (int i = dias - 1; i >= 0; i--) {
                LocalDate dia = LocalDate.now().minusDays(i);
                long cantidad = contarViajesEntre(dia.atStartOfDay(), dia.plusDays(1).atStartOfDay());
                puntos.add(new TendenciaResponse.Punto(capitalizar(dia.format(fmt).replace(".", "")), cantidad));
            }
        }

        long total = puntos.stream().mapToLong(TendenciaResponse.Punto::cantidad).sum();
        return new TendenciaResponse(periodoUsado, total, puntos);
    }

    private static String capitalizar(String texto) {
        return texto.isEmpty() ? texto : texto.substring(0, 1).toUpperCase() + texto.substring(1);
    }

    /**
     * Viajes En Curso para el mapa del Dashboard: los mas recientes (por
     * fecha_salida) que tienen coordenadas de origen y destino, hasta
     * "limite" (1-10, por defecto 7) para no saturar el mapa. El listado
     * general GET /api/viajes no sirve para esto: arma el ViajeResponse
     * completo de cada viaje y con la base grande tarda demasiado.
     */
    @GetMapping("/viajes-en-ruta")
    public List<ViajeEnRutaResponse> viajesEnRuta(@RequestParam(defaultValue = "7") int limite) {
        int tope = Math.max(1, Math.min(10, limite));
        List<ViajeEnRutaResponse> viajes = jdbc.query("""
                SELECT v.id, v.origen, v.destino, ve.placa, c.nombres, v.fecha_salida,
                       v.ruta_origen_lat, v.ruta_origen_lng, v.ruta_destino_lat, v.ruta_destino_lng,
                       v.ruta_distancia_km, v.ruta_duracion_min, v.ruta_path
                FROM viajes v JOIN vehiculos ve ON ve.id=v.vehiculo_id
                JOIN conductores c ON c.id=v.conductor_id
                WHERE v.estado='EN_CURSO'
                  AND v.ruta_origen_lat IS NOT NULL AND v.ruta_origen_lng IS NOT NULL
                  AND v.ruta_destino_lat IS NOT NULL AND v.ruta_destino_lng IS NOT NULL
                ORDER BY v.fecha_salida DESC LIMIT ?
                """, (rs, row) -> {
                    Long id = rs.getLong(1);
                    Object[] reportada = ultimaUbicacionReportada(id);
                    return new ViajeEnRutaResponse(id, rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getTimestamp(6).toLocalDateTime(),
                            rs.getDouble(7), rs.getDouble(8), rs.getDouble(9), rs.getDouble(10),
                            rs.getObject(11, Double.class), rs.getObject(12, Double.class),
                            reducirTrazado(RutaPathCodec.deserializar(rs.getString(13))),
                            (Double) reportada[0], (Double) reportada[1], (LocalDateTime) reportada[2]);
                }, tope);
        return viajes;
    }

    private Object[] ultimaUbicacionReportada(Long viajeId) {
        List<Object[]> filas = jdbc.query("""
                SELECT latitud_reportada, longitud_reportada, fecha_hora FROM seguimiento_eventos
                WHERE viaje_id=? AND latitud_reportada IS NOT NULL AND longitud_reportada IS NOT NULL
                ORDER BY fecha_hora DESC LIMIT 1
                """, (rs, row) -> new Object[] { rs.getDouble(1), rs.getDouble(2), rs.getTimestamp(3).toLocalDateTime() },
                viajeId);
        return filas.isEmpty() ? new Object[] { null, null, null } : filas.get(0);
    }

    /** Muestra uniforme de a lo mucho 300 puntos, conservando el primero y el ultimo. */
    private static List<double[]> reducirTrazado(List<PuntoRuta> path) {
        if (path == null || path.size() < 2) {
            return null;
        }
        int maximo = 300;
        List<double[]> salida = new ArrayList<>();
        double paso = path.size() <= maximo ? 1 : (path.size() - 1) / (double) (maximo - 1);
        for (double i = 0; Math.round(i) < path.size(); i += paso) {
            PuntoRuta p = path.get((int) Math.round(i));
            if (p.lat() != null && p.lng() != null) {
                salida.add(new double[] { p.lat(), p.lng() });
            }
        }
        PuntoRuta ultimo = path.get(path.size() - 1);
        double[] fin = salida.isEmpty() ? null : salida.get(salida.size() - 1);
        if (ultimo.lat() != null && ultimo.lng() != null && (fin == null || fin[0] != ultimo.lat() || fin[1] != ultimo.lng())) {
            salida.add(new double[] { ultimo.lat(), ultimo.lng() });
        }
        return salida.size() < 2 ? null : salida;
    }

    private long contarViajesEntre(LocalDateTime desde, LocalDateTime hasta) {
        Long valor = jdbc.queryForObject(
                "SELECT count(*) FROM viajes WHERE fecha_salida >= ? AND fecha_salida < ?",
                Long.class, Timestamp.valueOf(desde), Timestamp.valueOf(hasta));
        return valor == null ? 0 : valor;
    }
}
