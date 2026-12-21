package com.trailersys.backend.common;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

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
import com.trailersys.backend.vehiculo.EstadoVehiculo;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

/**
 * Validaciones de los formularios contra la API: cada caso invalido debe
 * devolver 400 con un mensaje legible y no guardar nada; los validos, 201.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ValidacionesFormulariosTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ClienteRepository clienteRepository;
    @Autowired private VehiculoRepository vehiculoRepository;

    private String token;

    @BeforeEach
    void preparar() throws Exception {
        if (usuarioRepository.findByUsernameIgnoreCase("adminvalida").isEmpty()) {
            usuarioRepository.save(new Usuario("adminvalida", passwordEncoder.encode("clave1234"), "Admin Validaciones",
                    null, Rol.ADMINISTRADOR));
        }
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"adminvalida\",\"password\":\"clave1234\"}"))
                .andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(body).get("token").asText();
    }

    private ResultActions enviar(String metodo, String url, String json) throws Exception {
        var req = "PUT".equals(metodo) ? put(url) : post(url);
        return mockMvc.perform(req.header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private void rechaza(String url, String json, String mensaje) throws Exception {
        enviar("POST", url, json).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString(mensaje)));
    }

    // ---------- clientes ----------

    private static String cliente(String identificacion, String telefono, String nombre, String correo) {
        return """
                {"nombre":"%s","identificacion":"%s","estado":"Activo","telefono":"%s",%s"direccion":"Av. Siempre Viva"}
                """.formatted(nombre, identificacion, telefono, correo == null ? "" : "\"correo\":\"" + correo + "\",");
    }

    @Test
    void clienteRechazaTelefonoConLetrasLargoOCortoEIdentificacionInvalida() throws Exception {
        rechaza("/api/clientes", cliente("9712000001", "09abc12345", "Cli", null), "solo números");
        rechaza("/api/clientes", cliente("9712000001", "09912345678", "Cli", null), "solo números");
        rechaza("/api/clientes", cliente("9712000001", "0991234", "Cli", null), "solo números");
        rechaza("/api/clientes", cliente("9712000001", "-991234567", "Cli", null), "solo números");
        rechaza("/api/clientes", cliente("97120000AB", "0991234567", "Cli", null), "cédula de 10 dígitos o un RUC de 13");
        rechaza("/api/clientes", cliente("97120000011", "0991234567", "Cli", null), "cédula de 10 dígitos o un RUC de 13");
        rechaza("/api/clientes", cliente("9712000001", "0991234567", "Cli", "sin-arroba"), "correo válido");
        rechaza("/api/clientes", cliente("9712000001", "0991234567", "x".repeat(151), null), "150 caracteres");
        rechaza("/api/clientes", cliente("9712000001", "0991234567", "   ", null), "obligatorio");
    }

    @Test
    void clienteAceptaCelularFijoCedulaYRuc() throws Exception {
        enviar("POST", "/api/clientes", cliente("9712000101", "0991234567", "Cliente Cedula", null)).andExpect(status().isCreated());
        enviar("POST", "/api/clientes", cliente("9712000102001", "022345566", "Cliente RUC", "ruc@empresa.ec")).andExpect(status().isCreated());
    }

    @Test
    void editarUnClienteConIdentificacionAntiguaNoObligaACambiarla() throws Exception {
        // Datos de demostracion: identificacion sin el formato actual.
        Cliente viejo = clienteRepository.save(new Cliente("Cliente Antiguo", "SYN-VAL-0001", EstadoCliente.ACTIVO,
                "0991234567", null, "Dir", null, null));
        enviar("PUT", "/api/clientes/" + viejo.getId(), cliente("SYN-VAL-0001", "0991234567", "Cliente Antiguo Editado", null))
                .andExpect(status().isOk());
        // Pero si la cambia, la nueva debe tener formato valido.
        enviar("PUT", "/api/clientes/" + viejo.getId(), cliente("OTRA-MAL", "0991234567", "Cliente Antiguo", null))
                .andExpect(status().isBadRequest());
    }

    // ---------- conductores ----------

    private static String conductor(String cedula, String telefono, String nacimiento) {
        return """
                {"nombres":"Conductor Valida","identificacion":"%s","telefono":"%s","licenciaNumero":"LIC-%s",
                 "licenciaCategoria":"E","licenciaVencimiento":"2030-01-01","estado":"Disponible"%s}
                """.formatted(cedula, telefono, cedula, nacimiento == null ? "" : ",\"fechaNacimiento\":\"" + nacimiento + "\"");
    }

    @Test
    void conductorRechazaTelefonoQueNoEsCelularCedulaMalaYMenorDeEdad() throws Exception {
        rechaza("/api/conductores", conductor("9713000001", "022345566", null), "empezar con 09");
        rechaza("/api/conductores", conductor("9713000001", "09912345a7", null), "empezar con 09");
        rechaza("/api/conductores", conductor("971300001", "0991234567", null), "10 dígitos");
        rechaza("/api/conductores", conductor("9713000001", "0991234567", LocalDate.now().minusYears(17).toString()), "18 años");
        rechaza("/api/conductores", conductor("9713000001", "0991234567", LocalDate.now().plusDays(1).toString()), "anterior a hoy");
        enviar("POST", "/api/conductores", conductor("9713000101", "0991234567", "1990-05-10")).andExpect(status().isCreated());
    }

    // ---------- vehiculos ----------

    private static String vehiculo(String placa, int km, int capacidad, int anio) {
        return """
                {"placa":"%s","marca":"Hino","modelo":"500","tipo":"Camión","anio":%d,"color":"Blanco",
                 "estado":"Disponible","kilometraje":%d,"capacidad":%d}
                """.formatted(placa, anio, km, capacidad);
    }

    @Test
    void vehiculoRechazaPlacaMalNumerosNegativosYFueraDeRango() throws Exception {
        rechaza("/api/vehiculos", vehiculo("ABC1234", 0, 5000, 2020), "ABC-1234");
        rechaza("/api/vehiculos", vehiculo("AB-12345", 0, 5000, 2020), "ABC-1234");
        rechaza("/api/vehiculos", vehiculo("VAL-1001", -5, 5000, 2020), "negativo");
        rechaza("/api/vehiculos", vehiculo("VAL-1001", 3_000_001, 5000, 2020), "3.000.000");
        rechaza("/api/vehiculos", vehiculo("VAL-1001", 0, 0, 2020), "mayor a 0");
        rechaza("/api/vehiculos", vehiculo("VAL-1001", 0, -100, 2020), "mayor a 0");
        rechaza("/api/vehiculos", vehiculo("VAL-1001", 0, 100_001, 2020), "100.000");
        rechaza("/api/vehiculos", vehiculo("VAL-1001", 0, 5000, 1970), "1980");
        enviar("POST", "/api/vehiculos", vehiculo("val-1002", 1200, 8000, 2021)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.placa").value("VAL-1002"));
    }

    @Test
    void editarUnVehiculoConPlacaAntiguaNoObligaACambiarla() throws Exception {
        Vehiculo viejo = vehiculoRepository.save(new Vehiculo("SYN-VAL-01", "Hino", "500", "Camión", 2019, "Blanco",
                EstadoVehiculo.DISPONIBLE, 1000, 5000, null, null));
        enviar("PUT", "/api/vehiculos/" + viejo.getId(), vehiculo("SYN-VAL-01", 2000, 5000, 2019)).andExpect(status().isOk());
    }

    // ---------- cargas, pedidos, viajes y mantenimientos ----------

    private Long clienteValido(String cedula) throws Exception {
        String body = enviar("POST", "/api/clientes", cliente(cedula, "0991234567", "Cliente " + cedula, null))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    @Test
    void cargaRechazaPesoCeroNegativoExcesivoYMismoOrigenDestino() throws Exception {
        Long clienteId = clienteValido("9714000001");
        String base = """
                {"descripcion":"Arroz","clienteId":%d,"tipo":"Granos","peso":%d,"origen":"%s","destino":"%s","estado":"Pendiente"}
                """;
        rechaza("/api/cargas", base.formatted(clienteId, 0, "Quito", "Loja"), "mayor a 0");
        rechaza("/api/cargas", base.formatted(clienteId, -20, "Quito", "Loja"), "mayor a 0");
        rechaza("/api/cargas", base.formatted(clienteId, 100_001, "Quito", "Loja"), "100.000");
        rechaza("/api/cargas", base.formatted(clienteId, 500, "Quito", "quito"), "no pueden ser el mismo");
        enviar("POST", "/api/cargas", base.formatted(clienteId, 500, "Quito", "Loja")).andExpect(status().isCreated());
    }

    @Test
    void mantenimientoRechazaCostoNegativoDemasiadosDecimalesYProximoAnterior() throws Exception {
        String body = enviar("POST", "/api/vehiculos", vehiculo("VAL-2001", 0, 5000, 2020))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long vehiculoId = objectMapper.readTree(body).get("id").asLong();
        String base = """
                {"vehiculoId":%d,"tipo":"Preventivo","fecha":"2026-06-01","kilometraje":%d,"costo":%s,%s"descripcion":"Cambio de aceite"}
                """;
        rechaza("/api/mantenimientos", base.formatted(vehiculoId, 1000, "-1", ""), "negativo");
        rechaza("/api/mantenimientos", base.formatted(vehiculoId, -1, "10", ""), "negativo");
        rechaza("/api/mantenimientos", base.formatted(vehiculoId, 1000, "10.555", ""), "2 decimales");
        rechaza("/api/mantenimientos", base.formatted(vehiculoId, 1000, "1000000.01", ""), "1.000.000");
        rechaza("/api/mantenimientos", base.formatted(vehiculoId, 1000, "10", "\"proximoServicio\":\"2026-05-01\","), "posterior");
        enviar("POST", "/api/mantenimientos", base.formatted(vehiculoId, 1000, "85.50", "\"proximoServicio\":\"2026-09-01\","))
                .andExpect(status().isCreated());
    }

    // ---------- facturas y pagos ----------

    @Test
    void facturaYAbonoRechazanNegativosCeroYDecimalesDeMas() throws Exception {
        Long clienteId = clienteValido("9715000001");
        rechaza("/api/facturas", """
                {"clienteId":%d,"diasCredito":-1,"items":[{"viajeId":1,"monto":100}]}""".formatted(clienteId), "negativos");
        rechaza("/api/facturas", """
                {"clienteId":%d,"ivaPorcentaje":-15,"items":[{"viajeId":1,"monto":100}]}""".formatted(clienteId), "negativo");
        rechaza("/api/facturas", """
                {"clienteId":%d,"ivaPorcentaje":101,"items":[{"viajeId":1,"monto":100}]}""".formatted(clienteId), "100%");
        rechaza("/api/facturas", """
                {"clienteId":%d,"items":[{"viajeId":1,"monto":-50}]}""".formatted(clienteId), "mayor a 0");
        rechaza("/api/facturas", """
                {"clienteId":%d,"items":[{"viajeId":1,"monto":0}]}""".formatted(clienteId), "mayor a 0");
        rechaza("/api/facturas", """
                {"clienteId":%d,"items":[{"viajeId":1,"monto":10.999}]}""".formatted(clienteId), "2 decimales");
        rechaza("/api/facturas/pagos-cliente", """
                {"clienteId":%d,"monto":-10,"metodo":"Efectivo"}""".formatted(clienteId), "mayor a 0");
        rechaza("/api/facturas/pagos-cliente", """
                {"clienteId":%d,"monto":10,"metodo":"Efectivo","referencia":"%s"}""".formatted(clienteId, "R".repeat(121)), "120");
        rechaza("/api/facturas/1/pagos", """
                {"monto":-5,"metodo":"Efectivo"}""", "mayor a 0");
    }

    @Test
    void textoNoNumericoEnUnCampoNumericoDa400YNo500() throws Exception {
        enviar("POST", "/api/vehiculos", vehiculo("VAL-3001", 0, 5000, 2020).replace("\"kilometraje\":0", "\"kilometraje\":\"abc\""))
                .andExpect(status().isBadRequest());
    }
}
