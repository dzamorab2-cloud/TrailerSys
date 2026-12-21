package com.trailersys.backend.conductor.dto;

import java.time.LocalDate;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import com.trailersys.backend.common.Validacion;

import com.trailersys.backend.conductor.EstadoConductor;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ConductorRequest(
        @NotBlank(message = "El nombre es obligatorio")
        @Size(max = 150, message = "El nombre no puede superar 150 caracteres") String nombres,
        @NotBlank(message = "La identificación es obligatoria")
        @Size(max = 30, message = "La identificación no puede superar 30 caracteres") String identificacion,
        @NotBlank(message = "El teléfono es obligatorio")
        @Pattern(regexp = Validacion.TELEFONO_CELULAR, message = Validacion.TELEFONO_CELULAR_MENSAJE) String telefono,
        @Email(message = "Ingresa un correo válido")
        @Size(max = 120, message = "El correo no puede superar 120 caracteres") String correo,
        @NotBlank(message = "El número de licencia es obligatorio")
        @Size(max = 40, message = "El número de licencia no puede superar 40 caracteres") String licenciaNumero,
        @NotBlank(message = "La categoría es obligatoria")
        @Size(max = 20, message = "La categoría no puede superar 20 caracteres") String licenciaCategoria,
        @NotNull(message = "La fecha de vencimiento es obligatoria") LocalDate licenciaVencimiento,
        @NotNull(message = "El estado es obligatorio") EstadoConductor estado,
        Long vehiculoId,
        @Size(max = 2000, message = "Las observaciones no pueden superar 2000 caracteres") String observaciones,
        String foto,
        /** Opcional: solo se usa para calcular la edad mostrada en la guia/perfil. */
        @Past(message = "La fecha de nacimiento debe ser anterior a hoy") LocalDate fechaNacimiento
) {
}
