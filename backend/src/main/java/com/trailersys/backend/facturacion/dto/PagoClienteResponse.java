package com.trailersys.backend.facturacion.dto;

import java.math.BigDecimal;
import java.util.List;

/** Resultado de un abono repartido: cuanto se aplico a cada factura. */
public record PagoClienteResponse(BigDecimal aplicado, BigDecimal saldoCliente, List<Aplicacion> facturas) {

    public record Aplicacion(Long facturaId, String numero, BigDecimal monto, BigDecimal saldo, String estado) {
    }
}
