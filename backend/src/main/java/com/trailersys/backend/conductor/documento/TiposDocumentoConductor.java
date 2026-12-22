package com.trailersys.backend.conductor.documento;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tipos de documento de un conductor (la licencia ya esta en la ficha del
 * conductor, con su numero, categoria y vencimiento).
 */
public final class TiposDocumentoConductor {

    public static final String OTRO = "OTRO";

    public static final Map<String, String> ETIQUETAS;
    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("CERTIFICADO_MEDICO", "Certificado médico");
        m.put("EXAMEN_PSICOSENSOMETRICO", "Examen psicosensométrico");
        m.put("CAPACITACION", "Curso de manejo defensivo");
        m.put("ANTECEDENTES", "Récord policial");
        m.put("MATERIALES_PELIGROSOS", "Permiso para materiales peligrosos");
        m.put(OTRO, "Otro documento");
        ETIQUETAS = java.util.Collections.unmodifiableMap(m);
    }

    private TiposDocumentoConductor() {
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
