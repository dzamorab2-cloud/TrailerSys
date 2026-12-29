package com.trailersys.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.trailersys.backend.usuario.EstadoSesion;
import com.trailersys.backend.usuario.Rol;
import com.trailersys.backend.usuario.UsuarioRepository;

class SesionServiceTest {

    private final UsuarioRepository repo = mock(UsuarioRepository.class);
    private final SesionService service = new SesionService(repo, 60);

    @Test
    void variasPeticionesSeguidasConsultanLaBaseUnaSolaVez() {
        when(repo.buscarEstadoSesion(7L)).thenReturn(Optional.of(new EstadoSesion(7L, "ana", Rol.COORDINADOR, true, 0)));

        for (int i = 0; i < 5; i++) {
            assertThat(service.estado(7L)).isPresent();
        }

        verify(repo, times(1)).buscarEstadoSesion(7L);
    }

    @Test
    void invalidarObligaALeerElEstadoNuevoEnLaSiguientePeticion() {
        when(repo.buscarEstadoSesion(7L))
                .thenReturn(Optional.of(new EstadoSesion(7L, "ana", Rol.COORDINADOR, true, 0)))
                .thenReturn(Optional.of(new EstadoSesion(7L, "ana", Rol.COORDINADOR, true, 1)));
        assertThat(service.estado(7L).orElseThrow().versionSesion()).isZero();

        service.invalidar(7L);

        assertThat(service.estado(7L).orElseThrow().versionSesion()).isEqualTo(1);
    }

    @Test
    void invalidarTodoVaciaLaCacheDeTodasLasCuentas() {
        when(repo.buscarEstadoSesion(1L)).thenReturn(Optional.of(new EstadoSesion(1L, "a", Rol.SUPERVISOR, true, 0)));
        when(repo.buscarEstadoSesion(2L)).thenReturn(Optional.of(new EstadoSesion(2L, "b", Rol.SUPERVISOR, true, 0)));
        service.estado(1L);
        service.estado(2L);

        service.invalidarTodo();
        service.estado(1L);
        service.estado(2L);

        verify(repo, times(2)).buscarEstadoSesion(1L);
        verify(repo, times(2)).buscarEstadoSesion(2L);
    }

    @Test
    void elTokenSoloSirveConCuentaActivaMismoRolMismoNombreYVersionActual() {
        EstadoSesion estado = new EstadoSesion(1L, "Ana", Rol.COORDINADOR, true, 3);

        assertThat(estado.aceptaToken("ana", "COORDINADOR", 3)).isTrue();
        assertThat(estado.aceptaToken("ana", "COORDINADOR", 2)).isFalse();
        assertThat(estado.aceptaToken("ana", "COORDINADOR", null)).isFalse();
        assertThat(estado.aceptaToken("ana", "ADMINISTRADOR", 3)).isFalse();
        assertThat(estado.aceptaToken("otra", "COORDINADOR", 3)).isFalse();
        assertThat(new EstadoSesion(1L, "Ana", Rol.COORDINADOR, false, 3).aceptaToken("ana", "COORDINADOR", 3)).isFalse();
    }
}
