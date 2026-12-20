package com.trailersys.backend.ficha;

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

/** GET /api/vehiculos/{id}/ficha y /api/conductores/{id}/ficha. */
@SpringBootTest
@AutoConfigureMockMvc
class FichaControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ViajeRepository viajeRepository;
    @Autowired private MantenimientoRepository mantenimientoRepository;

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

    private record Datos(Vehiculo vehiculo, Conductor conductor) {
    }

    private Datos sembrar(String sufijo) {
        Vehiculo v = vehiculoRepository.save(new Vehiculo("FCH-" + sufijo, "Volvo", "FH", "Tráiler", 2021, "Rojo",
                EstadoVehiculo.EN_RUTA, 1000, 20000, null, null));
        Conductor c = conductorRepository.save(new Conductor("Ficha " + sufijo, "17000" + sufijo, "0999999999", null,
                "LF-" + sufijo, "E", LocalDate.now().plusDays(20), EstadoConductor.EN_RUTA, v, null, null));
        Cliente cli = clienteRepository.save(new Cliente("Cliente Ficha " + sufijo, "17900" + sufijo + "001",
                EstadoCliente.ACTIVO, "022", null, "Quito", null, null));
        Viaje f1 = new Viaje(v, c, cli, null, "Quito", "Ambato", LocalDateTime.now().minusDays(2), EstadoViaje.FINALIZADO, null);
        f1.setRutaDistanciaKm(130.0);
        viajeRepository.save(f1);
        Viaje f2 = new Viaje(v, c, cli, null, "Ambato", "Cuenca", LocalDateTime.now().minusDays(1), EstadoViaje.FINALIZADO, null);
        f2.setRutaDistanciaKm(270.5);
        viajeRepository.save(f2);
        viajeRepository.save(new Viaje(v, c, cli, null, "Cuenca", "Loja", LocalDateTime.now().minusHours(2), EstadoViaje.EN_CURSO, null));
        viajeRepository.save(new Viaje(v, c, cli, null, "Loja", "Quito", LocalDateTime.now().minusDays(5), EstadoViaje.CANCELADO, null));
        mantenimientoRepository.save(new Mantenimiento(v, TipoMantenimiento.PREVENTIVO, LocalDate.now().minusDays(10), 900,
                150.0, LocalDate.now().plusDays(20), "Cambio de aceite"));
        mantenimientoRepository.save(new Mantenimiento(v, TipoMantenimiento.CORRECTIVO, LocalDate.now().minusDays(3), 950,
                350.0, null, "Frenos"));
        return new Datos(v, c);
    }

    @Test
    void fichaDeVehiculoSumaViajesKmYMantenimientos() throws Exception {
        Datos d = sembrar("1001");
        JsonNode f = getJson("/api/vehiculos/" + d.vehiculo().getId() + "/ficha", tokenPara("mantficha", Rol.MANTENIMIENTO));

        assertThat(f.get("vehiculo").get("placa").asText()).isEqualTo("FCH-1001");
        assertThat(f.get("conductor").get("nombres").asText()).isEqualTo("Ficha 1001");
        JsonNode r = f.get("resumen");
        assertThat(r.get("viajes").asLong()).isEqualTo(3);
        assertThat(r.get("finalizados").asLong()).isEqualTo(2);
        assertThat(r.get("cancelados").asLong()).isEqualTo(1);
        assertThat(r.get("enCurso").asLong()).isEqualTo(1);
        assertThat(r.get("km").asDouble()).isEqualTo(400.5);
        assertThat(f.get("mantenimientos").asLong()).isEqualTo(2);
        assertThat(f.get("preventivos").asLong()).isEqualTo(1);
        assertThat(f.get("gastoTotal").asDouble()).isEqualTo(500.0);
        assertThat(f.get("diasProximoServicio").asLong()).isEqualTo(20);
        assertThat(f.get("porMes")).hasSize(12);
        assertThat(f.get("porMes").get(11).get("gasto").asDouble()).isGreaterThanOrEqualTo(0);
        assertThat(f.get("ultimosMantenimientos").get(0).get("descripcion").asText()).isEqualTo("Frenos");
        assertThat(f.get("ultimosViajes")).hasSize(4);
        assertThat(f.get("ultimosViajes").get(0).get("destino").asText()).isEqualTo("Loja");
    }

    @Test
    void fichaDeConductorTraeLicenciaViajesYClientes() throws Exception {
        Datos d = sembrar("1002");
        JsonNode f = getJson("/api/conductores/" + d.conductor().getId() + "/ficha", tokenPara("coordficha", Rol.COORDINADOR));

        assertThat(f.get("conductor").get("nombres").asText()).isEqualTo("Ficha 1002");
        assertThat(f.get("diasLicencia").asLong()).isEqualTo(20);
        assertThat(f.get("vehiculo").get("placa").asText()).isEqualTo("FCH-1002");
        assertThat(f.get("resumen").get("km").asDouble()).isEqualTo(400.5);
        assertThat(f.get("vehiculosUsados").asLong()).isEqualTo(1);
        assertThat(f.get("clientesFrecuentes").get(0).get("viajes").asLong()).isEqualTo(3);
    }

    @Test
    void sinAsignacionFijaMuestraElConductorYCamionDelViajeActivo() throws Exception {
        Vehiculo v = vehiculoRepository.save(new Vehiculo("FCH-2001", "Hino", "500", "Camión", 2019, "Blanco",
                EstadoVehiculo.EN_RUTA, 10, 8000, null, null));
        Conductor c = conductorRepository.save(new Conductor("Sin Asignar", "1700020010", "0999999999", null,
                "LF-2001", "E", LocalDate.now().plusYears(2), EstadoConductor.EN_RUTA, null, null, null));
        Cliente cli = clienteRepository.save(new Cliente("Cliente Ficha 2001", "1790020010001", EstadoCliente.ACTIVO, "022", null, "Quito", null, null));
        viajeRepository.save(new Viaje(v, c, cli, null, "Quito", "Tena", LocalDateTime.now().minusHours(1), EstadoViaje.EN_CURSO, null));
        String token = tokenPara("adminficha2", Rol.ADMINISTRADOR);

        JsonNode fv = getJson("/api/vehiculos/" + v.getId() + "/ficha", token);
        assertThat(fv.get("conductor").get("nombres").asText()).isEqualTo("Sin Asignar");
        assertThat(fv.get("conductor").get("enViaje").asBoolean()).isTrue();
        JsonNode fc = getJson("/api/conductores/" + c.getId() + "/ficha", token);
        assertThat(fc.get("vehiculo").get("placa").asText()).isEqualTo("FCH-2001");
        assertThat(fc.get("vehiculo").get("enViaje").asBoolean()).isTrue();
    }

    @Test
    void fichaInexistenteDa404YMantenimientoNoVeConductores() throws Exception {
        String admin = tokenPara("adminficha", Rol.ADMINISTRADOR);
        mockMvc.perform(get("/api/vehiculos/999999999/ficha").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/conductores/1/ficha").header("Authorization", "Bearer " + tokenPara("mantficha2", Rol.MANTENIMIENTO)))
                .andExpect(status().isForbidden());
    }
}
