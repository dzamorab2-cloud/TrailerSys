package com.trailersys.backend.conductor;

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
import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.cliente.ClienteRepository;
import com.trailersys.backend.cliente.EstadoCliente;
import com.trailersys.backend.conductor.Conductor;
import com.trailersys.backend.conductor.ConductorRepository;
import com.trailersys.backend.conductor.EstadoConductor;
import com.trailersys.backend.facturacion.EstadoFactura;
import com.trailersys.backend.facturacion.Factura;
import com.trailersys.backend.facturacion.FacturaRepository;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;
import com.trailersys.backend.vehiculo.EstadoVehiculo;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.Viaje;
import com.trailersys.backend.viaje.ViajeRepository;

/** GET /api/conductores/resumen y /api/conductores/actividad. */
@SpringBootTest
@AutoConfigureMockMvc
class ConductorResumenControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ViajeRepository viajeRepository;
    @Autowired private FacturaRepository facturaRepository;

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

    @Test
    void resumenCuentaEstadosYLicenciasVencidasOPorVencer() throws Exception {
        String token = tokenPara("admincondres", Rol.ADMINISTRADOR);
        JsonNode antes = getJson("/api/conductores/resumen", token);
        conductorRepository.save(new Conductor("Lic Vencida", "1711111111", "0999999999", null, "LCR-1", "E",
                LocalDate.now().minusDays(3), EstadoConductor.DESCANSO, null, null, null));
        conductorRepository.save(new Conductor("Lic Por Vencer", "1711111112", "0999999999", null, "LCR-2", "E",
                LocalDate.now().plusDays(12), EstadoConductor.DISPONIBLE, null, null, null));
        JsonNode despues = getJson("/api/conductores/resumen", token);
        assertThat(despues.get("total").asLong() - antes.get("total").asLong()).isEqualTo(2);
        assertThat(despues.get("descanso").asLong() - antes.get("descanso").asLong()).isEqualTo(1);
        assertThat(despues.get("licenciasVencidas").asLong() - antes.get("licenciasVencidas").asLong()).isEqualTo(1);
        assertThat(despues.get("licenciasPorVencer").asLong() - antes.get("licenciasPorVencer").asLong()).isEqualTo(1);
    }

    @Test
    void actividadDevuelveViajesDelMesYViajeActivo() throws Exception {
        Vehiculo v = vehiculoRepository.save(new Vehiculo("CRA-0001", "M", "M", "T", 2020, "R", EstadoVehiculo.EN_RUTA, 1, 1, null, null));
        Conductor c = conductorRepository.save(new Conductor("Con Actividad", "1711111113", "0999999999", null, "LCR-3", "E",
                LocalDate.now().plusYears(1), EstadoConductor.EN_RUTA, v, null, null));
        Cliente cli = clienteRepository.save(new Cliente("Cliente CRA", "1790000000099", EstadoCliente.ACTIVO, "022", null, "Quito", null, null));
        Viaje fin = new Viaje(v, c, cli, null, "Quito", "Ambato", LocalDateTime.now().withDayOfMonth(1).plusHours(1), EstadoViaje.FINALIZADO, null);
        fin.setRutaDistanciaKm(120.5);
        viajeRepository.save(fin);
        viajeRepository.save(new Viaje(v, c, cli, null, "Ambato", "Cuenca", LocalDateTime.now().minusMinutes(30), EstadoViaje.EN_CURSO, null));
        viajeRepository.save(new Viaje(v, c, cli, null, "X", "Y", LocalDateTime.now().minusMonths(3), EstadoViaje.CANCELADO, null));

        JsonNode lista = getJson("/api/conductores/actividad?ids=" + c.getId() + ",xx", tokenPara("coordcondres", Rol.COORDINADOR));
        assertThat(lista).hasSize(1);
        JsonNode a = lista.get(0);
        assertThat(a.get("viajesMes").asLong()).isEqualTo(2);
        assertThat(a.get("kmMes").asDouble()).isEqualTo(120.5);
        assertThat(a.get("viajesTotal").asLong()).isEqualTo(2);
        assertThat(a.get("viajeActivo").get("destino").asText()).isEqualTo("Cuenca");
        assertThat(a.get("viajeActivo").get("estado").asText()).isEqualTo("EN_CURSO");
    }

    @Test
    void mantenimientoNoPuedeVerElResumenDeConductores() throws Exception {
        String token = tokenPara("mantcondres", Rol.MANTENIMIENTO);
        mockMvc.perform(get("/api/conductores/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
