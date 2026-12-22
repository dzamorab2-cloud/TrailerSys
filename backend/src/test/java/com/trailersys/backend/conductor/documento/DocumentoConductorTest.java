package com.trailersys.backend.conductor.documento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trailersys.backend.conductor.Conductor;
import com.trailersys.backend.conductor.ConductorRepository;
import com.trailersys.backend.conductor.EstadoConductor;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

/**
 * Documentos con vencimiento de los conductores (certificado medico, examen
 * psicosensometrico...): estados, un tipo por conductor, archivo adjunto,
 * avisos en la campana, permisos y que al eliminar al conductor se vayan.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DocumentoConductorTest {

    private static final AtomicInteger SECUENCIA = new AtomicInteger(1);
    private static final byte[] PDF = "%PDF-1.4\n% certificado\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private DocumentoConductorRepository documentoRepository;
    @Autowired private DocumentoConductorArchivoRepository archivoRepository;

    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        admin = token("admindocscond", Rol.ADMINISTRADOR);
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

    private Conductor conductor() {
        int n = SECUENCIA.getAndIncrement();
        return conductorRepository.save(new Conductor("Conductor Docs " + n, "09" + String.format("%08d", 7000 + n),
                "0991234567", null, "LIC-D" + n, "Tipo E", LocalDate.now().plusYears(2), EstadoConductor.DISPONIBLE,
                null, "", null));
    }

    private ResultActions crear(String tk, Long conductorId, String tipo, String nombre, LocalDate vence) throws Exception {
        String json = """
                {"tipo":"%s","nombre":%s,"numero":"N-%d","fechaVencimiento":"%s"}
                """.formatted(tipo, nombre == null ? "null" : "\"" + nombre + "\"", SECUENCIA.getAndIncrement(), vence);
        return mockMvc.perform(post("/api/conductores/" + conductorId + "/documentos").header("Authorization", "Bearer " + tk)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private long id(ResultActions r) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    void cadaDocumentoQuedaVencidoPorVencerOVigenteYLaCampanaAvisa() throws Exception {
        Conductor c = conductor();
        LocalDate hoy = LocalDate.now();
        crear(admin, c.getId(), "CERTIFICADO_MEDICO", null, hoy.minusDays(2)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("VENCIDO"))
                .andExpect(jsonPath("$.tipoEtiqueta").value("Certificado médico"))
                .andExpect(jsonPath("$.conductorNombre").value(c.getNombres()));
        crear(admin, c.getId(), "EXAMEN_PSICOSENSOMETRICO", null, hoy.plusDays(15)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("POR_VENCER"));
        crear(admin, c.getId(), "ANTECEDENTES", null, hoy.plusDays(300)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("VIGENTE"));

        // El mismo tipo no se repite: se renueva editandolo.
        long otro = id(crear(admin, c.getId(), "OTRO", "Carnet de vacunación", hoy.plusDays(90))
                .andExpect(status().isCreated()));
        crear(admin, c.getId(), "CERTIFICADO_MEDICO", null, hoy.plusDays(300)).andExpect(status().isConflict());
        crear(admin, c.getId(), "SOAT", null, hoy.plusDays(300)).andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/conductores/" + c.getId() + "/documentos/" + otro).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"OTRO\",\"nombre\":\"Carnet de vacunación\",\"fechaVencimiento\":\"%s\"}"
                                .formatted(hoy.plusYears(1))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.actualizadoPor").value("admindocscond"));

        mockMvc.perform(get("/api/conductores/" + c.getId() + "/documentos").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[0].tipo").value("CERTIFICADO_MEDICO"));

        mockMvc.perform(get("/api/conductores-documentos/alertas").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.conductorId == " + c.getId() + ")].tipo", hasItem("CERTIFICADO_MEDICO")))
                .andExpect(jsonPath("$[?(@.conductorId == " + c.getId() + ")].tipo", hasItem("EXAMEN_PSICOSENSOMETRICO")))
                .andExpect(jsonPath("$[?(@.conductorId == " + c.getId() + ")].tipo", not(hasItem("ANTECEDENTES"))));

        mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.clave == 'documentos-conductores-vencidos')].modulo", hasItem("conductores")))
                .andExpect(jsonPath("$.items[?(@.clave == 'documentos-conductores-por-vencer')].modulo", hasItem("conductores")));
    }

    @Test
    void soloAdministracionYCoordinacionGestionanLosDocumentosDelConductor() throws Exception {
        Conductor c = conductor();
        LocalDate vence = LocalDate.now().plusDays(100);
        String coordinador = token("coorddocscond", Rol.COORDINADOR);
        String mantenimiento = token("mantdocscond", Rol.MANTENIMIENTO);
        String conductorTk = token("conddocscond", Rol.CONDUCTOR);
        String cliente = token("clidocscond", Rol.CLIENTE);

        crear(coordinador, c.getId(), "CERTIFICADO_MEDICO", null, vence).andExpect(status().isCreated());
        crear(mantenimiento, c.getId(), "CAPACITACION", null, vence).andExpect(status().isForbidden());
        crear(conductorTk, c.getId(), "CAPACITACION", null, vence).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/conductores/" + c.getId() + "/documentos").header("Authorization", "Bearer " + cliente))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + mantenimiento))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.clave == 'documentos-conductores-vencidos')]", hasSize(0)));
    }

    @Test
    void elArchivoSeAdjuntaYAlEliminarAlConductorSeVaTodo() throws Exception {
        Conductor c = conductor();
        long doc = id(crear(admin, c.getId(), "CERTIFICADO_MEDICO", null, LocalDate.now().plusDays(60)));
        String url = "/api/conductores/" + c.getId() + "/documentos/" + doc + "/archivo";
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "falso.pdf", "application/pdf",
                        "texto".getBytes(StandardCharsets.UTF_8))).header("Authorization", "Bearer " + admin))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "certificado.pdf", "application/pdf", PDF))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tieneArchivo").value(true));
        mockMvc.perform(get(url).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(content().bytes(PDF));

        mockMvc.perform(delete("/api/conductores/" + c.getId()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        assertThat(documentoRepository.findById(doc)).isEmpty();
        assertThat(archivoRepository.findByDocumento_Id(doc)).isEmpty();
    }

    @Test
    void elMensajeDeErrorHablaDelConductor() throws Exception {
        crear(admin, 999999L, "CERTIFICADO_MEDICO", null, LocalDate.now().plusDays(30)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("Conductor")));
    }
}
