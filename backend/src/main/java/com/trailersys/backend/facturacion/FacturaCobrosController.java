package com.trailersys.backend.facturacion;

import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
 * GET /api/facturas/cobros: estado de cobros para la pantalla de
 * Facturacion (las facturas anuladas no cuentan en nada).
 *
 *  - antiguedad: saldo pendiente por dias de atraso respecto al vencimiento
 *    (por vencer, 1-30, 31-60, 61-90 y mas de 90 dias).
 *  - principalesDeudores: los 5 clientes con mas saldo.
 *  - porMes: facturado (por fecha de emision) y cobrado (por fecha de pago)
 *    de los ultimos 6 meses.
 *  - viajesSinFacturar: viajes Finalizados que no estan en ninguna factura
 *    vigente (lo que se podria facturar ya).
 */
@RestController
@RequestMapping("/api/facturas")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR')")
public class FacturaCobrosController {

    static final int MESES = 6;
    static final int MAX_DEUDORES = 5;

    private final JdbcTemplate jdbc;

    public FacturaCobrosController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Rango(String clave, String etiqueta, double saldo, long facturas) {
    }

    public record Deudor(Long clienteId, String nombre, double saldo, double vencido, long facturas) {
    }

    public record Mes(String etiqueta, double facturado, double cobrado) {
    }

    public record CobrosResponse(List<Rango> antiguedad, List<Deudor> principalesDeudores, List<Mes> porMes,
            long viajesSinFacturar) {
    }

    @GetMapping("/cobros")
    public CobrosResponse cobros() {
        LocalDate hoy = LocalDate.now();
        String[][] rangos = {
                {"porVencer", "Por vencer"}, {"d30", "1 a 30 días"}, {"d60", "31 a 60 días"},
                {"d90", "61 a 90 días"}, {"mas90", "Más de 90 días"}};
        double[] saldo = new double[5];
        long[] cuenta = new long[5];
        jdbc.query("SELECT fecha_vencimiento, saldo FROM facturas WHERE estado <> 'ANULADA' AND saldo > 0", rs -> {
            long dias = java.time.temporal.ChronoUnit.DAYS.between(rs.getDate(1).toLocalDate(), hoy);
            int i = dias <= 0 ? 0 : dias <= 30 ? 1 : dias <= 60 ? 2 : dias <= 90 ? 3 : 4;
            saldo[i] += rs.getDouble(2);
            cuenta[i]++;
        });
        List<Rango> antiguedad = new ArrayList<>();
        for (int i = 0; i < rangos.length; i++) {
            antiguedad.add(new Rango(rangos[i][0], rangos[i][1], redondear(saldo[i]), cuenta[i]));
        }

        List<Deudor> deudores = jdbc.query("""
                SELECT c.id, c.nombre, SUM(f.saldo),
                       SUM(CASE WHEN f.fecha_vencimiento < ? THEN f.saldo ELSE 0 END), count(*)
                FROM facturas f JOIN clientes c ON c.id = f.cliente_id
                WHERE f.estado <> 'ANULADA' AND f.saldo > 0
                GROUP BY c.id, c.nombre ORDER BY SUM(f.saldo) DESC LIMIT ?
                """, (rs, n) -> new Deudor(rs.getLong(1), rs.getString(2), redondear(rs.getDouble(3)),
                        redondear(rs.getDouble(4)), rs.getLong(5)), Date.valueOf(hoy), MAX_DEUDORES);

        LocalDate primerMes = hoy.withDayOfMonth(1).minusMonths(MESES - 1);
        double[] facturado = new double[MESES];
        double[] cobrado = new double[MESES];
        jdbc.query("""
                SELECT EXTRACT(YEAR FROM fecha_emision), EXTRACT(MONTH FROM fecha_emision), COALESCE(SUM(total), 0)
                FROM facturas WHERE estado <> 'ANULADA' AND fecha_emision >= ?
                GROUP BY EXTRACT(YEAR FROM fecha_emision), EXTRACT(MONTH FROM fecha_emision)
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> sumar(facturado, primerMes, rs.getInt(1), rs.getInt(2), rs.getDouble(3)), Date.valueOf(primerMes));
        jdbc.query("""
                SELECT EXTRACT(YEAR FROM p.fecha), EXTRACT(MONTH FROM p.fecha), COALESCE(SUM(p.monto), 0)
                FROM pagos p JOIN facturas f ON f.id = p.factura_id
                WHERE f.estado <> 'ANULADA' AND p.fecha >= ?
                GROUP BY EXTRACT(YEAR FROM p.fecha), EXTRACT(MONTH FROM p.fecha)
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> sumar(cobrado, primerMes, rs.getInt(1), rs.getInt(2), rs.getDouble(3)), Date.valueOf(primerMes));
        Locale es = Locale.forLanguageTag("es-EC");
        List<Mes> porMes = new ArrayList<>();
        for (int i = 0; i < MESES; i++) {
            LocalDate mes = primerMes.plusMonths(i);
            String nombre = mes.getMonth().getDisplayName(TextStyle.SHORT, es).replace(".", "");
            porMes.add(new Mes(nombre.substring(0, 1).toUpperCase(es) + nombre.substring(1) + " " + (mes.getYear() % 100),
                    redondear(facturado[i]), redondear(cobrado[i])));
        }

        Long sinFacturar = jdbc.queryForObject("""
                SELECT count(*) FROM viajes v WHERE v.estado = 'FINALIZADO' AND NOT EXISTS (
                  SELECT 1 FROM factura_detalles d JOIN facturas f ON f.id = d.factura_id
                  WHERE d.viaje_id = v.id AND f.estado <> 'ANULADA')
                """, Long.class);

        return new CobrosResponse(antiguedad, deudores, porMes, sinFacturar == null ? 0 : sinFacturar);
    }

    public record ClientePorFacturar(Long clienteId, String nombre, String identificacion, long viajes, double km,
            LocalDateTime ultimoViaje) {
    }

    /**
     * Clientes con mas viajes Finalizados sin facturar (los primeros 8): la
     * lista "Facturar ahora" de Facturacion, que abre la factura nueva con el
     * cliente elegido y sus viajes ya marcados.
     */
    @GetMapping("/clientes-por-facturar")
    public List<ClientePorFacturar> clientesPorFacturar() {
        return jdbc.query("""
                SELECT c.id, c.nombre, c.identificacion, count(*) AS n, COALESCE(SUM(v.ruta_distancia_km), 0),
                       MAX(v.fecha_salida)
                FROM viajes v JOIN clientes c ON c.id = v.cliente_id
                WHERE v.estado = 'FINALIZADO' AND NOT EXISTS (
                  SELECT 1 FROM factura_detalles d JOIN facturas f ON f.id = d.factura_id
                  WHERE d.viaje_id = v.id AND f.estado <> 'ANULADA')
                GROUP BY c.id, c.nombre, c.identificacion
                ORDER BY n DESC, MAX(v.fecha_salida) DESC LIMIT 8
                """, (rs, i) -> new ClientePorFacturar(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4),
                        Math.round(rs.getDouble(5) * 10) / 10.0,
                        rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toLocalDateTime()));
    }

    private static void sumar(double[] destino, LocalDate primerMes, int anio, int mes, double valor) {
        int i = (anio - primerMes.getYear()) * 12 + mes - primerMes.getMonthValue();
        if (i >= 0 && i < destino.length) {
            destino[i] += valor;
        }
    }

    private static double redondear(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
