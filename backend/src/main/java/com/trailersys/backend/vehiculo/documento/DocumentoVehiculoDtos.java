package com.trailersys.backend.vehiculo.documento;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class DocumentoVehiculoDtos {

    private DocumentoVehiculoDtos() {
    }

    public record DocumentoRequest(
            @NotBlank(message = "Elige el tipo de documento.") String tipo,
            @Size(max = 80, message = "El nombre admite hasta 80 caracteres.") String nombre,
            @Size(max = 60, message = "El número admite hasta 60 caracteres.") String numero,
            LocalDate fechaEmision,
            @NotNull(message = "Ingresa la fecha de vencimiento.") LocalDate fechaVencimiento,
            @Size(max = 300, message = "La observación admite hasta 300 caracteres.") String observacion) {
    }

    /** estado: VENCIDO, POR_VENCER (dentro de los dias de aviso) o VIGENTE. */
    public record DocumentoResponse(
            Long id, Long vehiculoId, String placa, String tipo, String tipoEtiqueta, String nombre, String numero,
            LocalDate fechaEmision, LocalDate fechaVencimiento, long diasParaVencer, String estado,
            String observacion, boolean tieneArchivo, String archivoNombre, String archivoTipo, Long archivoTamano,
            String registradoPor, LocalDateTime fechaRegistro, String actualizadoPor, LocalDateTime fechaActualizacion) {

        static DocumentoResponse from(DocumentoVehiculo d, LocalDate hoy, int diasAviso) {
            long dias = ChronoUnit.DAYS.between(hoy, d.getFechaVencimiento());
            String estado = dias < 0 ? "VENCIDO" : dias <= diasAviso ? "POR_VENCER" : "VIGENTE";
            return new DocumentoResponse(d.getId(), d.getVehiculo().getId(), d.getVehiculo().getPlaca(), d.getTipo(),
                    TiposDocumento.etiqueta(d.getTipo(), d.getNombre()), d.getNombre(), d.getNumero(),
                    d.getFechaEmision(), d.getFechaVencimiento(), dias, estado, d.getObservacion(),
                    d.getArchivoNombre() != null, d.getArchivoNombre(), d.getArchivoTipo(), d.getArchivoTamano(),
                    d.getRegistradoPor(), d.getFechaRegistro(), d.getActualizadoPor(), d.getFechaActualizacion());
        }
    }
}
