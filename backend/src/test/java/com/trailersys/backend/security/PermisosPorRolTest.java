package com.trailersys.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

/**
 * Cada rol solo modifica lo suyo, tambien llamando a la API directo (sin
 * pasar por el menu). Se usan DELETE sobre un id que no existe y lecturas de
 * los recursos de autoservicio: el rol permitido recibe 404/200 y el que no,
 * 403, sin crear ni borrar datos.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PermisosPorRolTest {

    private static final long NO_EXISTE = 987654321L;

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;

    private String token(Rol rol) throws Exception {
        String username = "permisos-" + rol.name().toLowerCase();
        if (usuarioRepository.findByUsernameIgnoreCase(username).isEmpty()) {
            usuarioRepository.save(new Usuario(username, passwordEncoder.encode("clave1234"), "Usuario " + username, null, rol));
        }
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"clave1234\"}".formatted(username)))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private int estado(RequestBuilder peticion) throws Exception {
        return mockMvc.perform(peticion).andReturn().getResponse().getStatus();
    }

    /** Recurso -> roles que SI pueden borrar (el resto debe recibir 403). */
    private static final Map<String, List<Rol>> BORRAR = Map.of(
            "/api/vehiculos/", List.of(Rol.ADMINISTRADOR, Rol.COORDINADOR),
            "/api/conductores/", List.of(Rol.ADMINISTRADOR, Rol.COORDINADOR),
            "/api/clientes/", List.of(Rol.ADMINISTRADOR),
            "/api/cargas/", List.of(Rol.ADMINISTRADOR, Rol.COORDINADOR),
            "/api/viajes/", List.of(Rol.ADMINISTRADOR, Rol.COORDINADOR),
            "/api/mantenimientos/", List.of(Rol.ADMINISTRADOR, Rol.MANTENIMIENTO));

    @Test
    void soloLosRolesQueGestionanCadaModuloPuedenBorrar() throws Exception {
        List<String> fallos = new ArrayList<>();
        for (var entrada : BORRAR.entrySet()) {
            for (Rol rol : Rol.values()) {
                int s = estado(delete(entrada.getKey() + NO_EXISTE).header("Authorization", "Bearer " + token(rol)));
                boolean permitido = entrada.getValue().contains(rol);
                if (permitido ? s == 403 : s != 403) {
                    fallos.add("%s %s -> %d".formatted(rol, entrada.getKey(), s));
                }
            }
        }
        assertThat(fallos).as("roles con permiso equivocado").isEmpty();
    }

    @Test
    void soloElSupervisorYElAdministradorValidanEntregas() throws Exception {
        for (Rol rol : Rol.values()) {
            int s = estado(post("/api/viajes/" + NO_EXISTE + "/validar-entrega")
                    .header("Authorization", "Bearer " + token(rol))
                    .contentType(MediaType.APPLICATION_JSON).content("{}"));
            if (rol == Rol.SUPERVISOR || rol == Rol.ADMINISTRADOR) {
                assertThat(s).as(rol.name()).isNotEqualTo(403);
            } else {
                assertThat(s).as(rol.name()).isEqualTo(403);
            }
        }
    }

    @Test
    void elAutoservicioEsSoloDeSuRol() throws Exception {
        Map<String, Rol> propios = Map.of("/api/mis-viajes", Rol.CONDUCTOR, "/api/mis-cargas", Rol.CLIENTE,
                "/api/mis-facturas", Rol.CLIENTE);
        for (var entrada : propios.entrySet()) {
            for (Rol rol : Rol.values()) {
                int s = estado(get(entrada.getKey()).header("Authorization", "Bearer " + token(rol)));
                if (rol == entrada.getValue()) {
                    assertThat(s).as(rol + " " + entrada.getKey()).isNotEqualTo(403);
                } else {
                    assertThat(s).as(rol + " " + entrada.getKey()).isEqualTo(403);
                }
            }
        }
    }

    @Test
    void conductorYClienteNoVenNadaDeLaOperacion() throws Exception {
        for (Rol rol : new Rol[] { Rol.CONDUCTOR, Rol.CLIENTE }) {
            for (String ruta : List.of("/api/vehiculos", "/api/conductores", "/api/clientes", "/api/cargas", "/api/viajes",
                    "/api/facturas", "/api/dashboard/resumen", "/api/dashboard/pendientes", "/api/dashboard/viajes-en-ruta",
                    "/api/usuarios", "/api/auditoria", "/api/reclamos")) {
                assertThat(estado(get(ruta).header("Authorization", "Bearer " + token(rol)))).as(rol + " " + ruta).isEqualTo(403);
            }
        }
    }
}
