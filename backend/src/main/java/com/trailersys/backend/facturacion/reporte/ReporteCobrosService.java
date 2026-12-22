package com.trailersys.backend.facturacion.reporte;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.trailersys.backend.common.ResourceNotFoundException;
import com.trailersys.backend.facturacion.MetodoPago;
import com.trailersys.backend.facturacion.reporte.ReporteCobros.AnticipoFila;
import com.trailersys.backend.facturacion.reporte.ReporteCobros.CarteraCliente;
import com.trailersys.backend.facturacion.reporte.ReporteCobros.Grupo;
import com.trailersys.backend.facturacion.reporte.ReporteCobros.Mes;
import com.trailersys.backend.facturacion.reporte.ReporteCobros.Resumen;
import com.trailersys.backend.facturacion.reporte.ReporteCobros.SaldoCliente;

/**
 * Arma el reporte de cobros con consultas de solo lectura.
 *
 * Lo cobrado del periodo suma los anticipos confirmados y los pagos que se
 * registraron directo en una factura. Los pagos que nacieron de un anticipo al
 * facturar (anticipos.pago_id) no se suman otra vez: ese dinero ya se conto
 * cuando se confirmo el anticipo. Cheques por cobrar, pagos por verificar,
 * saldo a favor y cartera son la foto de hoy y solo respetan el filtro de cliente.
 */
@Service
public class ReporteCobrosService {

    private static final String SIN_BANCO = "Sin banco registrado";

    private final JdbcTemplate jdbc;

    public ReporteCobrosService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public ReporteCobros generar(LocalDate desde, LocalDate hasta, Long clienteId) {
        if (desde != null && hasta != null && desde.isAfter(hasta)) {
            throw new IllegalArgumentException("La fecha inicial no puede ser posterior a la final.");
        }
        String clienteNombre = null;
        if (clienteId != null) {
            List<String> nombres = jdbc.queryForList("SELECT nombre FROM clientes WHERE id = ?", String.class, clienteId);
            if (nombres.isEmpty()) {
                throw new ResourceNotFoundException("Cliente no encontrado.");
            }
            clienteNombre = nombres.get(0);
        }

        Filtro anticipos = new Filtro("a.fecha", "a.cliente_id", desde, hasta, clienteId);
        Filtro pagos = new Filtro("p.fecha", "f.cliente_id", desde, hasta, clienteId);
        String deAnticipos = " FROM anticipos a WHERE a.estado = 'CONFIRMADO'" + anticipos.periodo() + anticipos.cliente();
        String dePagos = " FROM pagos p JOIN facturas f ON f.id = p.factura_id WHERE f.estado <> 'ANULADA'"
                + " AND NOT EXISTS (SELECT 1 FROM anticipos x WHERE x.pago_id = p.id)" + pagos.periodo() + pagos.cliente();

        Object[] sumaAnt = suma("SELECT count(*), COALESCE(SUM(a.monto), 0)" + deAnticipos, anticipos.params(true));
        Object[] sumaPag = suma("SELECT count(*), COALESCE(SUM(p.monto), 0)" + dePagos, pagos.params(true));

        // Por forma de pago y por banco (los pagos directos de factura no guardan banco).
        Map<String, Grupo> porForma = new LinkedHashMap<>();
        Map<String, Grupo> porBanco = new LinkedHashMap<>();
        jdbc.query("SELECT a.metodo, COALESCE(NULLIF(TRIM(a.banco), ''), '" + SIN_BANCO + "'), count(*), SUM(a.monto)"
                + deAnticipos + " GROUP BY a.metodo, COALESCE(NULLIF(TRIM(a.banco), ''), '" + SIN_BANCO + "')", rs -> {
                    acumular(porForma, etiqueta(rs.getString(1)), rs.getLong(3), rs.getBigDecimal(4));
                    acumular(porBanco, rs.getString(2), rs.getLong(3), rs.getBigDecimal(4));
                }, anticipos.params(true));
        jdbc.query("SELECT p.metodo, count(*), SUM(p.monto)" + dePagos + " GROUP BY p.metodo", rs -> {
            acumular(porForma, etiqueta(rs.getString(1)), rs.getLong(2), rs.getBigDecimal(3));
            acumular(porBanco, SIN_BANCO, rs.getLong(2), rs.getBigDecimal(3));
        }, pagos.params(true));

        // Por mes (se agrupa en Java para no depender de funciones de fecha de cada motor).
        Map<String, BigDecimal[]> meses = new java.util.TreeMap<>();
        jdbc.query("SELECT a.fecha, a.monto" + deAnticipos, rs -> {
            BigDecimal[] m = mes(meses, rs.getDate(1));
            m[0] = m[0].add(rs.getBigDecimal(2));
        }, anticipos.params(true));
        jdbc.query("SELECT p.fecha, p.monto" + dePagos, rs -> {
            BigDecimal[] m = mes(meses, rs.getDate(1));
            m[1] = m[1].add(rs.getBigDecimal(2));
        }, pagos.params(true));
        List<Mes> porMes = meses.entrySet().stream()
                .map(e -> new Mes(e.getKey(), e.getValue()[0], e.getValue()[1])).toList();

        List<AnticipoFila> cheques = anticiposEnEstado("POR_COBRAR", anticipos);
        List<AnticipoFila> porVerificar = anticiposEnEstado("POR_VERIFICAR", anticipos);

        List<SaldoCliente> saldoAFavor = jdbc.query("""
                SELECT c.id, c.nombre, count(*), SUM(a.monto) FROM anticipos a
                JOIN proformas pr ON pr.id = a.proforma_id JOIN clientes c ON c.id = a.cliente_id
                WHERE a.estado = 'CONFIRMADO' AND pr.estado = 'ANULADA'""" + anticipos.cliente()
                + " GROUP BY c.id, c.nombre ORDER BY SUM(a.monto) DESC",
                (rs, n) -> new SaldoCliente(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getBigDecimal(4)),
                anticipos.params(false));

        LocalDate hoy = LocalDate.now();
        List<CarteraCliente> cartera = jdbc.query("""
                SELECT c.id, c.nombre, count(*), SUM(f.saldo),
                       SUM(CASE WHEN f.fecha_vencimiento < ? THEN f.saldo ELSE 0 END), MIN(f.fecha_vencimiento)
                FROM facturas f JOIN clientes c ON c.id = f.cliente_id
                WHERE f.estado IN ('PENDIENTE', 'PARCIAL', 'VENCIDA') AND f.saldo > 0""" + pagos.cliente()
                + " GROUP BY c.id, c.nombre ORDER BY SUM(f.saldo) DESC",
                (rs, n) -> new CarteraCliente(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getBigDecimal(4),
                        rs.getBigDecimal(5), rs.getDate(6) == null ? null : rs.getDate(6).toLocalDate()),
                concat(new Object[] { Date.valueOf(hoy) }, pagos.params(false)));

        BigDecimal anticiposMonto = (BigDecimal) sumaAnt[1];
        BigDecimal pagosMonto = (BigDecimal) sumaPag[1];
        Resumen resumen = new Resumen(anticiposMonto, (Long) sumaAnt[0], pagosMonto, (Long) sumaPag[0],
                anticiposMonto.add(pagosMonto),
                total(cheques.stream().map(AnticipoFila::monto).toList()),
                total(porVerificar.stream().map(AnticipoFila::monto).toList()),
                total(saldoAFavor.stream().map(SaldoCliente::monto).toList()),
                total(cartera.stream().map(CarteraCliente::saldo).toList()),
                total(cartera.stream().map(CarteraCliente::vencido).toList()));

        return new ReporteCobros(desde, hasta, clienteId, clienteNombre, resumen, porMes,
                ordenar(porForma), ordenar(porBanco), cheques, porVerificar, saldoAFavor, cartera);
    }

    private List<AnticipoFila> anticiposEnEstado(String estado, Filtro filtro) {
        return jdbc.query("""
                SELECT a.id, a.numero, pr.id, pr.numero, c.nombre, a.fecha, a.metodo, a.banco, a.referencia, a.monto,
                       a.reportado_por_cliente
                FROM anticipos a JOIN proformas pr ON pr.id = a.proforma_id JOIN clientes c ON c.id = a.cliente_id
                WHERE a.estado = ?""" + filtro.cliente() + " ORDER BY a.fecha, a.id",
                (rs, n) -> new AnticipoFila(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4),
                        rs.getString(5), rs.getDate(6).toLocalDate(), etiqueta(rs.getString(7)), rs.getString(8),
                        rs.getString(9), rs.getBigDecimal(10), rs.getBoolean(11)),
                concat(new Object[] { estado }, filtro.params(false)));
    }

    private Object[] suma(String sql, Object[] params) {
        Object[] r = { 0L, BigDecimal.ZERO };
        jdbc.query(sql, rs -> {
            r[0] = rs.getLong(1);
            r[1] = rs.getBigDecimal(2);
        }, params);
        return r;
    }

    private static BigDecimal[] mes(Map<String, BigDecimal[]> meses, Date fecha) {
        String clave = fecha.toLocalDate().toString().substring(0, 7);
        return meses.computeIfAbsent(clave, k -> new BigDecimal[] { BigDecimal.ZERO, BigDecimal.ZERO });
    }

    private static void acumular(Map<String, Grupo> grupos, String nombre, long cantidad, BigDecimal monto) {
        Grupo previo = grupos.get(nombre);
        grupos.put(nombre, previo == null ? new Grupo(nombre, cantidad, monto)
                : new Grupo(nombre, previo.cantidad() + cantidad, previo.monto().add(monto)));
    }

    private static List<Grupo> ordenar(Map<String, Grupo> grupos) {
        return grupos.values().stream().sorted((a, b) -> b.monto().compareTo(a.monto())).toList();
    }

    private static BigDecimal total(List<BigDecimal> montos) {
        return montos.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String etiqueta(String metodo) {
        try {
            return MetodoPago.valueOf(metodo).getEtiqueta();
        } catch (RuntimeException e) {
            return metodo;
        }
    }

    private static Object[] concat(Object[] a, Object[] b) {
        Object[] r = new Object[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    /** Condiciones opcionales de fecha y cliente con sus parametros, en orden. */
    private record Filtro(String columnaFecha, String columnaCliente, LocalDate desde, LocalDate hasta, Long clienteId) {
        String periodo() {
            return (desde != null ? " AND " + columnaFecha + " >= ?" : "") + (hasta != null ? " AND " + columnaFecha + " <= ?" : "");
        }

        String cliente() {
            return clienteId != null ? " AND " + columnaCliente + " = ?" : "";
        }

        Object[] params(boolean conPeriodo) {
            List<Object> p = new ArrayList<>();
            if (conPeriodo && desde != null) p.add(Date.valueOf(desde));
            if (conPeriodo && hasta != null) p.add(Date.valueOf(hasta));
            if (clienteId != null) p.add(clienteId);
            return p.toArray();
        }
    }
}
