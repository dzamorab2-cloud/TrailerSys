package com.trailersys.backend.vehiculo.documento;

import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;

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

import com.trailersys.backend.vehiculo.documento.DocumentoVehiculoDtos.DocumentoRequest;
import com.trailersys.backend.vehiculo.documento.DocumentoVehiculoDtos.DocumentoResponse;

import jakarta.validation.Valid;

/**
 * Documentos con vencimiento de los camiones. Consultan los roles que ven la
 * flota; registran, renuevan y adjuntan el archivo administracion,
 * coordinacion y mantenimiento.
 */
@RestController
public class DocumentoVehiculoController {

    private static final String CONSULTAR = "hasAnyRole('ADMINISTRADOR','COORDINADOR','SUPERVISOR','MANTENIMIENTO')";
    private static final String GESTIONAR = "hasAnyRole('ADMINISTRADOR','COORDINADOR','MANTENIMIENTO')";

    private final DocumentoVehiculoService service;

    public DocumentoVehiculoController(DocumentoVehiculoService service) {
        this.service = service;
    }

    @GetMapping("/api/vehiculos-documentos/tipos")
    @PreAuthorize(CONSULTAR)
    public Map<String, Object> tipos() {
        return Map.of("tipos", TiposDocumento.ETIQUETAS, "diasAviso", service.getDiasAviso());
    }

    @GetMapping("/api/vehiculos-documentos/alertas")
    @PreAuthorize(CONSULTAR)
    public List<DocumentoResponse> alertas() {
        return service.alertas();
    }

    @GetMapping("/api/vehiculos/{vehiculoId}/documentos")
    @PreAuthorize(CONSULTAR)
    public List<DocumentoResponse> listar(@PathVariable Long vehiculoId) {
        return service.listar(vehiculoId);
    }

    @PostMapping("/api/vehiculos/{vehiculoId}/documentos")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(GESTIONAR)
    public DocumentoResponse crear(@PathVariable Long vehiculoId, @Valid @RequestBody DocumentoRequest request,
                                   Principal principal) {
        return service.crear(vehiculoId, request, principal.getName());
    }

    @PutMapping("/api/vehiculos/{vehiculoId}/documentos/{id}")
    @PreAuthorize(GESTIONAR)
    public DocumentoResponse actualizar(@PathVariable Long vehiculoId, @PathVariable Long id,
                                        @Valid @RequestBody DocumentoRequest request, Principal principal) {
        return service.actualizar(vehiculoId, id, request, principal.getName());
    }

    @DeleteMapping("/api/vehiculos/{vehiculoId}/documentos/{id}")
    @PreAuthorize(GESTIONAR)
    public ResponseEntity<Void> eliminar(@PathVariable Long vehiculoId, @PathVariable Long id) {
        service.eliminar(vehiculoId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/api/vehiculos/{vehiculoId}/documentos/{id}/archivo",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(GESTIONAR)
    public DocumentoResponse subirArchivo(@PathVariable Long vehiculoId, @PathVariable Long id,
                                          @RequestPart MultipartFile archivo, Principal principal) throws IOException {
        if (archivo.getSize() > DocumentoVehiculoService.MAX_ARCHIVO) {
            throw new IllegalArgumentException("El archivo debe pesar entre 1 byte y 10 MB.");
        }
        return service.subirArchivo(vehiculoId, id, archivo.getOriginalFilename(), archivo.getContentType(),
                archivo.getBytes(), principal.getName());
    }

    @GetMapping("/api/vehiculos/{vehiculoId}/documentos/{id}/archivo")
    @PreAuthorize(CONSULTAR)
    public ResponseEntity<byte[]> archivo(@PathVariable Long vehiculoId, @PathVariable Long id) {
        DocumentoVehiculoService.Archivo a = service.archivo(vehiculoId, id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(a.tipo()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(a.nombre()).build().toString())
                .body(a.contenido());
    }
}
