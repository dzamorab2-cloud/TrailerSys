package com.trailersys.backend.vehiculo.combustible;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class CombustibleDtos {

    private CombustibleDtos() {
    }

    /** cantidad en la unidad indicada (GALONES o LITROS) y precio por esa unidad. */
    public record CargaRequest(
            @NotNull(message = "La fecha es obligatoria.") LocalDate fecha,
            @NotNull(message = "El kilometraje del odómetro es obligatorio.") Integer kilometraje,
            @NotNull(message = "La cantidad es obligatoria.") BigDecimal cantidad,
            String unidad,
            @NotNull(message = "El precio es obligatorio.") BigDecimal precioUnitario,
            Long conductorId,
            @Size(max = 120, message = "La estación admite hasta 120 caracteres.") String estacion,
            @Size(max = 300, message = "La observación admite hasta 300 caracteres.") String observacion) {
    }

    /**
     * kmRecorridos, rendimiento (km/gal) y costoKm se calculan contra la carga
     * anterior del mismo camion; la primera carga no tiene con que compararse.
     */
    public record CargaResponse(Long id, Long vehiculoId, LocalDate fecha, Integer kilometraje, BigDecimal galones,
            BigDecimal litros, String unidadRegistro, BigDecimal precioGalon, BigDecimal total, String estacion,
            Long conductorId, String conductorNombre, String observacion, boolean tieneRecibo, String reciboNombre,
            Integer kmRecorridos, BigDecimal rendimiento, BigDecimal costoKm, boolean anormal, String motivoAnormal,
            String registradoPor) {
    }

    public record ResumenVehiculo(long cargas, BigDecimal galones, BigDecimal gastoTotal, BigDecimal gastoMes,
            BigDecimal gastoAnio, BigDecimal rendimientoPromedio, BigDecimal costoKmPromedio, long anormales) {
    }

    public record CombustibleVehiculo(ResumenVehiculo resumen, List<CargaResponse> cargas) {
    }

    public record Mes(String etiqueta, BigDecimal gasto, BigDecimal galones) {
    }

    public record PorVehiculo(Long vehiculoId, String placa, long cargas, BigDecimal gasto12Meses,
            BigDecimal rendimiento, BigDecimal costoKm, long anormales) {
    }

    public record Anormal(Long vehiculoId, String placa, Long cargaId, LocalDate fecha, BigDecimal rendimiento,
            BigDecimal promedio, String motivo) {
    }

    public record ResumenFlota(BigDecimal gastoMes, BigDecimal gastoAnio, BigDecimal galonesMes,
            BigDecimal rendimientoFlota, BigDecimal costoKmFlota, List<Mes> porMes, List<PorVehiculo> porVehiculo,
            List<Anormal> anormalesRecientes) {
    }
}
