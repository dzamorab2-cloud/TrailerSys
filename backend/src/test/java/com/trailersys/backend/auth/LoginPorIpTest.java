package com.trailersys.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

/**
 * El limite por IP, de punta a punta: un atacante que prueba claves contra
 * el administrador queda bloqueado en SU conexion, pero el administrador
 * sigue entrando desde la suya.
 */
// Contexto propio (otro limite por IP) con su propia base H2: si compartiera
// la base "trailersys" en memoria, al arrancar recrearia el esquema
// (create-drop) bajo los pies de los demas contextos de prueba abiertos.
@SpringBootTest(properties = {
        "trailersys.login.max-fallos-ip=10",
        "spring.datasource.url=jdbc:h2:mem:loginporip;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
class LoginPorIpTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private ResultActions login(String ip, String username, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .with(req -> { req.setRemoteAddr(ip); return req; })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)));
    }

    @Test
    void unAtacanteNoPuedeBloquearAlAdministradorEnSuPropiaConexion() throws Exception {
        usuarioRepository.save(new Usuario("jefeip", passwordEncoder.encode("claveJefe123"), "Jefe", null, Rol.ADMINISTRADOR));

        for (int i = 0; i < 5; i++) {
            login("203.0.113.9", "jefeip", "adivinando" + i).andExpect(status().isUnauthorized());
        }
        // El atacante queda bloqueado, aun si acertara la clave.
        String mensaje = login("203.0.113.9", "jefeip", "claveJefe123")
                .andExpect(status().isTooManyRequests())
                .andReturn().getResponse().getContentAsString();
        assertThat(mensaje).contains("Demasiados intentos");

        // El administrador, desde su conexion, entra sin problema.
        login("198.51.100.7", "jefeip", "claveJefe123").andExpect(status().isOk());
    }

    @Test
    void diezFallosDesdeUnaIpContraCuentasDistintasBloqueanEsaIp() throws Exception {
        usuarioRepository.save(new Usuario("victimaip", passwordEncoder.encode("claveVictima1"), "Victima", null, Rol.SUPERVISOR));

        for (int i = 0; i < 10; i++) {
            // Tambien cuentan los usuarios que no existen.
            login("203.0.113.50", "noexiste" + i, "x").andExpect(status().isUnauthorized());
        }
        String mensaje = login("203.0.113.50", "victimaip", "claveVictima1")
                .andExpect(status().isTooManyRequests())
                .andReturn().getResponse().getContentAsString();
        assertThat(mensaje).contains("desde esta conexión");

        login("198.51.100.8", "victimaip", "claveVictima1").andExpect(status().isOk());
    }
}
