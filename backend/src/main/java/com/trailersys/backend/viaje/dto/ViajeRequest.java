package com.trailersys.backend.viaje.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

import java.time.LocalDateTime;
import jakarta.validation.constraints.Size;

import com.trailersys.backend.viaje.EstadoViaje;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ViajeRequest(
        @NotNull(message = "Selecciona un vehículo") Long vehiculoId,
        @NotNull(message = "Selecciona un conductor") Long conductorId,
        @NotNull(message = "Selecciona un cliente") Long clienteId,
        Long cargaId,
        @NotBlank(message = "El origen es obligatorio")
        @Size(max = 150, message = "El origen no puede superar 150 caracteres") String origen,
        @NotBlank(message = "El destino es obligatorio")
        @Size(max = 150, message = "El destino no puede superar 150 caracteres") String destino,
        @NotNull(message = "La fecha de salida es obligatoria") LocalDateTime fechaSalida,
        @NotNull(message = "El estado es obligatorio") EstadoViaje estado,
        @Size(max = 2000, message = "Las observaciones no pueden superar 2000 caracteres") String observaciones,
        @Valid RutaDto ruta,
        @DecimalMin(value = "0.01", message = "El valor del servicio debe ser mayor a 0")
        @Digits(integer = 10, fraction = 2, message = "El valor del servicio admite como máximo 2 decimales")
        BigDecimal valorServicio,
        @Size(max = 300, message = "El motivo de la autorización admite hasta 300 caracteres")
        String motivoDocumentosVencidos
) {
    /** Compatibilidad: peticion sin valor del servicio (viajes sin proforma). */
    public ViajeRequest(Long vehiculoId, Long conductorId, Long clienteId, Long cargaId, String origen, String destino,
                        LocalDateTime fechaSalida, EstadoViaje estado, String observaciones, RutaDto ruta) {
        this(vehiculoId, conductorId, clienteId, cargaId, origen, destino, fechaSalida, estado, observaciones, ruta, null, null);
    }
}
