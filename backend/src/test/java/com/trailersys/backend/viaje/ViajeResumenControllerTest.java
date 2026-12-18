package com.trailersys.backend.viaje;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.cliente.ClienteRepository;
import com.trailersys.backend.cliente.EstadoCliente;
import com.trailersys.backend.conductor.Conductor;
import com.trailersys.backend.conductor.ConductorRepository;
import com.trailersys.backend.conductor.EstadoConductor;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;
import com.trailersys.backend.vehiculo.EstadoVehiculo;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;

/** GET /api/viajes/resumen: indicadores de la pantalla de Viajes. */
@SpringBootTest
@AutoConfigureMockMvc
class ViajeResumenControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ViajeRepository viajeRepository;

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

    private JsonNode resumen(String token) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get("/api/viajes/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void resumenCuentaEstadosAtrasadosYSalidasDeHoy() throws Exception {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo(
                "VRES-0001", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 0, 0, null, null));
        Conductor conductor = conductorRepository.save(new Conductor(
                "Conductor Resumen", "CI-VRES", "0999999999", null, "LIC-VRES", "Tipo B",
                LocalDate.now().plusYears(1), EstadoConductor.DISPONIBLE, null, null, null));
        Cliente cliente = clienteRepository.save(new Cliente(
                "Cliente Resumen", "CI-VRES-CLI", EstadoCliente.ACTIVO, "0999999999", null, "Direccion", null, null));

        String token = tokenPara("adminviajesresumen", Rol.ADMINISTRADOR);
        JsonNode antes = resumen(token);

        // En curso que ya debio llegar (salio hace 2 dias, dura 5 horas).
        Viaje atrasado = new Viaje(vehiculo, conductor, cliente, null, "Res-A", "Res-B",
                LocalDateTime.now().minusDays(2), EstadoViaje.EN_CURSO, null);
        atrasado.setRutaDuracionMin(300.0);
        viajeRepository.save(atrasado);
        // En curso a tiempo (salio hace 1 hora, dura 10 horas).
        Viaje aTiempo = new Viaje(vehiculo, conductor, cliente, null, "Res-A", "Res-B",
                LocalDateTime.now().minusHours(1), EstadoViaje.EN_CURSO, null);
        aTiempo.setRutaDuracionMin(600.0);
        viajeRepository.save(aTiempo);
        // Programado que sale hoy (a las 23:59, siempre "hoy").
        viajeRepository.save(new Viaje(vehiculo, conductor, cliente, null, "Res-A", "Res-B",
                LocalDate.now().atTime(23, 59), EstadoViaje.PROGRAMADO, null));
        viajeRepository.save(new Viaje(vehiculo, conductor, cliente, null, "Res-A", "Res-B",
                LocalDateTime.now().minusDays(3), EstadoViaje.CANCELADO, null));

        JsonNode despues = resumen(token);
        assertThat(despues.get("enCurso").asLong() - antes.get("enCurso").asLong()).isEqualTo(2);
        assertThat(despues.get("atrasados").asLong() - antes.get("atrasados").asLong()).isEqualTo(1);
        assertThat(despues.get("programados").asLong() - antes.get("programados").asLong()).isEqualTo(1);
        assertThat(despues.get("salenHoy").asLong() - antes.get("salenHoy").asLong()).isEqualTo(1);
        assertThat(despues.get("cancelados").asLong() - antes.get("cancelados").asLong()).isEqualTo(1);
        assertThat(despues.get("total").asLong() - antes.get("total").asLong()).isEqualTo(4);
    }

    @Test
    void supervisorPuedeVerElResumen() throws Exception {
        resumen(tokenPara("supervisorviajesresumen", Rol.SUPERVISOR));
    }

    @Test
    void conductorNoPuedeVerElResumen() throws Exception {
        String token = tokenPara("conductorviajesresumen", Rol.CONDUCTOR);
        mockMvc.perform(get("/api/viajes/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
