package com.trailersys.backend.facturacion.reporte;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Reporte de cobros: lo cobrado en el periodo y el estado actual de anticipos y cartera. */
public record ReporteCobros(
        LocalDate desde,
        LocalDate hasta,
        Long clienteId,
        String clienteNombre,
        Resumen resumen,
        List<Mes> porMes,
        List<Grupo> porForma,
        List<Grupo> porBanco,
        List<AnticipoFila> chequesPorCobrar,
        List<AnticipoFila> porVerificar,
        List<SaldoCliente> saldoAFavor,
        List<CarteraCliente> cartera) {

    /**
     * Montos del periodo (anticipos confirmados y pagos registrados directo en
     * facturas) y, aparte, los pendientes de hoy, que no dependen del periodo.
     */
    public record Resumen(
            BigDecimal anticiposConfirmados, long cantidadAnticipos,
            BigDecimal pagosFacturas, long cantidadPagos,
            BigDecimal totalCobrado,
            BigDecimal chequesPorCobrar, BigDecimal porVerificar,
            BigDecimal saldoAFavor, BigDecimal carteraPendiente, BigDecimal carteraVencida) {
    }

    public record Mes(String mes, BigDecimal anticipos, BigDecimal pagosFacturas) {
    }

    public record Grupo(String nombre, long cantidad, BigDecimal monto) {
    }

    public record AnticipoFila(Long id, String numero, Long proformaId, String proforma, String cliente,
            LocalDate fecha, String metodo, String banco, String referencia, BigDecimal monto,
            boolean reportadoPorCliente) {
    }

    public record SaldoCliente(Long clienteId, String cliente, long anticipos, BigDecimal monto) {
    }

    public record CarteraCliente(Long clienteId, String cliente, long facturas, BigDecimal saldo,
            BigDecimal vencido, LocalDate vencimientoMasAntiguo) {
    }
}
