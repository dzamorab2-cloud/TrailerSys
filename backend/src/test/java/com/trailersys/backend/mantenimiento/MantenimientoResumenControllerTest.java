package com.trailersys.backend.mantenimiento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;
import com.trailersys.backend.vehiculo.EstadoVehiculo;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;

/** GET /api/mantenimientos/resumen. */
@SpringBootTest
@AutoConfigureMockMvc
class MantenimientoResumenControllerTest {

    @Autowired private MantenimientoRepository mantenimientoRepository;
    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private VehiculoRepository vehiculoRepository;

    private String tokenPara(String username, Rol rol) throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase(username).isEmpty()) {
            usuarioRepository.save(new Usuario(username, passwordEncoder.encode("clave1234"), "Usuario " + username, null, rol));
        }
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"clave1234\"}".formatted(username)))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private JsonNode getJson(String url, String token) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private Vehiculo vehiculo(String placa) {
        return vehiculoRepository.save(new Vehiculo(placa, "Marca", "Modelo", "Tipo", 2021, "Azul", EstadoVehiculo.DISPONIBLE, 100, 10, null, null));
    }

    @Test
    void cuentaPorVehiculoYArmaLaAgendaDeLaSemana() throws Exception {
        String token = tokenPara("adminmantres", Rol.ADMINISTRADOR);
        JsonNode antes = getJson("/api/mantenimientos/resumen", token);

        Vehiculo vencido = vehiculo("MRS-0001");
        // Dos registros vencidos del mismo vehiculo: cuenta una sola vez.
        mantenimientoRepository.save(new Mantenimiento(vencido, TipoMantenimiento.PREVENTIVO,
                LocalDate.now().minusDays(90), 100, 100.0, LocalDate.now().minusDays(60), "a"));
        mantenimientoRepository.save(new Mantenimiento(vencido, TipoMantenimiento.PREVENTIVO,
                LocalDate.now().minusDays(40), 100, 100.0, LocalDate.now().minusDays(10), "b"));
        Vehiculo semana = vehiculo("MRS-0002");
        mantenimientoRepository.save(new Mantenimiento(semana, TipoMantenimiento.CORRECTIVO,
                LocalDate.now(), 100, 250.0, LocalDate.now().plusDays(3), "c"));

        JsonNode d = getJson("/api/mantenimientos/resumen", token);
        assertThat(d.get("vencidos").asLong() - antes.get("vencidos").asLong()).isEqualTo(1);
        assertThat(d.get("proximos7").asLong() - antes.get("proximos7").asLong()).isEqualTo(1);
        assertThat(d.get("proximos30").asLong() - antes.get("proximos30").asLong()).isEqualTo(1);
        assertThat(d.get("gastoMes").asDouble() - antes.get("gastoMes").asDouble()).isEqualTo(250.0);
        assertThat(d.get("gastoPorMes")).hasSize(12);
        assertThat(d.get("gastoPorMes").get(11).get("correctivo").asDouble()
                - antes.get("gastoPorMes").get(11).get("correctivo").asDouble()).isEqualTo(250.0);
        boolean enAgenda = false;
        for (JsonNode a : d.get("estaSemana")) {
            enAgenda |= a.get("placa").asText().equals("MRS-0002");
        }
        assertThat(enAgenda).isTrue();
    }

    @Test
    void coordinadorNoPuedeVerElResumenDeMantenimientos() throws Exception {
        String token = tokenPara("coordmantres", Rol.COORDINADOR);
        mockMvc.perform(get("/api/mantenimientos/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
