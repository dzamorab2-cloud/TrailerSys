package com.trailersys.backend.vehiculo.combustible;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.trailersys.backend.vehiculo.EstadoVehiculo;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;

/**
 * Control de combustible: rendimiento y costo por km contra la carga anterior,
 * litros convertidos a galones, aviso de consumo anormal, odometro creciente,
 * sin negativos, recibo (solo foto o PDF reales), permisos, resumen de flota y
 * que al borrar el camion o el conductor no queden datos colgando.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CombustibleTest {

    private static final AtomicInteger SECUENCIA = new AtomicInteger(1);
    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0 };

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private ConductorRepository conductorRepository;
    @Autowired private CargaCombustibleRepository cargaRepository;
    @Autowired private CargaCombustibleReciboRepository reciboRepository;

    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        admin = token("admincomb", Rol.ADMINISTRADOR);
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
        return vehiculoRepository.save(new Vehiculo("CMB-" + String.format("%04d", n), "Hino", "500", "Camión", 2021,
                "Blanco", EstadoVehiculo.DISPONIBLE, 1000, 20000, null, null));
    }

    private ResultActions cargar(String tk, Long vehiculoId, LocalDate fecha, int km, String cantidad, String unidad,
                                 String precio, Long conductorId) throws Exception {
        String json = """
                {"fecha":"%s","kilometraje":%d,"cantidad":%s,"unidad":"%s","precioUnitario":%s,
                 "conductorId":%s,"estacion":"  Primax   Durán ","observacion":null}
                """.formatted(fecha, km, cantidad, unidad, precio, conductorId == null ? "null" : conductorId);
        return mockMvc.perform(post("/api/vehiculos/" + vehiculoId + "/combustible").header("Authorization", "Bearer " + tk)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private long id(ResultActions r) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    void calculaRendimientoYCostoPorKmConvierteLitrosAvisaElConsumoAnormalYActualizaElOdometro() throws Exception {
        Vehiculo v = camion();
        LocalDate hoy = LocalDate.now();
        cargar(admin, v.getId(), hoy.minusDays(10), 10000, "50", "GALONES", "2.80", null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.rendimiento").value(nullValue()))
                .andExpect(jsonPath("$.total").value(140.00))
                .andExpect(jsonPath("$.estacion").value("Primax Durán"));
        cargar(admin, v.getId(), hoy.minusDays(8), 10400, "50", "GALONES", "2.80", null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.kmRecorridos").value(400))
                .andExpect(jsonPath("$.rendimiento").value(8.00))
                .andExpect(jsonPath("$.costoKm").value(0.35));
        cargar(admin, v.getId(), hoy.minusDays(6), 10800, "50", "GALONES", "2.80", null).andExpect(status().isCreated());
        cargar(admin, v.getId(), hoy.minusDays(4), 11200, "50", "GALONES", "2.80", null).andExpect(status().isCreated());
        // Rinde la mitad que de costumbre: queda marcada como anormal.
        cargar(admin, v.getId(), hoy.minusDays(2), 11400, "50", "GALONES", "2.80", null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.rendimiento").value(4.00))
                .andExpect(jsonPath("$.anormal").value(true))
                .andExpect(jsonPath("$.motivoAnormal", containsString("Consumo alto")));
        // En litros: 189,271 L son 50 galones.
        cargar(admin, v.getId(), hoy, 11800, "189.271", "LITROS", "0.74", null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.galones").value(50.00))
                .andExpect(jsonPath("$.unidadRegistro").value("LITROS"))
                .andExpect(jsonPath("$.total").value(140.06))
                .andExpect(jsonPath("$.rendimiento").value(8.00));

        assertThat(vehiculoRepository.findById(v.getId()).orElseThrow().getKilometraje()).isEqualTo(11800);
        mockMvc.perform(get("/api/vehiculos/" + v.getId() + "/combustible").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cargas", hasSize(6)))
                .andExpect(jsonPath("$.cargas[0].kilometraje").value(11800))
                .andExpect(jsonPath("$.resumen.cargas").value(6))
                .andExpect(jsonPath("$.resumen.anormales").value(1))
                .andExpect(jsonPath("$.resumen.rendimientoPromedio").value(7.20))
                .andExpect(jsonPath("$.resumen.gastoTotal").value(840.06));

        mockMvc.perform(get("/api/combustible/resumen").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.porMes", hasSize(12)))
                .andExpect(jsonPath("$.porVehiculo[?(@.placa == '" + v.getPlaca() + "')].cargas", hasItem(6)))
                .andExpect(jsonPath("$.anormalesRecientes[?(@.placa == '" + v.getPlaca() + "')].rendimiento", hasItem(4.00)));
        mockMvc.perform(get("/api/notificaciones").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.items[?(@.clave == 'combustible-anormal')].modulo", hasItem("mantenimientos")));
    }

    @Test
    void validaQueNoHayaNegativosYQueElOdometroCrezcaConLaFecha() throws Exception {
        Vehiculo v = camion();
        LocalDate hoy = LocalDate.now();
        long primera = id(cargar(admin, v.getId(), hoy.minusDays(5), 20000, "40", "GALONES", "2.80", null)
                .andExpect(status().isCreated()));
        cargar(admin, v.getId(), hoy.minusDays(1), 21000, "40", "GALONES", "2.80", null).andExpect(status().isCreated());

        cargar(admin, v.getId(), hoy, 22000, "-5", "GALONES", "2.80", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy, 22000, "0", "GALONES", "2.80", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy, 22000, "40", "GALONES", "0", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy, -1, "40", "GALONES", "2.80", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy, 22000, "40", "BARRILES", "2.80", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy, 22000, "900", "GALONES", "2.80", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy, 22000, "40", "GALONES", "80", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy.plusDays(1), 22000, "40", "GALONES", "2.80", null).andExpect(status().isBadRequest());
        // Despues de la carga de 21.000 km no puede marcar menos.
        cargar(admin, v.getId(), hoy, 20500, "40", "GALONES", "2.80", null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("no puede bajar")));
        // Entre las dos cargas tiene que quedar entre sus odometros.
        cargar(admin, v.getId(), hoy.minusDays(3), 21500, "40", "GALONES", "2.80", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy, 21000, "40", "GALONES", "2.80", null).andExpect(status().isBadRequest());
        cargar(admin, v.getId(), hoy.minusDays(3), 20500, "40", "GALONES", "2.80", null).andExpect(status().isCreated());

        // Editar la primera respetando el orden funciona; pasarla por encima de la siguiente no.
        String edicion = """
                {"fecha":"%s","kilometraje":%d,"cantidad":45,"unidad":"GALONES","precioUnitario":2.9}""";
        mockMvc.perform(put("/api/vehiculos/" + v.getId() + "/combustible/" + primera).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(edicion.formatted(hoy.minusDays(5), 19900)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(130.50));
        mockMvc.perform(put("/api/vehiculos/" + v.getId() + "/combustible/" + primera).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content(edicion.formatted(hoy.minusDays(5), 20800)))
                .andExpect(status().isBadRequest());
        assertThat(cargaRepository.deVehiculo(v.getId())).hasSize(3);
    }

    @Test
    void elReciboSoloAceptaFotoOPdfYLosPermisosSeRespetan() throws Exception {
        Vehiculo v = camion();
        long carga = id(cargar(admin, v.getId(), LocalDate.now(), 5000, "30", "GALONES", "2.80", null)
                .andExpect(status().isCreated()));
        String url = "/api/vehiculos/" + v.getId() + "/combustible/" + carga + "/recibo";
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "recibo.png", "image/png", "<html>".getBytes()))
                .header("Authorization", "Bearer " + admin)).andExpect(status().isBadRequest());
        mockMvc.perform(multipart(url).file(new MockMultipartFile("archivo", "recibo.png", "image/png", PNG))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tieneRecibo").value(true));

        String supervisor = token("supcomb", Rol.SUPERVISOR);
        mockMvc.perform(get(url).header("Authorization", "Bearer " + supervisor))
                .andExpect(status().isOk()).andExpect(content().bytes(PNG));
        cargar(supervisor, v.getId(), LocalDate.now(), 6000, "30", "GALONES", "2.80", null).andExpect(status().isForbidden());
        String mant = token("mantcomb", Rol.MANTENIMIENTO);
        cargar(mant, v.getId(), LocalDate.now(), 6000, "30", "GALONES", "2.80", null).andExpect(status().isCreated());
        String conductor = token("condcomb", Rol.CONDUCTOR);
        mockMvc.perform(get("/api/vehiculos/" + v.getId() + "/combustible").header("Authorization", "Bearer " + conductor))
                .andExpect(status().isForbidden());
    }

    @Test
    void alBorrarElConductorSeConservaLaCargaYAlBorrarElCamionSeVanSusCargas() throws Exception {
        Vehiculo v = camion();
        int n = SECUENCIA.getAndIncrement();
        Conductor c = conductorRepository.save(new Conductor("Conductor Combustible " + n, "17" + String.format("%08d", n),
                "0999999999", null, "LIC-C" + n, "E", LocalDate.now().plusYears(2), EstadoConductor.DISPONIBLE, null, null, null));
        long carga = id(cargar(admin, v.getId(), LocalDate.now(), 7000, "30", "GALONES", "2.80", c.getId())
                .andExpect(status().isCreated()).andExpect(jsonPath("$.conductorNombre").value(c.getNombres())));
        mockMvc.perform(multipart("/api/vehiculos/" + v.getId() + "/combustible/" + carga + "/recibo")
                .file(new MockMultipartFile("archivo", "r.png", "image/png", PNG)).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/conductores/" + c.getId()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/vehiculos/" + v.getId() + "/combustible").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.cargas[0].conductorId").value(nullValue()));

        mockMvc.perform(delete("/api/vehiculos/" + v.getId()).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        assertThat(cargaRepository.findById(carga)).isEmpty();
        assertThat(reciboRepository.findByCarga_Id(carga)).isEmpty();
    }
}
