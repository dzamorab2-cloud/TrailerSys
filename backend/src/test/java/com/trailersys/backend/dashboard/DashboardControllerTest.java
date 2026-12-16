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
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.Viaje;
import com.trailersys.backend.viaje.ViajeRepository;

/**
 * /api/dashboard/resumen expone origen/destino/placa/conductor de los
 * proximos viajes de TODOS los clientes: con la llegada del rol CLIENTE
 * (autoservicio de pedidos) debe quedar excluido, para que un cliente no
 * pueda ver informacion de viajes de otros clientes por esta via aunque el
 * modulo no aparezca en su menu.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DashboardControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private VehiculoRepository vehiculoRepository;

    @Autowired
    private ConductorRepository conductorRepository;

    @Autowired
    private ClienteRepository clienteRepository;

    @Autowired
    private ViajeRepository viajeRepository;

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
    void administradorPuedeVerElResumen() throws Exception {
        String token = tokenPara("admindashboard", Rol.ADMINISTRADOR);
        mockMvc.perform(get("/api/dashboard/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void clienteNoPuedeVerElResumenDeLaOperacion() throws Exception {
        String token = tokenPara("clientedashboard", Rol.CLIENTE);
        mockMvc.perform(get("/api/dashboard/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    /**
     * El conductor tiene su propio resumen personalizado en
     * GET /api/mis-viajes/resumen (ver ViajeConductorController) y ya no
     * debe poder ver el de TODA la operacion por esta via.
     */
    @Test
    void conductorNoPuedeVerElResumenDeLaOperacion() throws Exception {
        String token = tokenPara("conductordashboard", Rol.CONDUCTOR);
        mockMvc.perform(get("/api/dashboard/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    /**
     * Un viaje puede quedar "PROGRAMADO" con su fecha_salida ya en el pasado
     * (el propio panel de Alertas operativas de Seguimiento marca ese caso
     * como alerta). "Próximos viajes" del Dashboard debe mostrar solo los
     * que de verdad estan por salir, no uno atrasado que ordenaria primero
     * por fecha_salida ASC.
     */
    @Test
    void proximosViajesExcluyeProgramadosConFechaDeSalidaYaPasada() throws Exception {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo(
                "DASH-0001", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 0, 0, null, null));
        Conductor conductor = conductorRepository.save(new Conductor(
                "Conductor Dashboard", "CI-DASH", "0999999999", null, "LIC-DASH", "Tipo B",
                LocalDate.now().plusYears(1), EstadoConductor.DISPONIBLE, null, null, null));
        Cliente cliente = clienteRepository.save(new Cliente(
                "Cliente Dashboard", "CI-DASH-CLI", EstadoCliente.ACTIVO, "0999999999", null, "Direccion", null, null));

        viajeRepository.save(new Viaje(vehiculo, conductor, cliente, null, "Atrasado", "Atrasado",
                LocalDateTime.now().minusDays(1), EstadoViaje.PROGRAMADO, null));
        viajeRepository.save(new Viaje(vehiculo, conductor, cliente, null, "Futuro", "Futuro",
                LocalDateTime.now().plusDays(1), EstadoViaje.PROGRAMADO, null));

        String token = tokenPara("admindashboard2", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var origenes = objectMapper.readTree(body).get("proximosViajes").findValuesAsText("origen");
        assertThat(origenes).contains("Futuro");
        assertThat(origenes).doesNotContain("Atrasado");
    }

    @Test
    void tendenciaDevuelveSieteDias() throws Exception {
        String token = tokenPara("admindashboard3", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/tendencia").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var puntos = objectMapper.readTree(body).get("viajesPorDia");
        assertThat(puntos).hasSize(7);
    }

    @Test
    void tendenciaCuentaSoloLosViajesDelDiaCorrespondiente() throws Exception {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo(
                "DASH-0002", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 0, 0, null, null));
        Conductor conductor = conductorRepository.save(new Conductor(
                "Conductor Dashboard Tendencia", "CI-DASH-TEND", "0999999999", null, "LIC-TEND", "Tipo B",
                LocalDate.now().plusYears(1), EstadoConductor.DISPONIBLE, null, null, null));
        Cliente cliente = clienteRepository.save(new Cliente(
                "Cliente Dashboard Tendencia", "CI-DASH-TEND", EstadoCliente.ACTIVO, "0999999999", null, "Direccion", null, null));

        // "Hoy" a mediodia: cae dentro de la ventana [hoy 00:00, mañana 00:00)
        // que usa tendencia(), asi que debe sumar al ultimo punto.
        viajeRepository.save(new Viaje(vehiculo, conductor, cliente, null, "Hoy", "Hoy",
                LocalDateTime.now().withHour(12).withMinute(0), EstadoViaje.PROGRAMADO, null));

        String token = tokenPara("admindashboard4", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/tendencia").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var puntos = objectMapper.readTree(body).get("viajesPorDia");
        long ultimoDia = puntos.get(puntos.size() - 1).get("cantidad").asLong();
        assertThat(ultimoDia).isGreaterThanOrEqualTo(1);
    }

    @Test
    void tendenciaDeTreintaDiasDevuelveTreintaPuntos() throws Exception {
        String token = tokenPara("admindashboard5", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/tendencia").param("periodo", "30d")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var json = objectMapper.readTree(body);
        assertThat(json.get("periodo").asText()).isEqualTo("30d");
        assertThat(json.get("viajesPorDia")).hasSize(30);
    }

    @Test
    void tendenciaDeDoceMesesDevuelveUnPuntoPorMesYElTotal() throws Exception {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo(
                "DASH-0003", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 0, 0, null, null));
        Conductor conductor = conductorRepository.save(new Conductor(
                "Conductor Dashboard Meses", "CI-DASH-MES", "0999999999", null, "LIC-MES", "Tipo B",
                LocalDate.now().plusYears(1), EstadoConductor.DISPONIBLE, null, null, null));
        Cliente cliente = clienteRepository.save(new Cliente(
                "Cliente Dashboard Meses", "CI-DASH-MES", EstadoCliente.ACTIVO, "0999999999", null, "Direccion", null, null));

        // Hace 2 meses: no entra en 7d ni en 30d, pero si en 12m.
        viajeRepository.save(new Viaje(vehiculo, conductor, cliente, null, "Meses", "Meses",
                LocalDateTime.now().minusMonths(2), EstadoViaje.FINALIZADO, null));

        String token = tokenPara("admindashboard6", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/tendencia").param("periodo", "12m")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var json = objectMapper.readTree(body);
        var puntos = json.get("viajesPorDia");
        assertThat(json.get("periodo").asText()).isEqualTo("12m");
        assertThat(puntos).hasSize(12);
        assertThat(puntos.get(9).get("cantidad").asLong()).isGreaterThanOrEqualTo(1);

        long suma = 0;
        for (var p : puntos) suma += p.get("cantidad").asLong();
        assertThat(json.get("total").asLong()).isEqualTo(suma);
    }

    @Test
    void tendenciaConPeriodoDesconocidoUsaSieteDias() throws Exception {
        String token = tokenPara("admindashboard7", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/tendencia").param("periodo", "xyz")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(body).get("viajesPorDia")).hasSize(7);
    }

    @Test
    void viajesEnRutaDevuelveSoloEnCursoConCoordenadasYSuTrazado() throws Exception {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo(
                "DASH-0004", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 0, 0, null, null));
        Conductor conductor = conductorRepository.save(new Conductor(
                "Conductor Dashboard Ruta", "CI-DASH-RUTA", "0999999999", null, "LIC-RUTA", "Tipo B",
                LocalDate.now().plusYears(1), EstadoConductor.DISPONIBLE, null, null, null));
        Cliente cliente = clienteRepository.save(new Cliente(
                "Cliente Dashboard Ruta", "CI-DASH-RUTA", EstadoCliente.ACTIVO, "0999999999", null, "Direccion", null, null));

        Viaje enCurso = new Viaje(vehiculo, conductor, cliente, null, "EnRuta-Origen", "EnRuta-Destino",
                LocalDateTime.now(), EstadoViaje.EN_CURSO, null);
        enCurso.setRutaOrigenLat(-0.18);
        enCurso.setRutaOrigenLng(-78.47);
        enCurso.setRutaDestinoLat(-2.17);
        enCurso.setRutaDestinoLng(-79.92);
        enCurso.setRutaDuracionMin(480.0);
        enCurso.setRutaPath("[{\"lat\":-0.18,\"lng\":-78.47},{\"lat\":-1.0,\"lng\":-79.4},{\"lat\":-2.17,\"lng\":-79.92}]");
        viajeRepository.save(enCurso);

        Viaje programado = new Viaje(vehiculo, conductor, cliente, null, "EnRuta-Programado", "EnRuta-Programado",
                LocalDateTime.now().plusHours(1), EstadoViaje.PROGRAMADO, null);
        programado.setRutaOrigenLat(-0.18);
        programado.setRutaOrigenLng(-78.47);
        programado.setRutaDestinoLat(-2.17);
        programado.setRutaDestinoLng(-79.92);
        viajeRepository.save(programado);

        String token = tokenPara("admindashboard8", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/viajes-en-ruta").param("limite", "10")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var viajes = objectMapper.readTree(body);
        assertThat(viajes.size()).isLessThanOrEqualTo(10);
        assertThat(viajes.findValuesAsText("origen")).contains("EnRuta-Origen").doesNotContain("EnRuta-Programado");
        for (var v : viajes) {
            if ("EnRuta-Origen".equals(v.get("origen").asText())) {
                assertThat(v.get("path")).hasSize(3);
                assertThat(v.get("placa").asText()).isEqualTo("DASH-0004");
            }
        }
    }

    @Test
    void viajesEnRutaNuncaDevuelveMasDeDiez() throws Exception {
        String token = tokenPara("admindashboard9", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/viajes-en-ruta").param("limite", "500")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(body).size()).isLessThanOrEqualTo(10);
    }

    @Test
    void clienteNoPuedeVerLosViajesEnRuta() throws Exception {
        String token = tokenPara("clientedashboardruta", Rol.CLIENTE);
        mockMvc.perform(get("/api/dashboard/viajes-en-ruta").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void supervisorPuedeVerLaTendencia() throws Exception {
        String token = tokenPara("supervisordashboard", Rol.SUPERVISOR);
        mockMvc.perform(get("/api/dashboard/tendencia").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void conductorNoPuedeVerLaTendenciaDeLaOperacion() throws Exception {
        String token = tokenPara("conductordashboardtend", Rol.CONDUCTOR);
        mockMvc.perform(get("/api/dashboard/tendencia").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
