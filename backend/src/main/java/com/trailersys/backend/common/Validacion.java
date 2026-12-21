package com.trailersys.backend.common;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Reglas de formato que dependen de si el dato es nuevo o cambio (no se
 * pueden expresar solo con anotaciones en el DTO).
 *
 * La base trae miles de registros de demostracion con identificaciones y
 * placas sinteticas (SYN-...). Si la regla se aplicara siempre, editar
 * cualquier otro campo de uno de esos registros fallaria. Por eso la
 * identificacion y la placa se validan al crear y cuando la persona las
 * cambia; si se guardan igual que estaban, se aceptan como estan.
 *
 * Los errores salen como IllegalArgumentException, que
 * GlobalExceptionHandler convierte en 400 con este mismo mensaje.
 */
public final class Validacion {

    public static final String TELEFONO_CLIENTE = "^0\\d{8,9}$";
    public static final String TELEFONO_CLIENTE_MENSAJE =
            "El teléfono debe tener solo números: 10 dígitos (celular 09...) o 9 (fijo con código de provincia).";
    public static final String TELEFONO_CELULAR = "^09\\d{8}$";
    public static final String TELEFONO_CELULAR_MENSAJE = "El teléfono debe tener 10 dígitos, solo números, y empezar con 09.";

    private static final Pattern CEDULA_O_RUC = Pattern.compile("^\\d{10}(\\d{3})?$");
    private static final Pattern CEDULA = Pattern.compile("^\\d{10}$");
    private static final Pattern PLACA = Pattern.compile("^[A-Z]{3}-\\d{3,4}$");

    private Validacion() {
    }

    /** Cedula (10 digitos) o RUC (13), solo si es nueva o cambio respecto de {@code anterior}. */
    public static void identificacionCliente(String valor, String anterior) {
        if (cambio(valor, anterior) && !CEDULA_O_RUC.matcher(valor.trim()).matches()) {
            throw new IllegalArgumentException(
                    "La identificación debe ser una cédula de 10 dígitos o un RUC de 13, solo números.");
        }
    }

    /** Cedula de 10 digitos, solo si es nueva o cambio. */
    public static void cedulaConductor(String valor, String anterior) {
        if (cambio(valor, anterior) && !CEDULA.matcher(valor.trim()).matches()) {
            throw new IllegalArgumentException("La cédula debe tener 10 dígitos, solo números.");
        }
    }

    /** Placa ecuatoriana ABC-123 o ABC-1234, solo si es nueva o cambio. */
    public static void placa(String valor, String anterior) {
        if (cambio(valor, anterior) && !PLACA.matcher(valor.trim().toUpperCase(Locale.ROOT)).matches()) {
            throw new IllegalArgumentException("La placa debe tener el formato ABC-1234 (3 letras, guion y 3 o 4 números).");
        }
    }

    /** Normaliza una placa para guardarla: sin espacios y en mayusculas. */
    public static String normalizarPlaca(String valor) {
        return valor == null ? null : valor.trim().toUpperCase(Locale.ROOT);
    }

    /** Origen y destino no pueden ser el mismo lugar. */
    public static void rutaDistinta(String origen, String destino) {
        if (origen != null && destino != null && origen.trim().equalsIgnoreCase(destino.trim())) {
            throw new IllegalArgumentException("El origen y el destino no pueden ser el mismo.");
        }
    }

    /** Un conductor debe ser mayor de edad (la licencia profesional exige 18 años). */
    public static void mayorDeEdad(java.time.LocalDate fechaNacimiento) {
        if (fechaNacimiento != null && fechaNacimiento.isAfter(java.time.LocalDate.now().minusYears(18))) {
            throw new IllegalArgumentException("El conductor debe tener al menos 18 años.");
        }
    }

    private static boolean cambio(String valor, String anterior) {
        return valor != null && (anterior == null || !Objects.equals(valor.trim().toUpperCase(Locale.ROOT),
                anterior.trim().toUpperCase(Locale.ROOT)));
    }
}
