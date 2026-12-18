package com.trailersys.backend.cliente;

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

/** GET /api/clientes/resumen y /api/clientes/actividad. */
@SpringBootTest
@AutoConfigureMockMvc
class ClienteResumenControllerTest {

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

    private Factura factura(Cliente cliente, String total, String saldo, EstadoFactura estado) {
        Factura f = new Factura(cliente, LocalDate.now(), LocalDate.now().plusDays(30), new BigDecimal("15"), null, "test");
        f.setTotal(new BigDecimal(total));
        f.setSaldo(new BigDecimal(saldo));
        f.setEstado(estado);
        return facturaRepository.save(f);
    }

    @Test
    void actividadSumaViajesYFacturasSinContarAnuladas() throws Exception {
        Vehiculo v = vehiculoRepository.save(new Vehiculo("CLA-0001", "M", "M", "T", 2020, "R", EstadoVehiculo.DISPONIBLE, 1, 1, null, null));
        Conductor c = conductorRepository.save(new Conductor("Con Cliente", "1722222221", "0999999999", null, "LCL-1", "E",
                LocalDate.now().plusYears(1), EstadoConductor.DISPONIBLE, v, null, null));
        Cliente cli = clienteRepository.save(new Cliente("Cliente Actividad", "1790000000101", EstadoCliente.ACTIVO, "022", null, "Quito", null, null));
        Cliente sinNada = clienteRepository.save(new Cliente("Cliente Nuevo", "1790000000102", EstadoCliente.ACTIVO, "022", null, "Quito", null, null));
        viajeRepository.save(new Viaje(v, c, cli, null, "A", "B", LocalDateTime.now().minusMinutes(5), EstadoViaje.EN_CURSO, null));
        viajeRepository.save(new Viaje(v, c, cli, null, "A", "B", LocalDateTime.now().minusMonths(2), EstadoViaje.FINALIZADO, null));
        viajeRepository.save(new Viaje(v, c, cli, null, "A", "B", LocalDateTime.now().minusMonths(2), EstadoViaje.CANCELADO, null));
        factura(cli, "1000.00", "400.00", EstadoFactura.PARCIAL);
        factura(cli, "500.00", "0.00", EstadoFactura.PAGADA);
        factura(cli, "9000.00", "9000.00", EstadoFactura.ANULADA);

        JsonNode lista = getJson("/api/clientes/actividad?ids=" + cli.getId() + "," + sinNada.getId(), tokenPara("admincliact", Rol.ADMINISTRADOR));
        assertThat(lista).hasSize(2);
        JsonNode a = lista.get(0);
        assertThat(a.get("clienteId").asLong()).isEqualTo(cli.getId());
        assertThat(a.get("viajesTotal").asLong()).isEqualTo(2);
        assertThat(a.get("viajesActivos").asLong()).isEqualTo(1);
        assertThat(a.get("facturado").asDouble()).isEqualTo(1500.0);
        assertThat(a.get("porCobrar").asDouble()).isEqualTo(400.0);
        JsonNode b = lista.get(1);
        assertThat(b.get("viajesTotal").asLong()).isZero();
        assertThat(b.get("porCobrar").asDouble()).isZero();
    }

    @Test
    void resumenCuentaClientesYDeuda() throws Exception {
        String token = tokenPara("admincliresumen", Rol.ADMINISTRADOR);
        JsonNode antes = getJson("/api/clientes/resumen", token);
        Cliente cli = clienteRepository.save(new Cliente("Cliente Deudor", "1790000000103", EstadoCliente.INACTIVO, "022", null, "Quito", null, null));
        factura(cli, "300.00", "300.00", EstadoFactura.PENDIENTE);
        JsonNode despues = getJson("/api/clientes/resumen", token);
        assertThat(despues.get("inactivos").asLong() - antes.get("inactivos").asLong()).isEqualTo(1);
        assertThat(despues.get("porCobrar").asDouble() - antes.get("porCobrar").asDouble()).isEqualTo(300.0);
        assertThat(despues.get("clientesConDeuda").asLong() - antes.get("clientesConDeuda").asLong()).isEqualTo(1);
    }

    @Test
    void coordinadorNoPuedeVerElResumenDeClientes() throws Exception {
        String token = tokenPara("coordcliresumen", Rol.COORDINADOR);
        mockMvc.perform(get("/api/clientes/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
