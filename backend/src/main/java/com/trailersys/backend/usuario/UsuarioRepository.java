package com.trailersys.backend.usuario;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UsuarioRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByUsernameIgnoreCase(String username);

    boolean existsByUsernameIgnoreCase(String username);

    long countByRolAndActivoTrue(Rol rol);

    /** Para impedir que dos cuentas de usuario queden vinculadas al mismo Cliente/Conductor (ver UsuarioService). */
    Optional<Usuario> findByClienteId(Long clienteId);

    Optional<Usuario> findByConductorId(Long conductorId);

    /**
     * Lo minimo que JwtAuthenticationFilter necesita en cada peticion. Es una
     * proyeccion a proposito: cargar la entidad completa traeria tambien la
     * foto de perfil (hasta ~3 MB en base64) en cada llamada a la API.
     */
    @Query("select new com.trailersys.backend.usuario.EstadoSesion(u.id, u.username, u.rol, u.activo, u.versionSesion) "
            + "from Usuario u where u.id = :id")
    Optional<EstadoSesion> buscarEstadoSesion(@Param("id") Long id);

    /** "Cerrar todas las sesiones": sube la version de todas las cuentas menos la indicada. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Usuario u set u.versionSesion = u.versionSesion + 1 where u.id <> :id")
    int cerrarSesionesExcepto(@Param("id") Long id);
}
