package com.trailersys.backend.vehiculo.combustible;

import java.io.IOException;
import java.security.Principal;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.CargaRequest;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.CargaResponse;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.CombustibleVehiculo;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.ResumenFlota;

import jakarta.validation.Valid;

/**
 * Control de combustible. Consultan los roles que ven la flota; registran
 * cargas administracion, coordinacion y mantenimiento.
 */
@RestController
public class CombustibleController {

    private static final String CONSULTAR = "hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR','MANTENIMIENTO')";
    private static final String GESTIONAR = "hasAnyRole('ADMINISTRADOR','COORDINADOR','MANTENIMIENTO')";

    private final CombustibleService service;

    public CombustibleController(CombustibleService service) {
        this.service = service;
    }

    @GetMapping("/api/combustible/resumen")
    @PreAuthorize(CONSULTAR)
    public ResumenFlota resumen() {
        return service.resumenFlota();
    }

    @GetMapping("/api/vehiculos/{vehiculoId}/combustible")
    @PreAuthorize(CONSULTAR)
    public CombustibleVehiculo listar(@PathVariable Long vehiculoId) {
        return service.deVehiculo(vehiculoId);
    }

    @PostMapping("/api/vehiculos/{vehiculoId}/combustible")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(GESTIONAR)
    public CargaResponse crear(@PathVariable Long vehiculoId, @Valid @RequestBody CargaRequest request, Principal principal) {
        return service.crear(vehiculoId, request, principal.getName());
    }

    @PutMapping("/api/vehiculos/{vehiculoId}/combustible/{id}")
    @PreAuthorize(GESTIONAR)
    public CargaResponse actualizar(@PathVariable Long vehiculoId, @PathVariable Long id,
                                    @Valid @RequestBody CargaRequest request, Principal principal) {
        return service.actualizar(vehiculoId, id, request, principal.getName());
    }

    @DeleteMapping("/api/vehiculos/{vehiculoId}/combustible/{id}")
    @PreAuthorize(GESTIONAR)
    public ResponseEntity<Void> eliminar(@PathVariable Long vehiculoId, @PathVariable Long id) {
        service.eliminar(vehiculoId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/api/vehiculos/{vehiculoId}/combustible/{id}/recibo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(GESTIONAR)
    public CargaResponse subirRecibo(@PathVariable Long vehiculoId, @PathVariable Long id,
                                     @RequestPart MultipartFile archivo) throws IOException {
        if (archivo.getSize() > CombustibleService.MAX_RECIBO) {
            throw new IllegalArgumentException("El recibo debe pesar entre 1 byte y 10 MB.");
        }
        return service.subirRecibo(vehiculoId, id, archivo.getOriginalFilename(), archivo.getContentType(), archivo.getBytes());
    }

    @GetMapping("/api/vehiculos/{vehiculoId}/combustible/{id}/recibo")
    @PreAuthorize(CONSULTAR)
    public ResponseEntity<byte[]> recibo(@PathVariable Long vehiculoId, @PathVariable Long id) {
        CombustibleService.Recibo r = service.recibo(vehiculoId, id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(r.tipo()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(r.nombre()).build().toString())
                .body(r.contenido());
    }
}
