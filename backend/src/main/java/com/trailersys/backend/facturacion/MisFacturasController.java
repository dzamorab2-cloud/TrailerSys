package com.trailersys.backend.facturacion;

import java.security.Principal;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.trailersys.backend.facturacion.dto.FacturaResponse;

/** Autoservicio del Cliente: consulta de sus propias facturas y saldos. */
@RestController
@RequestMapping("/api/mis-facturas")
@PreAuthorize("hasRole('CLIENTE')")
public class MisFacturasController {

    private final FacturacionService service;
    private final DocumentoPdfService pdfService;

    public MisFacturasController(FacturacionService service, DocumentoPdfService pdfService) {
        this.service = service;
        this.pdfService = pdfService;
    }

    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id, Principal principal) {
        FacturaResponse f = service.obtenerDeCliente(principal.getName(), id);
        return DocumentoPdfService.respuesta(pdfService.factura(f), "Factura-" + f.numero() + ".pdf");
    }

    @GetMapping
    public List<FacturaResponse> listar(Principal principal) {
        return service.misFacturas(principal.getName());
    }
}
