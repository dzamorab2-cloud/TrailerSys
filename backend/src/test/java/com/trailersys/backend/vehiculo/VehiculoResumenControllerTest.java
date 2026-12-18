package com.trailersys.backend.vehiculo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trailersys.backend.mantenimiento.Mantenimiento;
import com.trailersys.backend.mantenimiento.MantenimientoRepository;
import com.trailersys.backend.mantenimiento.TipoMantenimiento;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

/** GET /api/vehiculos/resumen y /api/vehiculos/mantenimiento (pantalla de Vehiculos). */
@SpringBootTest
@AutoConfigureMockMvc
class VehiculoResumenControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UsuarioRepository usuarioRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private VehiculoRepository vehiculoRepository;
    @Autowired private MantenimientoRepository mantenimientoRepository;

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

    private JsonNode getJson(String url, String token) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void resumenCuentaEstadosYServiciosVencidosOProximos() throws Exception {
        String token = tokenPara("adminvehresumen", Rol.ADMINISTRADOR);
        JsonNode antes = getJson("/api/vehiculos/resumen", token);

        Vehiculo vencido = vehiculoRepository.save(new Vehiculo(
                "VRS-0001", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 1000, 10, null, null));
        Vehiculo proximo = vehiculoRepository.save(new Vehiculo(
                "VRS-0002", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.FUERA_DE_SERVICIO, 3000, 10, null, null));
        mantenimientoRepository.save(new Mantenimiento(vencido, TipoMantenimiento.PREVENTIVO,
                LocalDate.now().minusDays(60), 900, 100.0, LocalDate.now().minusDays(5), "Prueba"));
        mantenimientoRepository.save(new Mantenimiento(proximo, TipoMantenimiento.CORRECTIVO,
                LocalDate.now().minusDays(10), 2900, 100.0, LocalDate.now().plusDays(10), "Prueba"));

        JsonNode despues = getJson("/api/vehiculos/resumen", token);
        assertThat(despues.get("total").asLong() - antes.get("total").asLong()).isEqualTo(2);
        assertThat(despues.get("disponibles").asLong() - antes.get("disponibles").asLong()).isEqualTo(1);
        assertThat(despues.get("fueraServicio").asLong() - antes.get("fueraServicio").asLong()).isEqualTo(1);
        assertThat(despues.get("serviciosVencidos").asLong() - antes.get("serviciosVencidos").asLong()).isEqualTo(1);
        assertThat(despues.get("serviciosProximos").asLong() - antes.get("serviciosProximos").asLong()).isEqualTo(1);
    }

    @Test
    void mantenimientoDevuelveUltimoYProximoServicioPorVehiculo() throws Exception {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo(
                "VRS-0003", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 5000, 10, null, null));
        Vehiculo sinServicios = vehiculoRepository.save(new Vehiculo(
                "VRS-0004", "Marca", "Modelo", "Tipo", 2020, "Rojo", EstadoVehiculo.DISPONIBLE, 5000, 10, null, null));
        mantenimientoRepository.save(new Mantenimiento(vehiculo, TipoMantenimiento.PREVENTIVO,
                LocalDate.now().minusDays(90), 1000, 50.0, LocalDate.now().minusDays(30), "Viejo"));
        mantenimientoRepository.save(new Mantenimiento(vehiculo, TipoMantenimiento.CORRECTIVO,
                LocalDate.now().minusDays(3), 4800, 80.0, LocalDate.now().plusDays(40), "Nuevo"));

        String token = tokenPara("mantvehresumen", Rol.MANTENIMIENTO);
        JsonNode lista = getJson("/api/vehiculos/mantenimiento?ids=" + vehiculo.getId() + "," + sinServicios.getId() + ",abc", token);

        assertThat(lista).hasSize(1);
        JsonNode item = lista.get(0);
        assertThat(item.get("vehiculoId").asLong()).isEqualTo(vehiculo.getId());
        assertThat(item.get("ultimoMantenimiento").asText()).isEqualTo(LocalDate.now().minusDays(3).toString());
        assertThat(item.get("ultimoTipo").asText()).isEqualTo("CORRECTIVO");
        assertThat(item.get("proximoServicio").asText()).isEqualTo(LocalDate.now().plusDays(40).toString());
        assertThat(item.get("mantenimientos").asLong()).isEqualTo(2);
    }

    @Test
    void mantenimientoSinIdsDevuelveListaVacia() throws Exception {
        assertThat(getJson("/api/vehiculos/mantenimiento", tokenPara("adminvehresumen2", Rol.ADMINISTRADOR))).isEmpty();
    }

    @Test
    void conductorNoPuedeVerElResumenDeLaFlota() throws Exception {
        String token = tokenPara("conductorvehresumen", Rol.CONDUCTOR);
        mockMvc.perform(get("/api/vehiculos/resumen").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }
}
