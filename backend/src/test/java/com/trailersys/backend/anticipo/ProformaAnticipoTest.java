package com.trailersys.backend.anticipo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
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
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.Viaje;
import com.trailersys.backend.viaje.ViajeRepository;
import com.trailersys.backend.viaje.ViajeService;

/**
 * Reglas del anticipo con proforma: minimo del 50% (o el % del cliente) para
 * iniciar, pagos mixtos, cheques que cuentan al cobrarse, pagos del cliente por
 * verificar, autorizacion del administrador, factura final que descuenta los
 * anticipos, saldo a favor al cancelar y viajes antiguos sin bloquear.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProformaAnticipoTest {

    private static final AtomicInteger SECUENCIA = new AtomicInteger(1);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ViajeRepository viajeRepository;
    @Autowired private ProformaRepository proformaRepository;
    @Autowired private ViajeService viajeService;

    private String admin;
    private String coordinador;

    @BeforeEach
    void preparar() throws Exception {
        admin = token("adminanticipos", Rol.ADMINISTRADOR, null, null);
        coordinador = token("coordanticipos", Rol.COORDINADOR, null, null);
    }

    // ------------------------------------------------------------ utilidades

    private String token(String username, Rol rol, Cliente cliente, Conductor conductor) throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase(username).isEmpty()) {
            Usuario u = new Usuario(username, passwordEncoder.encode("clave1234"), "Usuario " + username, null, rol);
            u.setCliente(cliente);
            u.setConductor(conductor);
            usuarioRepository.save(u);
        }
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"clave1234\"}".formatted(username)))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private Cliente cliente(Integer porcentaje) {
        int n = SECUENCIA.getAndIncrement();
        Cliente c = new Cliente("Cliente Anticipo " + n, "17800" + String.format("%05d", n) + "001",
                EstadoCliente.ACTIVO, "0999999999", "anticipo" + n + "@test.ec", "Av. Anticipo " + n, null, null);
        c.setPorcentajeAnticipo(porcentaje);
        return clienteRepository.save(c);
    }

    private record Recursos(Vehiculo vehiculo, Conductor conductor) {
    }

    private Recursos recursos() {
        int n = SECUENCIA.getAndIncrement();
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("ANT-" + String.format("%04d", n), "Hino", "500",
                "Camión", 2021, "Blanco", EstadoVehiculo.DISPONIBLE, 1000, 20000, null, null));
        Conductor conductor = conductorRepository.save(new Conductor("Conductor Anticipo " + n,
                "08" + String.format("%08d", n), "0991234567", null, "LIC-A" + n, "Tipo E",
                LocalDate.now().plusYears(2), EstadoConductor.DISPONIBLE, null, "", null));
        return new Recursos(vehiculo, conductor);
    }

    private String viajeJson(Recursos r, Cliente c, EstadoViaje estado, String valor) {
        String fecha = LocalDateTime.now().plusDays(2).truncatedTo(ChronoUnit.MINUTES).toString();
        return """
                {"vehiculoId":%d,"conductorId":%d,"clienteId":%d,"origen":"Guayaquil, Ecuador",
                 "destino":"Quito, Ecuador","fechaSalida":"%s","estado":"%s","observaciones":"",
                 "valorServicio":%s}
                """.formatted(r.vehiculo().getId(), r.conductor().getId(), c.getId(), fecha, estado.name(), valor);
    }

    private record ViajeCreado(long id, Recursos recursos, Cliente cliente) {
    }

    private ViajeCreado programar(Cliente c, String valor) throws Exception {
        Recursos r = recursos();
        String body = mockMvc.perform(post("/api/viajes").header("Authorization", "Bearer " + coordinador)
                        .contentType(MediaType.APPLICATION_JSON).content(viajeJson(r, c, EstadoViaje.PROGRAMADO, valor)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return new ViajeCreado(objectMapper.readTree(body).get("id").asLong(), r, c);
    }

    private ResultActions cambiarEstado(ViajeCreado v, EstadoViaje estado, String valor) throws Exception {
        return mockMvc.perform(put("/api/viajes/" + v.id()).header("Authorization", "Bearer " + coordinador)
                .contentType(MediaType.APPLICATION_JSON).content(viajeJson(v.recursos(), v.cliente(), estado, valor)));
    }

    private JsonNode proforma(long viajeId) throws Exception {
        String body = mockMvc.perform(get("/api/proformas/por-viaje/" + viajeId).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private ResultActions anticipo(String tokenUsuario, long proformaId, String monto, String metodo, String banco)
            throws Exception {
        return mockMvc.perform(post("/api/proformas/" + proformaId + "/anticipos")
                .header("Authorization", "Bearer " + tokenUsuario).contentType(MediaType.APPLICATION_JSON)
                .content("{\"monto\":%s,\"metodo\":\"%s\",\"banco\":\"%s\",\"referencia\":\"C-%d\"}"
                        .formatted(monto, metodo, banco, SECUENCIA.getAndIncrement())));
    }

    private long idAnticipo(ResultActions r, int indice) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString())
                .get("anticipos").get(indice).get("id").asLong();
    }

    private void dejarListoParaFinalizar(long viajeId) {
        Viaje viaje = viajeRepository.findById(viajeId).orElseThrow();
        viaje.setEntregaConfirmada(true);
        viaje.setFechaEntregaConfirmada(LocalDateTime.now());
        viaje.setEntregaValidada(true);
        viaje.setEntregaConfirmadaCliente(true);
        viajeRepository.save(viaje);
    }

    private ResultActions finalizar(long viajeId) throws Exception {
        return mockMvc.perform(post("/api/viajes/" + viajeId + "/finalizar").header("Authorization", "Bearer " + admin));
    }

    /** Descarga un PDF y devuelve su texto (todas las paginas). */
    private String textoPdf(String url, String tokenUsuario) throws Exception {
        var resp = mockMvc.perform(get(url).header("Authorization", "Bearer " + tokenUsuario))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentType(MediaType.APPLICATION_PDF))
                .andReturn().getResponse();
        assertThat(resp.getHeader("Content-Disposition")).contains("attachment").contains(".pdf");
        byte[] pdf = resp.getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        // Para revisar el diseno a ojo: -Dtrailersys.pdf.dir=<carpeta> guarda una copia.
        String carpeta = System.getProperty("trailersys.pdf.dir");
        if (carpeta != null) {
            java.nio.file.Files.write(java.nio.file.Path.of(carpeta, url.replaceAll("[^A-Za-z0-9]+", "_") + ".pdf"), pdf);
        }
        PdfReader reader = new PdfReader(pdf);
        try {
            StringBuilder sb = new StringBuilder();
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            for (int i = 1; i <= reader.getNumberOfPages(); i++) sb.append(extractor.getTextFromPage(i)).append('\n');
            return sb.toString();
        } finally {
            reader.close();
        }
    }

    // ------------------------------------------------------------ pruebas

    @Test
    void laCampanaAvisaALaOficinaDeLosPagosPorVerificarYAlClienteSiSeLosConfirmanORechazan() throws Exception {
        Cliente c = cliente(null);
        ViajeCreado v = programar(c, "1000");
        long pid = proforma(v.id()).get("id").asLong();
        String tokenCliente = token("clinotif" + c.getId(), Rol.CLIENTE, c, null);
        String pago = "{\"monto\":%s,\"metodo\":\"Transferencia\",\"banco\":\"Produbanco\",\"referencia\":\"TRX-%d\"}";
        long primero = idAnticipo(mockMvc.perform(post("/api/mis-proformas/" + pid + "/pagos")
                .header("Authorization", "Bearer " + tokenCliente).contentType(MediaType.APPLICATION_JSON)
                .content(pago.formatted("200", 1))).andExpect(status().isCreated()), 0);
        long segundo = idAnticipo(mockMvc.perform(post("/api/mis-proformas/" + pid + "/pagos")
                .header("Authorization", "Bearer " + tokenCliente).contentType(MediaType.APPLICATION_JSON)
                .content(pago.formatted("150", 2))).andExpect(status().isCreated()), 1);
        anticipo(coordinador, pid, "100", "Cheque", "Produbanco").andExpect(status().isCreated());

        // Oficina: pagos por verificar (avisa) y cheques por cobrar (informativo), a Facturacion.
        mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + coordinador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-por-verificar')].modulo", hasItem("facturacion")))
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-por-verificar')].nivel", hasItem("warning")))
                .andExpect(jsonPath("$.items[?(@.clave == 'cheques-por-cobrar')].nivel", hasItem("info")));

        // La oficina rechaza uno con motivo y confirma el otro.
        mockMvc.perform(post("/api/proformas/anticipos/" + primero + "/rechazar").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"No llegó la transferencia al banco\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/proformas/anticipos/" + segundo + "/confirmar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());

        // Cliente: ve el rechazo con el motivo y la confirmacion; el aviso abre su proforma.
        mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + tokenCliente))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-rechazados')].detalle",
                        hasItem(containsString("No llegó la transferencia al banco"))))
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-rechazados')].filtro", hasItem("proforma:" + pid)))
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-rechazados')].modulo", hasItem("mis-facturas")))
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-confirmados')].detalle", hasItem(containsString("$150,00"))))
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-por-verificar')]", hasSize(0)));

        // Otro cliente no ve nada de esto.
        Cliente otro = cliente(null);
        mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + token("clinotif" + otro.getId(), Rol.CLIENTE, otro, null)))
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-rechazados')]", hasSize(0)))
                .andExpect(jsonPath("$.items[?(@.clave == 'pagos-confirmados')]", hasSize(0)));
    }

    @Test
    void elReporteDeCobrosSumaLoCobradoSinDuplicarAnticiposYMuestraPendientesSaldoAFavorYCartera() throws Exception {
        Cliente c = cliente(null);
        // Viaje 1: anticipo confirmado, se factura y luego se abona en la factura.
        ViajeCreado v1 = programar(c, "1000");
        long p1 = proforma(v1.id()).get("id").asLong();
        anticipo(coordinador, p1, "600", "Transferencia", "Banco Pichincha").andExpect(status().isCreated());
        cambiarEstado(v1, EstadoViaje.EN_CURSO, "1000").andExpect(status().isOk());
        dejarListoParaFinalizar(v1.id());
        finalizar(v1.id()).andExpect(status().isOk());
        long facturaId = proforma(v1.id()).get("facturaId").asLong();
        mockMvc.perform(post("/api/facturas/" + facturaId + "/pagos").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"monto\":200,\"metodo\":\"Efectivo\"}"))
                .andExpect(status().isOk());
        // Viaje 2: un cheque por cobrar y un pago que reporto el cliente.
        ViajeCreado v2 = programar(c, "1000");
        long p2 = proforma(v2.id()).get("id").asLong();
        anticipo(coordinador, p2, "100", "Cheque", "Produbanco").andExpect(status().isCreated());
        mockMvc.perform(post("/api/mis-proformas/" + p2 + "/pagos")
                .header("Authorization", "Bearer " + token("clirep" + c.getId(), Rol.CLIENTE, c, null))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"monto\":50,\"metodo\":\"Transferencia\",\"comprobante\":\"data:image/png;base64,iVBORw0KGgo=\"}"))
                .andExpect(status().isCreated());
        // Viaje 3: se cancela con un anticipo confirmado, que queda como saldo a favor.
        ViajeCreado v3 = programar(c, "1000");
        long p3 = proforma(v3.id()).get("id").asLong();
        anticipo(coordinador, p3, "300", "Deposito", "Banco Guayaquil").andExpect(status().isCreated());
        cambiarEstado(v3, EstadoViaje.CANCELADO, "1000").andExpect(status().isOk());

        mockMvc.perform(get("/api/reportes/cobros?clienteId=" + c.getId()).header("Authorization", "Bearer " + coordinador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clienteNombre").value(c.getNombre()))
                .andExpect(jsonPath("$.resumen.anticiposConfirmados").value(900.00))
                .andExpect(jsonPath("$.resumen.cantidadAnticipos").value(2))
                // el anticipo de 600 que paso a la factura no se cuenta dos veces
                .andExpect(jsonPath("$.resumen.pagosFacturas").value(200.00))
                .andExpect(jsonPath("$.resumen.totalCobrado").value(1100.00))
                .andExpect(jsonPath("$.resumen.chequesPorCobrar").value(100.00))
                .andExpect(jsonPath("$.resumen.porVerificar").value(50.00))
                .andExpect(jsonPath("$.resumen.saldoAFavor").value(300.00))
                .andExpect(jsonPath("$.resumen.carteraPendiente").value(350.00))
                .andExpect(jsonPath("$.porForma[0].nombre").value("Transferencia"))
                .andExpect(jsonPath("$.porForma[?(@.nombre == 'Efectivo')].monto", hasItem(200.00)))
                .andExpect(jsonPath("$.porBanco[?(@.nombre == 'Banco Guayaquil')].monto", hasItem(300.00)))
                .andExpect(jsonPath("$.porBanco[?(@.nombre == 'Sin banco registrado')].monto", hasItem(200.00)))
                .andExpect(jsonPath("$.chequesPorCobrar[0].banco").value("Produbanco"))
                .andExpect(jsonPath("$.porVerificar[0].reportadoPorCliente").value(true))
                .andExpect(jsonPath("$.saldoAFavor[0].monto").value(300.00))
                .andExpect(jsonPath("$.cartera[0].saldo").value(350.00))
                .andExpect(jsonPath("$.porMes", hasSize(1)));

        // El periodo solo afecta lo cobrado: los pendientes de hoy siguen ahi.
        String manana = java.time.LocalDate.now().plusDays(1).toString();
        mockMvc.perform(get("/api/reportes/cobros?clienteId=" + c.getId() + "&desde=" + manana)
                        .header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.resumen.totalCobrado").value(0))
                .andExpect(jsonPath("$.resumen.chequesPorCobrar").value(100.00));

        String pdf = textoPdf("/api/reportes/cobros/pdf?clienteId=" + c.getId(), admin);
        assertThat(pdf).contains("REPORTE").contains("Cobros").contains(c.getNombre())
                .contains("$1.100,00").contains("Produbanco").contains("$350,00");

        String supervisor = token("suprep" + c.getId(), Rol.SUPERVISOR, null, null);
        mockMvc.perform(get("/api/reportes/cobros").header("Authorization", "Bearer " + supervisor))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/reportes/cobros").header("Authorization", "Bearer " + token("clirep2" + c.getId(), Rol.CLIENTE, c, null)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reportes/cobros?desde=2026-12-31&hasta=2026-01-01").header("Authorization", "Bearer " + admin))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/reportes/cobros?clienteId=999999").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void laProformaYLaFacturaSeDescarganEnPdfParaLaOficinaYSoloParaSuCliente() throws Exception {
        Cliente c = cliente(null);
        ViajeCreado v = programar(c, "1000");
        long pid = proforma(v.id()).get("id").asLong();
        String numeroProforma = proforma(v.id()).get("numero").asText();
        anticipo(coordinador, pid, "600", "Transferencia", "Banco Pichincha").andExpect(status().isCreated());

        String texto = textoPdf("/api/proformas/" + pid + "/pdf", coordinador);
        assertThat(texto).contains("TS").contains("PROFORMA").contains(numeroProforma)
                .contains(c.getNombre()).contains(c.getIdentificacion())
                .contains("Guayaquil").contains("Quito")
                .contains("$1.000,00").contains("IVA 15%").contains("$150,00").contains("$1.150,00")
                .contains("Banco Pichincha").contains("$600,00").contains("$550,00");

        String clienteToken = token("cli-pdf-" + c.getId(), Rol.CLIENTE, c, null);
        assertThat(textoPdf("/api/mis-proformas/" + pid + "/pdf", clienteToken)).contains(numeroProforma);
        Cliente otro = cliente(null);
        String otroToken = token("cli-pdf-" + otro.getId(), Rol.CLIENTE, otro, null);
        mockMvc.perform(get("/api/mis-proformas/" + pid + "/pdf").header("Authorization", "Bearer " + otroToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/proformas/" + pid + "/pdf").header("Authorization", "Bearer " + clienteToken))
                .andExpect(status().isForbidden());

        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isOk());
        dejarListoParaFinalizar(v.id());
        finalizar(v.id()).andExpect(status().isOk());
        JsonNode p = proforma(v.id());
        long facturaId = p.get("facturaId").asLong();
        String numeroFactura = p.get("facturaNumero").asText();

        String factura = textoPdf("/api/facturas/" + facturaId + "/pdf", admin);
        assertThat(factura).contains("FACTURA").contains(numeroFactura).contains(c.getNombre())
                .contains("$1.150,00").contains("Anticipo ANT-").contains("$600,00").contains("$550,00")
                .contains("SRI");
        assertThat(textoPdf("/api/mis-facturas/" + facturaId + "/pdf", clienteToken)).contains(numeroFactura);
        mockMvc.perform(get("/api/mis-facturas/" + facturaId + "/pdf").header("Authorization", "Bearer " + otroToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void programarConValorCreaLaProformaConIvaYMinimoDel50() throws Exception {
        ViajeCreado v = programar(cliente(null), "1000");
        JsonNode p = proforma(v.id());
        assertThat(p.get("numero").asText()).startsWith("PRO-");
        assertThat(p.get("estado").asText()).isEqualTo("Vigente");
        assertThat(p.get("subtotal").decimalValue()).isEqualByComparingTo("1000");
        assertThat(p.get("iva").decimalValue()).isEqualByComparingTo("150");
        assertThat(p.get("total").decimalValue()).isEqualByComparingTo("1150");
        assertThat(p.get("porcentajeMinimo").asInt()).isEqualTo(50);
        assertThat(p.get("minimoRequerido").decimalValue()).isEqualByComparingTo("575");
        assertThat(p.get("habilitadoParaSalir").asBoolean()).isFalse();
    }

    @Test
    void elViajeNoIniciaHastaCubrirElMinimoYSeAceptanFormasDePagoMezcladas() throws Exception {
        ViajeCreado v = programar(cliente(null), "1000");
        long pid = proforma(v.id()).get("id").asLong();

        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("falta $575.00")));

        anticipo(coordinador, pid, "300", "Transferencia", "Banco Pichincha").andExpect(status().isCreated())
                .andExpect(jsonPath("$.anticipos[0].estado").value("Confirmado"))
                .andExpect(jsonPath("$.anticipos[0].banco").value("Banco Pichincha"));
        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("falta $275.00")));

        anticipo(coordinador, pid, "175", "Efectivo", "").andExpect(status().isCreated());
        anticipo(coordinador, pid, "100", "Transferencia", "Banco Guayaquil").andExpect(status().isCreated())
                .andExpect(jsonPath("$.pagadoConfirmado").value(575.00))
                .andExpect(jsonPath("$.habilitadoParaSalir").value(true))
                .andExpect(jsonPath("$.anticipos", hasSize(3)));

        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("En Curso"));
    }

    @Test
    void unChequeSoloCuentaCuandoSeMarcaComoCobrado() throws Exception {
        ViajeCreado v = programar(cliente(null), "1000");
        long pid = proforma(v.id()).get("id").asLong();

        ResultActions r = anticipo(coordinador, pid, "575", "Cheque", "Banco del Pacífico")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.anticipos[0].estado").value("Cheque por cobrar"))
                .andExpect(jsonPath("$.pagadoConfirmado").value(0))
                .andExpect(jsonPath("$.enVerificacion").value(575.00))
                .andExpect(jsonPath("$.habilitadoParaSalir").value(false));
        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isConflict());

        mockMvc.perform(post("/api/proformas/anticipos/" + idAnticipo(r, 0) + "/confirmar")
                        .header("Authorization", "Bearer " + coordinador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anticipos[0].estado").value("Confirmado"))
                .andExpect(jsonPath("$.habilitadoParaSalir").value(true));
        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isOk());
    }

    @Test
    void elPagoQueReportaElClienteQuedaPorVerificarHastaQueLaOficinaLoConfirme() throws Exception {
        Cliente c = cliente(null);
        ViajeCreado v = programar(c, "1000");
        long pid = proforma(v.id()).get("id").asLong();
        String tokenCliente = token("clienteanticipo" + c.getId(), Rol.CLIENTE, c, null);
        Cliente otro = cliente(null);
        String tokenOtro = token("clienteanticipo" + otro.getId(), Rol.CLIENTE, otro, null);

        mockMvc.perform(get("/api/mis-proformas").header("Authorization", "Bearer " + tokenCliente))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].faltaParaMinimo").value(575.00));

        String sinComprobante = "{\"monto\":575,\"metodo\":\"Transferencia\",\"banco\":\"Produbanco\"}";
        mockMvc.perform(post("/api/mis-proformas/" + pid + "/pagos").header("Authorization", "Bearer " + tokenCliente)
                .contentType(MediaType.APPLICATION_JSON).content(sinComprobante)).andExpect(status().isBadRequest());

        String fotoInvalida = "{\"monto\":575,\"metodo\":\"Transferencia\",\"comprobante\":\"data:text/html;base64,PGI+\"}";
        mockMvc.perform(post("/api/mis-proformas/" + pid + "/pagos").header("Authorization", "Bearer " + tokenCliente)
                .contentType(MediaType.APPLICATION_JSON).content(fotoInvalida)).andExpect(status().isBadRequest());

        String pago = "{\"monto\":575,\"metodo\":\"Transferencia\",\"banco\":\"Produbanco\",\"referencia\":\"TRX-99\","
                + "\"comprobante\":\"data:image/png;base64,iVBORw0KGgo=\"}";
        mockMvc.perform(post("/api/mis-proformas/" + pid + "/pagos").header("Authorization", "Bearer " + tokenOtro)
                .contentType(MediaType.APPLICATION_JSON).content(pago)).andExpect(status().isNotFound());

        String body = mockMvc.perform(post("/api/mis-proformas/" + pid + "/pagos")
                        .header("Authorization", "Bearer " + tokenCliente)
                        .contentType(MediaType.APPLICATION_JSON).content(pago))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.anticipos[0].estado").value("Por verificar"))
                .andExpect(jsonPath("$.anticipos[0].reportadoPorCliente").value(true))
                .andExpect(jsonPath("$.anticipos[0].tieneComprobante").value(true))
                .andExpect(jsonPath("$.habilitadoParaSalir").value(false))
                .andReturn().getResponse().getContentAsString();
        long aid = objectMapper.readTree(body).get("anticipos").get(0).get("id").asLong();
        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isConflict());

        // El cliente ve su comprobante; otro cliente no.
        mockMvc.perform(get("/api/mis-proformas/anticipos/" + aid + "/comprobante")
                        .header("Authorization", "Bearer " + tokenCliente))
                .andExpect(status().isOk()).andExpect(jsonPath("$.imagen").value(startsWith("data:image/png")));
        mockMvc.perform(get("/api/mis-proformas/anticipos/" + aid + "/comprobante")
                .header("Authorization", "Bearer " + tokenOtro)).andExpect(status().isNotFound());

        mockMvc.perform(post("/api/proformas/anticipos/" + aid + "/confirmar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anticipos[0].estado").value("Confirmado"))
                .andExpect(jsonPath("$.anticipos[0].verificadoPor").value("adminanticipos"))
                .andExpect(jsonPath("$.habilitadoParaSalir").value(true));
        mockMvc.perform(post("/api/proformas/anticipos/" + aid + "/confirmar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isConflict());
    }

    @Test
    void unPagoRechazadoNoCuentaYLiberaElCupo() throws Exception {
        Cliente c = cliente(null);
        ViajeCreado v = programar(c, "1000");
        long pid = proforma(v.id()).get("id").asLong();
        String tokenCliente = token("clienterechazo" + c.getId(), Rol.CLIENTE, c, null);
        String body = mockMvc.perform(post("/api/mis-proformas/" + pid + "/pagos")
                        .header("Authorization", "Bearer " + tokenCliente).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"monto\":1150,\"metodo\":\"Depósito\",\"referencia\":\"DEP-1\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long aid = objectMapper.readTree(body).get("anticipos").get(0).get("id").asLong();

        anticipo(coordinador, pid, "10", "Efectivo", "").andExpect(status().isConflict());

        mockMvc.perform(post("/api/proformas/anticipos/" + aid + "/rechazar").header("Authorization", "Bearer " + coordinador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"corto\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/proformas/anticipos/" + aid + "/rechazar").header("Authorization", "Bearer " + coordinador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"El depósito no aparece en el estado de cuenta\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anticipos[0].estado").value("Rechazado"))
                .andExpect(jsonPath("$.disponibleParaRegistrar").value(1150.00));
        anticipo(coordinador, pid, "575", "Efectivo", "").andExpect(status().isCreated());
    }

    @Test
    void soloElAdministradorAnulaUnPagoRegistradoPorErrorYEntoncesElViajeSePuedeBorrar() throws Exception {
        ViajeCreado v = programar(cliente(null), "1000");
        long pid = proforma(v.id()).get("id").asLong();
        long aid = idAnticipo(anticipo(coordinador, pid, "575", "Efectivo", ""), 0);
        String motivo = "{\"motivo\":\"Se registró dos veces el mismo pago\"}";

        mockMvc.perform(post("/api/proformas/anticipos/" + aid + "/anular").header("Authorization", "Bearer " + coordinador)
                .contentType(MediaType.APPLICATION_JSON).content(motivo)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/proformas/anticipos/" + aid + "/anular").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(motivo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anticipos[0].estado").value("Rechazado"))
                .andExpect(jsonPath("$.anticipos[0].motivoRechazo").value(containsString("Anulado por adminanticipos")))
                .andExpect(jsonPath("$.habilitadoParaSalir").value(false));
        mockMvc.perform(delete("/api/viajes/" + v.id()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        assertThat(proformaRepository.findByViaje_Id(v.id())).isEmpty();
    }

    @Test
    void elMontoNoPuedeSuperarLaProformaNiTenerFechaFutura() throws Exception {
        ViajeCreado v = programar(cliente(null), "100");
        long pid = proforma(v.id()).get("id").asLong();
        anticipo(coordinador, pid, "115.01", "Efectivo", "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("supera")));
        mockMvc.perform(post("/api/proformas/" + pid + "/anticipos").header("Authorization", "Bearer " + coordinador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"monto\":10,\"metodo\":\"Efectivo\",\"fecha\":\"%s\"}"
                                .formatted(LocalDate.now().plusDays(1))))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/proformas/" + pid + "/anticipos").header("Authorization", "Bearer " + coordinador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"monto\":-5,\"metodo\":\"Efectivo\"}"))
                .andExpect(status().isBadRequest());
        anticipo(coordinador, pid, "115", "Tarjeta", "Visa").andExpect(status().isCreated())
                .andExpect(jsonPath("$.saldoPendiente").value(0));
    }

    @Test
    void elPorcentajeMinimoSeAjustaPorCliente() throws Exception {
        ViajeCreado credito = programar(cliente(0), "1000");
        assertThat(proforma(credito.id()).get("habilitadoParaSalir").asBoolean()).isTrue();
        cambiarEstado(credito, EstadoViaje.EN_CURSO, "1000").andExpect(status().isOk());

        ViajeCreado total = programar(cliente(100), "1000");
        JsonNode p = proforma(total.id());
        assertThat(p.get("minimoRequerido").decimalValue()).isEqualByComparingTo("1150");
        anticipo(coordinador, p.get("id").asLong(), "1000", "Transferencia", "BP").andExpect(status().isCreated())
                .andExpect(jsonPath("$.habilitadoParaSalir").value(false));
    }

    @Test
    void soloElAdministradorAutorizaLaSalidaSinAnticipoYQuedaElMotivo() throws Exception {
        ViajeCreado v = programar(cliente(null), "1000");
        long pid = proforma(v.id()).get("id").asLong();
        String motivo = "{\"motivo\":\"Cliente con contrato marco, paga a fin de mes\"}";

        mockMvc.perform(post("/api/proformas/" + pid + "/autorizar-salida").header("Authorization", "Bearer " + coordinador)
                .contentType(MediaType.APPLICATION_JSON).content(motivo)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/proformas/" + pid + "/autorizar-salida").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"ok\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/proformas/" + pid + "/autorizar-salida").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(motivo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.autorizadaSinAnticipo").value(true))
                .andExpect(jsonPath("$.autorizadoPor").value("adminanticipos"))
                .andExpect(jsonPath("$.motivoAutorizacion").value(containsString("contrato marco")))
                .andExpect(jsonPath("$.habilitadoParaSalir").value(true));
        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isOk());
    }

    @Test
    void alFinalizarLaProformaSeConvierteEnLaFacturaYDescuentaLosAnticipos() throws Exception {
        Cliente c = cliente(null);
        ViajeCreado v = programar(c, "1000");
        long pid = proforma(v.id()).get("id").asLong();
        anticipo(coordinador, pid, "400", "Transferencia", "Banco Pichincha").andExpect(status().isCreated());
        anticipo(coordinador, pid, "175", "Efectivo", "").andExpect(status().isCreated());
        // Un cheque que se cobra despues de facturar tambien se descuenta.
        long cheque = idAnticipo(anticipo(coordinador, pid, "100", "Cheque", "Produbanco"), 2);
        cambiarEstado(v, EstadoViaje.EN_CURSO, "1000").andExpect(status().isOk());
        dejarListoParaFinalizar(v.id());

        finalizar(v.id()).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("Finalizado"));

        JsonNode p = proforma(v.id());
        assertThat(p.get("estado").asText()).isEqualTo("Facturada");
        long facturaId = p.get("facturaId").asLong();
        mockMvc.perform(get("/api/facturas/" + facturaId).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.numero").value(startsWith("FAC-")))
                .andExpect(jsonPath("$.subtotal").value(1000.00))
                .andExpect(jsonPath("$.ivaPorcentaje").value(15.00))
                .andExpect(jsonPath("$.total").value(1150.00))
                .andExpect(jsonPath("$.saldo").value(575.00))
                .andExpect(jsonPath("$.estado").value("Parcial"))
                .andExpect(jsonPath("$.pagos", hasSize(2)))
                .andExpect(jsonPath("$.pagos[0].referencia").value(containsString("Anticipo ANT-")));

        // Ya facturado: no se registran mas anticipos en la proforma.
        anticipo(coordinador, pid, "10", "Efectivo", "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("FAC-")));

        mockMvc.perform(post("/api/proformas/anticipos/" + cheque + "/confirmar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.anticipos[2].aplicadoEnFactura").value(true));
        mockMvc.perform(get("/api/facturas/" + facturaId).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.saldo").value(475.00))
                .andExpect(jsonPath("$.pagos", hasSize(3)));
    }

    @Test
    void anularLaFacturaSinPagosDevuelveLaProformaAVigenteYSePuedeVolverAFacturar() throws Exception {
        ViajeCreado v = programar(cliente(0), "500");
        cambiarEstado(v, EstadoViaje.EN_CURSO, "500").andExpect(status().isOk());
        dejarListoParaFinalizar(v.id());
        finalizar(v.id()).andExpect(status().isOk());
        JsonNode p = proforma(v.id());
        long facturaId = p.get("facturaId").asLong();

        mockMvc.perform(post("/api/facturas/" + facturaId + "/anular").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Error en los datos del cliente\"}"))
                .andExpect(status().isOk());
        p = proforma(v.id());
        assertThat(p.get("estado").asText()).isEqualTo("Vigente");
        assertThat(p.get("facturaId").isNull()).isTrue();

        mockMvc.perform(post("/api/proformas/" + p.get("id").asLong() + "/facturar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("Facturada"))
                .andExpect(jsonPath("$.facturaNumero").value(startsWith("FAC-")));
        assertThat(proforma(v.id()).get("facturaId").asLong()).isNotEqualTo(facturaId);
    }

    @Test
    void laFacturaManualDeUnViajeConProformaUsaSuValorYSuIva() throws Exception {
        ViajeCreado v = programar(cliente(0), "800");
        cambiarEstado(v, EstadoViaje.EN_CURSO, "800").andExpect(status().isOk());
        dejarListoParaFinalizar(v.id());
        finalizar(v.id()).andExpect(status().isOk());
        JsonNode p = proforma(v.id());
        mockMvc.perform(post("/api/facturas/" + p.get("facturaId").asLong() + "/anular")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"Rehacer la factura\"}")).andExpect(status().isOk());

        String req = "{\"clienteId\":%d,\"ivaPorcentaje\":%s,\"items\":[{\"viajeId\":%d,\"monto\":50}]}";
        mockMvc.perform(post("/api/facturas").header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content(req.formatted(v.cliente().getId(), "12", v.id()))).andExpect(status().isConflict());
        mockMvc.perform(post("/api/facturas").header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content(req.formatted(v.cliente().getId(), "15", v.id())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtotal").value(800.00))
                .andExpect(jsonPath("$.total").value(920.00));
        assertThat(proforma(v.id()).get("estado").asText()).isEqualTo("Facturada");
    }

    @Test
    void cancelarElViajeDejaLosAnticiposComoSaldoAFavorQueSePuedeTrasladar() throws Exception {
        Cliente c = cliente(null);
        ViajeCreado v = programar(c, "1000");
        long pid = proforma(v.id()).get("id").asLong();
        anticipo(coordinador, pid, "575", "Transferencia", "Banco Pichincha").andExpect(status().isCreated());

        cambiarEstado(v, EstadoViaje.CANCELADO, "1000").andExpect(status().isOk());
        JsonNode p = proforma(v.id());
        assertThat(p.get("estado").asText()).isEqualTo("Anulada");
        mockMvc.perform(get("/api/proformas/saldo-a-favor/" + c.getId()).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.monto").value(575.00));

        ViajeCreado otro = programar(c, "200");
        long pid2 = proforma(otro.id()).get("id").asLong();
        mockMvc.perform(post("/api/proformas/" + pid2 + "/aplicar-saldo-a-favor").header("Authorization", "Bearer " + coordinador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagadoConfirmado").value(230.00))
                .andExpect(jsonPath("$.saldoPendiente").value(0))
                .andExpect(jsonPath("$.saldoAFavorCliente").value(345.00))
                .andExpect(jsonPath("$.anticipos[0].observacion").value(containsString("Saldo a favor")));
        mockMvc.perform(post("/api/proformas/" + pid2 + "/aplicar-saldo-a-favor").header("Authorization", "Bearer " + coordinador))
                .andExpect(status().isConflict());

        ViajeCreado tercero = programar(c, "1000");
        mockMvc.perform(post("/api/proformas/" + proforma(tercero.id()).get("id").asLong() + "/aplicar-saldo-a-favor")
                        .header("Authorization", "Bearer " + coordinador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagadoConfirmado").value(345.00))
                .andExpect(jsonPath("$.saldoAFavorCliente").value(0));
    }

    @Test
    void losViajesSinProformaNoSeBloqueanYElArranqueAutomaticoEsperaElAnticipo() throws Exception {
        Cliente c = cliente(null);
        Recursos legado = recursos();
        Viaje antiguo = viajeRepository.save(new Viaje(legado.vehiculo(), legado.conductor(), c, null,
                "Guayaquil, Ecuador", "Quito, Ecuador", LocalDateTime.now().minusMinutes(5), EstadoViaje.PROGRAMADO, ""));
        ViajeCreado conProforma = programar(c, "1000");
        Viaje nuevo = viajeRepository.findById(conProforma.id()).orElseThrow();
        nuevo.setFechaSalida(LocalDateTime.now().minusMinutes(5));
        viajeRepository.save(nuevo);

        viajeService.iniciarViajesProgramadosVencidos();

        assertThat(viajeRepository.findById(antiguo.getId()).orElseThrow().getEstado()).isEqualTo(EstadoViaje.EN_CURSO);
        assertThat(viajeRepository.findById(conProforma.id()).orElseThrow().getEstado()).isEqualTo(EstadoViaje.PROGRAMADO);

        anticipo(coordinador, proforma(conProforma.id()).get("id").asLong(), "575", "Efectivo", "")
                .andExpect(status().isCreated());
        viajeService.iniciarViajesProgramadosVencidos();
        assertThat(viajeRepository.findById(conProforma.id()).orElseThrow().getEstado()).isEqualTo(EstadoViaje.EN_CURSO);
    }

    @Test
    void sinValorDelServicioNoHayProformaYElViajeSigueComoAntes() throws Exception {
        ViajeCreado v = programar(cliente(null), "null");
        mockMvc.perform(get("/api/proformas/por-viaje/" + v.id()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        cambiarEstado(v, EstadoViaje.EN_CURSO, "null").andExpect(status().isOk());
    }

    @Test
    void editarElViajeActualizaElValorPeroNoPorDebajoDeLoPagado() throws Exception {
        ViajeCreado v = programar(cliente(null), "1000");
        long pid = proforma(v.id()).get("id").asLong();
        anticipo(coordinador, pid, "600", "Efectivo", "").andExpect(status().isCreated());

        cambiarEstado(v, EstadoViaje.PROGRAMADO, "1200").andExpect(status().isOk());
        assertThat(proforma(v.id()).get("total").decimalValue()).isEqualByComparingTo("1380");

        cambiarEstado(v, EstadoViaje.PROGRAMADO, "400").andExpect(status().isConflict());
        mockMvc.perform(put("/api/proformas/" + pid + "/valor").header("Authorization", "Bearer " + coordinador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"subtotal\":500}")).andExpect(status().isConflict());
        mockMvc.perform(put("/api/proformas/" + pid + "/valor").header("Authorization", "Bearer " + coordinador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"subtotal\":900}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1035.00));
    }

    @Test
    void unViajeConPagosNoSeEliminaYUnoSinPagosSiConSuProforma() throws Exception {
        ViajeCreado conPagos = programar(cliente(null), "1000");
        anticipo(coordinador, proforma(conPagos.id()).get("id").asLong(), "100", "Efectivo", "")
                .andExpect(status().isCreated());
        mockMvc.perform(delete("/api/viajes/" + conPagos.id()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("cancélalo")));

        ViajeCreado sinPagos = programar(cliente(null), "1000");
        mockMvc.perform(delete("/api/viajes/" + sinPagos.id()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        assertThat(proformaRepository.findByViaje_Id(sinPagos.id())).isEmpty();
    }

    @Test
    void elConductorVeSiSuViajeEstaHabilitadoSinVerMontos() throws Exception {
        ViajeCreado v = programar(cliente(null), "1000");
        String tokenConductor = token("conductoranticipo" + v.recursos().conductor().getId(), Rol.CONDUCTOR, null,
                v.recursos().conductor());
        String otroConductor = token("conductorajeno" + v.id(), Rol.CONDUCTOR, null, recursos().conductor());

        mockMvc.perform(get("/api/mis-viajes/" + v.id() + "/habilitacion").header("Authorization", "Bearer " + tokenConductor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.habilitado").value(false))
                .andExpect(jsonPath("$.mensaje").value(containsString("Esperando")))
                .andExpect(jsonPath("$.total").doesNotExist());
        mockMvc.perform(get("/api/mis-viajes/" + v.id() + "/habilitacion").header("Authorization", "Bearer " + otroConductor))
                .andExpect(status().isForbidden());

        anticipo(coordinador, proforma(v.id()).get("id").asLong(), "575", "Efectivo", "").andExpect(status().isCreated());
        mockMvc.perform(get("/api/mis-viajes/" + v.id() + "/habilitacion").header("Authorization", "Bearer " + tokenConductor))
                .andExpect(jsonPath("$.habilitado").value(true))
                .andExpect(jsonPath("$.mensaje").value(containsString("habilitado")));
    }

    @Test
    void permisos() throws Exception {
        ViajeCreado v = programar(cliente(null), "1000");
        long pid = proforma(v.id()).get("id").asLong();
        String supervisor = token("supervisoranticipo", Rol.SUPERVISOR, null, null);
        Cliente c = cliente(null);
        String cliente = token("clientepermisos" + c.getId(), Rol.CLIENTE, c, null);

        mockMvc.perform(get("/api/proformas/" + pid).header("Authorization", "Bearer " + supervisor)).andExpect(status().isOk());
        anticipo(supervisor, pid, "10", "Efectivo", "").andExpect(status().isForbidden());
        mockMvc.perform(get("/api/proformas/" + pid).header("Authorization", "Bearer " + cliente)).andExpect(status().isForbidden());
        anticipo(cliente, pid, "10", "Efectivo", "").andExpect(status().isForbidden());
        mockMvc.perform(get("/api/mis-proformas").header("Authorization", "Bearer " + cliente))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void elValorSugeridoUsaKmYPeso() throws Exception {
        mockMvc.perform(get("/api/proformas/sugerido").param("km", "100").param("pesoKg", "10000")
                        .header("Authorization", "Bearer " + coordinador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valor").value(240.00));
        mockMvc.perform(get("/api/proformas/resumen").param("viajeIds", "1", "2")
                .header("Authorization", "Bearer " + coordinador)).andExpect(status().isOk());
    }

    @Test
    void elPorcentajeDelClienteSeValidaYSeGuarda() throws Exception {
        String body = """
                {"nombre":"Cliente Porcentaje %d","identificacion":"%s","estado":"Activo","telefono":"0999999999",
                 "correo":"porc%d@test.ec","direccion":"Av. 1","porcentajeAnticipo":%s}
                """;
        int n = SECUENCIA.getAndIncrement();
        mockMvc.perform(post("/api/clientes").header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content(body.formatted(n, "17700" + String.format("%05d", n) + "001", n, "101")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/clientes").header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(n, "17700" + String.format("%05d", n) + "001", n, "30")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.porcentajeAnticipo").value(30));
    }
}
