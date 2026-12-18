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
import com.trailersys.backend.carga.Carga;
import com.trailersys.backend.carga.CargaRepository;
import com.trailersys.backend.carga.EstadoCarga;
import com.trailersys.backend.facturacion.EstadoFactura;
import com.trailersys.backend.facturacion.Factura;
import com.trailersys.backend.facturacion.FacturaRepository;
import com.trailersys.backend.facturacion.MetodoPago;
import com.trailersys.backend.facturacion.Pago;
import com.trailersys.backend.facturacion.PagoRepository;
import com.trailersys.backend.mantenimiento.Mantenimiento;
import com.trailersys.backend.mantenimiento.MantenimientoRepository;
import com.trailersys.backend.mantenimiento.TipoMantenimiento;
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

    @Autowired
    private MantenimientoRepository mantenimientoRepository;

    @Autowired
    private CargaRepository cargaRepository;

    @Autowired
    private FacturaRepository facturaRepository;

    @Autowired
    private PagoRepository pagoRepository;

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
    void viajesEnRutaNuncaPasaDelTope() throws Exception {
        String token = tokenPara("admindashboard9", Rol.ADMINISTRADOR);
        String body = mockMvc.perform(get("/api/dashboard/viajes-en-ruta").param("limite", "500")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(body).size()).isLessThanOrEqualTo(DashboardController.MAX_VIAJES_EN_RUTA);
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
    void analiticaDevuelveDoceMesesYCuentaLosDatosNuevos() throws Exception {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo(
                "DASH-0005", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 0, 0, null, null));
        Conductor conductor = conductorRepository.save(new Conductor(
                "Conductor Dashboard Analitica", "CI-DASH-ANA", "0999999999", null, "LIC-ANA", "Tipo B",
                LocalDate.now().plusYears(1), EstadoConductor.DISPONIBLE, null, null, null));
        Cliente cliente = clienteRepository.save(new Cliente(
                "Cliente Dashboard Analitica", "CI-DASH-ANA", EstadoCliente.ACTIVO, "0999999999", null, "Direccion", null, null));

        String token = tokenPara("admindashboard10", Rol.ADMINISTRADOR);
        var antes = objectMapper.readTree(mockMvc.perform(get("/api/dashboard/analitica").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        // Una ruta propia con 8 viajes (debe quedar entre las 5 mas frecuentes)
        // y uno cancelado en la misma ruta, que no debe sumar.
        for (int i = 0; i < 8; i++) {
            Viaje v = new Viaje(vehiculo, conductor, cliente, null, "Ana-Origen", "Ana-Destino",
                    LocalDateTime.now().withHour(10), EstadoViaje.FINALIZADO, null);
            v.setRutaDistanciaKm(100.0);
            viajeRepository.save(v);
        }
        viajeRepository.save(new Viaje(vehiculo, conductor, cliente, null, "Ana-Origen", "Ana-Destino",
                LocalDateTime.now().withHour(10), EstadoViaje.CANCELADO, null));

        mantenimientoRepository.save(new Mantenimiento(vehiculo, TipoMantenimiento.PREVENTIVO, LocalDate.now(), 1000, 250.0, null, "Prueba"));
        mantenimientoRepository.save(new Mantenimiento(vehiculo, TipoMantenimiento.CORRECTIVO, LocalDate.now(), 1000, 750.0, null, "Prueba"));

        cargaRepository.save(new Carga("Carga analitica", cliente, "Tipo-Analitica", 9_999_999, "A", "B", EstadoCarga.ENTREGADA, null));
        cargaRepository.save(new Carga("Carga cancelada", cliente, "Tipo-Cancelada", 99_999_999, "A", "B", EstadoCarga.CANCELADA, null));

        var json = objectMapper.readTree(mockMvc.perform(get("/api/dashboard/analitica").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(json.get("viajesPorEstado").get("finalizados").asLong() - antes.get("viajesPorEstado").get("finalizados").asLong()).isEqualTo(8);
        assertThat(json.get("viajesPorEstado").get("cancelados").asLong() - antes.get("viajesPorEstado").get("cancelados").asLong()).isEqualTo(1);

        var km = json.get("kmPorMes");
        assertThat(km).hasSize(12);
        assertThat(km.get(11).get("km").asDouble() - antes.get("kmPorMes").get(11).get("km").asDouble()).isEqualTo(800.0);
        assertThat(km.get(11).get("viajes").asLong() - antes.get("kmPorMes").get(11).get("viajes").asLong()).isEqualTo(8);

        var mant = json.get("mantenimientoPorMes");
        assertThat(mant).hasSize(12);
        assertThat(mant.get(11).get("preventivo").asDouble() - antes.get("mantenimientoPorMes").get(11).get("preventivo").asDouble()).isEqualTo(250.0);
        assertThat(mant.get(11).get("correctivo").asDouble() - antes.get("mantenimientoPorMes").get(11).get("correctivo").asDouble()).isEqualTo(750.0);

        var rutas = json.get("rutasFrecuentes");
        assertThat(rutas.size()).isLessThanOrEqualTo(5);
        boolean encontrada = false;
        for (var r : rutas) {
            if ("Ana-Origen".equals(r.get("origen").asText())) {
                encontrada = true;
                assertThat(r.get("viajes").asLong()).isEqualTo(8);
            }
        }
        assertThat(encontrada).isTrue();

        var tipos = json.get("cargaPorTipo");
        assertThat(tipos.size()).isLessThanOrEqualTo(6);
        assertThat(tipos.findValuesAsText("tipo")).contains("Tipo-Analitica").doesNotContain("Tipo-Cancelada");
    }

    @Test
    void analiticaSumaFacturadoCobradoYPorCobrarSinContarAnuladas() throws Exception {
        Cliente cliente = clienteRepository.save(new Cliente(
                "Cliente Dashboard Facturas", "CI-DASH-FAC", EstadoCliente.ACTIVO, "0999999999", null, "Direccion", null, null));

        String token = tokenPara("admindashboard11", Rol.ADMINISTRADOR);
        var antes = objectMapper.readTree(mockMvc.perform(get("/api/dashboard/analitica").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        Factura factura = new Factura(cliente, LocalDate.now(), LocalDate.now().plusDays(30), new java.math.BigDecimal("15"), null, "test");
        factura.setSubtotal(new java.math.BigDecimal("869.57"));
        factura.setIva(new java.math.BigDecimal("130.43"));
        factura.setTotal(new java.math.BigDecimal("1000.00"));
        factura.setSaldo(new java.math.BigDecimal("400.00"));
        factura.setEstado(EstadoFactura.PARCIAL);
        factura = facturaRepository.save(factura);
        pagoRepository.save(new Pago(factura, LocalDate.now(), new java.math.BigDecimal("600.00"), MetodoPago.TRANSFERENCIA, null, "test"));

        Factura anulada = new Factura(cliente, LocalDate.now(), LocalDate.now().plusDays(30), new java.math.BigDecimal("15"), null, "test");
        anulada.setTotal(new java.math.BigDecimal("5000.00"));
        anulada.setSaldo(new java.math.BigDecimal("5000.00"));
        anulada.setEstado(EstadoFactura.ANULADA);
        facturaRepository.save(anulada);

        var json = objectMapper.readTree(mockMvc.perform(get("/api/dashboard/analitica").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        var meses = json.get("facturacionPorMes");
        var mesesAntes = antes.get("facturacionPorMes");
        assertThat(meses).hasSize(12);
        assertThat(meses.get(11).get("facturado").asDouble() - mesesAntes.get(11).get("facturado").asDouble()).isEqualTo(1000.0);
        assertThat(meses.get(11).get("cobrado").asDouble() - mesesAntes.get(11).get("cobrado").asDouble()).isEqualTo(600.0);
        assertThat(json.get("porCobrar").asDouble() - antes.get("porCobrar").asDouble()).isEqualTo(400.0);
    }

    @Test
    void clienteNoPuedeVerLaAnalitica() throws Exception {
        String token = tokenPara("clientedashboardana", Rol.CLIENTE);
        mockMvc.perform(get("/api/dashboard/analitica").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void conductorNoPuedeVerLaTendenciaDeLaOperacion() throws Exception {
        String token = tokenPara("conductordashboardtend", Rol.CONDUCTOR);
        mockMvc.perform(get("/api/dashboard/tendencia").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
