package com.trailersys.backend.dashboard;

import java.util.List;

/**
 * Datos para las graficas de "Analisis de la operacion" del Dashboard
 * (GET /api/dashboard/analitica). Todo se calcula con consultas agregadas
 * (count/sum ... group by) para que responda rapido aun con la base grande.
 *
 * - viajesPorEstado: cuantos viajes hay en cada estado (toda la historia).
 * - kmPorMes: kilometros de los viajes FINALIZADOS en los ultimos 12 meses
 *   (por mes de fecha_salida, el actual incluido).
 * - mantenimientoPorMes: costo de mantenimiento de los ultimos 12 meses,
 *   separado en preventivo y correctivo.
 * - rutasFrecuentes: las 5 rutas (origen -> destino) con mas viajes, sin
 *   contar los cancelados.
 * - cargaPorTipo: los tipos de carga con mas peso transportado (kg), sin
 *   contar las canceladas.
 * - facturacionPorMes: monto facturado (facturas no anuladas, por mes de
 *   emision) y cobrado (pagos de esas facturas, por mes del pago) en los
 *   ultimos 12 meses.
 * - porCobrar: saldo pendiente hoy de todas las facturas no anuladas.
 */
public record AnaliticaResponse(ViajesPorEstado viajesPorEstado, List<KmMes> kmPorMes,
        List<MantenimientoMes> mantenimientoPorMes, List<RutaFrecuente> rutasFrecuentes,
        List<CargaTipo> cargaPorTipo, List<FacturacionMes> facturacionPorMes, double porCobrar) {

    public record ViajesPorEstado(long programados, long enCurso, long finalizados, long cancelados) {
    }

    public record KmMes(String etiqueta, double km, long viajes) {
    }

    public record MantenimientoMes(String etiqueta, double preventivo, double correctivo) {
    }

    public record RutaFrecuente(String origen, String destino, long viajes) {
    }

    public record FacturacionMes(String etiqueta, double facturado, double cobrado) {
    }

    public record CargaTipo(String tipo, long cargas, long pesoKg) {
    }
}
