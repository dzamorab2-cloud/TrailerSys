package com.trailersys.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoginLimitadorTest {

    /** Reloj que la prueba adelanta a mano, para no esperar 15 minutos reales. */
    private static final class RelojManual extends Clock {
        private Instant ahora = Instant.parse("2026-12-29T12:00:00Z");

        void avanzar(Duration d) { ahora = ahora.plus(d); }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    private RelojManual reloj;
    private LoginLimitador limitador;

    @BeforeEach
    void setUp() {
        reloj = new RelojManual();
        limitador = new LoginLimitador(5, 10, Duration.ofMinutes(15), reloj);
    }

    private void fallar(String ip, String usuario, int veces) {
        for (int i = 0; i < veces; i++) {
            limitador.registrarFallo(ip, usuario);
        }
    }

    @Test
    void cincoFallosBloqueanLaCuentaSoloParaEsaIp() {
        fallar("1.1.1.1", "admin", 5);

        assertThat(limitador.bloqueo("1.1.1.1", "admin")).hasValueSatisfying(m ->
                assertThat(m).contains("Demasiados intentos fallidos").contains("15 minutos"));
        // El administrador, desde su propia conexion, sigue pudiendo entrar.
        assertThat(limitador.bloqueo("2.2.2.2", "admin")).isEmpty();
        // Y el atacante todavia puede intentar con otra cuenta (hasta el limite por IP).
        assertThat(limitador.bloqueo("1.1.1.1", "coordinador")).isEmpty();
    }

    @Test
    void cuatroFallosNoBloqueanYUnLoginCorrectoReiniciaLaCuenta() {
        fallar("1.1.1.1", "admin", 4);
        assertThat(limitador.bloqueo("1.1.1.1", "admin")).isEmpty();

        limitador.registrarExito("1.1.1.1", "admin");
        fallar("1.1.1.1", "admin", 4);
        assertThat(limitador.bloqueo("1.1.1.1", "admin")).isEmpty();
    }

    @Test
    void diezFallosDesdeUnaIpContraVariasCuentasBloqueanLaIp() {
        for (int i = 0; i < 10; i++) {
            limitador.registrarFallo("3.3.3.3", "usuario" + i);
        }
        assertThat(limitador.bloqueo("3.3.3.3", "otro")).hasValueSatisfying(m ->
                assertThat(m).contains("desde esta conexión"));
        assertThat(limitador.bloqueo("4.4.4.4", "otro")).isEmpty();
    }

    @Test
    void elBloqueoVenceALos15Minutos() {
        fallar("1.1.1.1", "admin", 5);
        reloj.avanzar(Duration.ofMinutes(14));
        assertThat(limitador.bloqueo("1.1.1.1", "admin")).hasValueSatisfying(m ->
                assertThat(m).contains("1 minuto"));

        reloj.avanzar(Duration.ofMinutes(1));
        assertThat(limitador.bloqueo("1.1.1.1", "admin")).isEmpty();
    }

    @Test
    void fallosEspaciadosMasDe15MinutosNoSeAcumulan() {
        fallar("1.1.1.1", "admin", 4);
        reloj.avanzar(Duration.ofMinutes(16));
        fallar("1.1.1.1", "admin", 4);
        assertThat(limitador.bloqueo("1.1.1.1", "admin")).isEmpty();
    }

    @Test
    void desbloquearCuentaLevantaElBloqueoEnTodasLasIpSinImportarMayusculas() {
        fallar("1.1.1.1", "Admin", 5);
        fallar("5.5.5.5", "admin", 5);

        limitador.desbloquearCuenta("ADMIN");

        assertThat(limitador.bloqueo("1.1.1.1", "admin")).isEmpty();
        assertThat(limitador.bloqueo("5.5.5.5", "admin")).isEmpty();
    }
}
