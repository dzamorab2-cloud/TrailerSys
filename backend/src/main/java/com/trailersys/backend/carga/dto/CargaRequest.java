package com.trailersys.backend.carga.dto;

import com.trailersys.backend.carga.EstadoCarga;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Size;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CargaRequest(
        @NotBlank(message = "La descripción es obligatoria")
        @Size(max = 255, message = "La descripción no puede superar 255 caracteres") String descripcion,
        @NotNull(message = "Selecciona un cliente") Long clienteId,
        @NotBlank(message = "El tipo de mercancía es obligatorio")
        @Size(max = 60, message = "El tipo de mercancía no puede superar 60 caracteres") String tipo,
        @NotNull(message = "El peso es obligatorio") @Min(value = 1, message = "El peso debe ser mayor a 0")
        @Max(value = 100_000, message = "El peso no puede superar 100.000 kg") Integer peso,
        @NotBlank(message = "El origen es obligatorio")
        @Size(max = 150, message = "El origen no puede superar 150 caracteres") String origen,
        @NotBlank(message = "El destino es obligatorio")
        @Size(max = 150, message = "El destino no puede superar 150 caracteres") String destino,
        @NotNull(message = "El estado es obligatorio") EstadoCarga estado,
        String observaciones
) {
}
