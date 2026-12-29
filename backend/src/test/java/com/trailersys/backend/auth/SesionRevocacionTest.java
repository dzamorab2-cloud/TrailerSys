package com.trailersys.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * Cierre de sesiones: un JWT deja de servir en cuanto la cuenta se desactiva,
 * cambia de contraseña o rol, o un Administrador cierra sus sesiones; sin
 * esperar a que el token venza.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SesionRevocacionTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;

    private String crear(String prefijo, Rol rol) {
        String username = prefijo + UUID.randomUUID().toString().substring(0, 8);
        usuarioRepository.save(new Usuario(username, passwordEncoder.encode("clave12345"), "Prueba " + prefijo, null, rol));
        return username;
    }

    private String login(String username, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private int estadoMe(String token) throws Exception {
        return mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus();
    }

    private Long id(String username) {
        return usuarioRepository.findByUsernameIgnoreCase(username).orElseThrow().getId();
    }

    private void actualizar(String tokenAdmin, String username, String rol, boolean activo, String password) throws Exception {
        mockMvc.perform(put("/api/usuarios/" + id(username))
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","nombre":"Prueba","rol":"%s","activo":%s,"password":%s}
                                """.formatted(username, rol, activo, password == null ? "null" : "\"" + password + "\"")))
                .andExpect(status().isOk());
    }

    @Test
    void desactivarUnaCuentaCierraSuSesionAbierta() throws Exception {
        String admin = crear("adm", Rol.ADMINISTRADOR);
        String coord = crear("coo", Rol.COORDINADOR);
        String tokenAdmin = login(admin, "clave12345");
        String tokenCoord = login(coord, "clave12345");
        assertThat(estadoMe(tokenCoord)).isEqualTo(200);

        actualizar(tokenAdmin, coord, "COORDINADOR", false, null);

        assertThat(estadoMe(tokenCoord)).isEqualTo(401);
    }

    @Test
    void cambiarLaContrasenaOElRolDesdeAdministracionCierraLaSesion() throws Exception {
        String admin = crear("adm", Rol.ADMINISTRADOR);
        String coord = crear("coo", Rol.COORDINADOR);
        String tokenAdmin = login(admin, "clave12345");

        String token1 = login(coord, "clave12345");
        actualizar(tokenAdmin, coord, "COORDINADOR", true, "claveNueva777");
        assertThat(estadoMe(token1)).isEqualTo(401);

        String token2 = login(coord, "claveNueva777");
        actualizar(tokenAdmin, coord, "SUPERVISOR", true, null);
        assertThat(estadoMe(token2)).isEqualTo(401);

        // Con la cuenta ya cambiada, iniciar sesion de nuevo funciona.
        assertThat(estadoMe(login(coord, "claveNueva777"))).isEqualTo(200);
    }

    @Test
    void editarSoloElNombreNoCierraLaSesion() throws Exception {
        String admin = crear("adm", Rol.ADMINISTRADOR);
        String coord = crear("coo", Rol.COORDINADOR);
        String tokenAdmin = login(admin, "clave12345");
        String tokenCoord = login(coord, "clave12345");

        actualizar(tokenAdmin, coord, "COORDINADOR", true, null);

        assertThat(estadoMe(tokenCoord)).isEqualTo(200);
    }

    @Test
    void cerrarSesionesDeUnUsuarioLoSacaDeTodosSusDispositivos() throws Exception {
        String admin = crear("adm", Rol.ADMINISTRADOR);
        String coord = crear("coo", Rol.COORDINADOR);
        String tokenAdmin = login(admin, "clave12345");
        String celular = login(coord, "clave12345");
        String computadora = login(coord, "clave12345");

        mockMvc.perform(post("/api/usuarios/" + id(coord) + "/cerrar-sesiones")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(coord));

        assertThat(estadoMe(celular)).isEqualTo(401);
        assertThat(estadoMe(computadora)).isEqualTo(401);
        assertThat(estadoMe(tokenAdmin)).isEqualTo(200);
        assertThat(estadoMe(login(coord, "clave12345"))).isEqualTo(200);
    }

    @Test
    void cerrarTodasLasSesionesSacaATodosMenosAQuienLoPulsa() throws Exception {
        String admin = crear("adm", Rol.ADMINISTRADOR);
        String coord = crear("coo", Rol.COORDINADOR);
        String sup = crear("sup", Rol.SUPERVISOR);
        String tokenAdmin = login(admin, "clave12345");
        String tokenCoord = login(coord, "clave12345");
        String tokenSup = login(sup, "clave12345");

        String body = mockMvc.perform(post("/api/usuarios/cerrar-sesiones")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(body).get("cerradas").asInt()).isGreaterThanOrEqualTo(2);
        assertThat(estadoMe(tokenCoord)).isEqualTo(401);
        assertThat(estadoMe(tokenSup)).isEqualTo(401);
        assertThat(estadoMe(tokenAdmin)).isEqualTo(200);
    }

    @Test
    void soloElAdministradorPuedeCerrarSesiones() throws Exception {
        String coord = crear("coo", Rol.COORDINADOR);
        String otro = crear("sup", Rol.SUPERVISOR);
        String tokenCoord = login(coord, "clave12345");

        mockMvc.perform(post("/api/usuarios/cerrar-sesiones").header("Authorization", "Bearer " + tokenCoord))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/usuarios/" + id(otro) + "/cerrar-sesiones").header("Authorization", "Bearer " + tokenCoord))
                .andExpect(status().isForbidden());
    }

    @Test
    void cambiarLaPropiaContrasenaCierraLasDemasSesionesYDevuelveUnTokenNuevo() throws Exception {
        String sup = crear("sup", Rol.SUPERVISOR);
        String otroDispositivo = login(sup, "clave12345");
        String esteDispositivo = login(sup, "clave12345");

        String body = mockMvc.perform(put("/api/auth/me/password")
                        .header("Authorization", "Bearer " + esteDispositivo)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"passwordActual\":\"clave12345\",\"passwordNueva\":\"claveNueva999\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String tokenNuevo = objectMapper.readTree(body).get("token").asText();

        assertThat(estadoMe(otroDispositivo)).isEqualTo(401);
        assertThat(estadoMe(esteDispositivo)).isEqualTo(401);
        assertThat(estadoMe(tokenNuevo)).isEqualTo(200);
    }

    @Test
    void unTokenDeFormatoAnteriorSinIdDeCuentaSeRechaza() throws Exception {
        String admin = crear("adm", Rol.ADMINISTRADOR);
        // Token firmado con la clave correcta pero sin "uid" ni "sv", como
        // los que se emitian antes de este cambio.
        String viejo = Jwts.builder()
                .subject(admin)
                .claim("rol", "ADMINISTRADOR")
                .issuedAt(new Date())
                .expiration(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
                .signWith(Keys.hmacShaKeyFor("clave-secreta-de-pruebas-1234567890-abcdefgh".getBytes(StandardCharsets.UTF_8)))
                .compact();

        assertThat(estadoMe(viejo)).isEqualTo(401);
    }

    @Test
    void eliminarUnaCuentaInvalidaSuToken() throws Exception {
        String admin = crear("adm", Rol.ADMINISTRADOR);
        String coord = crear("coo", Rol.COORDINADOR);
        String tokenAdmin = login(admin, "clave12345");
        String tokenCoord = login(coord, "clave12345");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/usuarios/" + id(coord)).header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isNoContent());

        assertThat(estadoMe(tokenCoord)).isEqualTo(401);
    }
}
