package com.trailersys.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * Arranca la app como en produccion (Render + Neon) sobre un PostgreSQL 17
 * real y VACIO: Flyway crea el esquema con db/migration/V1 y Hibernate solo
 * valida (ddl-auto=validate). Si alguien cambia una entidad sin agregar su
 * script V2, V3..., esta prueba falla aqui y no el dia de publicar.
 * No necesita Docker ni toca la base "trailersys" de la PC: el PostgreSQL de
 * prueba vive en una carpeta temporal y se borra al terminar.
 */
@SpringBootTest
@AutoConfigureMockMvc
class EsquemaProduccionTest {

    private static final EmbeddedPostgres POSTGRES = iniciar();

    private static EmbeddedPostgres iniciar() {
        try {
            return EmbeddedPostgres.builder().start();
        } catch (IOException error) {
            throw new IllegalStateException("No se pudo iniciar el PostgreSQL de prueba", error);
        }
    }

    @DynamicPropertySource
    static void baseDeProduccion(DynamicPropertyRegistry registro) {
        registro.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registro.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registro.add("spring.datasource.username", () -> "postgres");
        registro.add("spring.datasource.password", () -> "");
        registro.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.PostgreSQLDialect");
        // Lo mismo que application-prod.properties
        registro.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registro.add("spring.flyway.enabled", () -> "true");
        registro.add("spring.flyway.baseline-on-migrate", () -> "true");
        registro.add("spring.flyway.baseline-version", () -> "1");
        registro.add("trailersys.demo.sembrar", () -> "false");
        registro.add("trailersys.demo.operacion-habilitada", () -> "false");
        registro.add("trailersys.simulacion.habilitada", () -> "false");
        registro.add("trailersys.admin-inicial.usuario", () -> "jefeesquema");
        registro.add("trailersys.admin-inicial.password", () -> "ClaveEsquema2026");
        registro.add("trailersys.admin-inicial.correo", () -> "jefe@empresa.ec");
    }

    @AfterAll
    static void apagar() throws IOException {
        POSTGRES.close();
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mockMvc;

    @Test
    void flywayCreaElEsquemaYHibernateLoValidaSinCambiarNada() {
        List<String> versiones = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);
        assertThat(versiones).containsExactly("1");

        Integer tablas = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'",
                Integer.class);
        // 23 tablas de la app + auditoria + historial de Flyway
        assertThat(tablas).isEqualTo(25);
    }

    @Test
    void lasTablasPrincipalesYLasDeFacturacionTienenAuditoria() {
        List<String> auditadas = jdbc.queryForList(
                "SELECT c.relname FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid "
                        + "WHERE t.tgname = 'trg_auditar' ORDER BY 1", String.class);
        assertThat(auditadas).contains("usuarios", "viajes", "facturas", "pagos", "proformas", "anticipos")
                .hasSize(16);
    }

    @Test
    void elAdministradorInicialEntraYLaAuditoriaNoGuardaLaContrasena() throws Exception {
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"jefeesquema\",\"password\":\"ClaveEsquema2026\"}"))
                .andExpect(status().isOk());

        Integer filas = jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE tabla = 'usuarios' AND datos_nuevos ->> 'username' = 'jefeesquema'",
                Integer.class);
        assertThat(filas).isPositive();
        Integer conHash = jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE tabla = 'usuarios' AND "
                        + "(datos_nuevos -> 'password_hash' IS NOT NULL OR datos_anteriores -> 'password_hash' IS NOT NULL)",
                Integer.class);
        assertThat(conHash).isZero();
    }
}
