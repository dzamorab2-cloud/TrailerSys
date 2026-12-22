package com.trailersys.backend.vehiculo.documento;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;
import com.trailersys.backend.vehiculo.EstadoVehiculo;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;

/**
 * Documentos con vencimiento de los camiones: un SOAT/matricula/revision por
 * camion, "otro" repetible con nombre, estados vencido/por vencer/vigente,
 * archivo adjunto (solo PDF o imagen real), avisos en la campana, permisos y
 * que al eliminar el camion se vayan sus documentos.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DocumentoVehiculoTest {

    private static final AtomicInteger SECUENCIA = new AtomicInteger(1);
    private static final byte[] PDF = "%PDF-1.4\n% prueba de documento\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private DocumentoVehiculoRepository documentoRepository;
    @Autowired private DocumentoVehiculoArchivoRepository archivoRepository;

    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        admin = token("admindocs", Rol.ADMINISTRADOR);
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
        return vehiculoRepository.save(new Vehiculo("DOC-" + String.format("%04d", n), "Hino", "500", "Camión", 2021,
                "Blanco", EstadoVehiculo.DISPONIBLE, 1000, 20000, null, null));
    }

    private ResultActions crear(String tk, Long vehiculoId, String tipo, String nombre, LocalDate emision, LocalDate vence)
            throws Exception {
        String json = """
                {"tipo":"%s","nombre":%s,"numero":"N-%d","fechaEmision":%s,"fechaVencimiento":"%s","observacion":"  ok  "}
                """.formatted(tipo, nombre == null ? "null" : "\"" + nombre + "\"", SECUENCIA.getAndIncrement(),
                emision == null ? "null" : "\"" + emision + "\"", vence);
        return mockMvc.perform(post("/api/vehiculos/" + vehiculoId + "/documentos").header("Authorization", "Bearer " + tk)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private long id(ResultActions r) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    void cadaDocumentoQuedaVencidoPorVencerOVigenteSegunSuFecha() throws Exception {
        Vehiculo v = camion();
        LocalDate hoy = LocalDate.now();
        crear(admin, v.getId(), "SOAT", null, hoy.minusYears(1), hoy.minusDays(3)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("VENCIDO"))
                .andExpect(jsonPath("$.diasParaVencer").value(-3))
                .andExpect(jsonPath("$.tipoEtiqueta").value("SOAT"))
                .andExpect(jsonPath("$.observacion").value("ok"))
                .andExpect(jsonPath("$.registradoPor").value("admindocs"));
        crear(admin, v.getId(), "MATRICULA", null, null, hoy.plusDays(20)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("POR_VENCER"));
        crear(admin, v.getId(), "REVISION_TECNICA", null, null, hoy.plusDays(200)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("VIGENTE"))
                .andExpect(jsonPath("$.tipoEtiqueta").value("Revisión técnica vehicular"));

        mockMvc.perform(get("/api/vehiculos/" + v.getId() + "/documentos").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].tipo").value("SOAT"))
                .andExpect(jsonPath("$[2].tipo").value("REVISION_TECNICA"));

        // Alertas de la flota: el vencido y el que vence en 20 dias, no el vigente.
        mockMvc.perform(get("/api/vehiculos-documentos/alertas").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.placa == '" + v.getPlaca() + "')].tipo", hasItem("SOAT")))
                .andExpect(jsonPath("$[?(@.placa == '" + v.getPlaca() + "')].tipo", hasItem("MATRICULA")))
                .andExpect(jsonPath("$[?(@.placa == '" + v.getPlaca() + "')].tipo", not(hasItem("REVISION_TECNICA"))));

        // Campana: el administrador ve los avisos de documentos.
        mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.clave == 'documentos-vencidos')].modulo", hasItem("vehiculos")))
                .andExpect(jsonPath("$.items[?(@.clave == 'documentos-por-vencer')].modulo", hasItem("vehiculos")));
    }

    @Test
    void unTipoSeRegistraUnaVezPorCamionYSeRenuevaEditandolo() throws Exception {
        Vehiculo v = camion();
        LocalDate hoy = LocalDate.now();
        long soat = id(crear(admin, v.getId(), "SOAT", null, null, hoy.plusDays(5)).andExpect(status().isCreated()));
        crear(admin, v.getId(), "SOAT", null, null, hoy.plusDays(300)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("Edítalo para renovarlo")));

        // Otro camion si puede tener su propio SOAT.
        crear(admin, camion().getId(), "SOAT", null, null, hoy.plusDays(300)).andExpect(status().isCreated());

        // "Otro documento" exige nombre y se puede repetir.
        crear(admin, v.getId(), "OTRO", null, null, hoy.plusDays(90)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("nombre")));
        crear(admin, v.getId(), "OTRO", "Permiso de carga peligrosa", null, hoy.plusDays(90)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipoEtiqueta").value("Permiso de carga peligrosa"));
        crear(admin, v.getId(), "OTRO", "Certificado de fumigación", null, hoy.plusDays(90)).andExpect(status().isCreated());

        // Renovar: se editan las fechas del mismo SOAT.
        mockMvc.perform(put("/api/vehiculos/" + v.getId() + "/documentos/" + soat).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"SOAT\",\"numero\":\"SOAT-2027\",\"fechaEmision\":\"%s\",\"fechaVencimiento\":\"%s\"}"
                                .formatted(hoy, hoy.plusYears(1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("VIGENTE"))
                .andExpect(jsonPath("$.numero").value("SOAT-2027"))
                .andExpect(jsonPath("$.actualizadoPor").value("admindocs"));
    }

    @Test
    void lasFechasYElTipoSeValidan() throws Exception {
        Vehiculo v = camion();
        LocalDate hoy = LocalDate.now();
        crear(admin, v.getId(), "SOAT", null, hoy.plusDays(1), hoy.plusDays(300)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("emisión no puede ser futura")));
        crear(admin, v.getId(), "SOAT", null, hoy.minusDays(1), hoy.minusDays(1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("posterior a la emisión")));
        crear(admin, v.getId(), "LICENCIA_DE_PESCA", null, null, hoy.plusDays(30)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Tipo de documento inválido")));
        mockMvc.perform(post("/api/vehiculos/" + v.getId() + "/documentos").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tipo\":\"SOAT\"}"))
                .andExpect(status().isBadRequest());
        crear(admin, 999999L, "SOAT", null, null, hoy.plusDays(30)).andExpect(status().isNotFound());
    }

    @Test
    void elArchivoAdjuntoDebeSerUnPdfOUnaImagenDeVerdad() throws Exception {
        Vehiculo v = camion();
        long doc = id(crear(admin, v.getId(), "MATRICULA", null, null, LocalDate.now().plusDays(100)));
        String url = "/api/vehiculos/" + v.getId() + "/documentos/" + doc + "/archivo";

        // Sin archivo todavia.
        mockMvc.perform(get(url).header("Authorization", "Bearer " + admin)).andExpect(status().isNotFound());

        // Un texto con extension .pdf no pasa.
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "falso.pdf", "application/pdf",
                        "no soy un pdf".getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "virus.exe", "application/octet-stream", PDF))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isBadRequest());

        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "matricula.pdf", "application/pdf", PDF))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tieneArchivo").value(true))
                .andExpect(jsonPath("$.archivoNombre").value("matricula.pdf"))
                .andExpect(jsonPath("$.archivoTamano").value(PDF.length));

        mockMvc.perform(get(url).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", containsString("matricula.pdf")))
                .andExpect(content().bytes(PDF));

        // Reemplazar el archivo (renovacion) deja uno solo.
        byte[] png = new byte[] { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0 };
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "foto.png", "image/png", png))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archivoTipo").value("image/png"));
        assertThat(archivoRepository.findByDocumento_Id(doc)).isPresent();
        assertThat(archivoRepository.findByDocumento_Id(doc).get().getContenido()).isEqualTo(png);
    }

    @Test
    void permisosPorRol() throws Exception {
        Vehiculo v = camion();
        LocalDate vence = LocalDate.now().plusDays(100);
        String supervisor = token("superdocs", Rol.SUPERVISOR);
        String mantenimiento = token("mantdocs", Rol.MANTENIMIENTO);
        String coordinador = token("coorddocs", Rol.COORDINADOR);
        String conductor = token("conddocs", Rol.CONDUCTOR);
        String cliente = token("clidocs", Rol.CLIENTE);

        crear(mantenimiento, v.getId(), "SOAT", null, null, vence).andExpect(status().isCreated());
        crear(coordinador, v.getId(), "MATRICULA", null, null, vence).andExpect(status().isCreated());
        crear(supervisor, v.getId(), "REVISION_TECNICA", null, null, vence).andExpect(status().isForbidden());
        crear(conductor, v.getId(), "REVISION_TECNICA", null, null, vence).andExpect(status().isForbidden());

        mockMvc.perform(get("/api/vehiculos/" + v.getId() + "/documentos").header("Authorization", "Bearer " + supervisor))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));
        mockMvc.perform(get("/api/vehiculos/" + v.getId() + "/documentos").header("Authorization", "Bearer " + conductor))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/vehiculos-documentos/alertas").header("Authorization", "Bearer " + cliente))
                .andExpect(status().isForbidden());

        // El cliente no recibe avisos de documentos de camiones en la campana.
        mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + cliente))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.clave == 'documentos-vencidos')]", hasSize(0)));
    }

    @Test
    void alEliminarElCamionSeVanSusDocumentosYArchivos() throws Exception {
        Vehiculo v = camion();
        long doc = id(crear(admin, v.getId(), "SOAT", null, null, LocalDate.now().plusDays(10)));
        mockMvc.perform(multipart("/api/vehiculos/" + v.getId() + "/documentos/" + doc + "/archivo")
                        .file(new MockMultipartFile("archivo", "soat.pdf", "application/pdf", PDF))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/vehiculos/" + v.getId()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        assertThat(documentoRepository.findById(doc)).isEmpty();
        assertThat(archivoRepository.findByDocumento_Id(doc)).isEmpty();
    }

    @Test
    void eliminarUnDocumentoBorraTambienSuArchivo() throws Exception {
        Vehiculo v = camion();
        long doc = id(crear(admin, v.getId(), "POLIZA_SEGURO", null, null, LocalDate.now().plusDays(10)));
        mockMvc.perform(multipart("/api/vehiculos/" + v.getId() + "/documentos/" + doc + "/archivo")
                        .file(new MockMultipartFile("archivo", "poliza.pdf", "application/pdf", PDF))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
        // Un documento de otro camion no se toca por la URL de este.
        mockMvc.perform(delete("/api/vehiculos/" + camion().getId() + "/documentos/" + doc)
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/vehiculos/" + v.getId() + "/documentos/" + doc).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        assertThat(documentoRepository.findById(doc)).isEmpty();
        assertThat(archivoRepository.findByDocumento_Id(doc)).isEmpty();
        JsonNode lista = objectMapper.readTree(mockMvc.perform(get("/api/vehiculos/" + v.getId() + "/documentos")
                .header("Authorization", "Bearer " + admin)).andReturn().getResponse().getContentAsString());
        assertThat(lista).isEmpty();
    }
}
