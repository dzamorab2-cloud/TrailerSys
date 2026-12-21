package com.trailersys.backend.anticipo;

import java.security.Principal;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.trailersys.backend.anticipo.dto.AnticipoDtos.HabilitacionViaje;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ProformaResponse;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.RegistrarAnticipoRequest;

import jakarta.validation.Valid;

/** Autoservicio: el cliente ve sus proformas y reporta pagos; el conductor ve si su viaje puede salir. */
@RestController
public class MisProformasController {

    private final ProformaService service;

    public MisProformasController(ProformaService service) {
        this.service = service;
    }

    @GetMapping("/api/mis-proformas")
    @PreAuthorize("hasRole('CLIENTE')")
    public List<ProformaResponse> misProformas(Principal principal) {
        return service.misProformas(principal.getName());
    }

    @PostMapping("/api/mis-proformas/{id}/pagos")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CLIENTE')")
    public ProformaResponse reportarPago(@PathVariable Long id, @Valid @RequestBody RegistrarAnticipoRequest request,
                                         Principal principal) {
        return service.reportarPago(principal.getName(), id, request);
    }

    @GetMapping("/api/mis-proformas/anticipos/{anticipoId}/comprobante")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, String> comprobante(@PathVariable Long anticipoId, Principal principal) {
        return Map.of("imagen", service.comprobante(anticipoId, principal.getName(), true));
    }

    @GetMapping("/api/mis-viajes/{viajeId}/habilitacion")
    @PreAuthorize("hasRole('CONDUCTOR')")
    public HabilitacionViaje habilitacion(@PathVariable Long viajeId, Principal principal) {
        return service.habilitacionParaConductor(viajeId, principal.getName());
    }
}
