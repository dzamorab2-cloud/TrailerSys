package com.trailersys.backend.usuario;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;
import com.trailersys.backend.common.ConflictException;

/**
 * "Cliente asociado"/"Conductor asociado" vinculan la cuenta de acceso
 * (Usuario) con el registro operativo (Cliente/Conductor) que ya existe en
 * su propio modulo. Sin la validacion que cubren estas pruebas, nada
 * impedia que dos cuentas distintas quedaran vinculadas a la misma persona.
 */
@SpringBootTest
@AutoConfigureMockMvc
class UsuarioControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UsuarioService usuarioService;

    private String tokenAdmin;

    @BeforeEach
    void prepararUsuarioYToken() throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase("admintestusuario").isEmpty()) {
            usuarioRepository.save(new Usuario(
                    "admintestusuario", passwordEncoder.encode("clave1234"), "Admin Test", null, Rol.ADMINISTRADOR));
        }
        tokenAdmin = login("admintestusuario", "clave1234");
    }

    private String login(String username, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    private Long crearCliente(String identificacion) throws Exception {
        identificacion = com.trailersys.backend.CodigosPrueba.cedula(identificacion);
        String cliente = """
                {"nombre":"Cliente %s","identificacion":"%s","estado":"Activo",
                 "telefono":"0999999999","direccion":"Direccion de prueba"}
                """.formatted(identificacion, identificacion);
        String creado = mockMvc.perform(post("/api/clientes")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cliente))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(creado).get("id").asLong();
    }

    private Long crearConductor(String identificacion) throws Exception {
        identificacion = com.trailersys.backend.CodigosPrueba.cedula(identificacion);
        String conductor = """
                {"nombres":"Conductor %s","identificacion":"%s","telefono":"0999999999",
                 "licenciaNumero":"LIC-%s","licenciaCategoria":"Tipo E",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible"}
                """.formatted(identificacion, identificacion, identificacion);
        String creado = mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(creado).get("id").asLong();
    }

    private String usuarioClientePayload(String username, Long clienteId) {
        return """
                {"username":"%s","password":"clave1234","nombre":"Usuario %s","rol":"CLIENTE","activo":true,"clienteId":%d}
                """.formatted(username, username, clienteId);
    }

    private String usuarioConductorPayload(String username, Long conductorId) {
        return """
                {"username":"%s","password":"clave1234","nombre":"Usuario %s","rol":"CONDUCTOR","activo":true,"conductorId":%d}
                """.formatted(username, username, conductorId);
    }

    @Test
    void dosUsuariosNoPuedenQuedarVinculadosAlMismoCliente() throws Exception {
        Long clienteId = crearCliente("CI-USR-CLI-DUP");

        mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usuarioClientePayload("usrclidupa", clienteId)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usuarioClientePayload("usrclidupb", clienteId)))
                .andExpect(status().isConflict());
    }

    @Test
    void dosUsuariosNoPuedenQuedarVinculadosAlMismoConductor() throws Exception {
        Long conductorId = crearConductor("CI-USR-CON-DUP");

        mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usuarioConductorPayload("usrcondupa", conductorId)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usuarioConductorPayload("usrcondupb", conductorId)))
                .andExpect(status().isConflict());
    }

    @Test
    void editarUnUsuarioSinCambiarSuClienteNoSeRechazaASiMismo() throws Exception {
        Long clienteId = crearCliente("CI-USR-CLI-EDIT");
        String creado = mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usuarioClientePayload("usrcliedit", clienteId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long usuarioId = objectMapper.readTree(creado).get("id").asLong();

        mockMvc.perform(put("/api/usuarios/" + usuarioId)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"usrcliedit","nombre":"Usuario Editado","rol":"CLIENTE",
                                 "activo":true,"clienteId":%d}
                                """.formatted(clienteId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Usuario Editado"))
                .andExpect(jsonPath("$.clienteId").value(clienteId));
    }

    @Test
    void editarUnUsuarioParaApuntarAUnConductorYaVinculadoAOtroDaConflicto() throws Exception {
        Long conductorLibre = crearConductor("CI-USR-CON-LIBRE");
        Long conductorOcupado = crearConductor("CI-USR-CON-OCUPADO");

        mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usuarioConductorPayload("usrconocupado", conductorOcupado)))
                .andExpect(status().isCreated());

        String creado = mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usuarioConductorPayload("usrconlibre", conductorLibre)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long usuarioId = objectMapper.readTree(creado).get("id").asLong();

        // Intenta reasignar "usrconlibre" al conductor que ya tiene dueño.
        mockMvc.perform(put("/api/usuarios/" + usuarioId)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"usrconlibre","nombre":"Usuario Conductor Libre","rol":"CONDUCTOR",
                                 "activo":true,"conductorId":%d}
                                """.formatted(conductorOcupado)))
                .andExpect(status().isConflict());
    }

    @Test
    void noSePuedeEliminarLaPropiaCuenta() throws Exception {
        Usuario propio = usuarioRepository.findByUsernameIgnoreCase("admintestusuario").orElseThrow();

        mockMvc.perform(delete("/api/usuarios/" + propio.getId())
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("No puedes eliminar tu propia cuenta."));
    }

    /**
     * Por la API este caso ya no se puede dar: quien llama tiene que ser un
     * administrador ACTIVO (el filtro JWT rechaza a los inactivos) y no puede
     * eliminarse a si mismo, asi que el objetivo nunca es "el ultimo". La
     * regla se sigue verificando en el servicio, por si otro camino la usa.
     */
    @Test
    void noSePuedeEliminarAlUltimoAdministradorActivo() throws Exception {
        Long unicoAdminId = crearAdministrador("unicoadmineliminar");
        List<Long> desactivados = desactivarTodosLosAdministradoresMenos(unicoAdminId);
        try {
            assertThatThrownBy(() -> usuarioService.eliminar(unicoAdminId, "otro-usuario"))
                    .isInstanceOf(ConflictException.class)
                    .hasMessage("Debe existir al menos un administrador activo.");
        } finally {
            reactivar(desactivados);
        }
    }

    // El unico administrador activo es quien llama (admintestusuario): un
    // administrador inactivo ya no puede usar la API (su token se rechaza).
    @Test
    void noSePuedeDesactivarAlUltimoAdministradorActivo() throws Exception {
        Long unicoAdminId = usuarioRepository.findByUsernameIgnoreCase("admintestusuario").orElseThrow().getId();
        List<Long> desactivados = desactivarTodosLosAdministradoresMenos(unicoAdminId);
        try {
            mockMvc.perform(put("/api/usuarios/" + unicoAdminId)
                            .header("Authorization", "Bearer " + tokenAdmin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"username":"admintestusuario","nombre":"Admin Test",
                                     "rol":"ADMINISTRADOR","activo":false}
                                    """))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Debe existir al menos un administrador activo."));
        } finally {
            reactivar(desactivados);
        }
    }

    @Test
    void noSePuedeCambiarleElRolAlUltimoAdministradorActivo() throws Exception {
        Long unicoAdminId = usuarioRepository.findByUsernameIgnoreCase("admintestusuario").orElseThrow().getId();
        List<Long> desactivados = desactivarTodosLosAdministradoresMenos(unicoAdminId);
        try {
            mockMvc.perform(put("/api/usuarios/" + unicoAdminId)
                            .header("Authorization", "Bearer " + tokenAdmin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"username":"admintestusuario","nombre":"Admin Test",
                                     "rol":"COORDINADOR","activo":true}
                                    """))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Debe existir al menos un administrador activo."));
        } finally {
            reactivar(desactivados);
        }
    }

    @Test
    void siHayOtroAdministradorActivoSiSePuedeEliminarUno() throws Exception {
        Long otroAdminId = crearAdministrador("otroadmineliminable");

        // admintestusuario (u otro admin de otra clase de prueba) sigue
        // activo, asi que este no es "el ultimo" y la eliminacion procede.
        mockMvc.perform(delete("/api/usuarios/" + otroAdminId)
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isNoContent());
    }

    private Long crearAdministrador(String username) throws Exception {
        String payload = """
                {"username":"%s","password":"clave1234","nombre":"Admin %s","rol":"ADMINISTRADOR","activo":true}
                """.formatted(username, username);
        String creado = mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(creado).get("id").asLong();
    }

    // El contexto de pruebas (H2 en memoria) puede compartirse entre esta
    // clase y otras que ya crearon su propio usuario ADMINISTRADOR activo
    // (ver @BeforeEach de este archivo y de otros, incluido admintestusuario
    // mismo - la sesion con la que este archivo hace todas sus llamadas).
    // Para probar la regla "no puede quedar sin administradores activos"
    // hace falta primero dejar exactamente uno: se desactiva el resto
    // directo por repositorio (no por la API, para no toparse con esta
    // misma regla al hacerlo) y se devuelven los ids afectados para
    // restaurarlos despues con reactivar() - si no, admintestusuario (o el
    // admin de otra clase) queda inactivo y el @BeforeEach de la siguiente
    // prueba (que hace login de nuevo) falla, porque un usuario inactivo no
    // puede autenticarse (ver AuthController.login()). Ojo: el filtro JWT SI
    // revisa "activo" en cada peticion, asi que quien hace la llamada debe
    // ser el administrador que queda activo.
    private List<Long> desactivarTodosLosAdministradoresMenos(Long idQueQueda) {
        List<Usuario> afectados = usuarioRepository.findAll().stream()
                .filter(u -> u.getRol() == Rol.ADMINISTRADOR && u.isActivo() && !u.getId().equals(idQueQueda))
                .toList();
        afectados.forEach(u -> {
            u.setActivo(false);
            usuarioRepository.save(u);
        });
        return afectados.stream().map(Usuario::getId).toList();
    }

    private void reactivar(List<Long> ids) {
        ids.forEach(id -> usuarioRepository.findById(id).ifPresent(u -> {
            u.setActivo(true);
            usuarioRepository.save(u);
        }));
    }
}
