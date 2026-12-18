package com.trailersys.backend.demo;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.trailersys.backend.carga.EstadoCarga;
import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.cliente.ClienteRepository;
import com.trailersys.backend.cliente.EstadoCliente;
import com.trailersys.backend.conductor.Conductor;
import com.trailersys.backend.conductor.ConductorRepository;
import com.trailersys.backend.conductor.EstadoConductor;
import com.trailersys.backend.mantenimiento.Mantenimiento;
import com.trailersys.backend.mantenimiento.MantenimientoRepository;
import com.trailersys.backend.mantenimiento.TipoMantenimiento;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;
import com.trailersys.backend.vehiculo.EstadoVehiculo;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.Viaje;
import com.trailersys.backend.viaje.ViajeRepository;

/** POST /api/demo/operacion. */
@SpringBootTest
@AutoConfigureMockMvc
class DemoOperacionControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private MantenimientoRepository mantenimientoRepository;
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

    @Test
    void generaViajesEnCursoYProgramadosYReprogramaServiciosVencidos() throws Exception {
        for (int i = 1; i <= 3; i++) {
            Vehiculo v = vehiculoRepository.save(new Vehiculo("DEM-000" + i, "Marca", "Modelo", "Tipo", 2022, "Blanco",
                    EstadoVehiculo.DISPONIBLE, 1000, 20000, null, null));
            conductorRepository.save(new Conductor("Conductor demo " + i, "17000000" + i + "9", "0999999999", null,
                    "LIC-DEM-" + i, "E", LocalDate.now().plusYears(2), EstadoConductor.DISPONIBLE, v, null, null));
        }
        clienteRepository.save(new Cliente("Cliente demo", "1790000000001", EstadoCliente.ACTIVO,
                "022222222", null, "Quito", null, null));
        Vehiculo conServicioVencido = vehiculoRepository.save(new Vehiculo("DEM-0099", "Marca", "Modelo", "Tipo", 2022,
                "Blanco", EstadoVehiculo.MANTENIMIENTO, 1000, 20000, null, null));
        Mantenimiento vencido = mantenimientoRepository.save(new Mantenimiento(conServicioVencido, TipoMantenimiento.PREVENTIVO,
                LocalDate.now().minusDays(200), 500, 100.0, LocalDate.now().minusDays(100), "Vencido"));

        String token = tokenPara("admindemo", Rol.ADMINISTRADOR);
        JsonNode r = objectMapper.readTree(mockMvc.perform(post("/api/demo/operacion?enCurso=2&programados=1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(r.get("viajesEnCurso").asInt()).isEqualTo(2);
        assertThat(r.get("viajesProgramados").asInt()).isEqualTo(1);
        assertThat(r.get("serviciosReprogramados").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(r.get("viajes")).hasSize(3);

        for (JsonNode id : r.get("viajes")) {
            Viaje viaje = viajeRepository.findById(id.asLong()).orElseThrow();
            assertThat(viaje.getObservaciones()).isEqualTo(DemoOperacionService.MARCA);
            assertThat(viaje.getRutaDistanciaKm()).isPositive();
            assertThat(viaje.getVehiculo().getEstado()).isEqualTo(EstadoVehiculo.EN_RUTA);
            if (viaje.getEstado() == EstadoViaje.EN_CURSO) {
                assertThat(viaje.getFechaSalida()).isBefore(LocalDateTime.now());
                assertThat(viaje.getCarga().getEstado()).isEqualTo(EstadoCarga.EN_TRANSITO);
            } else {
                assertThat(viaje.getEstado()).isEqualTo(EstadoViaje.PROGRAMADO);
                assertThat(viaje.getFechaSalida()).isAfter(LocalDateTime.now());
                assertThat(viaje.getCarga().getEstado()).isEqualTo(EstadoCarga.ASIGNADA);
            }
        }

        LocalDate nuevo = mantenimientoRepository.findById(vencido.getId()).orElseThrow().getProximoServicio();
        assertThat(nuevo).isAfterOrEqualTo(LocalDate.now().minusDays(10));
    }

    @Test
    void soloElAdministradorPuedeGenerarLaOperacionDeDemo() throws Exception {
        String token = tokenPara("coorddemo", Rol.COORDINADOR);
        mockMvc.perform(post("/api/demo/operacion").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void distanciaEntreQuitoYGuayaquilEsRazonable() {
        double km = DemoOperacionService.distanciaKm(DemoOperacionService.RUTAS[1][0], DemoOperacionService.RUTAS[1][1]);
        assertThat(km).isBetween(250.0, 300.0);
    }
}
