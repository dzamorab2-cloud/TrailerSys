package com.trailersys.backend;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Convierte las etiquetas legibles que usan las pruebas ("CI-PED-001",
 * "PED-0001"...) en datos con el formato que exige la API: cedula de 10
 * digitos, RUC de 13 y placa ABC-1234.
 *
 * La misma etiqueta da siempre el mismo codigo dentro de la corrida, asi
 * que las pruebas de duplicados (dos altas con la misma etiqueta) siguen
 * chocando igual que antes, y etiquetas distintas nunca colisionan.
 */
public final class CodigosPrueba {

    private static final Map<String, Integer> NUMEROS = new ConcurrentHashMap<>();
    private static final AtomicInteger SIGUIENTE = new AtomicInteger(1);

    private CodigosPrueba() {
    }

    private static int numero(String etiqueta) {
        return NUMEROS.computeIfAbsent(etiqueta, e -> SIGUIENTE.getAndIncrement());
    }

    /** Cedula de 10 digitos que empieza con 99 (no choca con datos sembrados). */
    public static String cedula(String etiqueta) {
        if (etiqueta != null && etiqueta.matches("\\d{10}")) return etiqueta;
        return "99" + String.format("%08d", numero(etiqueta));
    }

    /** RUC de 13 digitos (cedula de prueba + 001). */
    public static String ruc(String etiqueta) {
        if (etiqueta != null && etiqueta.matches("\\d{10}|\\d{13}")) return etiqueta;
        return cedula(etiqueta) + "001";
    }

    /** Placa ABC-1234 con letras derivadas del numero (ZAA-0001, ZAA-0002...). */
    public static String placa(String etiqueta) {
        if (etiqueta != null && etiqueta.toUpperCase().matches("[A-Z]{3}-\\d{3,4}")) return etiqueta.toUpperCase();
        int n = numero("placa:" + etiqueta);
        int letras = n / 10000;
        return "Z" + (char) ('A' + (letras / 26) % 26) + (char) ('A' + letras % 26) + "-" + String.format("%04d", n % 10000);
    }
}
