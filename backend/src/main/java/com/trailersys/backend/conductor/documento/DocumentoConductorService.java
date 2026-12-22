package com.trailersys.backend.conductor.documento;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trailersys.backend.common.ConflictException;
import com.trailersys.backend.common.ResourceNotFoundException;
import com.trailersys.backend.conductor.Conductor;
import com.trailersys.backend.conductor.ConductorRepository;
import com.trailersys.backend.conductor.documento.DocumentoConductorDtos.DocumentoRequest;
import com.trailersys.backend.conductor.documento.DocumentoConductorDtos.DocumentoResponse;

/**
 * Documentos con vencimiento de cada conductor. Un tipo (certificado medico...) se
 * registra una sola vez por conductor: al renovarlo se editan las fechas y se
 * sube el archivo nuevo (la auditoria guarda el historial). "Otro documento"
 * se puede repetir, con su propio nombre.
 */
@Service
public class DocumentoConductorService {

    public static final long MAX_ARCHIVO = 10L * 1024 * 1024;
    private static final Set<String> TIPOS_ARCHIVO = Set.of("application/pdf", "image/jpeg", "image/png", "image/webp");

    private final DocumentoConductorRepository repository;
    private final DocumentoConductorArchivoRepository archivoRepository;
    private final ConductorRepository conductorRepository;
    private final int diasAviso;

    public DocumentoConductorService(DocumentoConductorRepository repository,
                                    DocumentoConductorArchivoRepository archivoRepository,
                                    ConductorRepository conductorRepository,
                                    @Value("${trailersys.documentos.dias-aviso:30}") int diasAviso) {
        this.repository = repository;
        this.archivoRepository = archivoRepository;
        this.conductorRepository = conductorRepository;
        this.diasAviso = diasAviso;
    }

    public int getDiasAviso() {
        return diasAviso;
    }

    /** "Certificado médico (venció 01/12/2026)" por cada documento del conductor vencido a esa fecha. */
    @Transactional(readOnly = true)
    public List<String> vencidosAl(Long conductorId, LocalDate fecha) {
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        return repository.findByConductor_IdOrderByFechaVencimientoAsc(conductorId).stream()
                .filter(d -> d.getFechaVencimiento().isBefore(fecha))
                .map(d -> TiposDocumentoConductor.etiqueta(d.getTipo(), d.getNombre()) + " (venció " + d.getFechaVencimiento().format(f) + ")")
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DocumentoResponse> listar(Long conductorId) {
        conductor(conductorId);
        LocalDate hoy = LocalDate.now();
        return repository.findByConductor_IdOrderByFechaVencimientoAsc(conductorId).stream()
                .map(d -> DocumentoResponse.from(d, hoy, diasAviso)).toList();
    }

    /** Vencidos y por vencer (dentro de los dias de aviso) de todos los conductores. */
    @Transactional(readOnly = true)
    public List<DocumentoResponse> alertas() {
        LocalDate hoy = LocalDate.now();
        return repository.vencenHasta(hoy.plusDays(diasAviso)).stream()
                .map(d -> DocumentoResponse.from(d, hoy, diasAviso)).toList();
    }

    @Transactional
    public DocumentoResponse crear(Long conductorId, DocumentoRequest request, String usuario) {
        Conductor conductor = conductor(conductorId);
        DocumentoConductor d = new DocumentoConductor(conductor, usuario);
        aplicar(d, request, conductorId, null);
        return DocumentoResponse.from(repository.save(d), LocalDate.now(), diasAviso);
    }

    @Transactional
    public DocumentoResponse actualizar(Long conductorId, Long id, DocumentoRequest request, String usuario) {
        DocumentoConductor d = buscar(conductorId, id);
        aplicar(d, request, conductorId, id);
        d.marcarActualizado(usuario);
        return DocumentoResponse.from(d, LocalDate.now(), diasAviso);
    }

    @Transactional
    public void eliminar(Long conductorId, Long id) {
        DocumentoConductor d = buscar(conductorId, id);
        archivoRepository.deleteByDocumento_Id(id);
        repository.delete(d);
    }

    /** Al eliminar un conductor se van sus documentos y archivos. */
    @Transactional
    public void eliminarDeConductor(Long conductorId) {
        for (DocumentoConductor d : repository.findByConductor_IdOrderByFechaVencimientoAsc(conductorId)) {
            archivoRepository.deleteByDocumento_Id(d.getId());
            repository.delete(d);
        }
        repository.flush();
    }

    @Transactional
    public DocumentoResponse subirArchivo(Long conductorId, Long id, String nombreOriginal, String tipoContenido,
                                          byte[] contenido, String usuario) {
        DocumentoConductor d = buscar(conductorId, id);
        if (contenido == null || contenido.length == 0 || contenido.length > MAX_ARCHIVO) {
            throw new IllegalArgumentException("El archivo debe pesar entre 1 byte y 10 MB.");
        }
        String tipo = tipoContenido == null ? "" : tipoContenido.toLowerCase();
        if (!TIPOS_ARCHIVO.contains(tipo) || !coincideConElContenido(tipo, contenido)) {
            throw new IllegalArgumentException("Solo se permiten archivos PDF, JPG, PNG o WEBP.");
        }
        String nombre = nombreOriginal == null || nombreOriginal.isBlank()
                ? "documento" : nombreOriginal.replaceAll("[\\r\\n\\\\/\"]", "_");
        if (nombre.length() > 200) nombre = nombre.substring(nombre.length() - 200);
        DocumentoConductorArchivo archivo = archivoRepository.findByDocumento_Id(id)
                .orElseGet(() -> new DocumentoConductorArchivo(d, contenido));
        archivo.setContenido(contenido);
        archivoRepository.save(archivo);
        d.setArchivo(nombre, tipo, (long) contenido.length);
        d.marcarActualizado(usuario);
        return DocumentoResponse.from(d, LocalDate.now(), diasAviso);
    }

    public record Archivo(String nombre, String tipo, byte[] contenido) {
    }

    @Transactional(readOnly = true)
    public Archivo archivo(Long conductorId, Long id) {
        DocumentoConductor d = buscar(conductorId, id);
        byte[] contenido = archivoRepository.findByDocumento_Id(id).map(DocumentoConductorArchivo::getContenido)
                .orElseThrow(() -> new ResourceNotFoundException("Este documento no tiene archivo adjunto."));
        return new Archivo(d.getArchivoNombre(), d.getArchivoTipo(), contenido);
    }

    // ------------------------------------------------------------------ privados

    private void aplicar(DocumentoConductor d, DocumentoRequest r, Long conductorId, Long idActual) {
        String tipo = r.tipo() == null ? null : r.tipo().trim().toUpperCase();
        if (!TiposDocumentoConductor.valido(tipo)) {
            throw new IllegalArgumentException("Tipo de documento inválido.");
        }
        String nombre = limpiar(r.nombre());
        if (TiposDocumentoConductor.OTRO.equals(tipo)) {
            if (nombre == null) {
                throw new IllegalArgumentException("Escribe el nombre del documento.");
            }
        } else {
            nombre = null;
            boolean repetido = idActual == null
                    ? repository.existsByConductor_IdAndTipo(conductorId, tipo)
                    : repository.existsByConductor_IdAndTipoAndIdNot(conductorId, tipo, idActual);
            if (repetido) {
                throw new ConflictException("Este conductor ya tiene registrado el documento \""
                        + TiposDocumentoConductor.etiqueta(tipo, null) + "\". Edítalo para renovarlo.");
            }
        }
        LocalDate hoy = LocalDate.now();
        if (r.fechaEmision() != null && r.fechaEmision().isAfter(hoy)) {
            throw new IllegalArgumentException("La fecha de emisión no puede ser futura.");
        }
        if (r.fechaEmision() != null && !r.fechaVencimiento().isAfter(r.fechaEmision())) {
            throw new IllegalArgumentException("El vencimiento debe ser posterior a la emisión.");
        }
        if (r.fechaVencimiento().isAfter(hoy.plusYears(20))) {
            throw new IllegalArgumentException("Revisa la fecha de vencimiento: es demasiado lejana.");
        }
        d.setTipo(tipo);
        d.setNombre(nombre);
        d.setNumero(limpiar(r.numero()));
        d.setFechaEmision(r.fechaEmision());
        d.setFechaVencimiento(r.fechaVencimiento());
        d.setObservacion(limpiar(r.observacion()));
    }

    /** El tipo declarado tiene que coincidir con los primeros bytes (evita subir otra cosa renombrada). */
    public static boolean coincideConElContenido(String tipo, byte[] b) {
        return switch (tipo) {
            case "application/pdf" -> b.length > 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F';
            case "image/png" -> b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
            case "image/jpeg" -> b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8;
            case "image/webp" -> b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                    && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
            default -> false;
        };
    }

    private Conductor conductor(Long id) {
        return conductorRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Conductor no encontrado: " + id));
    }

    private DocumentoConductor buscar(Long conductorId, Long id) {
        return repository.findById(id).filter(d -> d.getConductor().getId().equals(conductorId))
                .orElseThrow(() -> new ResourceNotFoundException("Documento no encontrado: " + id));
    }

    private static String limpiar(String texto) {
        if (texto == null) return null;
        String t = texto.trim().replaceAll("\\s+", " ");
        return t.isEmpty() ? null : t;
    }
}
