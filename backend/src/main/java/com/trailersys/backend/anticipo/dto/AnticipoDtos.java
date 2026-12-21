package com.trailersys.backend.anticipo.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import com.trailersys.backend.anticipo.Anticipo;
import com.trailersys.backend.anticipo.EstadoAnticipo;
import com.trailersys.backend.anticipo.EstadoProforma;
import com.trailersys.backend.facturacion.MetodoPago;
import com.trailersys.backend.viaje.EstadoViaje;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Peticiones y respuestas de proformas y anticipos. */
public final class AnticipoDtos {

    private AnticipoDtos() {
    }

    public record ProformaValorRequest(
            @NotNull(message = "Ingresa el valor del servicio")
            @DecimalMin(value = "0.01", message = "El valor del servicio debe ser mayor a 0")
            @Digits(integer = 10, fraction = 2, message = "Usa como máximo 2 decimales") BigDecimal subtotal) {
    }

    public record RegistrarAnticipoRequest(
            @NotNull(message = "Ingresa el monto del pago")
            @DecimalMin(value = "0.01", message = "El monto debe ser mayor a 0")
            @Digits(integer = 10, fraction = 2, message = "Usa como máximo 2 decimales") BigDecimal monto,
            LocalDate fecha,
            @NotNull(message = "Selecciona la forma de pago") MetodoPago metodo,
            @Size(max = 80, message = "El banco no puede superar 80 caracteres") String banco,
            @Size(max = 120, message = "El número de comprobante no puede superar 120 caracteres") String referencia,
            @Size(max = 500, message = "La observación no puede superar 500 caracteres") String observacion,
            String comprobante) {
    }

    public record MotivoRequest(
            @NotBlank(message = "Escribe el motivo")
            @Size(min = 10, max = 500, message = "El motivo debe tener entre 10 y 500 caracteres") String motivo) {
    }

    public record AnticipoResponse(
            Long id, String numero, LocalDate fecha, BigDecimal monto, MetodoPago metodo, String banco,
            String referencia, EstadoAnticipo estado, boolean reportadoPorCliente, boolean tieneComprobante,
            String observacion, String registradoPor, LocalDateTime fechaRegistro, String verificadoPor,
            LocalDateTime fechaVerificacion, String motivoRechazo, boolean aplicadoEnFactura) {

        public static AnticipoResponse from(Anticipo a) {
            return new AnticipoResponse(a.getId(), a.getNumero(), a.getFecha(), a.getMonto(), a.getMetodo(),
                    a.getBanco(), a.getReferencia(), a.getEstado(), a.isReportadoPorCliente(), a.isTieneComprobante(),
                    a.getObservacion(), a.getRegistradoPor(), a.getFechaRegistro(), a.getVerificadoPor(),
                    a.getFechaVerificacion(), a.getMotivoRechazo(), a.getPago() != null);
        }
    }

    public record ProformaResponse(
            Long id, String numero, EstadoProforma estado,
            Long viajeId, String origen, String destino, EstadoViaje estadoViaje, LocalDateTime fechaSalida,
            Long clienteId, String clienteNombre,
            BigDecimal subtotal, BigDecimal ivaPorcentaje, BigDecimal iva, BigDecimal total,
            int porcentajeMinimo, BigDecimal minimoRequerido, BigDecimal pagadoConfirmado,
            BigDecimal enVerificacion, BigDecimal faltaParaMinimo, BigDecimal saldoPendiente,
            BigDecimal disponibleParaRegistrar, int porcentajePagado,
            boolean habilitadoParaSalir, String mensajeHabilitacion,
            boolean autorizadaSinAnticipo, String motivoAutorizacion, String autorizadoPor,
            LocalDateTime fechaAutorizacion, String motivoAnulacion,
            Long facturaId, String facturaNumero,
            LocalDateTime fechaCreacion, String creadoPor,
            BigDecimal saldoAFavorCliente,
            List<AnticipoResponse> anticipos) {
    }

    /** Resumen corto para las tarjetas de viajes (sin la lista de anticipos). */
    public record ResumenAnticipo(
            Long viajeId, Long proformaId, String proformaNumero, EstadoProforma estado, BigDecimal total,
            int porcentajeMinimo, BigDecimal pagadoConfirmado, int porcentajePagado, long porVerificar,
            boolean habilitadoParaSalir, boolean autorizadaSinAnticipo) {
    }

    /** Lo que ve el conductor: si su viaje puede salir, sin montos. */
    public record HabilitacionViaje(boolean tieneProforma, boolean habilitado, String mensaje) {
    }

    public record ValorSugerido(BigDecimal valor, BigDecimal distanciaKm, Integer pesoKg, String detalle) {
    }

    public record SaldoAFavor(Long clienteId, BigDecimal monto) {
    }
}
