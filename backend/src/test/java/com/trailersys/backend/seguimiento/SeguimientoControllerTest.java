package com.trailersys.backend.seguimiento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
class SeguimientoControllerTest {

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

    private Long crearVehiculo(String placa, String estado) throws Exception {
        placa = com.trailersys.backend.CodigosPrueba.placa(placa);
        String vehiculo = """
                {"placa":"%s","marca":"M","modelo":"M","tipo":"Camión","anio":2020,"color":"Rojo",
                 "estado":"%s","kilometraje":0,"capacidad":10000}
                """.formatted(placa, estado);
        String creado = mockMvc.perform(post("/api/vehiculos")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(vehiculo))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(creado).get("id").asLong();
    }

    private Long crearConductor(String identificacion, String licenciaVencimiento) throws Exception {
        identificacion = com.trailersys.backend.CodigosPrueba.cedula(identificacion);
        String conductor = """
                {"nombres":"Conductor Seguimiento Test","identificacion":"%s","telefono":"0999999999",
                 "licenciaNumero":"LIC-1","licenciaCategoria":"Tipo E",
                 "licenciaVencimiento":"%s","estado":"Disponible"}
                """.formatted(identificacion, licenciaVencimiento);
        String creado = mockMvc.perform(post("/api/conductores")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conductor))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(creado).get("id").asLong();
    }

    private Long crearCliente(String identificacion) throws Exception {
        identificacion = com.trailersys.backend.CodigosPrueba.cedula(identificacion);
        String cliente = """
                {"nombre":"Cliente Seguimiento Test","identificacion":"%s","estado":"Activo",
                 "telefono":"0999999999","direccion":"Direccion"}
                """.formatted(identificacion);
        String creado = mockMvc.perform(post("/api/clientes")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cliente))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(creado).get("id").asLong();
    }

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

    private Long crearViaje(Long vehiculoId, Long conductorId, Long clienteId, String origen, String destino,
                             String fechaSalida, String estado) throws Exception {
        return crearViaje(vehiculoId, conductorId, clienteId, origen, destino, fechaSalida, estado, null);
    }

    /** motivo: autorizacion del administrador si el conductor o el camion tienen documentos vencidos. */
    private Long crearViaje(Long vehiculoId, Long conductorId, Long clienteId, String origen, String destino,
                             String fechaSalida, String estado, String motivo) throws Exception {
        String viaje = """
                {"vehiculoId":%d,"conductorId":%d,"clienteId":%d,
                 "origen":"%s","destino":"%s","fechaSalida":"%s","estado":"%s","motivoDocumentosVencidos":%s}
                """.formatted(vehiculoId, conductorId, clienteId, origen, destino, fechaSalida, estado,
                motivo == null ? "null" : "\"" + motivo + "\"");
        String creado = mockMvc.perform(post("/api/viajes")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(viaje))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(creado).get("id").asLong();
    }

    @Test
    void listarEventosSinTokenDevuelveNoAutorizado() throws Exception {
        mockMvc.perform(get("/api/seguimiento/eventos"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void crearConsultarYEliminarEvento() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-EVT-01", "Disponible");
        Long conductorId = crearConductor("CI-SEG-EVT-01", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-EVT-CLI-01");
        // Crear el viaje directo en "En Curso" ya dispara un evento de Salida
        // automatico (ver ViajeService.registrarSalidaAutomatica).
        Long viajeId = crearViaje(vehiculoId, conductorId, clienteId, "Origen Evento", "Destino Evento",
                "2026-08-15T08:00:00", "En Curso");

        String evento = """
                {"viajeId":%d,"fechaHora":"2026-08-15T08:05:00","evento":"Salida",
                 "ubicacion":"Terminal de prueba","observacion":"Todo en orden"}
                """.formatted(viajeId);

        String creado = mockMvc.perform(post("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.vehiculoPlaca").value(com.trailersys.backend.CodigosPrueba.placa("SEG-EVT-01")))
                .andExpect(jsonPath("$.viajeOrigen").value("Origen Evento"))
                .andReturn().getResponse().getContentAsString();

        Long eventoId = objectMapper.readTree(creado).get("id").asLong();

        String listado = mockMvc.perform(get("/api/seguimiento/eventos")
                        .param("viajeId", String.valueOf(viajeId))
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(listado)).hasSize(2);

        mockMvc.perform(delete("/api/seguimiento/eventos/" + eventoId)
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isNoContent());

        String listadoTrasEliminar = mockMvc.perform(get("/api/seguimiento/eventos")
                        .param("viajeId", String.valueOf(viajeId))
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // Queda el evento de Salida automatico; solo se elimino el manual.
        assertThat(objectMapper.readTree(listadoTrasEliminar)).hasSize(1);
    }

    /** Crea un evento directo con control fino sobre observacion/coordenadas, para armar escenarios mixtos. */
    private void crearEventoDirecto(Long viajeId, String fechaHora, String tipo, String ubicacion,
                                     String observacion, Double lat, Double lng) throws Exception {
        String evento = """
                {"viajeId":%d,"fechaHora":"%s","evento":"%s","ubicacion":"%s","observacion":%s,
                 "latitudReportada":%s,"longitudReportada":%s}
                """.formatted(viajeId, fechaHora, tipo, ubicacion,
                        observacion == null ? "null" : "\"" + observacion + "\"",
                        lat == null ? "null" : lat,
                        lng == null ? "null" : lng);
        mockMvc.perform(post("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento))
                .andExpect(status().isCreated());
    }

    @Test
    void crearEventoConUbicacionReportadaQuedaGuardadaCorrectamente() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-UBIC-01", "Disponible");
        Long conductorId = crearConductor("CI-SEG-UBIC-01", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-UBIC-CLI-01");
        Long viajeId = crearViaje(vehiculoId, conductorId, clienteId, "Origen Ubicacion", "Destino Ubicacion",
                "2026-08-15T08:00:00", "En Curso");

        String evento = """
                {"viajeId":%d,"fechaHora":"2026-08-15T09:00:00","evento":"Parada",
                 "ubicacion":"Km 20 vía de prueba","observacion":"Marcada en el mapa",
                 "latitudReportada":-1.234567,"longitudReportada":-78.123456}
                """.formatted(viajeId);

        String creado = mockMvc.perform(post("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.latitudReportada").value(-1.234567))
                .andExpect(jsonPath("$.longitudReportada").value(-78.123456))
                .andReturn().getResponse().getContentAsString();
        Long eventoId = objectMapper.readTree(creado).get("id").asLong();

        // Tambien debe quedar asi al releerlo, no solo en la respuesta del POST.
        String listado = mockMvc.perform(get("/api/seguimiento/eventos")
                        .param("viajeId", String.valueOf(viajeId))
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andReturn().getResponse().getContentAsString();
        boolean encontrado = false;
        for (JsonNode e : objectMapper.readTree(listado)) {
            if (e.get("id").asLong() == eventoId) {
                encontrado = true;
                assertThat(e.get("latitudReportada").asDouble()).isEqualTo(-1.234567);
                assertThat(e.get("longitudReportada").asDouble()).isEqualTo(-78.123456);
            }
        }
        assertThat(encontrado).isTrue();
    }

    @Test
    void ubicacionReportadaDevuelveSinContenidoCuandoNingunEventoTieneCoordenadas() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-UBIC-02", "Disponible");
        Long conductorId = crearConductor("CI-SEG-UBIC-02", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-UBIC-CLI-02");
        // El viaje "En Curso" ya deja el evento automatico de Salida, sin coordenadas.
        Long viajeId = crearViaje(vehiculoId, conductorId, clienteId, "Origen Ubicacion 2", "Destino Ubicacion 2",
                "2026-08-15T08:00:00", "En Curso");

        mockMvc.perform(get("/api/seguimiento/eventos/ubicacion-reportada")
                        .param("viajeId", String.valueOf(viajeId))
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isNoContent());
    }

    @Test
    void ubicacionReportadaDevuelveElEventoConCoordenadasMasRecienteEntreVariosMezclados() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-UBIC-03", "Disponible");
        Long conductorId = crearConductor("CI-SEG-UBIC-03", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-UBIC-CLI-03");
        Long viajeId = crearViaje(vehiculoId, conductorId, clienteId, "Origen Ubicacion 3", "Destino Ubicacion 3",
                "2026-08-15T08:00:00", "En Curso");

        // Sin coordenadas (como los automaticos de la simulacion).
        crearEventoDirecto(viajeId, "2026-08-15T09:00:00", "Parada", "Km 5", null, null, null);
        // Con coordenadas, pero mas antiguo que el siguiente.
        crearEventoDirecto(viajeId, "2026-08-15T10:00:00", "Parada", "Km 20", null, -1.0, -78.0);
        // Con coordenadas y el mas reciente de todos - este es el que debe ganar.
        crearEventoDirecto(viajeId, "2026-08-15T11:00:00", "Parada", "Km 35", null, -1.5, -78.5);
        // Sin coordenadas, pero mas reciente que el anterior - no debe "ganarle" al de arriba.
        crearEventoDirecto(viajeId, "2026-08-15T12:00:00", "Retraso", "Km 40", "Tráfico", null, null);

        mockMvc.perform(get("/api/seguimiento/eventos/ubicacion-reportada")
                        .param("viajeId", String.valueOf(viajeId))
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ubicacion").value("Km 35"))
                .andExpect(jsonPath("$.latitudReportada").value(-1.5))
                .andExpect(jsonPath("$.longitudReportada").value(-78.5));
    }

    @Test
    void crearEventoConViajeInexistenteDevuelveNoEncontrado() throws Exception {
        String evento = """
                {"viajeId":999999,"fechaHora":"2026-08-15T08:05:00","evento":"Salida","ubicacion":"X"}
                """;

        mockMvc.perform(post("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento))
                .andExpect(status().isNotFound());
    }

    /** Crea (via el endpoint de administracion) una cuenta CONDUCTOR vinculada a conductorId, y su token. */
    private String crearUsuarioConductorYToken(String username, Long conductorId) throws Exception {
        String usuario = """
                {"username":"%s","password":"clave1234","nombre":"Usuario %s","rol":"CONDUCTOR","activo":true,"conductorId":%d}
                """.formatted(username, username, conductorId);
        mockMvc.perform(post("/api/usuarios")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(usuario))
                .andExpect(status().isCreated());
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"clave1234\"}".formatted(username)))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("token").asText();
    }

    @Test
    void unConductorPuedeRegistrarYEliminarEventosDeSuPropioViaje() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-PROPIO-01", "Disponible");
        Long conductorId = crearConductor("CI-SEG-PROPIO-01", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-PROPIO-CLI-01");
        Long viajeId = crearViaje(vehiculoId, conductorId, clienteId, "Origen Propio", "Destino Propio",
                "2026-08-15T08:00:00", "En Curso");
        String tokenConductor = crearUsuarioConductorYToken("conductorseguimientopropio", conductorId);

        String evento = """
                {"viajeId":%d,"fechaHora":"2026-08-15T08:05:00","evento":"Salida",
                 "ubicacion":"Terminal propia","observacion":"Registrado por el propio conductor"}
                """.formatted(viajeId);
        String creado = mockMvc.perform(post("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenConductor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long eventoId = objectMapper.readTree(creado).get("id").asLong();

        mockMvc.perform(delete("/api/seguimiento/eventos/" + eventoId)
                        .header("Authorization", "Bearer " + tokenConductor))
                .andExpect(status().isNoContent());
    }

    @Test
    void unConductorNoPuedeRegistrarEventosDeUnViajeAjeno() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-AJENO-01", "Disponible");
        Long conductorDelViajeId = crearConductor("CI-SEG-AJENO-DUENO", "2030-01-01");
        Long otroConductorId = crearConductor("CI-SEG-AJENO-OTRO", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-AJENO-CLI-01");
        Long viajeId = crearViaje(vehiculoId, conductorDelViajeId, clienteId, "Origen Ajeno", "Destino Ajeno",
                "2026-08-15T08:00:00", "En Curso");
        String tokenOtroConductor = crearUsuarioConductorYToken("conductorseguimientoajeno", otroConductorId);

        String evento = """
                {"viajeId":%d,"fechaHora":"2026-08-15T08:05:00","evento":"Salida",
                 "ubicacion":"No deberia poder","observacion":"Intento ajeno"}
                """.formatted(viajeId);
        mockMvc.perform(post("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenOtroConductor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento))
                .andExpect(status().isForbidden());
    }

    @Test
    void unConductorNoPuedeEliminarUnEventoDeUnViajeAjeno() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-AJENO-02", "Disponible");
        Long conductorDelViajeId = crearConductor("CI-SEG-AJENO-DUENO2", "2030-01-01");
        Long otroConductorId = crearConductor("CI-SEG-AJENO-OTRO2", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-AJENO-CLI-02");
        // Crear el viaje "En Curso" ya deja un evento de Salida automatico
        // que se puede intentar borrar.
        Long viajeId = crearViaje(vehiculoId, conductorDelViajeId, clienteId, "Origen Ajeno 2", "Destino Ajeno 2",
                "2026-08-15T08:00:00", "En Curso");
        String listado = mockMvc.perform(get("/api/seguimiento/eventos")
                        .param("viajeId", String.valueOf(viajeId))
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andReturn().getResponse().getContentAsString();
        Long eventoId = objectMapper.readTree(listado).get(0).get("id").asLong();

        String tokenOtroConductor = crearUsuarioConductorYToken("conductorseguimientoajeno2", otroConductorId);
        mockMvc.perform(delete("/api/seguimiento/eventos/" + eventoId)
                        .header("Authorization", "Bearer " + tokenOtroConductor))
                .andExpect(status().isForbidden());
    }

    /**
     * verificarPropioViajeSiEsConductor() ya impedia crear/borrar eventos de
     * un viaje ajeno, pero nada acotaba la LECTURA: antes de este fix, un
     * Conductor autenticado podia pedir /eventos?viajeId=<ajeno> y ver la
     * bitacora completa de un viaje que no era suyo.
     */
    @Test
    void unConductorNoPuedeVerEventosDeUnViajeAjenoAunPidiendoloPorViajeId() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-LEC-AJENO-01", "Disponible");
        Long conductorDelViajeId = crearConductor("CI-SEG-LEC-DUENO", "2030-01-01");
        Long otroConductorId = crearConductor("CI-SEG-LEC-OTRO", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-LEC-CLI-01");
        Long viajeId = crearViaje(vehiculoId, conductorDelViajeId, clienteId, "Origen Lectura Ajena", "Destino Lectura Ajena",
                "2026-08-15T08:00:00", "En Curso");

        String tokenOtroConductor = crearUsuarioConductorYToken("conductorseguimientolecajeno", otroConductorId);
        mockMvc.perform(get("/api/seguimiento/eventos")
                        .param("viajeId", String.valueOf(viajeId))
                        .header("Authorization", "Bearer " + tokenOtroConductor))
                .andExpect(status().isForbidden());
    }

    /**
     * Antes de este fix, un Conductor pidiendo /eventos SIN viajeId recibia
     * la bitacora de TODA la flota (repository.findAll()), exactamente lo
     * que roles.js dice a proposito que este rol no deberia ver ("Mis
     * viajes" reemplazo al generico "Seguimiento" por eso mismo).
     */
    @Test
    void unConductorSinViajeIdSoloVeEventosDeSusPropiosViajes() throws Exception {
        Long vehiculoPropioId = crearVehiculo("SEG-LEC-PROPIO-02", "Disponible");
        Long conductorPropioId = crearConductor("CI-SEG-LEC-PROPIO-02", "2030-01-01");
        Long vehiculoAjenoId = crearVehiculo("SEG-LEC-AJENO-02", "Disponible");
        Long conductorAjenoId = crearConductor("CI-SEG-LEC-AJENO-02", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-LEC-CLI-02");

        // Ambos viajes "En Curso" dejan un evento de Salida automatico.
        Long viajePropioId = crearViaje(vehiculoPropioId, conductorPropioId, clienteId, "Origen Propio Lectura", "Destino Propio Lectura",
                "2026-08-15T08:00:00", "En Curso");
        Long viajeAjenoId = crearViaje(vehiculoAjenoId, conductorAjenoId, clienteId, "Origen Ajeno Lectura", "Destino Ajeno Lectura",
                "2026-08-15T08:00:00", "En Curso");

        String tokenConductorPropio = crearUsuarioConductorYToken("conductorseguimientosoloelsuyo", conductorPropioId);
        String listado = mockMvc.perform(get("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenConductorPropio))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        boolean vePropio = false;
        for (JsonNode evento : objectMapper.readTree(listado)) {
            assertThat(evento.get("viajeId").asLong()).isNotEqualTo(viajeAjenoId);
            if (evento.get("viajeId").asLong() == viajePropioId) vePropio = true;
        }
        assertThat(vePropio).isTrue();
    }

    /**
     * Alertas es siempre fleet-wide (licencias, vehiculos, mantenimientos de
     * TODA la operacion) - no hay forma de acotarla por conductor, asi que
     * este rol queda excluido del todo (PUEDE_VER_ALERTAS), a diferencia de
     * PUEDE_CONSULTAR para /eventos.
     */
    @Test
    void unConductorNoPuedeConsultarAlertas() throws Exception {
        Long conductorId = crearConductor("CI-SEG-LEC-ALERT", "2030-01-01");
        String tokenConductor = crearUsuarioConductorYToken("conductorseguimientoalertas", conductorId);
        mockMvc.perform(get("/api/seguimiento/alertas")
                        .header("Authorization", "Bearer " + tokenConductor))
                .andExpect(status().isForbidden());
    }

    @Test
    void alertasDetectanLicenciaVencidaYVehiculoEnMantenimiento() throws Exception {
        // El vehiculo se crea Disponible (ValidarDisponibilidad exige ese
        // estado para poder asignarlo a un viaje) y recien despues de que el
        // viaje ya esta En Curso se lleva a Mantenimiento, simulando el caso
        // real que la alerta detecta: un vehiculo que quedo en mantenimiento
        // mientras seguia con un viaje activo asignado.
        Long vehiculoId = crearVehiculo("SEG-ALERT-01", "Disponible");
        Long conductorId = crearConductor("CI-SEG-ALERT-01", "2020-01-01");
        Long clienteId = crearCliente("CI-SEG-ALERT-CLI-01");
        // Con la licencia vencida el viaje solo sale si el administrador lo autoriza.
        crearViaje(vehiculoId, conductorId, clienteId, "Origen Alerta", "Destino Alerta",
                "2026-08-20T08:00:00", "En Curso", "Renovación de licencia en trámite, autorizado");

        String vehiculoEnMantenimiento = """
                {"placa":"%s","marca":"M","modelo":"M","tipo":"Camión","anio":2020,"color":"Rojo",
                 "estado":"Mantenimiento","kilometraje":0,"capacidad":10000}
                """.formatted(com.trailersys.backend.CodigosPrueba.placa("SEG-ALERT-01"));
        mockMvc.perform(put("/api/vehiculos/" + vehiculoId)
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(vehiculoEnMantenimiento))
                .andExpect(status().isOk());

        String alertas = mockMvc.perform(get("/api/seguimiento/alertas")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        boolean tieneLicenciaVencida = false;
        boolean tieneVehiculoMantenimiento = false;
        for (JsonNode alerta : objectMapper.readTree(alertas)) {
            String texto = alerta.get("texto").asText();
            if (texto.contains("licencia") && texto.contains("Conductor Seguimiento Test")) {
                tieneLicenciaVencida = true;
            }
            if (texto.contains(com.trailersys.backend.CodigosPrueba.placa("SEG-ALERT-01")) && texto.contains("Mantenimiento")) {
                tieneVehiculoMantenimiento = true;
            }
        }

        assertThat(tieneLicenciaVencida).isTrue();
        assertThat(tieneVehiculoMantenimiento).isTrue();
    }

    @Test
    void alertasDetectanViajeEnCursoSinRuta() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-ALERT-02", "Disponible");
        Long conductorId = crearConductor("CI-SEG-ALERT-02", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-ALERT-CLI-02");
        crearViaje(vehiculoId, conductorId, clienteId, "Origen Sin Ruta", "Destino Sin Ruta",
                "2026-08-20T08:00:00", "En Curso");

        String alertas = mockMvc.perform(get("/api/seguimiento/alertas")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        boolean encontrada = false;
        for (JsonNode alerta : objectMapper.readTree(alertas)) {
            if (alerta.get("texto").asText().contains("Origen Sin Ruta")) {
                encontrada = true;
            }
        }
        assertThat(encontrada).isTrue();
    }

    @Test
    void alertasDetectanMantenimientoVencido() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-ALERT-03", "Disponible");

        String mantenimiento = """
                {"vehiculoId":%d,"tipo":"Correctivo","fecha":"2020-01-01","kilometraje":1000,
                 "costo":10.0,"proximoServicio":"2020-06-01","descripcion":"Vencido para la alerta"}
                """.formatted(vehiculoId);

        mockMvc.perform(post("/api/mantenimientos")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mantenimiento))
                .andExpect(status().isCreated());

        String alertas = mockMvc.perform(get("/api/seguimiento/alertas")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        boolean encontrada = false;
        for (JsonNode alerta : objectMapper.readTree(alertas)) {
            if (alerta.get("texto").asText().contains(com.trailersys.backend.CodigosPrueba.placa("SEG-ALERT-03"))) {
                encontrada = true;
            }
        }
        assertThat(encontrada).isTrue();
    }

    @Test
    void alertaDeEntregaPendienteApareceTrasConfirmarYDesapareceTrasValidar() throws Exception {
        Long vehiculoId = crearVehiculo("SEG-ALERT-04", "Disponible");
        Long conductorId = crearConductor("CI-SEG-ALERT-04", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-ALERT-CLI-04");
        Long viajeId = crearViaje(vehiculoId, conductorId, clienteId, "Origen Pendiente", "Destino Pendiente",
                "2026-08-15T08:00:00", "En Curso");

        String tokenConductor = tokenPara("conductoralertatest", Rol.CONDUCTOR);
        mockMvc.perform(post("/api/viajes/" + viajeId + "/confirmar-entrega")
                        .header("Authorization", "Bearer " + tokenConductor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        String alertasTrasConfirmar = mockMvc.perform(get("/api/seguimiento/alertas")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // Se busca el texto especifico de ESTA alerta (no solo "Origen
        // Pendiente"/"Destino Pendiente"): el viaje de la prueba tambien
        // dispara, en paralelo y a proposito, la alerta ya existente de
        // "En Curso sin ruta calculada" (no se le asigna una ruta aca) -
        // ambas alertas mencionan el mismo origen/destino, pero son cosas
        // distintas y coexistir es el comportamiento correcto ahora que
        // confirmar-entrega ya no cierra el viaje de inmediato.
        boolean aparecePendiente = false;
        for (JsonNode alerta : objectMapper.readTree(alertasTrasConfirmar)) {
            if (alerta.get("texto").asText().contains("Origen Pendiente")
                    && alerta.get("texto").asText().contains("Pendiente de validación del supervisor")) {
                aparecePendiente = true;
                assertThat(alerta.get("nivel").asText()).isEqualTo("info");
            }
        }
        assertThat(aparecePendiente).isTrue();

        String tokenSupervisor = tokenPara("supervisoralertatest", Rol.SUPERVISOR);
        mockMvc.perform(post("/api/viajes/" + viajeId + "/validar-entrega")
                        .header("Authorization", "Bearer " + tokenSupervisor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        String alertasTrasValidar = mockMvc.perform(get("/api/seguimiento/alertas")
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        boolean siguePendiente = false;
        for (JsonNode alerta : objectMapper.readTree(alertasTrasValidar)) {
            if (alerta.get("texto").asText().contains("Origen Pendiente")
                    && alerta.get("texto").asText().contains("Pendiente de validación del supervisor")) {
                siguePendiente = true;
            }
        }
        assertThat(siguePendiente).isFalse();
    }

    @Test
    void supervisorPuedeConsultarPeroNoCrearEventos() throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase("supervisorseguimientotest").isEmpty()) {
            usuarioRepository.save(new Usuario(
                    "supervisorseguimientotest", passwordEncoder.encode("clave1234"), "Supervisor Test", null, Rol.SUPERVISOR));
        }

        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"supervisorseguimientotest\",\"password\":\"clave1234\"}"))
                .andReturn().getResponse().getContentAsString();
        String tokenSupervisor = objectMapper.readTree(body).get("token").asText();

        // Puede leer: necesita ver el detalle del viaje para validar una entrega.
        mockMvc.perform(get("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenSupervisor))
                .andExpect(status().isOk());

        // No puede escribir: no gestiona eventos manuales, solo consulta.
        // El body debe ser valido para que la validacion no enmascare el 403.
        Long vehiculoId = crearVehiculo("SEG-SUP-01", "Disponible");
        Long conductorId = crearConductor("CI-SEG-SUP-01", "2030-01-01");
        Long clienteId = crearCliente("CI-SEG-SUP-CLI-01");
        Long viajeId = crearViaje(vehiculoId, conductorId, clienteId, "Origen Supervisor", "Destino Supervisor",
                "2026-08-15T08:00:00", "En Curso");
        String evento = """
                {"viajeId":%d,"fechaHora":"2026-08-15T08:05:00","evento":"Salida",
                 "ubicacion":"Terminal de prueba","observacion":"Todo en orden"}
                """.formatted(viajeId);

        mockMvc.perform(post("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenSupervisor)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(evento))
                .andExpect(status().isForbidden());
    }

    @Test
    void rolSinAccesoAModuloDevuelveProhibido() throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase("mantenimientoseguimientotest").isEmpty()) {
            usuarioRepository.save(new Usuario(
                    "mantenimientoseguimientotest", passwordEncoder.encode("clave1234"), "Mantenimiento Test", null, Rol.MANTENIMIENTO));
        }

        String bodyMantenimiento = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"mantenimientoseguimientotest\",\"password\":\"clave1234\"}"))
                .andReturn().getResponse().getContentAsString();
        String tokenMantenimiento = objectMapper.readTree(bodyMantenimiento).get("token").asText();

        mockMvc.perform(get("/api/seguimiento/eventos")
                        .header("Authorization", "Bearer " + tokenMantenimiento))
                .andExpect(status().isForbidden());
    }
}
