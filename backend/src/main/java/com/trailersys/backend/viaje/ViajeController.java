package com.trailersys.backend.viaje;

import java.security.Principal;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.trailersys.backend.viaje.dto.ConfirmarEntregaRequest;
import com.trailersys.backend.viaje.dto.ValidarEntregaRequest;
import com.trailersys.backend.viaje.dto.ViajeRequest;
import com.trailersys.backend.viaje.dto.ViajeResponse;

import jakarta.validation.Valid;

/**
 * Superficie interna de viajes para Administrador, Coordinador y Supervisor.
 * Administrador y Coordinador gestionan (crear/editar/eliminar); Supervisor
 * consulta en modo solo lectura.
 *
 * El rol CONDUCTOR NO entra aqui: su "Mis viajes" usa
 * {@code /api/mis-viajes/**} (ViajeConductorController), que acota cada
 * operacion al conductor autenticado. Estos endpoints, en cambio, no filtran
 * por conductor y {@code GET /api/viajes} devuelve el catalogo completo, asi
 * que dejar entrar a CONDUCTOR exponia toda la flota (y datos personales de
 * otros conductores) via API directa aunque su interfaz no muestre el modulo.
 */
@RestController
@RequestMapping("/api/viajes")
public class ViajeController {

    private static final String PUEDE_CONSULTAR = "hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR')";
    private static final String PUEDE_GESTIONAR = "hasAnyRole('ADMINISTRADOR','COORDINADOR')";

    private final ViajeService service;

    public ViajeController(ViajeService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize(PUEDE_CONSULTAR)
    public List<ViajeResponse> listar(
            @RequestParam(required = false) String estado,
            @RequestParam(required = false) String search) {
        EstadoViaje estadoFiltro = estado == null || estado.isBlank() ? null : EstadoViaje.desdeEtiqueta(estado);
        return service.listar(estadoFiltro, search).stream().map(ViajeResponse::from).toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize(PUEDE_CONSULTAR)
    public ViajeResponse obtener(@PathVariable Long id) {
        return ViajeResponse.from(service.obtener(id));
    }

    @GetMapping("/por-carga/{cargaId}")
    @PreAuthorize(PUEDE_CONSULTAR)
    public ResponseEntity<ViajeResponse> obtenerPorCarga(@PathVariable Long cargaId) {
        return service.buscarUltimoPorCarga(cargaId)
                .map(viaje -> ResponseEntity.ok(ViajeResponse.from(viaje)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping
    @PreAuthorize(PUEDE_GESTIONAR)
    public ResponseEntity<ViajeResponse> crear(@Valid @RequestBody ViajeRequest request, Principal principal) {
        Viaje creado = service.crear(request, principal.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(ViajeResponse.from(creado));
    }

    @PutMapping("/{id}")
    @PreAuthorize(PUEDE_GESTIONAR)
    public ViajeResponse actualizar(@PathVariable Long id, @Valid @RequestBody ViajeRequest request,
                                    Principal principal) {
        return ViajeResponse.from(service.actualizar(id, request, principal.getName()));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(PUEDE_GESTIONAR)
    public ResponseEntity<Void> eliminar(@PathVariable Long id) {
        service.eliminar(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * El conductor confirma que la carga llego a destino. Cierra el viaje
     * (pasa a Finalizado) y queda registrado quien confirmo y cuando.
     */
    @PostMapping("/{id}/confirmar-entrega")
    @PreAuthorize("hasAnyRole('CONDUCTOR','ADMINISTRADOR')")
    public ViajeResponse confirmarEntrega(@PathVariable Long id, @RequestBody(required = false) ConfirmarEntregaRequest request,
                                           Principal principal) {
        String observacion = request != null ? request.observacion() : null;
        return ViajeResponse.from(service.confirmarEntrega(id, observacion, principal.getName()));
    }

    /**
     * El supervisor valida una entrega ya confirmada por el conductor. Es
     * un registro de auditoria aparte, no vuelve a cambiar el estado.
     */
    @PostMapping("/{id}/validar-entrega")
    @PreAuthorize("hasAnyRole('SUPERVISOR','ADMINISTRADOR')")
    public ViajeResponse validarEntrega(@PathVariable Long id, @RequestBody(required = false) ValidarEntregaRequest request,
                                         Principal principal) {
        String observacion = request != null ? request.observacion() : null;
        return ViajeResponse.from(service.validarEntrega(id, observacion, principal.getName()));
    }

    /**
     * Cierra un viaje En Curso (pasa a Finalizado) una vez que su llegada
     * ya fue confirmada Y el cliente ya reviso la carga sin dejar un
     * reclamo sin resolver. Mismo permiso que crear/editar/eliminar viajes:
     * es una accion de gestion, no de auditoria (a diferencia de
     * validar-entrega, exclusiva de Supervisor).
     */
    @PostMapping("/{id}/finalizar")
    @PreAuthorize(PUEDE_GESTIONAR)
    public ViajeResponse finalizar(@PathVariable Long id, Principal principal) {
        return ViajeResponse.from(service.finalizarViaje(id, principal.getName()));
    }
}
