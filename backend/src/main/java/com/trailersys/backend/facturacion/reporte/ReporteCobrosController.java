package com.trailersys.backend.facturacion.reporte;

import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.trailersys.backend.facturacion.DocumentoPdfService;

/** Reporte de cobros para la oficina (mismos roles que ven Facturacion). */
@RestController
@RequestMapping("/api/reportes/cobros")
@PreAuthorize("hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR')")
public class ReporteCobrosController {

    private final ReporteCobrosService service;
    private final DocumentoPdfService pdfService;

    public ReporteCobrosController(ReporteCobrosService service, DocumentoPdfService pdfService) {
        this.service = service;
        this.pdfService = pdfService;
    }

    @GetMapping
    public ReporteCobros reporte(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) Long clienteId) {
        return service.generar(desde, hasta, clienteId);
    }

    @GetMapping("/pdf")
    public ResponseEntity<byte[]> pdf(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) Long clienteId) {
        ReporteCobros r = service.generar(desde, hasta, clienteId);
        return DocumentoPdfService.respuesta(pdfService.reporteCobros(r), "Reporte-cobros-" + LocalDate.now() + ".pdf");
    }
}
