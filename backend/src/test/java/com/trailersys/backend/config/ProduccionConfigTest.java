package com.trailersys.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trailersys.backend.usuario.UsuarioRepository;
import com.trailersys.backend.vehiculo.VehiculoRepository;

/**
 * Lo mismo que activa application-prod.properties: sin cuentas ni datos demo,
 * solo el administrador inicial de las variables de entorno, y sin el boton
 * "Generar operacion de demo". Usa su propia base H2 para no tocar las demas pruebas.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:trailersysprod;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "trailersys.demo.sembrar=false",
        "trailersys.demo.operacion-habilitada=false",
        "trailersys.simulacion.habilitada=false",
        "trailersys.admin-inicial.usuario=jefe",
        "trailersys.admin-inicial.password=ClaveInicial2026",
        "trailersys.admin-inicial.correo=jefe@empresa.ec" })
class ProduccionConfigTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private VehiculoRepository vehiculoRepository;

    @Test
    void enProduccionNoHayCuentasNiDatosDemoYLaOperacionDeDemoEstaApagada() throws Exception {
        assertThat(usuarioRepository.findByUsernameIgnoreCase("admin")).isEmpty();
        assertThat(usuarioRepository.findByUsernameIgnoreCase("coordinador")).isEmpty();
        assertThat(vehiculoRepository.count()).isZero();
        assertThat(usuarioRepository.findByUsernameIgnoreCase("jefe")).isPresent();

        mockMvc.perform(get("/api/auth/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulacionHabilitada").value(false))
                .andExpect(jsonPath("$.demoHabilitada").value(false));

        // Las claves demo publicas no sirven.
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"password\":\"admin1234\"}")).andExpect(status().isUnauthorized());

        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"jefe\",\"password\":\"ClaveInicial2026\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(body).get("token").asText();
        mockMvc.perform(post("/api/demo/operacion").header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
        assertThat(vehiculoRepository.count()).isZero();
    }
}
