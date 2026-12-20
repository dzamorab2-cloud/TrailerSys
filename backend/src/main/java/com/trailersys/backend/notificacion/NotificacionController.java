package com.trailersys.backend.notificacion;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/notificaciones: lo que muestra la campana de la barra superior.
 *
 * Se calcula en el momento (no hay tabla de notificaciones) y depende del
 * rol de quien pregunta. Cada aviso trae la pantalla a la que lleva
 * (modulo) y, si aplica, el filtro de estado que conviene abrir. Solo se
 * devuelven los avisos con cantidad mayor que cero.
 *
 *  - Viajes atrasados (En Curso y ya paso su llegada estimada) y viajes
 *    Programados cuya salida ya paso: Administrador, Coordinador, Supervisor.
 *  - Entregas por validar: Administrador, Supervisor.
 *  - Reclamos de clientes sin resolver: Administrador, Coordinador.
 *  - Licencias vencidas y por vencer (30 dias): Administrador, Coordinador.
 *  - Vehiculos con el servicio vencido y que vencen en 7 dias (por
 *    vehiculo, segun su ultimo registro): Administrador, Mantenimiento.
 *  - Facturas vencidas con saldo: Administrador, Coordinador, Supervisor;
 *    el Cliente ve solo las suyas.
 *  - Conductor: su viaje en curso, el proximo programado y su licencia.
 *  - Cliente: entregas que esperan su confirmacion de recepcion.
 */
@RestController
@RequestMapping("/api/notificaciones")
@PreAuthorize("isAuthenticated()")
public class NotificacionController {

    static final int DIAS_AVISO_LICENCIA = 30;
    static final int DIAS_AVISO_SERVICIO = 7;

    private static final String ULTIMO_SERVICIO = """
            SELECT m.vehiculo_id, MAX(m.proximo_servicio) AS proximo
            FROM mantenimientos m WHERE m.proximo_servicio IS NOT NULL GROUP BY m.vehiculo_id
            """;
    private static final String FACTURA_ABIERTA = "estado IN ('PENDIENTE','PARCIAL','VENCIDA') AND saldo > 0";

    private final JdbcTemplate jdbc;

    public NotificacionController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * nivel: danger | warning | info. clave identifica el tipo de aviso para
     * que el navegador recuerde que ya se leyo (junto con la cantidad).
     */
    public record Notificacion(String clave, String nivel, String icono, String titulo, String detalle,
            long cantidad, String modulo, String filtro) {
    }

    public record NotificacionesResponse(long total, List<Notificacion> items) {
    }

    @GetMapping
    public NotificacionesResponse listar(Authentication auth) {
        Set<String> roles = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .map(a -> a.replaceFirst("^ROLE_", "")).collect(Collectors.toSet());
        boolean admin = roles.contains("ADMINISTRADOR");
        boolean coord = roles.contains("COORDINADOR");
        boolean superv = roles.contains("SUPERVISOR");
        boolean mant = roles.contains("MANTENIMIENTO");

        LocalDate hoy = LocalDate.now();
        List<Notificacion> items = new ArrayList<>();

        if (admin || coord || superv) {
            viajes(items);
        }
        if (admin || superv) {
            long porValidar = count("SELECT count(*) FROM viajes WHERE entrega_confirmada = TRUE"
                    + " AND (entrega_validada IS NULL OR entrega_validada = FALSE)");
            agregar(items, "entregas-por-validar", "warning", "bi-clipboard-check", "Entregas por validar",
                    plural(porValidar, "entrega confirmada espera", "entregas confirmadas esperan") + " tu validación.",
                    porValidar, "viajes", null);
        }
        if (admin || coord) {
            long reclamos = count("SELECT count(*) FROM viajes WHERE estado_reclamo_cliente IS NOT NULL"
                    + " AND estado_reclamo_cliente <> 'RESUELTO'");
            agregar(items, "reclamos-abiertos", "danger", "bi-chat-left-dots", "Reclamos sin responder",
                    plural(reclamos, "reclamo de cliente sigue", "reclamos de clientes siguen") + " abierto" + (reclamos == 1 ? "." : "s."),
                    reclamos, "reclamos", null);
            licencias(items, hoy);
        }
        if (admin || mant) {
            servicios(items, hoy);
        }
        if (admin || coord || superv) {
            facturasVencidas(items, hoy, null);
        }
        if (roles.contains("CONDUCTOR")) {
            conductor(items, auth.getName(), hoy);
        }
        if (roles.contains("CLIENTE")) {
            cliente(items, auth.getName(), hoy);
        }
        long total = items.stream().filter(n -> !"info".equals(n.nivel())).mapToLong(Notificacion::cantidad).sum();
        return new NotificacionesResponse(total, items);
    }

    private void viajes(List<Notificacion> items) {
        LocalDateTime ahora = LocalDateTime.now();
        long[] atrasados = {0};
        jdbc.query("SELECT fecha_salida, ruta_duracion_min FROM viajes WHERE estado = 'EN_CURSO'", rs -> {
            Timestamp salida = rs.getTimestamp(1);
            double minutos = rs.getDouble(2);
            if (salida != null && !rs.wasNull() && minutos > 0
                    && salida.toLocalDateTime().plusMinutes(Math.round(minutos)).isBefore(ahora)) {
                atrasados[0]++;
            }
        });
        agregar(items, "viajes-atrasados", "danger", "bi-hourglass-split", "Viajes atrasados",
                plural(atrasados[0], "viaje en curso ya debió llegar", "viajes en curso ya debieron llegar")
                        + " según su hora estimada.",
                atrasados[0], "seguimiento", "En Curso");

        long sinSalir = jdbc.queryForObject("SELECT count(*) FROM viajes WHERE estado = 'PROGRAMADO' AND fecha_salida < ?",
                Long.class, Timestamp.valueOf(ahora));
        agregar(items, "programados-sin-salir", "warning", "bi-alarm", "Salidas pendientes",
                plural(sinSalir, "viaje sigue", "viajes siguen") + " Programado" + (sinSalir == 1 ? "" : "s")
                        + " aunque su hora de salida ya pasó.",
                sinSalir, "viajes", "Programado");
    }

    private void licencias(List<Notificacion> items, LocalDate hoy) {
        long vencidas = jdbc.queryForObject(
                "SELECT count(*) FROM conductores WHERE estado <> 'INACTIVO' AND licencia_vencimiento < ?",
                Long.class, Date.valueOf(hoy));
        long porVencer = jdbc.queryForObject("SELECT count(*) FROM conductores WHERE estado <> 'INACTIVO'"
                + " AND licencia_vencimiento >= ? AND licencia_vencimiento <= ?",
                Long.class, Date.valueOf(hoy), Date.valueOf(hoy.plusDays(DIAS_AVISO_LICENCIA)));
        agregar(items, "licencias-vencidas", "danger", "bi-person-vcard", "Licencias vencidas",
                plural(vencidas, "conductor activo tiene", "conductores activos tienen") + " la licencia vencida.",
                vencidas, "conductores", null);
        agregar(items, "licencias-por-vencer", "warning", "bi-person-vcard", "Licencias por vencer",
                plural(porVencer, "licencia vence", "licencias vencen") + " en los próximos " + DIAS_AVISO_LICENCIA + " días.",
                porVencer, "conductores", null);
    }

    private void servicios(List<Notificacion> items, LocalDate hoy) {
        long[] c = new long[2];
        jdbc.query("SELECT SUM(CASE WHEN t.proximo < ? THEN 1 ELSE 0 END),"
                + " SUM(CASE WHEN t.proximo >= ? AND t.proximo <= ? THEN 1 ELSE 0 END) FROM (" + ULTIMO_SERVICIO + ") t",
                rs -> {
                    c[0] = rs.getLong(1);
                    c[1] = rs.getLong(2);
                }, Date.valueOf(hoy), Date.valueOf(hoy), Date.valueOf(hoy.plusDays(DIAS_AVISO_SERVICIO)));
        agregar(items, "servicios-vencidos", "danger", "bi-tools", "Servicios vencidos",
                plural(c[0], "vehículo tiene", "vehículos tienen") + " el mantenimiento vencido.",
                c[0], "mantenimientos", null);
        agregar(items, "servicios-semana", "warning", "bi-calendar-week", "Servicios de esta semana",
                plural(c[1], "vehículo toca", "vehículos tocan") + " mantenimiento en los próximos "
                        + DIAS_AVISO_SERVICIO + " días.",
                c[1], "mantenimientos", null);
    }

    private void facturasVencidas(List<Notificacion> items, LocalDate hoy, Long clienteId) {
        String sql = "SELECT count(*), COALESCE(SUM(saldo), 0) FROM facturas WHERE " + FACTURA_ABIERTA
                + " AND fecha_vencimiento < ?" + (clienteId != null ? " AND cliente_id = ?" : "");
        Object[] args = clienteId != null ? new Object[] {Date.valueOf(hoy), clienteId} : new Object[] {Date.valueOf(hoy)};
        Object[] r = new Object[2];
        jdbc.query(sql, rs -> {
            r[0] = rs.getLong(1);
            r[1] = rs.getBigDecimal(2);
        }, args);
        long cantidad = r[0] == null ? 0 : (Long) r[0];
        String saldo = String.format(Locale.forLanguageTag("es-EC"), "$%,.2f",
                r[1] == null ? 0.0 : ((java.math.BigDecimal) r[1]).doubleValue());
        agregar(items, "facturas-vencidas", "danger", "bi-receipt", "Facturas vencidas",
                plural(cantidad, "factura vencida", "facturas vencidas") + " con " + saldo + " por cobrar.",
                cantidad, clienteId != null ? "mis-facturas" : "facturacion", clienteId != null ? null : "Vencida");
    }

    private void conductor(List<Notificacion> items, String username, LocalDate hoy) {
        Long conductorId = idUsuario("conductor_id", username);
        if (conductorId == null) {
            return;
        }
        long enCurso = jdbc.queryForObject("SELECT count(*) FROM viajes WHERE conductor_id = ? AND estado = 'EN_CURSO'",
                Long.class, conductorId);
        agregar(items, "mi-viaje-en-curso", "info", "bi-truck", "Tienes un viaje en curso",
                "Revisa la ruta y confirma la llegada cuando entregues.", enCurso, "mis-viajes", null);
        long programados = jdbc.queryForObject("SELECT count(*) FROM viajes WHERE conductor_id = ? AND estado = 'PROGRAMADO'",
                Long.class, conductorId);
        agregar(items, "mis-viajes-programados", "info", "bi-calendar-event", "Viajes programados",
                plural(programados, "viaje te espera", "viajes te esperan") + ".", programados, "mis-viajes", null);
        List<LocalDate> venc = jdbc.query("SELECT licencia_vencimiento FROM conductores WHERE id = ?",
                (rs, n) -> rs.getDate(1) == null ? null : rs.getDate(1).toLocalDate(), conductorId);
        LocalDate vence = venc.isEmpty() ? null : venc.get(0);
        if (vence != null && vence.isBefore(hoy)) {
            agregar(items, "mi-licencia", "danger", "bi-person-vcard", "Tu licencia está vencida",
                    "Venció el " + vence + ". Renuévala antes de tu próximo viaje.", 1, "dashboard", null);
        } else if (vence != null && !vence.isAfter(hoy.plusDays(DIAS_AVISO_LICENCIA))) {
            long dias = java.time.temporal.ChronoUnit.DAYS.between(hoy, vence);
            agregar(items, "mi-licencia", "warning", "bi-person-vcard", "Tu licencia vence pronto",
                    dias == 0 ? "Vence hoy." : "Vence en " + plural(dias, "día", "días") + " (" + vence + ").", 1, "dashboard", null);
        }
    }

    private void cliente(List<Notificacion> items, String username, LocalDate hoy) {
        Long clienteId = idUsuario("cliente_id", username);
        if (clienteId == null) {
            return;
        }
        long porConfirmar = jdbc.queryForObject("SELECT count(*) FROM viajes WHERE cliente_id = ? AND entrega_confirmada = TRUE"
                + " AND (entrega_confirmada_cliente IS NULL OR entrega_confirmada_cliente = FALSE)", Long.class, clienteId);
        agregar(items, "recepciones-por-confirmar", "warning", "bi-box-seam", "Confirma la recepción",
                plural(porConfirmar, "envío llegó", "envíos llegaron") + " a destino y espera" + (porConfirmar == 1 ? "" : "n")
                        + " tu confirmación.",
                porConfirmar, "pedidos", null);
        facturasVencidas(items, hoy, clienteId);
    }

    private Long idUsuario(String columna, String username) {
        List<Long> ids = jdbc.query("SELECT " + columna + " FROM usuarios WHERE LOWER(username) = LOWER(?)",
                (rs, n) -> {
                    long v = rs.getLong(1);
                    return rs.wasNull() ? null : v;
                }, username);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }

    private static void agregar(List<Notificacion> items, String clave, String nivel, String icono, String titulo,
            String detalle, long cantidad, String modulo, String filtro) {
        if (cantidad > 0) {
            items.add(new Notificacion(clave, nivel, icono, titulo, detalle, cantidad, modulo, filtro));
        }
    }

    private static String plural(long n, String uno, String varios) {
        return String.format(Locale.forLanguageTag("es-EC"), "%,d", n) + " " + (n == 1 ? uno : varios);
    }
}
