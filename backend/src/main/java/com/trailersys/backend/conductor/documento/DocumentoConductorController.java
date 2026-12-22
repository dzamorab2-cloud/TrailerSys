package com.trailersys.backend.conductor.documento;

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

import com.trailersys.backend.conductor.documento.DocumentoConductorDtos.DocumentoRequest;
import com.trailersys.backend.conductor.documento.DocumentoConductorDtos.DocumentoResponse;

import jakarta.validation.Valid;

/**
 * Documentos con vencimiento de los conductores (certificado medico, examen
 * psicosensometrico, record policial...). Los gestionan administracion y
 * coordinacion, que son quienes administran a los conductores.
 */
@RestController
public class DocumentoConductorController {

    private static final String CONSULTAR = "hasAnyRole('ADMINISTRADOR','COORDINADOR')";
    private static final String GESTIONAR = "hasAnyRole('ADMINISTRADOR','COORDINADOR')";

    private final DocumentoConductorService service;

    public DocumentoConductorController(DocumentoConductorService service) {
        this.service = service;
    }

    @GetMapping("/api/conductores-documentos/tipos")
    @PreAuthorize(CONSULTAR)
    public Map<String, Object> tipos() {
        return Map.of("tipos", TiposDocumentoConductor.ETIQUETAS, "diasAviso", service.getDiasAviso());
    }

    @GetMapping("/api/conductores-documentos/alertas")
    @PreAuthorize(CONSULTAR)
    public List<DocumentoResponse> alertas() {
        return service.alertas();
    }

    @GetMapping("/api/conductores/{conductorId}/documentos")
    @PreAuthorize(CONSULTAR)
    public List<DocumentoResponse> listar(@PathVariable Long conductorId) {
        return service.listar(conductorId);
    }

    @PostMapping("/api/conductores/{conductorId}/documentos")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(GESTIONAR)
    public DocumentoResponse crear(@PathVariable Long conductorId, @Valid @RequestBody DocumentoRequest request,
                                   Principal principal) {
        return service.crear(conductorId, request, principal.getName());
    }

    @PutMapping("/api/conductores/{conductorId}/documentos/{id}")
    @PreAuthorize(GESTIONAR)
    public DocumentoResponse actualizar(@PathVariable Long conductorId, @PathVariable Long id,
                                        @Valid @RequestBody DocumentoRequest request, Principal principal) {
        return service.actualizar(conductorId, id, request, principal.getName());
    }

    @DeleteMapping("/api/conductores/{conductorId}/documentos/{id}")
    @PreAuthorize(GESTIONAR)
    public ResponseEntity<Void> eliminar(@PathVariable Long conductorId, @PathVariable Long id) {
        service.eliminar(conductorId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/api/conductores/{conductorId}/documentos/{id}/archivo",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(GESTIONAR)
    public DocumentoResponse subirArchivo(@PathVariable Long conductorId, @PathVariable Long id,
                                          @RequestPart MultipartFile archivo, Principal principal) throws IOException {
        if (archivo.getSize() > DocumentoConductorService.MAX_ARCHIVO) {
            throw new IllegalArgumentException("El archivo debe pesar entre 1 byte y 10 MB.");
        }
        return service.subirArchivo(conductorId, id, archivo.getOriginalFilename(), archivo.getContentType(),
                archivo.getBytes(), principal.getName());
    }

    @GetMapping("/api/conductores/{conductorId}/documentos/{id}/archivo")
    @PreAuthorize(CONSULTAR)
    public ResponseEntity<byte[]> archivo(@PathVariable Long conductorId, @PathVariable Long id) {
        DocumentoConductorService.Archivo a = service.archivo(conductorId, id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(a.tipo()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(a.nombre()).build().toString())
                .body(a.contenido());
    }
}
