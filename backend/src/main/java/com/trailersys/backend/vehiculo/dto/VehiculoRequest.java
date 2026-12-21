package com.trailersys.backend.vehiculo.dto;

import com.trailersys.backend.vehiculo.EstadoVehiculo;
import jakarta.validation.constraints.Size;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record VehiculoRequest(
        @NotBlank(message = "La placa es obligatoria")
        @Size(max = 20, message = "La placa no puede superar 20 caracteres") String placa,
        @NotBlank(message = "La marca es obligatoria")
        @Size(max = 60, message = "La marca no puede superar 60 caracteres") String marca,
        @NotBlank(message = "El modelo es obligatorio")
        @Size(max = 60, message = "El modelo no puede superar 60 caracteres") String modelo,
        @NotBlank(message = "El tipo es obligatorio")
        @Size(max = 40, message = "El tipo no puede superar 40 caracteres") String tipo,
        // El frontend ya limita a currentYear+1 (no tiene sentido validarlo
        // exacto aqui, @Max no admite un valor dinamico); este tope generoso
        // es solo para que una llamada directa a la API no pueda guardar un
        // año absurdo como 99999.
        @NotNull(message = "El año es obligatorio")
        @Min(value = 1980, message = "El año debe ser 1980 o posterior")
        @Max(value = 2100, message = "El año no puede ser mayor a 2100") Integer anio,
        @NotBlank(message = "El color es obligatorio")
        @Size(max = 40, message = "El color no puede superar 40 caracteres") String color,
        @NotNull(message = "El estado es obligatorio") EstadoVehiculo estado,
        @NotNull(message = "El kilometraje es obligatorio") @Min(value = 0, message = "El kilometraje no puede ser negativo")
        @Max(value = 3_000_000, message = "El kilometraje no puede superar 3.000.000 km") Integer kilometraje,
        @NotNull(message = "La capacidad es obligatoria") @Min(value = 1, message = "La capacidad debe ser mayor a 0")
        @Max(value = 100_000, message = "La capacidad no puede superar 100.000 kg") Integer capacidad,
        @Size(max = 2000, message = "Las observaciones no pueden superar 2000 caracteres") String observaciones,
        String foto
) {
}
