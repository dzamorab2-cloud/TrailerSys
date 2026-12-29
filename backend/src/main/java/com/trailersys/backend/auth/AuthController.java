package com.trailersys.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.trailersys.backend.common.ConflictException;
import com.trailersys.backend.common.CuentaBloqueadaException;
import com.trailersys.backend.security.JwtService;
import com.trailersys.backend.security.SesionService;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import java.security.Principal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /** Mismo limite que ya usa el conductor para su propia foto (ver ViajeConductorService). */
    private static final int LIMITE_FOTO_CARACTERES = 3_000_000;

    /**
     * Proteccion contra fuerza bruta, en dos niveles:
     * - LoginLimitador (en memoria, por IP): 5 fallos seguidos contra una
     *   cuenta desde una misma conexion la bloquean SOLO para esa conexion,
     *   y 10 fallos desde una IP bloquean esa IP. Asi nadie puede dejar
     *   afuera al administrador probando claves desde su propia conexion.
     * - Bloqueo de la cuenta para todos (Usuario.bloqueadoHasta), ahora con
     *   un umbral alto: solo salta ante un ataque repartido entre muchas IP.
     * Mientras dure un bloqueo ni siquiera se revisa la contraseña. Un login
     * correcto, o que un Administrador le resetee la contraseña desde
     * Configuracion, reinicia los contadores (ver UsuarioService.actualizar()).
     */
    private final int maxFallosCuenta;
    private final int minutosBloqueo;

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final SesionService sesionService;
    private final LoginLimitador limitador;

    private final boolean simulacionHabilitada;

    private final boolean demoHabilitada;

    public AuthController(UsuarioRepository usuarioRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                          SesionService sesionService, LoginLimitador limitador,
                          @Value("${trailersys.simulacion.habilitada:true}") boolean simulacionHabilitada,
                          @Value("${trailersys.demo.operacion-habilitada:true}") boolean demoHabilitada,
                          @Value("${trailersys.login.max-fallos-cuenta:30}") int maxFallosCuenta,
                          @Value("${trailersys.login.minutos-bloqueo:15}") int minutosBloqueo) {
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.sesionService = sesionService;
        this.limitador = limitador;
        this.maxFallosCuenta = maxFallosCuenta;
        this.minutosBloqueo = minutosBloqueo;
        this.simulacionHabilitada = simulacionHabilitada;
        this.demoHabilitada = demoHabilitada;
    }

    /**
     * Configuracion publica que el frontend necesita conocer (sin datos
     * sensibles): por ahora solo si la posicion de los vehiculos se simula
     * (desarrollo/demostracion) o solo se muestra la reportada por el
     * conductor (produccion).
     */
    @GetMapping("/config")
    public Map<String, Object> config() {
        return Map.of("simulacionHabilitada", simulacionHabilitada, "demoHabilitada", demoHabilitada);
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        String ip = http.getRemoteAddr();
        limitador.bloqueo(ip, request.username()).ifPresent(mensaje -> {
            throw new CuentaBloqueadaException(mensaje);
        });
        Usuario usuario = usuarioRepository.findByUsernameIgnoreCase(request.username())
                .filter(Usuario::isActivo)
                .orElse(null);
        if (usuario == null) {
            // Un usuario que no existe tambien cuenta para el limite por IP:
            // si no, se podrian probar nombres de usuario sin freno.
            limitador.registrarFallo(ip, request.username());
            throw new BadCredentialsException("Usuario o contraseña incorrectos.");
        }

        LocalDateTime ahora = LocalDateTime.now();
        if (usuario.getBloqueadoHasta() != null) {
            if (usuario.getBloqueadoHasta().isAfter(ahora)) {
                long minutosRestantes = Math.max(1, Duration.between(ahora, usuario.getBloqueadoHasta()).toMinutes());
                throw new CuentaBloqueadaException(
                        "Demasiados intentos fallidos. Vuelve a intentar en " + minutosRestantes
                                + (minutosRestantes == 1 ? " minuto." : " minutos."));
            }
            // El bloqueo ya vencio: se limpia para que este intento arranque con el contador en cero.
            usuario.setIntentosFallidos(0);
            usuario.setBloqueadoHasta(null);
        }

        if (!passwordEncoder.matches(request.password(), usuario.getPasswordHash())) {
            limitador.registrarFallo(ip, request.username());
            usuario.setIntentosFallidos(usuario.getIntentosFallidos() + 1);
            if (usuario.getIntentosFallidos() >= maxFallosCuenta) {
                usuario.setBloqueadoHasta(ahora.plusMinutes(minutosBloqueo));
            }
            usuarioRepository.save(usuario);
            throw new BadCredentialsException("Usuario o contraseña incorrectos.");
        }

        limitador.registrarExito(ip, request.username());
        if (usuario.getIntentosFallidos() > 0) {
            usuario.setIntentosFallidos(0);
            usuarioRepository.save(usuario);
        }

        String token = generarToken(usuario);
        LoginResponse response = new LoginResponse(
                token, usuario.getId(), usuario.getUsername(), usuario.getNombre(), usuario.getRol().name());
        return ResponseEntity.ok(response);
    }

    /**
     * /api/auth/** esta en permitAll (SecurityConfig), asi que esta ruta es
     * alcanzable sin token: si no hay autenticacion real (JwtAuthenticationFilter
     * no la establecio), el principal queda anonimo y se rechaza como 401.
     */
    @GetMapping("/me")
    public MeResponse me(Principal principal) {
        if (principal == null || "anonymousUser".equals(principal.getName())) {
            throw new BadCredentialsException("No autenticado.");
        }
        Usuario usuario = usuarioRepository.findByUsernameIgnoreCase(principal.getName())
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new BadCredentialsException("No autenticado."));
        return MeResponse.from(usuario);
    }

    /**
     * Cualquier usuario autenticado cambia SU PROPIA contrasena (nunca se
     * recibe un id: siempre es la cuenta del token). Exige la contrasena
     * actual para que un token robado o una sesion abierta olvidada no
     * baste para apoderarse de la cuenta. Una clave actual incorrecta se
     * responde con 409 (no 401) para que el frontend no cierre la sesion.
     */
    @PutMapping("/me/password")
    @Transactional
    public Map<String, String> cambiarPassword(@Valid @RequestBody CambiarPasswordRequest request,
                                                Principal principal) {
        if (principal == null || "anonymousUser".equals(principal.getName())) {
            throw new BadCredentialsException("No autenticado.");
        }
        Usuario usuario = usuarioRepository.findByUsernameIgnoreCase(principal.getName())
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new BadCredentialsException("No autenticado."));
        if (!passwordEncoder.matches(request.passwordActual(), usuario.getPasswordHash())) {
            throw new ConflictException("La contraseña actual no es correcta.");
        }
        if (passwordEncoder.matches(request.passwordNueva(), usuario.getPasswordHash())) {
            throw new ConflictException("La nueva contraseña debe ser distinta de la actual.");
        }
        usuario.setPasswordHash(passwordEncoder.encode(request.passwordNueva()));
        // Una clave nueva cierra todas las sesiones abiertas con la anterior
        // (por si alguien mas la conocia). La sesion desde donde se hizo el
        // cambio sigue: recibe un token nuevo con la version actual.
        usuario.cerrarSesiones();
        sesionService.invalidar(usuario.getId());
        return Map.of("token", generarToken(usuario));
    }

    private String generarToken(Usuario usuario) {
        return jwtService.generarToken(usuario.getId(), usuario.getUsername(), usuario.getRol().name(),
                usuario.getVersionSesion());
    }

    /**
     * Cualquier usuario autenticado puede subir su propia foto de perfil
     * (Dashboard de Administrador/Coordinador/Mantenimiento/Supervisor;
     * Conductor y Cliente tienen la suya en sus propios paquetes de
     * autoservicio) - nunca se recibe ni se confia en un id, siempre es la
     * cuenta del propio token.
     */
    @PutMapping("/me/foto")
    @Transactional
    public MeResponse actualizarFoto(@RequestBody ActualizarFotoRequest request, Principal principal) {
        if (principal == null || "anonymousUser".equals(principal.getName())) {
            throw new BadCredentialsException("No autenticado.");
        }
        Usuario usuario = usuarioRepository.findByUsernameIgnoreCase(principal.getName())
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new BadCredentialsException("No autenticado."));
        if (request.foto() != null && request.foto().length() > LIMITE_FOTO_CARACTERES) {
            throw new ConflictException("La foto supera el tamaño permitido.");
        }
        usuario.setFoto(request.foto());
        return MeResponse.from(usuario);
    }
}
