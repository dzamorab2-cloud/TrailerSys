package com.trailersys.backend.vehiculo.documento;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trailersys.backend.common.ConflictException;
import com.trailersys.backend.common.ResourceNotFoundException;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;
import com.trailersys.backend.vehiculo.documento.DocumentoVehiculoDtos.DocumentoRequest;
import com.trailersys.backend.vehiculo.documento.DocumentoVehiculoDtos.DocumentoResponse;

/**
 * Documentos con vencimiento de cada camion. Un tipo (SOAT, matricula...) se
 * registra una sola vez por camion: al renovarlo se editan las fechas y se
 * sube el archivo nuevo (la auditoria guarda el historial). "Otro documento"
 * se puede repetir, con su propio nombre.
 */
@Service
public class DocumentoVehiculoService {

    public static final long MAX_ARCHIVO = 10L * 1024 * 1024;
    private static final Set<String> TIPOS_ARCHIVO = Set.of("application/pdf", "image/jpeg", "image/png", "image/webp");

    private final DocumentoVehiculoRepository repository;
    private final DocumentoVehiculoArchivoRepository archivoRepository;
    private final VehiculoRepository vehiculoRepository;
    private final int diasAviso;

    public DocumentoVehiculoService(DocumentoVehiculoRepository repository,
                                    DocumentoVehiculoArchivoRepository archivoRepository,
                                    VehiculoRepository vehiculoRepository,
                                    @Value("${trailersys.documentos.dias-aviso:30}") int diasAviso) {
        this.repository = repository;
        this.archivoRepository = archivoRepository;
        this.vehiculoRepository = vehiculoRepository;
        this.diasAviso = diasAviso;
    }

    public int getDiasAviso() {
        return diasAviso;
    }

    /** "SOAT (venció 01/12/2026)" por cada documento del camion vencido a esa fecha. */
    @Transactional(readOnly = true)
    public List<String> vencidosAl(Long vehiculoId, LocalDate fecha) {
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        return repository.findByVehiculo_IdOrderByFechaVencimientoAsc(vehiculoId).stream()
                .filter(d -> d.getFechaVencimiento().isBefore(fecha))
                .map(d -> TiposDocumento.etiqueta(d.getTipo(), d.getNombre()) + " (venció " + d.getFechaVencimiento().format(f) + ")")
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DocumentoResponse> listar(Long vehiculoId) {
        vehiculo(vehiculoId);
        LocalDate hoy = LocalDate.now();
        return repository.findByVehiculo_IdOrderByFechaVencimientoAsc(vehiculoId).stream()
                .map(d -> DocumentoResponse.from(d, hoy, diasAviso)).toList();
    }

    /** Vencidos y por vencer (dentro de los dias de aviso) de toda la flota. */
    @Transactional(readOnly = true)
    public List<DocumentoResponse> alertas() {
        LocalDate hoy = LocalDate.now();
        return repository.vencenHasta(hoy.plusDays(diasAviso)).stream()
                .map(d -> DocumentoResponse.from(d, hoy, diasAviso)).toList();
    }

    @Transactional
    public DocumentoResponse crear(Long vehiculoId, DocumentoRequest request, String usuario) {
        Vehiculo vehiculo = vehiculo(vehiculoId);
        DocumentoVehiculo d = new DocumentoVehiculo(vehiculo, usuario);
        aplicar(d, request, vehiculoId, null);
        return DocumentoResponse.from(repository.save(d), LocalDate.now(), diasAviso);
    }

    @Transactional
    public DocumentoResponse actualizar(Long vehiculoId, Long id, DocumentoRequest request, String usuario) {
        DocumentoVehiculo d = buscar(vehiculoId, id);
        aplicar(d, request, vehiculoId, id);
        d.marcarActualizado(usuario);
        return DocumentoResponse.from(d, LocalDate.now(), diasAviso);
    }

    @Transactional
    public void eliminar(Long vehiculoId, Long id) {
        DocumentoVehiculo d = buscar(vehiculoId, id);
        archivoRepository.deleteByDocumento_Id(id);
        repository.delete(d);
    }

    /** Al eliminar un camion se van sus documentos y archivos. */
    @Transactional
    public void eliminarDeVehiculo(Long vehiculoId) {
        for (DocumentoVehiculo d : repository.findByVehiculo_IdOrderByFechaVencimientoAsc(vehiculoId)) {
            archivoRepository.deleteByDocumento_Id(d.getId());
            repository.delete(d);
        }
        repository.flush();
    }

    @Transactional
    public DocumentoResponse subirArchivo(Long vehiculoId, Long id, String nombreOriginal, String tipoContenido,
                                          byte[] contenido, String usuario) {
        DocumentoVehiculo d = buscar(vehiculoId, id);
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
        DocumentoVehiculoArchivo archivo = archivoRepository.findByDocumento_Id(id)
                .orElseGet(() -> new DocumentoVehiculoArchivo(d, contenido));
        archivo.setContenido(contenido);
        archivoRepository.save(archivo);
        d.setArchivo(nombre, tipo, (long) contenido.length);
        d.marcarActualizado(usuario);
        return DocumentoResponse.from(d, LocalDate.now(), diasAviso);
    }

    public record Archivo(String nombre, String tipo, byte[] contenido) {
    }

    @Transactional(readOnly = true)
    public Archivo archivo(Long vehiculoId, Long id) {
        DocumentoVehiculo d = buscar(vehiculoId, id);
        byte[] contenido = archivoRepository.findByDocumento_Id(id).map(DocumentoVehiculoArchivo::getContenido)
                .orElseThrow(() -> new ResourceNotFoundException("Este documento no tiene archivo adjunto."));
        return new Archivo(d.getArchivoNombre(), d.getArchivoTipo(), contenido);
    }

    // ------------------------------------------------------------------ privados

    private void aplicar(DocumentoVehiculo d, DocumentoRequest r, Long vehiculoId, Long idActual) {
        String tipo = r.tipo() == null ? null : r.tipo().trim().toUpperCase();
        if (!TiposDocumento.valido(tipo)) {
            throw new IllegalArgumentException("Tipo de documento inválido.");
        }
        String nombre = limpiar(r.nombre());
        if (TiposDocumento.OTRO.equals(tipo)) {
            if (nombre == null) {
                throw new IllegalArgumentException("Escribe el nombre del documento.");
            }
        } else {
            nombre = null;
            boolean repetido = idActual == null
                    ? repository.existsByVehiculo_IdAndTipo(vehiculoId, tipo)
                    : repository.existsByVehiculo_IdAndTipoAndIdNot(vehiculoId, tipo, idActual);
            if (repetido) {
                throw new ConflictException("Este camión ya tiene registrado el documento \""
                        + TiposDocumento.etiqueta(tipo, null) + "\". Edítalo para renovarlo.");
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

    private Vehiculo vehiculo(Long id) {
        return vehiculoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Vehículo no encontrado: " + id));
    }

    private DocumentoVehiculo buscar(Long vehiculoId, Long id) {
        return repository.findById(id).filter(d -> d.getVehiculo().getId().equals(vehiculoId))
                .orElseThrow(() -> new ResourceNotFoundException("Documento no encontrado: " + id));
    }

    private static String limpiar(String texto) {
        if (texto == null) return null;
        String t = texto.trim().replaceAll("\\s+", " ");
        return t.isEmpty() ? null : t;
    }
}
