package com.trailersys.backend.conductor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

@SpringBootTest
@AutoConfigureMockMvc
class ConductorControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    private String tokenAdmin;

    @BeforeEach
    void prepararUsuarioYToken() throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase("admintest").isEmpty()) {
            usuarioRepository.save(new Usuario(
                    "admintest", passwordEncoder.encode("clave1234"), "Admin Test", null, Rol.ADMINISTRADOR));
        }

        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admintest\",\"password\":\"clave1234\"}"))
                .andReturn().getResponse().getContentAsString();

        tokenAdmin = objectMapper.readTree(body).get("token").asText();
    }

    private Long crearVehiculoDePrueba(String placa) throws Exception {
        placa = com.trailersys.backend.CodigosPrueba.placa(placa);
        String vehiculo = """
                {"placa":"%s","marca":"M","modelo":"M","tipo":"Camión","anio":2020,"color":"Rojo",
                 "estado":"Disponible","kilometraje":0,"capacidad":10000}
                """.formatted(placa);

        String creado = mockMvc.perform(post("/api/vehiculos")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(vehiculo))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return objectMapper.readTree(creado).get("id").asLong();
    }

    @Test
    void listarSinTokenDevuelveNoAutorizado() throws Exception {
        mockMvc.perform(get("/api/conductores"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void filtrarPorEstadoConLaEtiquetaQueUsaElFrontendFunciona() throws Exception {
        String conductor = """
                {"nombres":"Conductor Filtro","identificacion":"9820000001","telefono":"0999999999",
                 "licenciaNumero":"LIC-FILTRO","licenciaCategoria":"Tipo E",
                 "licenciaVencimiento":"2030-01-01","estado":"En Ruta"}
                """;
        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated());

        // "En Ruta" es la etiqueta que manda el frontend (con espacio, a
        // proposito): antes de este fix, el binder por defecto de Spring
        // solo aceptaba el nombre interno del enum ("EN_RUTA") y esta
        // llamada devolvia 400.
        String listado = mockMvc.perform(get("/api/conductores")
                        .param("estado", "En Ruta")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(listado)).isNotEmpty();
    }

    @Test
    void crearConVehiculoAsignadoDevuelvePlacaEnLaRespuesta() throws Exception {
        Long vehiculoId = crearVehiculoDePrueba("CND-0001");

        String conductor = """
                {
                  "nombres": "Conductor Prueba",
                  "identificacion": "9820000002",
                  "telefono": "0999999999",
                  "correo": "conductor@trailersys.test",
                  "licenciaNumero": "LIC-999",
                  "licenciaCategoria": "Tipo E",
                  "licenciaVencimiento": "2030-01-01",
                  "estado": "Disponible",
                  "vehiculoId": %d,
                  "observaciones": ""
                }
                """.formatted(vehiculoId);

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehiculoId").value(vehiculoId))
                .andExpect(jsonPath("$.vehiculoPlaca").value("CND-0001"))
                .andExpect(jsonPath("$.licenciaVencida").value(false));
    }

    private Long crearConductorConVehiculo(String sufijo, Long vehiculoId) throws Exception {
        String conductor = """
                {"nombres":"Conductor %s","identificacion":"%s","telefono":"0999999999",
                 "licenciaNumero":"LIC-%s","licenciaCategoria":"Tipo E",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible"%s}
                """.formatted(sufijo, com.trailersys.backend.CodigosPrueba.cedula("CI-" + sufijo), sufijo, vehiculoId == null ? "" : ",\"vehiculoId\":" + vehiculoId);
        String creado = mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(creado).get("id").asLong();
    }

    @Test
    void dosConductoresNoPuedenTenerElMismoVehiculoAsignado() throws Exception {
        Long vehiculoId = crearVehiculoDePrueba("CND-DUP-01");
        crearConductorConVehiculo("DupA", vehiculoId);

        String conductorB = """
                {"nombres":"Conductor DupB","identificacion":"9820000003","telefono":"0999999999",
                 "licenciaNumero":"LIC-DupB","licenciaCategoria":"Tipo E",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible","vehiculoId":%d}
                """.formatted(vehiculoId);
        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductorB))
                .andExpect(status().isConflict());
    }

    @Test
    void editarUnConductorSinCambiarSuVehiculoNoSeRechazaASiMismo() throws Exception {
        Long vehiculoId = crearVehiculoDePrueba("CND-EDIT-01");
        Long conductorId = crearConductorConVehiculo("EditPropio", vehiculoId);

        String edicion = """
                {"nombres":"Conductor Editado","identificacion":"9820000004","telefono":"0999999999",
                 "licenciaNumero":"LIC-EditPropio","licenciaCategoria":"Tipo E",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible","vehiculoId":%d}
                """.formatted(vehiculoId);
        mockMvc.perform(put("/api/conductores/" + conductorId)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(edicion))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombres").value("Conductor Editado"))
                .andExpect(jsonPath("$.vehiculoId").value(vehiculoId));
    }

    @Test
    void editarUnConductorParaApuntarAUnVehiculoYaAsignadoAOtroDaConflicto() throws Exception {
        Long vehiculoLibre = crearVehiculoDePrueba("CND-LIBRE-01");
        Long vehiculoOcupado = crearVehiculoDePrueba("CND-OCUPADO-01");
        crearConductorConVehiculo("Ocupado", vehiculoOcupado);
        Long conductorLibreId = crearConductorConVehiculo("Libre", vehiculoLibre);

        String edicion = """
                {"nombres":"Conductor Libre","identificacion":"9820000005","telefono":"0999999999",
                 "licenciaNumero":"LIC-Libre","licenciaCategoria":"Tipo E",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible","vehiculoId":%d}
                """.formatted(vehiculoOcupado);
        mockMvc.perform(put("/api/conductores/" + conductorLibreId)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(edicion))
                .andExpect(status().isConflict());
    }

    /**
     * A diferencia del test anterior (que lee vehiculoPlaca de la respuesta
     * de creacion, donde la entidad se resuelve directo sin proxy), este
     * ejercita el listado: repository.findAll() + mapeo a DTO fuera de la
     * transaccion de lectura, que es donde vehiculo.getPlaca() fallaria si
     * la relacion fuera LAZY (ver comentario en Conductor.vehiculo).
     */
    @Test
    void listadoIncluyeVehiculoPlacaDelConductorAsignado() throws Exception {
        Long vehiculoId = crearVehiculoDePrueba("CND-LIST");

        String conductor = """
                {"nombres":"Conductor Listado","identificacion":"9820000006","telefono":"0999999999",
                 "licenciaNumero":"LIC-500","licenciaCategoria":"Tipo E",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible","vehiculoId":%d}
                """.formatted(vehiculoId);

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated());

        String listado = mockMvc.perform(get("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String placaEncontrada = null;
        for (JsonNode nodo : objectMapper.readTree(listado)) {
            if ("9820000006".equals(nodo.get("identificacion").asText())) {
                placaEncontrada = nodo.get("vehiculoPlaca").asText();
                break;
            }
        }
        assertThat(placaEncontrada).isEqualTo(com.trailersys.backend.CodigosPrueba.placa("CND-LIST"));
    }

    @Test
    void crearConVehiculoInexistenteDevuelveNoEncontrado() throws Exception {
        String conductor = """
                {
                  "nombres": "Conductor Prueba 2",
                  "identificacion": "9820000007",
                  "telefono": "0999999999",
                  "licenciaNumero": "LIC-998",
                  "licenciaCategoria": "Tipo E",
                  "licenciaVencimiento": "2030-01-01",
                  "estado": "Disponible",
                  "vehiculoId": 999999
                }
                """;

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isNotFound());
    }

    @Test
    void crearConCorreoInvalidoDevuelve400() throws Exception {
        String conductor = """
                {
                  "nombres": "Conductor Prueba 3",
                  "identificacion": "9820000008",
                  "telefono": "0999999999",
                  "correo": "correo-invalido",
                  "licenciaNumero": "LIC-997",
                  "licenciaCategoria": "Tipo E",
                  "licenciaVencimiento": "2030-01-01",
                  "estado": "Disponible"
                }
                """;

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isBadRequest());
    }

    @Test
    void crearConIdentificacionDuplicadaDevuelveConflicto() throws Exception {
        String conductor = """
                {"nombres":"Uno","identificacion":"9820000009","telefono":"0999999999",
                 "licenciaNumero":"LIC-1","licenciaCategoria":"Tipo B",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible"}
                """;

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isConflict());
    }

    @Test
    void licenciaVencidaSeMarcaComoTrueEnLaRespuesta() throws Exception {
        String conductor = """
                {"nombres":"Con Licencia Vencida","identificacion":"9820000010","telefono":"0999999999",
                 "licenciaNumero":"LIC-2","licenciaCategoria":"Tipo B",
                 "licenciaVencimiento":"2020-01-01","estado":"Disponible"}
                """;

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.licenciaVencida").value(true));
    }

    @Test
    void rolSinAccesoAModuloDevuelveProhibido() throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase("mantenimientotest").isEmpty()) {
            usuarioRepository.save(new Usuario(
                    "mantenimientotest", passwordEncoder.encode("clave1234"), "Mantenimiento Test", null, Rol.MANTENIMIENTO));
        }

        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"mantenimientotest\",\"password\":\"clave1234\"}"))
                .andReturn().getResponse().getContentAsString();
        String tokenMantenimiento = objectMapper.readTree(body).get("token").asText();

        mockMvc.perform(get("/api/conductores")
                        .header("Authorization", "Bearer " + tokenMantenimiento))
                .andExpect(status().isForbidden());
    }

    @Test
    void listadoIncluyeConductoresCreados() throws Exception {
        String conductor = """
                {"nombres":"Listado Test","identificacion":"9820000011","telefono":"0999999999",
                 "licenciaNumero":"LIC-3","licenciaCategoria":"Tipo B",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible"}
                """;

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated());

        String listado = mockMvc.perform(get("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        boolean encontrado = false;
        for (JsonNode nodo : objectMapper.readTree(listado)) {
            if ("9820000011".equals(nodo.get("identificacion").asText())) {
                encontrado = true;
                break;
            }
        }
        assertThat(encontrado).isTrue();
    }

    /**
     * fechaNacimiento es opcional y se guarda tal cual; edad se calcula al
     * leer (Period.between contra la fecha actual), nunca se persiste como
     * numero aparte para que no quede desactualizada.
     */
    @Test
    void fechaNacimientoViajaBienYLaEdadSeCalculaAlLeer() throws Exception {
        java.time.LocalDate hoy = java.time.LocalDate.now();
        java.time.LocalDate nacimiento = hoy.minusYears(30).minusDays(1);
        String conductor = """
                {"nombres":"Con Fecha Nacimiento","identificacion":"9820000012","telefono":"0999999999",
                 "licenciaNumero":"LIC-EDAD","licenciaCategoria":"Tipo B",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible","fechaNacimiento":"%s"}
                """.formatted(nacimiento);

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fechaNacimiento").value(nacimiento.toString()))
                .andExpect(jsonPath("$.edad").value(30));
    }

    @Test
    void sinFechaNacimientoLaEdadEsNula() throws Exception {
        String conductor = """
                {"nombres":"Sin Fecha Nacimiento","identificacion":"9820000013","telefono":"0999999999",
                 "licenciaNumero":"LIC-SINEDAD","licenciaCategoria":"Tipo B",
                 "licenciaVencimiento":"2030-01-01","estado":"Disponible"}
                """;

        mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fechaNacimiento").doesNotExist())
                .andExpect(jsonPath("$.edad").doesNotExist());
    }
}
