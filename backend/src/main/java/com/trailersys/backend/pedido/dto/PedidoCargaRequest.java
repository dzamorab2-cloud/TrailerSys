package com.trailersys.backend.pedido.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A diferencia de CargaRequest (uso interno de Administrador/Coordinador),
 * este DTO no tiene clienteId ni estado: el cliente que hace el pedido
 * nunca elige a nombre de que cliente lo crea (siempre el suyo propio,
 * resuelto en el backend a partir de la sesion) ni en que estado queda
 * (siempre Pendiente, a la espera de que un Coordinador le arme un viaje).
 */
public record PedidoCargaRequest(
        @NotBlank(message = "La descripción es obligatoria")
        @Size(max = 255, message = "La descripción no puede superar 255 caracteres") String descripcion,
        @NotBlank(message = "El tipo de mercancía es obligatorio")
        @Size(max = 60, message = "El tipo de mercancía no puede superar 60 caracteres") String tipo,
        @NotNull(message = "El peso es obligatorio") @Min(value = 1, message = "El peso debe ser mayor a 0")
        @Max(value = 100_000, message = "El peso no puede superar 100.000 kg") Integer peso,
        @NotBlank(message = "El origen es obligatorio")
        @Size(max = 150, message = "El origen no puede superar 150 caracteres") String origen,
        @NotBlank(message = "El destino es obligatorio")
        @Size(max = 150, message = "El destino no puede superar 150 caracteres") String destino,
        String observaciones
) {
}
