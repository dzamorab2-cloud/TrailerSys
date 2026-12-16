package com.trailersys.backend.dashboard;

import java.util.List;

/**
 * Viajes por periodo (fecha_salida) para la grafica de tendencia del
 * Dashboard - la misma idea que ya usaba el Conductor con "viajes por mes"
 * (ver ResumenConductorResponse) pero a nivel de toda la operacion, para
 * Administrador/Coordinador/Mantenimiento/Supervisor.
 *
 * "viajesPorDia" conserva su nombre por compatibilidad, aunque con
 * periodo=12m cada punto es un mes.
 */
public record TendenciaResponse(String periodo, long total, List<Punto> viajesPorDia) {
    public record Punto(String etiqueta, long cantidad) {
    }
}
