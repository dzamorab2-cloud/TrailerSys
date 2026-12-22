package com.trailersys.backend.viaje;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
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

/**
 * Un viaje no se programa con documentos vencidos a la fecha de salida (del
 * camion o del conductor, incluida la licencia). Solo el administrador lo
 * autoriza escribiendo el motivo, que queda guardado en el viaje.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ViajeDocumentosVencidosTest {

    private static final AtomicInteger SECUENCIA = new AtomicInteger(1);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private ViajeRepository viajeRepository;

    private String admin;
    private String coordinador;

    @BeforeEach
    void preparar() throws Exception {
        admin = token("adminviajedocs", Rol.ADMINISTRADOR);
        coordinador = token("coordviajedocs", Rol.COORDINADOR);
    }

    private String token(String username, Rol rol) throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase(username).isEmpty()) {
            usuarioRepository.save(new Usuario(username, passwordEncoder.encode("clave1234"), "Usuario " + username, null, rol));
        }
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"clave1234\"}".formatted(username)))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private Vehiculo camion() {
        int n = SECUENCIA.getAndIncrement();
        return vehiculoRepository.save(new Vehiculo("VDV-" + String.format("%04d", n), "Hino", "500", "Camión", 2021,
                "Blanco", EstadoVehiculo.DISPONIBLE, 1000, 20000, null, null));
    }

    private Conductor conductor(LocalDate licencia) {
        int n = SECUENCIA.getAndIncrement();
        return conductorRepository.save(new Conductor("Conductor Viaje Docs " + n, "09" + String.format("%08d", 8000 + n),
                "0991234567", null, "LIC-V" + n, "Tipo E", licencia, EstadoConductor.DISPONIBLE, null, "", null));
    }

    private Cliente cliente() {
        int n = SECUENCIA.getAndIncrement();
        return clienteRepository.save(new Cliente("Cliente Viaje Docs " + n, "17900" + String.format("%05d", n) + "001",
                EstadoCliente.ACTIVO, "0999999999", "viajedocs" + n + "@test.ec", "Av. Docs " + n, null, null));
    }

    private void documentoCamion(Vehiculo v, String tipo, LocalDate vence) throws Exception {
        mockMvc.perform(post("/api/vehiculos/" + v.getId() + "/documentos").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"%s\",\"fechaVencimiento\":\"%s\"}".formatted(tipo, vence)))
                .andExpect(status().isCreated());
    }

    private void documentoConductor(Conductor c, String tipo, LocalDate vence) throws Exception {
        mockMvc.perform(post("/api/conductores/" + c.getId() + "/documentos").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"%s\",\"fechaVencimiento\":\"%s\"}".formatted(tipo, vence)))
                .andExpect(status().isCreated());
    }

    private String json(Vehiculo v, Conductor c, Cliente cl, int diasSalida, String motivo) {
        String fecha = LocalDateTime.now().plusDays(diasSalida).truncatedTo(ChronoUnit.MINUTES).toString();
        return """
                {"vehiculoId":%d,"conductorId":%d,"clienteId":%d,"origen":"Guayaquil, Ecuador",
                 "destino":"Quito, Ecuador","fechaSalida":"%s","estado":"PROGRAMADO","observaciones":"",
                 "valorServicio":500,"motivoDocumentosVencidos":%s}
                """.formatted(v.getId(), c.getId(), cl.getId(), fecha, motivo == null ? "null" : "\"" + motivo + "\"");
    }

    private ResultActions programar(String tk, String body) throws Exception {
        return mockMvc.perform(post("/api/viajes").header("Authorization", "Bearer " + tk)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void conElSoatVencidoNoSeProgramaYSoloElAdministradorLoAutorizaConMotivo() throws Exception {
        Vehiculo v = camion();
        Conductor c = conductor(LocalDate.now().plusYears(2));
        Cliente cl = cliente();
        documentoCamion(v, "SOAT", LocalDate.now().minusDays(1));

        programar(coordinador, json(v, c, cl, 2, null)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(allOf(containsString("Camión " + v.getPlaca()),
                        containsString("SOAT"), containsString("pide al administrador"))));
        // El coordinador no puede autorizar aunque escriba un motivo.
        programar(coordinador, json(v, c, cl, 2, "El SOAT ya se pagó, falta el papel")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("Solo el administrador")));
        // El administrador sin motivo, o con uno muy corto, tampoco.
        programar(admin, json(v, c, cl, 2, null)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("autoriza el viaje escribiendo el motivo")));
        programar(admin, json(v, c, cl, 2, "ok")).andExpect(status().isBadRequest());

        String body = programar(admin, json(v, c, cl, 2, "  El SOAT ya se pagó, el papel llega el lunes  "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.docsAutorizacionMotivo").value("El SOAT ya se pagó, el papel llega el lunes"))
                .andExpect(jsonPath("$.docsAutorizadoPor").value("adminviajedocs"))
                .andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(body).get("id").asLong();
        assertThat(viajeRepository.findById(id)).get().extracting(Viaje::getDocsAutorizadoEn).isNotNull();

        // Editar el viaje autorizado (mismo camion y conductor) no vuelve a bloquear al coordinador.
        mockMvc.perform(put("/api/viajes/" + id).header("Authorization", "Bearer " + coordinador)
                        .contentType(MediaType.APPLICATION_JSON).content(json(v, c, cl, 3, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.docsAutorizadoPor").value("adminviajedocs"));
    }

    @Test
    void laLicenciaYLosDocumentosDelConductorTambienCuentan() throws Exception {
        Cliente cl = cliente();
        Conductor sinLicencia = conductor(LocalDate.now().minusDays(5));
        programar(coordinador, json(camion(), sinLicencia, cl, 2, null)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(allOf(containsString("Conductor " + sinLicencia.getNombres()),
                        containsString("Licencia de conducir"))));

        Conductor sinCertificado = conductor(LocalDate.now().plusYears(2));
        documentoConductor(sinCertificado, "CERTIFICADO_MEDICO", LocalDate.now().minusDays(1));
        programar(coordinador, json(camion(), sinCertificado, cl, 2, null)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("Certificado médico")));
    }

    @Test
    void cuentaLaFechaDeSalidaNoSoloHoy() throws Exception {
        Cliente cl = cliente();
        Vehiculo v = camion();
        Conductor c = conductor(LocalDate.now().plusYears(2));
        // Vigente hoy, pero vence antes de la salida.
        documentoCamion(v, "MATRICULA", LocalDate.now().plusDays(5));
        programar(coordinador, json(v, c, cl, 10, null)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("Matrícula")));
        // Con salida antes del vencimiento, se programa sin problema.
        programar(coordinador, json(v, c, cl, 2, null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.docsAutorizadoPor").doesNotExist());
    }

    @Test
    void cambiarElCamionDeUnViajeRevisaLosDocumentosDelNuevo() throws Exception {
        Cliente cl = cliente();
        Conductor c = conductor(LocalDate.now().plusYears(2));
        Vehiculo bueno = camion();
        Vehiculo vencido = camion();
        documentoCamion(vencido, "REVISION_TECNICA", LocalDate.now().minusDays(10));

        String body = programar(coordinador, json(bueno, c, cl, 2, null)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(body).get("id").asLong();
        mockMvc.perform(put("/api/viajes/" + id).header("Authorization", "Bearer " + coordinador)
                        .contentType(MediaType.APPLICATION_JSON).content(json(vencido, c, cl, 2, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("Revisión técnica")));
    }
}
