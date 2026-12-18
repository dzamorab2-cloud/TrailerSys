package com.trailersys.backend.facturacion;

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

import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.cliente.ClienteRepository;
import com.trailersys.backend.cliente.EstadoCliente;
import com.trailersys.backend.conductor.Conductor;
import com.trailersys.backend.conductor.ConductorRepository;
import com.trailersys.backend.conductor.EstadoConductor;
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.Viaje;
import com.trailersys.backend.viaje.ViajeRepository;

/** GET /api/facturas/cobros. */
@SpringBootTest
@AutoConfigureMockMvc
class FacturaCobrosControllerTest {

    @Autowired private FacturaRepository facturaRepository;
    @Autowired private DetalleFacturaRepository detalleFacturaRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ViajeRepository viajeRepository;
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

    private Factura factura(Cliente cliente, LocalDate vence, String total, String saldo, EstadoFactura estado) {
        Factura f = new Factura(cliente, LocalDate.now().minusDays(5), vence, new BigDecimal("15"), null, "test");
        f.setTotal(new BigDecimal(total));
        f.setSaldo(new BigDecimal(saldo));
        f.setEstado(estado);
        return facturaRepository.save(f);
    }

    private static double saldo(JsonNode d, String clave) {
        for (JsonNode r : d.get("antiguedad")) {
            if (r.get("clave").asText().equals(clave)) {
                return r.get("saldo").asDouble();
            }
        }
        throw new AssertionError(clave);
    }

    @Test
    void agrupaSaldoPorAntiguedadYCuentaViajesSinFacturar() throws Exception {
        String token = tokenPara("admincobros", Rol.ADMINISTRADOR);
        JsonNode antes = getJson("/api/facturas/cobros", token);

        Cliente cli = clienteRepository.save(new Cliente("Cliente Cobros", "1790000000201", EstadoCliente.ACTIVO, "022", null, "Quito", null, null));
        factura(cli, LocalDate.now().plusDays(10), "100.00", "100.00", EstadoFactura.PENDIENTE);
        factura(cli, LocalDate.now().minusDays(45), "200.00", "150.00", EstadoFactura.PARCIAL);
        factura(cli, LocalDate.now().minusDays(120), "999.00", "999.00", EstadoFactura.ANULADA);

        Vehiculo v = vehiculoRepository.save(new Vehiculo("FCB-0001", "M", "M", "T", 2020, "R", EstadoVehiculo.DISPONIBLE, 1, 1, null, null));
        Conductor c = conductorRepository.save(new Conductor("Con Cobros", "1733333331", "0999999999", null, "LFC-1", "E",
                LocalDate.now().plusYears(1), EstadoConductor.DISPONIBLE, v, null, null));
        Viaje facturado = viajeRepository.save(new Viaje(v, c, cli, null, "A", "B", LocalDateTime.now().minusDays(3), EstadoViaje.FINALIZADO, null));
        viajeRepository.save(new Viaje(v, c, cli, null, "A", "B", LocalDateTime.now().minusDays(2), EstadoViaje.FINALIZADO, null));
        Factura conViaje = factura(cli, LocalDate.now().plusDays(20), "50.00", "0.00", EstadoFactura.PAGADA);
        detalleFacturaRepository.save(new DetalleFactura(conViaje, facturado, "Flete", new BigDecimal("50.00")));

        JsonNode d = getJson("/api/facturas/cobros", token);
        assertThat(saldo(d, "porVencer") - saldo(antes, "porVencer")).isEqualTo(100.0);
        assertThat(saldo(d, "d60") - saldo(antes, "d60")).isEqualTo(150.0);
        assertThat(saldo(d, "mas90") - saldo(antes, "mas90")).isZero();
        assertThat(d.get("viajesSinFacturar").asLong() - antes.get("viajesSinFacturar").asLong()).isEqualTo(1);
        assertThat(d.get("porMes")).hasSize(FacturaCobrosController.MESES);
        assertThat(d.get("principalesDeudores").size()).isPositive();
    }

    @Test
    void clienteNoPuedeVerLosCobros() throws Exception {
        String token = tokenPara("clientecobros", Rol.CLIENTE);
        mockMvc.perform(get("/api/facturas/cobros").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
