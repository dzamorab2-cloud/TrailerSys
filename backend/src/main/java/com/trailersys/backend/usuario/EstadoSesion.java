package com.trailersys.backend.usuario;

/**
 * Datos de una cuenta que deciden si un JWT sigue siendo valido: que la
 * cuenta exista, este activa, conserve el mismo nombre y rol, y que la
 * version de sesion del token sea la actual (ver Usuario.cerrarSesiones()).
 */
public record EstadoSesion(Long id, String username, Rol rol, boolean activo, int versionSesion) {

    public boolean aceptaToken(String usernameToken, String rolToken, Integer versionToken) {
        return activo
                && versionToken != null && versionToken == versionSesion
                && username.equalsIgnoreCase(usernameToken)
                && rol.name().equals(rolToken);
    }
}
