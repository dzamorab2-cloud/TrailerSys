package com.trailersys.backend.security;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.security.Keys;

/**
 * Genera y valida los JWT que reemplazan la sesion simulada en
 * sessionStorage del frontend (ver js/roles.js, trailersysSetSession).
 */
@Service
public class JwtService {

    private final SecretKey key;
    private final long expirationMinutes;

    public JwtService(
            @Value("${trailersys.jwt.secret}") String secret,
            @Value("${trailersys.jwt.expiration-minutes}") long expirationMinutes) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMinutes = expirationMinutes;
    }

    /**
     * Ademas del usuario y su rol, el token lleva el id de la cuenta ("uid")
     * y su version de sesion ("sv"): JwtAuthenticationFilter los compara en
     * cada peticion con la base para poder cerrar sesiones al instante.
     */
    public String generarToken(Long usuarioId, String username, String rol, int versionSesion) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(username)
                .claim("uid", usuarioId)
                .claim("sv", versionSesion)
                .claim("rol", rol)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(expirationMinutes, ChronoUnit.MINUTES)))
                .signWith(key)
                .compact();
    }

    /**
     * Los tokens de la app son JWS firmados: tres partes separadas por punto
     * y unos cientos de caracteres. Cualquier otra cosa se rechaza antes de
     * llegar a jjwt. Asi un token cifrado (JWE, cinco partes) o gigante no
     * puede aprovechar CVE-2026-142242 (consumo de memoria al descomprimir un
     * JWE en jjwt, sin version corregida todavia).
     */
    private static final int LARGO_MAXIMO_TOKEN = 4096;

    public Claims validarYObtenerClaims(String token) {
        if (token == null || token.length() > LARGO_MAXIMO_TOKEN || token.chars().filter(c -> c == '.').count() != 2) {
            throw new MalformedJwtException("Formato de token no admitido.");
        }
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
