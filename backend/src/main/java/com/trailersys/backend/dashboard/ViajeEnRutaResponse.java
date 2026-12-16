package com.trailersys.backend.dashboard;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Un viaje En Curso para el mapa "Viajes en ruta" del Dashboard: datos
 * basicos, las coordenadas de origen/destino, el trazado guardado de la
 * ruta (si el viaje lo tiene; reducido a pocos puntos) y la ultima
 * ubicacion que reporto el conductor (si reporto alguna).
 */
public record ViajeEnRutaResponse(Long id, String origen, String destino, String placa, String conductor,
        LocalDateTime fechaSalida, double origenLat, double origenLng, double destinoLat, double destinoLng,
        Double distanciaKm, Double duracionMin, List<double[]> path,
        Double reportadaLat, Double reportadaLng, LocalDateTime reportadaEn) {
}
