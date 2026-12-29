package com.trailersys.backend.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Limite de intentos fallidos de login por conexion (IP), en memoria.
 *
 * Antes el unico limite era por cuenta: 5 claves incorrectas bloqueaban la
 * cuenta 15 minutos para TODOS. Cualquiera que supiera el nombre del
 * administrador podia dejarlo afuera a proposito escribiendo 5 claves al
 * azar. Ahora:
 * <ul>
 *   <li>5 fallos seguidos contra una cuenta desde la MISMA IP bloquean esa
 *       cuenta solo para esa IP: el dueño, desde su propia conexion, sigue
 *       entrando.</li>
 *   <li>10 fallos desde una IP (contra cualquier cuenta) bloquean esa IP:
 *       frena a quien prueba muchas cuentas a la vez.</li>
 * </ul>
 * El bloqueo de la cuenta para todos (Usuario.bloqueadoHasta) sigue
 * existiendo como ultima red contra ataques desde muchas IP, pero con un
 * umbral mucho mas alto (ver AuthController).
 *
 * Al ser memoria, un reinicio del servidor limpia los contadores; es
 * aceptable porque el bloqueo de 15 minutos es un freno, no un registro.
 */
@Component
public class LoginLimitador {

    private record Contador(int fallos, Instant bloqueadoHasta, Instant ultimoFallo) {}

    private final int maxFallosCuentaIp;
    private final int maxFallosIp;
    private final Duration bloqueo;
    private final Clock clock;

    private final Map<String, Contador> porIp = new ConcurrentHashMap<>();
    private final Map<String, Contador> porCuentaIp = new ConcurrentHashMap<>();

    @Autowired
    public LoginLimitador(@Value("${trailersys.login.max-fallos-cuenta-ip:5}") int maxFallosCuentaIp,
                          @Value("${trailersys.login.max-fallos-ip:10}") int maxFallosIp,
                          @Value("${trailersys.login.minutos-bloqueo:15}") int minutosBloqueo) {
        this(maxFallosCuentaIp, maxFallosIp, Duration.ofMinutes(minutosBloqueo), Clock.systemUTC());
    }

    LoginLimitador(int maxFallosCuentaIp, int maxFallosIp, Duration bloqueo, Clock clock) {
        this.maxFallosCuentaIp = maxFallosCuentaIp;
        this.maxFallosIp = maxFallosIp;
        this.bloqueo = bloqueo;
        this.clock = clock;
    }

    /** Si la IP o la combinacion cuenta+IP esta bloqueada, el mensaje para el usuario. */
    public Optional<String> bloqueo(String ip, String username) {
        Instant ahora = clock.instant();
        Contador ipC = vigente(porIp, ip, ahora);
        if (ipC != null && ipC.bloqueadoHasta() != null) {
            return Optional.of("Demasiados intentos fallidos desde esta conexión. Vuelve a intentar en "
                    + minutos(ahora, ipC.bloqueadoHasta()) + ".");
        }
        Contador cuentaC = vigente(porCuentaIp, clave(ip, username), ahora);
        if (cuentaC != null && cuentaC.bloqueadoHasta() != null) {
            return Optional.of("Demasiados intentos fallidos. Vuelve a intentar en "
                    + minutos(ahora, cuentaC.bloqueadoHasta()) + ".");
        }
        return Optional.empty();
    }

    public void registrarFallo(String ip, String username) {
        Instant ahora = clock.instant();
        limpiarSiCrece(ahora);
        sumar(porIp, ip, maxFallosIp, ahora);
        sumar(porCuentaIp, clave(ip, username), maxFallosCuentaIp, ahora);
    }

    /** Login correcto: se olvidan los fallos de esa cuenta desde esa IP. */
    public void registrarExito(String ip, String username) {
        porCuentaIp.remove(clave(ip, username));
    }

    /** Un Administrador le puso una contraseña nueva: se levantan sus bloqueos en todas las IP. */
    public void desbloquearCuenta(String username) {
        String sufijo = "|" + normalizar(username);
        porCuentaIp.keySet().removeIf(k -> k.endsWith(sufijo));
    }

    private void sumar(Map<String, Contador> mapa, String clave, int maximo, Instant ahora) {
        mapa.compute(clave, (k, c) -> {
            Contador actual = c == null || expirado(c, ahora) ? new Contador(0, null, ahora) : c;
            int fallos = actual.fallos() + 1;
            Instant hasta = fallos >= maximo ? ahora.plus(bloqueo) : null;
            return new Contador(fallos, hasta, ahora);
        });
    }

    /** Devuelve el contador si sigue vigente; si ya vencio lo borra. */
    private Contador vigente(Map<String, Contador> mapa, String clave, Instant ahora) {
        Contador c = mapa.get(clave);
        if (c != null && expirado(c, ahora)) {
            mapa.remove(clave, c);
            return null;
        }
        return c;
    }

    /**
     * Un contador vence cuando termina su bloqueo, o (si no llego a
     * bloquearse) cuando pasa el tiempo de bloqueo sin fallos nuevos.
     */
    private boolean expirado(Contador c, Instant ahora) {
        if (c.bloqueadoHasta() != null) {
            return !c.bloqueadoHasta().isAfter(ahora);
        }
        return !c.ultimoFallo().plus(bloqueo).isAfter(ahora);
    }

    private void limpiarSiCrece(Instant ahora) {
        if (porIp.size() + porCuentaIp.size() > 20_000) {
            porIp.entrySet().removeIf(e -> expirado(e.getValue(), ahora));
            porCuentaIp.entrySet().removeIf(e -> expirado(e.getValue(), ahora));
        }
    }

    private static String clave(String ip, String username) {
        return ip + "|" + normalizar(username);
    }

    private static String normalizar(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private static String minutos(Instant ahora, Instant hasta) {
        long m = Math.max(1, (Duration.between(ahora, hasta).getSeconds() + 59) / 60);
        return m + (m == 1 ? " minuto" : " minutos");
    }
}
