package com.trailersys.backend.cliente.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import com.trailersys.backend.cliente.EstadoCliente;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import com.trailersys.backend.common.Validacion;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ClienteRequest(
        @NotBlank(message = "El nombre o razón social es obligatorio")
        @Size(max = 150, message = "El nombre no puede superar 150 caracteres") String nombre,
        @NotBlank(message = "La identificación es obligatoria")
        @Size(max = 30, message = "La identificación no puede superar 30 caracteres") String identificacion,
        @NotNull(message = "El estado es obligatorio") EstadoCliente estado,
        @NotBlank(message = "El teléfono es obligatorio")
        @Pattern(regexp = Validacion.TELEFONO_CLIENTE, message = Validacion.TELEFONO_CLIENTE_MENSAJE) String telefono,
        @Email(message = "Ingresa un correo válido")
        @Size(max = 120, message = "El correo no puede superar 120 caracteres") String correo,
        @NotBlank(message = "La dirección es obligatoria")
        @Size(max = 255, message = "La dirección no puede superar 255 caracteres") String direccion,
        @Size(max = 2000, message = "Los servicios no pueden superar 2000 caracteres") String servicios,
        @Size(max = 2000, message = "Las observaciones no pueden superar 2000 caracteres") String observaciones,
        @Min(value = 0, message = "El anticipo mínimo no puede ser negativo")
        @Max(value = 100, message = "El anticipo mínimo no puede superar el 100%") Integer porcentajeAnticipo
) {
}
