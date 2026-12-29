package com.trailersys.backend.security;

import java.io.IOException;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.trailersys.backend.usuario.EstadoSesion;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Lee el header "Authorization: Bearer <token>", lo valida y autentica la
 * solicitud en el SecurityContext. Si no hay token o es invalido, la
 * solicitud sigue como anonima (SecurityConfig decide si eso basta o no).
 *
 * Una firma valida ya no basta: la cuenta debe seguir existiendo y activa,
 * con el mismo nombre y rol, y la version de sesion del token debe ser la
 * actual. Asi, desactivar una cuenta, cambiarle la contraseña o el rol, o
 * "Cerrar sesiones" la saca en la siguiente peticion, sin esperar las 8
 * horas de vida del token. Los tokens emitidos antes de este cambio (sin
 * "uid") se rechazan: basta con volver a iniciar sesion.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final SesionService sesionService;

    public JwtAuthenticationFilter(JwtService jwtService, SesionService sesionService) {
        this.jwtService = jwtService;
        this.sesionService = sesionService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");

        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7);
            try {
                Claims claims = jwtService.validarYObtenerClaims(token);
                String username = claims.getSubject();
                String rol = claims.get("rol", String.class);
                Number uid = claims.get("uid", Number.class);
                Number sv = claims.get("sv", Number.class);

                EstadoSesion estado = uid == null ? null
                        : sesionService.estado(uid.longValue()).orElse(null);
                if (estado != null && estado.aceptaToken(username, rol, sv == null ? null : sv.intValue())) {
                    List<SimpleGrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_" + rol));
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(estado.username(), null, authorities);
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } else {
                    SecurityContextHolder.clearContext();
                }
            } catch (JwtException | IllegalArgumentException | ClassCastException ex) {
                SecurityContextHolder.clearContext();
            }
        }

        filterChain.doFilter(request, response);
    }
}
