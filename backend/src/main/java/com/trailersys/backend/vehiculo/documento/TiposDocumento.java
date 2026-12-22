package com.trailersys.backend.vehiculo.documento;

import java.util.LinkedHashMap;
import java.util.Map;

/** Tipos de documento de un camion y su nombre para mostrar. */
public final class TiposDocumento {

    public static final String OTRO = "OTRO";

    public static final Map<String, String> ETIQUETAS;
    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("SOAT", "SOAT");
        m.put("MATRICULA", "Matrícula");
        m.put("REVISION_TECNICA", "Revisión técnica vehicular");
        m.put("PERMISO_OPERACION", "Permiso de operación");
        m.put("POLIZA_SEGURO", "Póliza de seguro");
        m.put(OTRO, "Otro documento");
        ETIQUETAS = java.util.Collections.unmodifiableMap(m);
    }

    private TiposDocumento() {
    }

    public static boolean valido(String tipo) {
        return tipo != null && ETIQUETAS.containsKey(tipo);
    }

    public static String etiqueta(String tipo, String nombre) {
        if (OTRO.equals(tipo) && nombre != null && !nombre.isBlank()) {
            return nombre;
        }
        return ETIQUETAS.getOrDefault(tipo, tipo);
    }
}
