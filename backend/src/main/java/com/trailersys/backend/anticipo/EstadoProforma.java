package com.trailersys.backend.anticipo;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** Estado de una proforma (cotizacion previa al viaje). FACTURADA = ya se convirtio en la factura final; ANULADA = el viaje se cancelo (sus anticipos confirmados quedan como saldo a favor del cliente). */
public enum EstadoProforma {
    VIGENTE("Vigente"),FACTURADA("Facturada"),ANULADA("Anulada");

    private final String etiqueta;

    EstadoProforma(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    @JsonValue
    public String getEtiqueta() {
        return etiqueta;
    }

    @JsonCreator
    public static EstadoProforma desdeEtiqueta(String valor) {
        for (EstadoProforma e : values()) {
            if (e.etiqueta.equalsIgnoreCase(valor) || e.name().equalsIgnoreCase(valor)) {
                return e;
            }
        }
        throw new IllegalArgumentException("Estado invalido: " + valor);
    }
}
