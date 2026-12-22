package com.trailersys.backend.anticipo;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.trailersys.backend.anticipo.dto.AnticipoDtos.MotivoRequest;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ProformaResponse;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ProformaValorRequest;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.RegistrarAnticipoRequest;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ResumenAnticipo;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.SaldoAFavor;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ValorSugerido;

import com.trailersys.backend.facturacion.DocumentoPdfService;

import jakarta.validation.Valid;

/**
 * Proformas y anticipos para la oficina. Administracion y coordinacion los
 * gestionan; supervision solo los consulta. Autorizar una salida sin anticipo
 * es exclusivo del administrador.
 */
@RestController
@RequestMapping("/api/proformas")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR')")
public class ProformaController {

    private final ProformaService service;

    private final DocumentoPdfService pdfService;

    public ProformaController(ProformaService service, DocumentoPdfService pdfService) {
        this.service = service;
        this.pdfService = pdfService;
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id) {
        ProformaResponse p = service.obtener(id);
        return DocumentoPdfService.respuesta(pdfService.proforma(p), "Proforma-" + p.numero() + ".pdf");
    }

    @GetMapping
    public List<ProformaResponse> listar(@RequestParam(required = false) Long clienteId,
                                         @RequestParam(required = false) String estado) {
        return service.listar(clienteId, estado);
    }

    @GetMapping("/sugerido")
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
    public ValorSugerido sugerido(@RequestParam(required = false) BigDecimal km,
                                  @RequestParam(required = false) Integer pesoKg) {
        return service.sugerir(km, pesoKg);
    }

    @GetMapping("/configuracion")
    public Map<String, Object> configuracion() {
        return Map.of("exigirValor", service.isExigirValor(), "porVerificar", service.contarPorVerificar());
    }

    @GetMapping("/resumen")
    public List<ResumenAnticipo> resumen(@RequestParam List<Long> viajeIds) {
        return service.resumen(viajeIds);
    }

    @GetMapping("/por-viaje/{viajeId}")
    public ResponseEntity<ProformaResponse> porViaje(@PathVariable Long viajeId) {
        ProformaResponse r = service.obtenerPorViaje(viajeId);
        return r == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(r);
    }

    @GetMapping("/saldo-a-favor/{clienteId}")
    public SaldoAFavor saldoAFavor(@PathVariable Long clienteId) {
        return service.saldoAFavor(clienteId);
    }

    @GetMapping("/{id}")
    public ProformaResponse obtener(@PathVariable Long id) {
        return service.obtener(id);
    }

    @PutMapping("/{id}/valor")
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
    public ProformaResponse actualizarValor(@PathVariable Long id, @Valid @RequestBody ProformaValorRequest request) {
        return service.actualizarValor(id, request.subtotal());
    }

    @PostMapping("/{id}/anticipos")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
    public ProformaResponse registrarAnticipo(@PathVariable Long id, @Valid @RequestBody RegistrarAnticipoRequest request,
                                              Principal principal) {
        return service.registrarAnticipo(id, request, principal.getName());
    }

    @PostMapping("/anticipos/{anticipoId}/confirmar")
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
    public ProformaResponse confirmar(@PathVariable Long anticipoId, Principal principal) {
        return service.confirmarAnticipo(anticipoId, principal.getName());
    }

    @PostMapping("/anticipos/{anticipoId}/rechazar")
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
    public ProformaResponse rechazar(@PathVariable Long anticipoId, @Valid @RequestBody MotivoRequest request,
                                     Principal principal) {
        return service.rechazarAnticipo(anticipoId, request.motivo(), principal.getName());
    }

    @PostMapping("/anticipos/{anticipoId}/anular")
    @PreAuthorize("hasRole('ADMINISTRADOR')")
    public ProformaResponse anular(@PathVariable Long anticipoId, @Valid @RequestBody MotivoRequest request,
                                   Principal principal) {
        return service.anularAnticipo(anticipoId, request.motivo(), principal.getName());
    }

    @GetMapping("/anticipos/{anticipoId}/comprobante")
    public Map<String, String> comprobante(@PathVariable Long anticipoId, Principal principal) {
        return Map.of("imagen", service.comprobante(anticipoId, principal.getName(), false));
    }

    @PostMapping("/{id}/autorizar-salida")
    @PreAuthorize("hasRole('ADMINISTRADOR')")
    public ProformaResponse autorizarSalida(@PathVariable Long id, @Valid @RequestBody MotivoRequest request,
                                            Principal principal) {
        return service.autorizarSinAnticipo(id, request.motivo(), principal.getName());
    }

    @PostMapping("/{id}/aplicar-saldo-a-favor")
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
    public ProformaResponse aplicarSaldoAFavor(@PathVariable Long id, Principal principal) {
        return service.aplicarSaldoAFavor(id, principal.getName());
    }

    @PostMapping("/{id}/facturar")
    @PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR')")
    public ProformaResponse facturar(@PathVariable Long id, Principal principal) {
        return service.facturar(id, principal.getName());
    }
}
