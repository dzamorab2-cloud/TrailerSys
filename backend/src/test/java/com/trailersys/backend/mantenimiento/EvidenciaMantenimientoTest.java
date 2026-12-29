package com.trailersys.backend.mantenimiento;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

/**
 * Evidencias de mantenimiento: el archivo tiene que ser de verdad lo que
 * dice ser (mismos primeros bytes que un PDF/JPG/PNG/WEBP), igual que en
 * documentos y combustible.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EvidenciaMantenimientoTest {

    private static final byte[] PDF = "%PDF-1.4\n%prueba\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0 };

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;

    private static final java.util.concurrent.atomic.AtomicInteger CONTADOR = new java.util.concurrent.atomic.AtomicInteger();

    private String token;
    private String url;

    @BeforeEach
    void preparar() throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase("adminevidencias").isEmpty()) {
            usuarioRepository.save(new Usuario("adminevidencias", passwordEncoder.encode("clave1234"),
                    "Admin Evidencias", null, Rol.ADMINISTRADOR));
        }
        String login = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"adminevidencias\",\"password\":\"clave1234\"}"))
                .andReturn().getResponse().getContentAsString();
        token = "Bearer " + objectMapper.readTree(login).get("token").asText();

        String placa = com.trailersys.backend.CodigosPrueba.placa("EVI-MNT-0" + CONTADOR.incrementAndGet());
        String vehiculo = mockMvc.perform(post("/api/vehiculos").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"placa":"%s","marca":"M","modelo":"M","tipo":"Camión","anio":2020,"color":"Rojo",
                                 "estado":"Disponible","kilometraje":0,"capacidad":10000}
                                """.formatted(placa)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long vehiculoId = objectMapper.readTree(vehiculo).get("id").asLong();

        String mantenimiento = mockMvc.perform(post("/api/mantenimientos").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"vehiculoId":%d,"tipo":"Preventivo","fecha":"%s","kilometraje":1000,
                                 "costo":50,"descripcion":"Cambio de aceite"}
                                """.formatted(vehiculoId, LocalDate.now().minusDays(1))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        url = "/api/mantenimientos/" + objectMapper.readTree(mantenimiento).get("id").asLong() + "/evidencias";
    }

    @Test
    void unArchivoQueNoEsPdfAunqueDigaSerloSeRechaza() throws Exception {
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "factura.pdf", "application/pdf",
                        "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8)))
                        .param("categoria", "FACTURA").header("Authorization", token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unPngDeclaradoComoJpgSeRechaza() throws Exception {
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "foto.jpg", "image/jpeg", PNG))
                        .param("categoria", "FOTO_ANTES").header("Authorization", token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unPdfYUnPngRealesSeGuardanYElNombreNoRompeLaCabecera() throws Exception {
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "factura\"x.pdf", "application/pdf", PDF))
                        .param("categoria", "FACTURA").header("Authorization", token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value("factura_x.pdf"));
        String creado = mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "antes.png", "image/png", PNG))
                        .param("categoria", "FOTO_ANTES").header("Authorization", token))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(creado).get("id").asLong();

        mockMvc.perform(get(url + "/" + id + "/archivo").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"));
    }
}
