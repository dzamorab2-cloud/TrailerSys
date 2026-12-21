package com.trailersys.backend.mantenimiento.dto;

import java.time.LocalDate;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Size;

import com.trailersys.backend.mantenimiento.TipoMantenimiento;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record MantenimientoRequest(
        @NotNull(message = "Selecciona un vehículo") Long vehiculoId,
        @NotNull(message = "El tipo es obligatorio") TipoMantenimiento tipo,
        @NotNull(message = "La fecha es obligatoria") LocalDate fecha,
        @NotNull(message = "El kilometraje es obligatorio") @Min(value = 0, message = "El kilometraje no puede ser negativo")
        @Max(value = 3_000_000, message = "El kilometraje no puede superar 3.000.000 km") Integer kilometraje,
        @NotNull(message = "El costo es obligatorio") @DecimalMin(value = "0", message = "El costo no puede ser negativo")
        @DecimalMax(value = "1000000", message = "El costo no puede superar $1.000.000")
        @Digits(integer = 7, fraction = 2, message = "El costo admite como máximo 2 decimales") Double costo,
        LocalDate proximoServicio,
        @NotBlank(message = "La descripción es obligatoria")
        @Size(max = 255, message = "La descripción no puede superar 255 caracteres") String descripcion
) {
}
