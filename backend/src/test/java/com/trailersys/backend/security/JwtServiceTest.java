package com.trailersys.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

class JwtServiceTest {

    private final JwtService service = new JwtService("clave-secreta-de-pruebas-1234567890-abcdefgh", 60);

    @Test
    void unTokenEmitidoPorLaAppSeValidaYTraeCuentaVersionYRol() {
        Claims claims = service.validarYObtenerClaims(service.generarToken(5L, "ana", "COORDINADOR", 3));

        assertThat(claims.getSubject()).isEqualTo("ana");
        assertThat(claims.get("uid", Number.class).longValue()).isEqualTo(5L);
        assertThat(claims.get("sv", Number.class).intValue()).isEqualTo(3);
        assertThat(claims.get("rol", String.class)).isEqualTo("COORDINADOR");
    }

    @Test
    void unTokenCifradoJweDeCincoPartesSeRechazaSinProcesarlo() {
        assertThatThrownBy(() -> service.validarYObtenerClaims("a.b.c.d.e"))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("Formato de token no admitido");
    }

    @Test
    void unTokenGiganteSeRechazaSinProcesarlo() {
        String gigante = "a".repeat(5000) + ".b.c";
        assertThatThrownBy(() -> service.validarYObtenerClaims(gigante))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void unTokenConFirmaAlteradaSeRechaza() {
        String token = service.generarToken(5L, "ana", "COORDINADOR", 0);
        String alterado = token.substring(0, token.length() - 3) + (token.endsWith("AAA") ? "BBB" : "AAA");
        assertThatThrownBy(() -> service.validarYObtenerClaims(alterado)).isInstanceOf(JwtException.class);
    }
}
