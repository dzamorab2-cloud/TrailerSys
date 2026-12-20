package com.trailersys.backend.notificacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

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

/** GET /api/notificaciones: avisos de la campana segun el rol. */
@SpringBootTest
@AutoConfigureMockMvc
class NotificacionControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ViajeRepository viajeRepository;
    @Autowired private FacturaRepository facturaRepository;

    private Usuario usuario(String username, Rol rol) {
        return usuarioRepository.findByUsernameIgnoreCase(username).orElseGet(() ->
                usuarioRepository.save(new Usuario(username, passwordEncoder.encode("clave1234"), "Usuario " + username, null, rol)));
    }

    private String token(String username) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"clave1234\"}".formatted(username)))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    /** clave -> cantidad de los avisos que recibe ese usuario. */
    private Map<String, Long> avisos(String username) throws Exception {
        JsonNode r = objectMapper.readTree(mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + token(username)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        Map<String, Long> m = new HashMap<>();
        r.get("items").forEach(n -> {
            m.put(n.get("clave").asText(), n.get("cantidad").asLong());
            assertThat(n.get("modulo").asText()).isNotBlank();
        });
        return m;
    }

    private Vehiculo vehiculo(String placa) {
        return vehiculoRepository.save(new Vehiculo(placa, "M", "M", "T", 2020, "R", EstadoVehiculo.EN_RUTA, 1, 1, null, null));
    }

    private Conductor conductor(String id, LocalDate licencia, Vehiculo v) {
        return conductorRepository.save(new Conductor("Cond " + id, id, "0999999999", null, "LIC-" + id, "E",
                licencia, EstadoConductor.EN_RUTA, v, null, null));
    }

    private Cliente cliente(String ruc) {
        return clienteRepository.save(new Cliente("Cliente " + ruc, ruc, EstadoCliente.ACTIVO, "022", null, "Quito", null, null));
    }

    private Factura factura(Cliente c, LocalDate vence, String saldo) {
        Factura f = new Factura(c, vence.minusDays(30), vence, new BigDecimal("15"), null, "test");
        f.setTotal(new BigDecimal(saldo));
        f.setSaldo(new BigDecimal(saldo));
        f.setEstado(EstadoFactura.PENDIENTE);
        return facturaRepository.save(f);
    }

    @Test
    void administradorVeAtrasosReclamosLicenciasYFacturasVencidas() throws Exception {
        usuario("adminnotif", Rol.ADMINISTRADOR);
        Map<String, Long> antes = avisos("adminnotif");

        Vehiculo v = vehiculo("NTF-0001");
        Conductor c = conductor("1755566601", LocalDate.now().minusDays(2), v);
        Cliente cli = cliente("1795555551001");
        Viaje atrasado = new Viaje(v, c, cli, null, "Quito", "Ambato", LocalDateTime.now().minusHours(5), EstadoViaje.EN_CURSO, null);
        atrasado.setRutaDuracionMin(120.0);
        atrasado.setEstadoReclamoCliente("PENDIENTE");
        viajeRepository.save(atrasado);
        Viaje aTiempo = new Viaje(v, c, cli, null, "Quito", "Ibarra", LocalDateTime.now().minusMinutes(10), EstadoViaje.EN_CURSO, null);
        aTiempo.setRutaDuracionMin(120.0);
        viajeRepository.save(aTiempo);
        factura(cli, LocalDate.now().minusDays(5), "250.00");
        factura(cli, LocalDate.now().plusDays(5), "100.00");

        Map<String, Long> despues = avisos("adminnotif");
        assertThat(despues.getOrDefault("viajes-atrasados", 0L) - antes.getOrDefault("viajes-atrasados", 0L)).isEqualTo(1);
        assertThat(despues.getOrDefault("reclamos-abiertos", 0L) - antes.getOrDefault("reclamos-abiertos", 0L)).isEqualTo(1);
        assertThat(despues.getOrDefault("licencias-vencidas", 0L) - antes.getOrDefault("licencias-vencidas", 0L)).isEqualTo(1);
        assertThat(despues.getOrDefault("facturas-vencidas", 0L) - antes.getOrDefault("facturas-vencidas", 0L)).isEqualTo(1);
    }

    @Test
    void mantenimientoNoVeFacturasNiViajes() throws Exception {
        usuario("mantnotif", Rol.MANTENIMIENTO);
        Cliente cli = cliente("1795555551002");
        factura(cli, LocalDate.now().minusDays(9), "80.00");
        Map<String, Long> m = avisos("mantnotif");
        assertThat(m).doesNotContainKeys("facturas-vencidas", "viajes-atrasados", "reclamos-abiertos", "licencias-vencidas");
    }

    @Test
    void conductorVeSuViajeYSuLicenciaPorVencer() throws Exception {
        Vehiculo v = vehiculo("NTF-0002");
        Conductor c = conductor("1755566602", LocalDate.now().plusDays(10), v);
        Usuario u = usuario("condnotif", Rol.CONDUCTOR);
        u.setConductor(c);
        usuarioRepository.save(u);
        viajeRepository.save(new Viaje(v, c, cliente("1795555551003"), null, "Quito", "Loja", LocalDateTime.now().minusHours(1), EstadoViaje.EN_CURSO, null));

        Map<String, Long> m = avisos("condnotif");
        assertThat(m).containsEntry("mi-viaje-en-curso", 1L).containsEntry("mi-licencia", 1L);
        assertThat(m).doesNotContainKeys("viajes-atrasados", "facturas-vencidas");
    }

    @Test
    void clienteVeSoloSusFacturasVencidasYSusRecepcionesPendientes() throws Exception {
        Cliente mio = cliente("1795555551004");
        Cliente otro = cliente("1795555551005");
        Usuario u = usuario("clinotif", Rol.CLIENTE);
        u.setCliente(mio);
        usuarioRepository.save(u);
        factura(mio, LocalDate.now().minusDays(3), "40.00");
        factura(otro, LocalDate.now().minusDays(3), "60.00");
        Vehiculo v = vehiculo("NTF-0003");
        Viaje llego = new Viaje(v, conductor("1755566603", LocalDate.now().plusYears(1), v), mio, null, "Quito", "Tena",
                LocalDateTime.now().minusDays(1), EstadoViaje.EN_CURSO, null);
        llego.setEntregaConfirmada(true);
        llego.setFechaEntregaConfirmada(LocalDateTime.now().minusHours(2));
        viajeRepository.save(llego);

        Map<String, Long> m = avisos("clinotif");
        assertThat(m).containsEntry("facturas-vencidas", 1L).containsEntry("recepciones-por-confirmar", 1L);
        assertThat(m).doesNotContainKeys("viajes-atrasados", "reclamos-abiertos");
    }

    @Test
    void sinSesionNoHayNotificaciones() throws Exception {
        mockMvc.perform(get("/api/notificaciones")).andExpect(status().is4xxClientError());
    }
}
