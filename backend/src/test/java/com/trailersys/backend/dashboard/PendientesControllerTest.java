package com.trailersys.backend.dashboard;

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
import com.trailersys.backend.CodigosPrueba;
import com.trailersys.backend.carga.Carga;
import com.trailersys.backend.carga.CargaRepository;
import com.trailersys.backend.carga.EstadoCarga;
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
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.Viaje;
import com.trailersys.backend.viaje.ViajeRepository;

/**
 * GET /api/dashboard/pendientes: panel "Pendientes" del Dashboard de
 * Coordinador y Supervisor. Expone viajes y cargas de toda la operacion, asi
 * que Mantenimiento, Conductor y Cliente no deben poder leerlo.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PendientesControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ViajeRepository viajeRepository;
    @Autowired private CargaRepository cargaRepository;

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

    private JsonNode pendientes(String token) throws Exception {
        String body = mockMvc.perform(get("/api/dashboard/pendientes").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    @Test
    void soloLaOperacionPuedeVerLosPendientes() throws Exception {
        for (Rol rol : new Rol[] { Rol.ADMINISTRADOR, Rol.COORDINADOR, Rol.SUPERVISOR }) {
            mockMvc.perform(get("/api/dashboard/pendientes")
                    .header("Authorization", "Bearer " + tokenPara("pend-ok-" + rol.name().toLowerCase(), rol)))
                    .andExpect(status().isOk());
        }
        for (Rol rol : new Rol[] { Rol.MANTENIMIENTO, Rol.CONDUCTOR, Rol.CLIENTE }) {
            mockMvc.perform(get("/api/dashboard/pendientes")
                    .header("Authorization", "Bearer " + tokenPara("pend-no-" + rol.name().toLowerCase(), rol)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/dashboard/pendientes")).andExpect(status().isUnauthorized());
    }

    @Test
    void listaEntregasPorValidarViajesAtrasadosYCargasPorAsignar() throws Exception {
        String token = tokenPara("pend-supervisor", Rol.SUPERVISOR);
        JsonNode antes = pendientes(token);

        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo(CodigosPrueba.placa("PEND-VEH"), "Volvo", "FH", "Tráiler",
                2020, "Blanco", EstadoVehiculo.EN_RUTA, 1000, 20000, null, null));
        Conductor conductor = conductorRepository.save(new Conductor("Conductor Pendientes", CodigosPrueba.cedula("PEND-CON"),
                "0991112233", null, "LIC-PEND", "Tipo E", LocalDate.now().plusYears(1), EstadoConductor.EN_RUTA, null, null, null));
        Cliente cliente = clienteRepository.save(new Cliente("Cliente Pendientes", CodigosPrueba.cedula("PEND-CLI"),
                EstadoCliente.ACTIVO, "0991112233", null, "Av. Principal", null, null));

        // Llego hace mucho y nadie la valido: debe salir primera (mas antigua).
        Viaje porValidar = new Viaje(vehiculo, conductor, cliente, null, "Quito", "Ambato",
                LocalDateTime.of(2000, 1, 1, 8, 0), EstadoViaje.EN_CURSO, null);
        porValidar.setEntregaConfirmada(true);
        porValidar.setFechaEntregaConfirmada(LocalDateTime.of(2000, 1, 1, 12, 0));
        porValidar = viajeRepository.save(porValidar);

        // Ya validada: no debe aparecer.
        Viaje validada = new Viaje(vehiculo, conductor, cliente, null, "Quito", "Latacunga",
                LocalDateTime.of(2000, 1, 1, 8, 0), EstadoViaje.FINALIZADO, null);
        validada.setEntregaConfirmada(true);
        validada.setFechaEntregaConfirmada(LocalDateTime.of(1999, 12, 31, 12, 0));
        validada.setEntregaValidada(true);
        validada = viajeRepository.save(validada);

        // En curso desde hace años con una ruta de 2 h: muy atrasado.
        Viaje atrasado = new Viaje(vehiculo, conductor, cliente, null, "Guayaquil", "Cuenca",
                LocalDateTime.of(2001, 1, 1, 8, 0), EstadoViaje.EN_CURSO, null);
        atrasado.setRutaDuracionMin(120.0);
        atrasado = viajeRepository.save(atrasado);

        // En curso desde hace 10 minutos: todavia a tiempo.
        Viaje aTiempo = new Viaje(vehiculo, conductor, cliente, null, "Manta", "Portoviejo",
                LocalDateTime.now().minusMinutes(10), EstadoViaje.EN_CURSO, null);
        aTiempo.setRutaDuracionMin(60.0);
        aTiempo = viajeRepository.save(aTiempo);

        cargaRepository.save(new Carga("Cemento pendientes", cliente, "Construcción", 12000, "Quito", "Ibarra",
                EstadoCarga.PENDIENTE, null));
        cargaRepository.save(new Carga("Ya asignada", cliente, "Construcción", 12000, "Quito", "Ibarra",
                EstadoCarga.ASIGNADA, null));

        JsonNode d = pendientes(token);

        assertThat(d.get("porValidarTotal").asLong()).isEqualTo(antes.get("porValidarTotal").asLong() + 1);
        assertThat(d.get("porValidar").get(0).get("id").asLong()).isEqualTo(porValidar.getId());
        assertThat(d.get("porValidar").get(0).get("conductor").asText()).isEqualTo("Conductor Pendientes");
        assertThat(d.get("porValidar").get(0).get("minutos").asLong()).isPositive();
        assertThat(d.get("porValidar").findValuesAsText("id")).doesNotContain(String.valueOf(validada.getId()));

        assertThat(d.get("atrasadosTotal").asLong()).isGreaterThanOrEqualTo(antes.get("atrasadosTotal").asLong() + 1);
        assertThat(d.get("atrasados").findValuesAsText("id"))
                .contains(String.valueOf(atrasado.getId()))
                .doesNotContain(String.valueOf(aTiempo.getId()));

        assertThat(d.get("cargasPorAsignarTotal").asLong()).isEqualTo(antes.get("cargasPorAsignarTotal").asLong() + 1);
        assertThat(d.get("porValidar").size()).isLessThanOrEqualTo(PendientesController.MAX_LISTA);
    }
}
