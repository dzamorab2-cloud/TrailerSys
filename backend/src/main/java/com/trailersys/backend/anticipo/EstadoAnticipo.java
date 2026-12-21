package com.trailersys.backend.anticipo;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** Estado de un anticipo. Solo CONFIRMADO cuenta para el minimo que habilita la salida del viaje. POR_VERIFICAR = lo reporto el cliente y falta que oficina lo revise; POR_COBRAR = cheque recibido que todavia no se hace efectivo. */
public enum EstadoAnticipo {
    POR_VERIFICAR("Por verificar"),POR_COBRAR("Cheque por cobrar"),CONFIRMADO("Confirmado"),RECHAZADO("Rechazado");

    private final String etiqueta;

    EstadoAnticipo(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    @JsonValue
    public String getEtiqueta() {
        return etiqueta;
    }

    @JsonCreator
    public static EstadoAnticipo desdeEtiqueta(String valor) {
        for (EstadoAnticipo e : values()) {
            if (e.etiqueta.equalsIgnoreCase(valor) || e.name().equalsIgnoreCase(valor)) {
                return e;
            }
        }
        throw new IllegalArgumentException("Estado invalido: " + valor);
    }
}
