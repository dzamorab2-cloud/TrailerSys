package com.trailersys.backend.anticipo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trailersys.backend.anticipo.dto.AnticipoDtos.AnticipoResponse;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.HabilitacionViaje;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ProformaResponse;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.RegistrarAnticipoRequest;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ResumenAnticipo;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.SaldoAFavor;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ValorSugerido;
import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.common.ConflictException;
import com.trailersys.backend.common.ResourceNotFoundException;
import com.trailersys.backend.facturacion.FacturacionService;
import com.trailersys.backend.facturacion.MetodoPago;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.Viaje;
import com.trailersys.backend.viaje.ViajeRepository;

/**
 * Proformas y anticipos. Reglas (aprobadas por Diego, opcion A):
 * - Al programar un viaje se crea su proforma con el valor del servicio (+IVA).
 * - El viaje no pasa a "En Curso" hasta que los anticipos CONFIRMADOS cubran el
 *   porcentaje minimo del cliente (50% por defecto, ajustable por cliente; 0% =
 *   cliente con credito). Solo el administrador puede autorizar una salida sin
 *   ese minimo, con un motivo que queda registrado.
 * - Se pueden mezclar formas de pago y bancos. Un cheque solo cuenta cuando se
 *   marca como cobrado; un pago reportado por el cliente queda "por verificar"
 *   hasta que administracion/coordinacion lo confirma.
 * - Al finalizar el viaje la proforma se convierte en la factura final, que
 *   descuenta los anticipos confirmados.
 * - Si el viaje se cancela, la proforma se anula y sus anticipos confirmados
 *   quedan como saldo a favor del cliente, que se puede trasladar a otro viaje.
 * Los viajes sin proforma (creados antes de esta regla) no se bloquean.
 */
@Service
public class ProformaService {

    private static final BigDecimal CIEN = BigDecimal.valueOf(100);
    private static final int MAX_COMPROBANTE = 6_000_000; // ~4 MB de imagen en base64
    private static final Pattern IMAGEN = Pattern.compile("^data:image/(png|jpe?g|webp);base64,[A-Za-z0-9+/=\\s]+$");
    private static final Set<EstadoProforma> TODAS = EnumSet.allOf(EstadoProforma.class);

    private final ProformaRepository proformaRepository;
    private final AnticipoRepository anticipoRepository;
    private final AnticipoComprobanteRepository comprobanteRepository;
    private final ViajeRepository viajeRepository;
    private final UsuarioRepository usuarioRepository;
    private final FacturacionService facturacionService;
    private final int porcentajeDefecto;
    private final boolean exigirValor;
    private final BigDecimal tarifaBase;
    private final BigDecimal tarifaKm;
    private final BigDecimal tarifaToneladaKm;

    public ProformaService(ProformaRepository proformaRepository, AnticipoRepository anticipoRepository,
                           AnticipoComprobanteRepository comprobanteRepository, ViajeRepository viajeRepository,
                           UsuarioRepository usuarioRepository, FacturacionService facturacionService,
                           @Value("${trailersys.anticipo.porcentaje-minimo:50}") int porcentajeDefecto,
                           @Value("${trailersys.anticipo.exigir-valor:true}") boolean exigirValor,
                           @Value("${trailersys.tarifa.base:80}") BigDecimal tarifaBase,
                           @Value("${trailersys.tarifa.por-km:1.00}") BigDecimal tarifaKm,
                           @Value("${trailersys.tarifa.por-tonelada-km:0.06}") BigDecimal tarifaToneladaKm) {
        this.proformaRepository = proformaRepository;
        this.anticipoRepository = anticipoRepository;
        this.comprobanteRepository = comprobanteRepository;
        this.viajeRepository = viajeRepository;
        this.usuarioRepository = usuarioRepository;
        this.facturacionService = facturacionService;
        this.porcentajeDefecto = porcentajeDefecto;
        this.exigirValor = exigirValor;
        this.tarifaBase = tarifaBase;
        this.tarifaKm = tarifaKm;
        this.tarifaToneladaKm = tarifaToneladaKm;
    }

    public boolean isExigirValor() {
        return exigirValor;
    }

    public int porcentajeMinimo(Cliente cliente) {
        Integer propio = cliente.getPorcentajeAnticipo();
        return propio != null ? propio : porcentajeDefecto;
    }

    /** Valor sugerido: base + km x (tarifa por km + tarifa por tonelada-km x toneladas). */
    public ValorSugerido sugerir(BigDecimal distanciaKm, Integer pesoKg) {
        BigDecimal km = distanciaKm == null || distanciaKm.signum() < 0 ? BigDecimal.ZERO : distanciaKm;
        BigDecimal toneladas = pesoKg == null || pesoKg < 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(pesoKg).divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP);
        BigDecimal porKm = tarifaKm.add(tarifaToneladaKm.multiply(toneladas));
        BigDecimal valor = tarifaBase.add(km.multiply(porKm)).setScale(2, RoundingMode.HALF_UP);
        String detalle = "$" + tarifaBase.stripTrailingZeros().toPlainString() + " base + "
                + km.setScale(0, RoundingMode.HALF_UP) + " km × $" + porKm.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                + "/km (" + toneladas.stripTrailingZeros().toPlainString() + " t)";
        return new ValorSugerido(valor, km, pesoKg, detalle);
    }

    // ---------------------------------------------------------------- ciclo del viaje

    /** Crea (o actualiza) la proforma de un viaje recien programado. */
    @Transactional
    public Proforma crearParaViaje(Viaje viaje, BigDecimal subtotal, String usuario) {
        Proforma existente = proformaRepository.findByViaje_Id(viaje.getId()).orElse(null);
        if (existente != null) {
            cambiarValor(existente, subtotal);
            return existente;
        }
        Proforma proforma = new Proforma(viaje, viaje.getCliente(),
                facturacionService.getIvaPorDefecto().setScale(2, RoundingMode.HALF_UP), usuario);
        aplicarMontos(proforma, subtotal);
        proforma = proformaRepository.save(proforma);
        proforma.setNumero(String.format("PRO-%06d", proforma.getId()));
        return proforma;
    }

    /**
     * Mantiene la proforma alineada cuando se edita el viaje: valor, cliente y
     * estado (cancelar anula la proforma; reactivar el viaje la reabre).
     */
    @Transactional
    public void sincronizarConViaje(Viaje viaje, BigDecimal nuevoSubtotal, String usuario) {
        Proforma proforma = proformaRepository.findByViaje_Id(viaje.getId()).orElse(null);
        boolean activo = viaje.getEstado() == EstadoViaje.PROGRAMADO || viaje.getEstado() == EstadoViaje.EN_CURSO;
        if (proforma == null) {
            if (nuevoSubtotal != null && activo) {
                crearParaViaje(viaje, nuevoSubtotal, usuario);
            }
            return;
        }
        if (!proforma.getCliente().getId().equals(viaje.getCliente().getId())) {
            if (proforma.getEstado() != EstadoProforma.VIGENTE || tieneAnticipos(proforma)) {
                throw new ConflictException("No se puede cambiar el cliente de este viaje: su proforma "
                        + proforma.getNumero() + " ya tiene pagos registrados.");
            }
            proforma.setCliente(viaje.getCliente());
        }
        if (viaje.getEstado() == EstadoViaje.CANCELADO && proforma.getEstado() == EstadoProforma.VIGENTE) {
            proforma.anular("Viaje #" + viaje.getId() + " cancelado");
            return;
        }
        if (activo && proforma.getEstado() == EstadoProforma.ANULADA) {
            proforma.reabrir();
        }
        if (nuevoSubtotal != null && proforma.getEstado() == EstadoProforma.VIGENTE
                && nuevoSubtotal.setScale(2, RoundingMode.HALF_UP).compareTo(proforma.getSubtotal()) != 0) {
            cambiarValor(proforma, nuevoSubtotal);
        }
    }

    /** Lanza 409 si el viaje tiene proforma y todavia no puede salir. */
    @Transactional(readOnly = true)
    public void verificarPuedeIniciar(Viaje viaje) {
        if (viaje.getId() == null) return;
        proformaRepository.findByViaje_Id(viaje.getId()).ifPresent(proforma -> {
            Evaluacion e = evaluar(proforma, anticipoRepository.findByProforma_IdOrderByIdAsc(proforma.getId()));
            if (!e.habilitado()) {
                throw new ConflictException("El viaje no puede iniciar todavía: " + e.mensaje());
            }
        });
    }

    @Transactional(readOnly = true)
    public boolean puedeIniciar(Viaje viaje) {
        return proformaRepository.findByViaje_Id(viaje.getId())
                .map(p -> evaluar(p, anticipoRepository.findByProforma_IdOrderByIdAsc(p.getId())).habilitado())
                .orElse(true);
    }

    /** Al finalizar el viaje: la proforma vigente se convierte en la factura final. */
    @Transactional
    public void alFinalizarViaje(Viaje viaje, String usuario) {
        proformaRepository.findByViaje_Id(viaje.getId())
                .filter(p -> p.getEstado() == EstadoProforma.VIGENTE)
                .ifPresent(p -> facturacionService.facturarProforma(p, usuario));
    }

    /** Antes de borrar un viaje: no se borra si ya recibio pagos (hay que cancelarlo). */
    @Transactional
    public void eliminarDeViaje(Long viajeId) {
        proformaRepository.findByViaje_Id(viajeId).ifPresent(proforma -> {
            if (proforma.getEstado() == EstadoProforma.FACTURADA || tieneAnticipos(proforma)) {
                throw new ConflictException("Este viaje ya tiene pagos o factura en su proforma "
                        + proforma.getNumero() + ": cancélalo en lugar de eliminarlo.");
            }
            List<Anticipo> rechazados = anticipoRepository.findByProforma_IdOrderByIdAsc(proforma.getId());
            comprobanteRepository.deleteByAnticipo_IdIn(rechazados.stream().map(Anticipo::getId).toList());
            anticipoRepository.deleteAll(rechazados);
            proformaRepository.delete(proforma);
            proformaRepository.flush();
        });
    }

    // ---------------------------------------------------------------- consultas

    @Transactional(readOnly = true)
    public List<ProformaResponse> listar(Long clienteId, String estado) {
        Set<EstadoProforma> estados = estado == null || estado.isBlank() ? TODAS
                : EnumSet.of(EstadoProforma.desdeEtiqueta(estado.trim()));
        List<Proforma> proformas = proformaRepository.buscar(clienteId == null ? 0L : clienteId, estados,
                PageRequest.of(0, 300));
        return respuestas(proformas);
    }

    @Transactional(readOnly = true)
    public ProformaResponse obtenerPorViaje(Long viajeId) {
        return proformaRepository.findByViaje_Id(viajeId).map(this::respuesta).orElse(null);
    }

    @Transactional(readOnly = true)
    public ProformaResponse obtener(Long id) {
        return respuesta(buscar(id));
    }

    @Transactional(readOnly = true)
    public List<ResumenAnticipo> resumen(Collection<Long> viajeIds) {
        if (viajeIds == null || viajeIds.isEmpty()) return List.of();
        List<Proforma> proformas = proformaRepository.findByViaje_IdIn(viajeIds);
        Map<Long, List<Anticipo>> porProforma = anticiposPorProforma(proformas);
        return proformas.stream().map(p -> {
            List<Anticipo> anticipos = porProforma.getOrDefault(p.getId(), List.of());
            Evaluacion e = evaluar(p, anticipos);
            long porVerificar = anticipos.stream().filter(a -> a.getEstado() == EstadoAnticipo.POR_VERIFICAR
                    || a.getEstado() == EstadoAnticipo.POR_COBRAR).count();
            return new ResumenAnticipo(p.getViaje().getId(), p.getId(), p.getNumero(), p.getEstado(), p.getTotal(),
                    e.porcentajeMinimo(), e.confirmado(), e.porcentajePagado(), porVerificar, e.habilitado(),
                    p.isAutorizadaSinAnticipo());
        }).toList();
    }

    @Transactional(readOnly = true)
    public SaldoAFavor saldoAFavor(Long clienteId) {
        return new SaldoAFavor(clienteId, sumar(anticipoRepository.findByCliente_IdAndEstadoAndProforma_EstadoOrderByFechaAscIdAsc(
                clienteId, EstadoAnticipo.CONFIRMADO, EstadoProforma.ANULADA)));
    }

    @Transactional(readOnly = true)
    public long contarPorVerificar() {
        return anticipoRepository.countByEstado(EstadoAnticipo.POR_VERIFICAR)
                + anticipoRepository.countByEstado(EstadoAnticipo.POR_COBRAR);
    }

    // ---------------------------------------------------------------- acciones de oficina

    @Transactional
    public ProformaResponse actualizarValor(Long proformaId, BigDecimal subtotal) {
        Proforma proforma = buscar(proformaId);
        if (proforma.getEstado() != EstadoProforma.VIGENTE) {
            throw new ConflictException("Solo se puede cambiar el valor de una proforma vigente.");
        }
        cambiarValor(proforma, subtotal);
        return respuesta(proforma);
    }

    @Transactional
    public ProformaResponse registrarAnticipo(Long proformaId, RegistrarAnticipoRequest request, String usuario) {
        Proforma proforma = buscar(proformaId);
        EstadoAnticipo estado = request.metodo() == MetodoPago.CHEQUE ? EstadoAnticipo.POR_COBRAR : EstadoAnticipo.CONFIRMADO;
        Anticipo anticipo = nuevoAnticipo(proforma, request, estado, false, usuario);
        if (estado == EstadoAnticipo.CONFIRMADO) {
            anticipo.marcarVerificado(EstadoAnticipo.CONFIRMADO, usuario);
        }
        return respuesta(proforma);
    }

    /** Por verificar -> confirmado (o "cheque por cobrar"); cheque por cobrar -> cobrado (confirmado). */
    @Transactional
    public ProformaResponse confirmarAnticipo(Long anticipoId, String usuario) {
        Anticipo anticipo = buscarAnticipo(anticipoId);
        EstadoAnticipo nuevo = switch (anticipo.getEstado()) {
            case POR_VERIFICAR -> anticipo.getMetodo() == MetodoPago.CHEQUE ? EstadoAnticipo.POR_COBRAR : EstadoAnticipo.CONFIRMADO;
            case POR_COBRAR -> EstadoAnticipo.CONFIRMADO;
            default -> throw new ConflictException("Este pago ya está " + anticipo.getEstado().getEtiqueta().toLowerCase() + ".");
        };
        anticipo.marcarVerificado(nuevo, usuario);
        Proforma proforma = anticipo.getProforma();
        if (nuevo == EstadoAnticipo.CONFIRMADO && proforma.getEstado() == EstadoProforma.FACTURADA) {
            facturacionService.aplicarAnticipo(proforma.getFactura(), anticipo, usuario);
        }
        return respuesta(proforma);
    }

    @Transactional
    public ProformaResponse rechazarAnticipo(Long anticipoId, String motivo, String usuario) {
        Anticipo anticipo = buscarAnticipo(anticipoId);
        if (anticipo.getEstado() != EstadoAnticipo.POR_VERIFICAR && anticipo.getEstado() != EstadoAnticipo.POR_COBRAR) {
            throw new ConflictException("Solo se puede rechazar un pago por verificar o un cheque por cobrar.");
        }
        anticipo.rechazar(motivo.trim(), usuario);
        return respuesta(anticipo.getProforma());
    }

    /**
     * Corrige un pago registrado por error (solo administrador): lo deja como
     * rechazado con el motivo, asi deja de contar. No aplica a un anticipo que
     * ya se convirtio en pago de una factura.
     */
    @Transactional
    public ProformaResponse anularAnticipo(Long anticipoId, String motivo, String usuario) {
        Anticipo anticipo = buscarAnticipo(anticipoId);
        if (anticipo.getEstado() == EstadoAnticipo.RECHAZADO) {
            throw new ConflictException("Este pago ya está rechazado.");
        }
        if (anticipo.getPago() != null || anticipo.getProforma().getEstado() == EstadoProforma.FACTURADA) {
            throw new ConflictException("Este pago ya está en una factura: corrígelo desde Facturación.");
        }
        anticipo.rechazar("Anulado por " + usuario + ": " + motivo.trim(), usuario);
        return respuesta(anticipo.getProforma());
    }

    @Transactional
    public ProformaResponse autorizarSinAnticipo(Long proformaId, String motivo, String usuario) {
        Proforma proforma = buscar(proformaId);
        if (proforma.getEstado() != EstadoProforma.VIGENTE) {
            throw new ConflictException("Solo se puede autorizar la salida de un viaje con proforma vigente.");
        }
        if (proforma.getViaje().getEstado() != EstadoViaje.PROGRAMADO) {
            throw new ConflictException("Solo se autoriza la salida de un viaje programado.");
        }
        if (proforma.isAutorizadaSinAnticipo()) {
            throw new ConflictException("Este viaje ya tiene autorización para salir sin anticipo.");
        }
        proforma.autorizarSinAnticipo(motivo.trim(), usuario);
        return respuesta(proforma);
    }

    /** Factura una proforma vigente de un viaje ya finalizado (p. ej. si se anuló su factura). */
    @Transactional
    public ProformaResponse facturar(Long proformaId, String usuario) {
        Proforma proforma = buscar(proformaId);
        if (proforma.getEstado() != EstadoProforma.VIGENTE) {
            throw new ConflictException("La proforma " + proforma.getNumero() + " no está vigente.");
        }
        if (proforma.getViaje().getEstado() != EstadoViaje.FINALIZADO) {
            throw new ConflictException("La factura final se genera cuando el viaje está finalizado.");
        }
        facturacionService.facturarProforma(proforma, usuario);
        return respuesta(proforma);
    }

    /**
     * Pasa el saldo a favor del cliente (anticipos confirmados de viajes
     * cancelados) a esta proforma, hasta cubrir lo que le falta. Si un
     * anticipo es mayor que lo que falta, se divide y el resto sigue a favor.
     */
    @Transactional
    public ProformaResponse aplicarSaldoAFavor(Long proformaId, String usuario) {
        Proforma destino = buscar(proformaId);
        if (destino.getEstado() != EstadoProforma.VIGENTE) {
            throw new ConflictException("Solo se puede aplicar saldo a favor a una proforma vigente.");
        }
        List<Anticipo> aFavor = anticipoRepository.findByCliente_IdAndEstadoAndProforma_EstadoOrderByFechaAscIdAsc(
                destino.getCliente().getId(), EstadoAnticipo.CONFIRMADO, EstadoProforma.ANULADA);
        if (aFavor.isEmpty()) {
            throw new ConflictException(destino.getCliente().getNombre() + " no tiene saldo a favor.");
        }
        BigDecimal falta = disponible(destino, anticipoRepository.findByProforma_IdOrderByIdAsc(destino.getId()));
        if (falta.signum() <= 0) {
            throw new ConflictException("Esta proforma ya está cubierta.");
        }
        for (Anticipo origen : aFavor) {
            if (falta.signum() <= 0) break;
            if (origen.getMonto().compareTo(falta) <= 0) {
                String nota = "Saldo a favor trasladado desde " + origen.getProforma().getNumero();
                origen.setObservacion(origen.getObservacion() == null ? nota : (nota + " · " + origen.getObservacion()));
                falta = falta.subtract(origen.getMonto());
                origen.setProforma(destino);
            } else {
                Anticipo parte = anticipoRepository.save(origen.dividir(destino, falta, usuario));
                parte.setNumero(String.format("ANT-%06d", parte.getId()));
                falta = BigDecimal.ZERO;
            }
        }
        anticipoRepository.flush();
        return respuesta(destino);
    }

    // ---------------------------------------------------------------- autoservicio del cliente

    @Transactional(readOnly = true)
    public List<ProformaResponse> misProformas(String username) {
        Cliente cliente = clienteDe(username);
        return respuestas(proformaRepository.findByCliente_IdOrderByIdDesc(cliente.getId()));
    }

    /** Una proforma del cliente de la cuenta (para su PDF); la de otro cliente "no existe". */
    @Transactional(readOnly = true)
    public ProformaResponse obtenerDeCliente(String username, Long proformaId) {
        Cliente cliente = clienteDe(username);
        Proforma proforma = buscar(proformaId);
        if (!proforma.getCliente().getId().equals(cliente.getId())) {
            throw new ResourceNotFoundException("Proforma no encontrada: " + proformaId);
        }
        return respuesta(proforma);
    }

    @Transactional
    public ProformaResponse reportarPago(String username, Long proformaId, RegistrarAnticipoRequest request) {
        Cliente cliente = clienteDe(username);
        Proforma proforma = buscar(proformaId);
        if (!proforma.getCliente().getId().equals(cliente.getId())) {
            throw new ResourceNotFoundException("Proforma no encontrada: " + proformaId);
        }
        if (limpiar(request.referencia()) == null && limpiar(request.comprobante()) == null) {
            throw new IllegalArgumentException("Ingresa el número de comprobante o adjunta la foto del comprobante.");
        }
        nuevoAnticipo(proforma, request, EstadoAnticipo.POR_VERIFICAR, true, username);
        return respuesta(proforma);
    }

    /** Foto del comprobante: oficina (cualquier anticipo) o el cliente duenio del anticipo. */
    @Transactional(readOnly = true)
    public String comprobante(Long anticipoId, String username, boolean esCliente) {
        Anticipo anticipo = buscarAnticipo(anticipoId);
        if (esCliente && !anticipo.getCliente().getId().equals(clienteDe(username).getId())) {
            throw new ResourceNotFoundException("Comprobante no encontrado");
        }
        return comprobanteRepository.findByAnticipo_Id(anticipoId).map(AnticipoComprobante::getImagen)
                .orElseThrow(() -> new ResourceNotFoundException("Este pago no tiene foto del comprobante."));
    }

    // ---------------------------------------------------------------- conductor

    @Transactional(readOnly = true)
    public HabilitacionViaje habilitacionParaConductor(Long viajeId, String username) {
        Usuario usuario = usuarioRepository.findByUsernameIgnoreCase(username)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        Viaje viaje = viajeRepository.findById(viajeId)
                .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado: " + viajeId));
        if (usuario.getConductor() == null || !usuario.getConductor().getId().equals(viaje.getConductor().getId())) {
            throw new AccessDeniedException("Solo puedes consultar tus propios viajes.");
        }
        Proforma proforma = proformaRepository.findByViaje_Id(viajeId).orElse(null);
        if (proforma == null || proforma.getEstado() != EstadoProforma.VIGENTE || viaje.getEstado() != EstadoViaje.PROGRAMADO) {
            return new HabilitacionViaje(proforma != null, true, "Viaje habilitado para salir.");
        }
        Evaluacion e = evaluar(proforma, anticipoRepository.findByProforma_IdOrderByIdAsc(proforma.getId()));
        return e.habilitado()
                ? new HabilitacionViaje(true, true, "Viaje habilitado para salir: el anticipo del cliente ya está confirmado.")
                : new HabilitacionViaje(true, false, "Esperando el anticipo del cliente. No salgas hasta que la oficina lo confirme.");
    }

    // ---------------------------------------------------------------- internos

    record Evaluacion(int porcentajeMinimo, BigDecimal minimo, BigDecimal confirmado, BigDecimal enVerificacion,
                      BigDecimal falta, int porcentajePagado, boolean habilitado, String mensaje) {
    }

    Evaluacion evaluar(Proforma proforma, List<Anticipo> anticipos) {
        int pct = porcentajeMinimo(proforma.getCliente());
        BigDecimal minimo = proforma.getTotal().multiply(BigDecimal.valueOf(pct)).divide(CIEN, 2, RoundingMode.HALF_UP);
        BigDecimal confirmado = sumar(anticipos.stream().filter(a -> a.getEstado() == EstadoAnticipo.CONFIRMADO).toList());
        BigDecimal enVerificacion = sumar(anticipos.stream().filter(a -> a.getEstado() == EstadoAnticipo.POR_VERIFICAR
                || a.getEstado() == EstadoAnticipo.POR_COBRAR).toList());
        BigDecimal falta = minimo.subtract(confirmado).max(BigDecimal.ZERO);
        int pagadoPct = proforma.getTotal().signum() == 0 ? 100
                : confirmado.multiply(CIEN).divide(proforma.getTotal(), 0, RoundingMode.DOWN).intValue();
        if (proforma.isAutorizadaSinAnticipo()) {
            return new Evaluacion(pct, minimo, confirmado, enVerificacion, falta, pagadoPct, true,
                    "Salida autorizada sin anticipo por " + proforma.getAutorizadoPor() + ".");
        }
        if (falta.signum() == 0) {
            return new Evaluacion(pct, minimo, confirmado, enVerificacion, falta, pagadoPct, true,
                    pct == 0 ? "El cliente no requiere anticipo." : "Anticipo mínimo cubierto.");
        }
        String mensaje = "falta $" + falta.toPlainString() + " para el anticipo mínimo del " + pct + "% ($"
                + minimo.toPlainString() + " de $" + proforma.getTotal().toPlainString() + "; confirmado $"
                + confirmado.toPlainString() + ")."
                + (enVerificacion.signum() > 0 ? " Hay $" + enVerificacion.toPlainString()
                        + " en pagos por verificar o cheques por cobrar." : "");
        return new Evaluacion(pct, minimo, confirmado, enVerificacion, falta, pagadoPct, false, mensaje);
    }

    private Anticipo nuevoAnticipo(Proforma proforma, RegistrarAnticipoRequest request, EstadoAnticipo estado,
                                   boolean porCliente, String usuario) {
        if (proforma.getEstado() != EstadoProforma.VIGENTE) {
            throw new ConflictException(proforma.getEstado() == EstadoProforma.FACTURADA
                    ? "Este viaje ya tiene factura: registra el pago en la factura " + proforma.getFactura().getNumero() + "."
                    : "La proforma " + proforma.getNumero() + " está anulada.");
        }
        LocalDate hoy = LocalDate.now();
        LocalDate fecha = request.fecha() == null ? hoy : request.fecha();
        if (fecha.isAfter(hoy)) {
            throw new ConflictException("La fecha del pago no puede ser futura.");
        }
        BigDecimal monto = request.monto().setScale(2, RoundingMode.HALF_UP);
        BigDecimal disponible = disponible(proforma, anticipoRepository.findByProforma_IdOrderByIdAsc(proforma.getId()));
        if (monto.compareTo(disponible) > 0) {
            throw new ConflictException("El pago ($" + monto.toPlainString() + ") supera lo que falta pagar de la proforma ($"
                    + disponible.toPlainString() + ").");
        }
        String imagen = limpiar(request.comprobante());
        if (imagen != null && (imagen.length() > MAX_COMPROBANTE || !IMAGEN.matcher(imagen).matches())) {
            throw new IllegalArgumentException("El comprobante debe ser una imagen PNG, JPG o WEBP de hasta 4 MB.");
        }
        Anticipo anticipo = new Anticipo(proforma, fecha, monto, request.metodo(), limpiar(request.banco()),
                limpiar(request.referencia()), limpiar(request.observacion()), estado, porCliente, usuario);
        anticipo.setTieneComprobante(imagen != null);
        anticipo = anticipoRepository.save(anticipo);
        anticipo.setNumero(String.format("ANT-%06d", anticipo.getId()));
        if (imagen != null) {
            comprobanteRepository.save(new AnticipoComprobante(anticipo, imagen));
        }
        return anticipo;
    }

    private void cambiarValor(Proforma proforma, BigDecimal subtotal) {
        BigDecimal sub = subtotal.setScale(2, RoundingMode.HALF_UP);
        BigDecimal nuevoTotal = sub.add(sub.multiply(proforma.getIvaPorcentaje()).divide(CIEN, 2, RoundingMode.HALF_UP));
        BigDecimal ocupado = sumar(anticipoRepository.findByProforma_IdOrderByIdAsc(proforma.getId()).stream()
                .filter(Anticipo::ocupaSaldo).toList());
        if (nuevoTotal.compareTo(ocupado) < 0) {
            throw new ConflictException("El nuevo valor ($" + nuevoTotal.toPlainString()
                    + " con IVA) es menor que lo ya pagado o reportado ($" + ocupado.toPlainString() + ").");
        }
        aplicarMontos(proforma, sub);
    }

    private void aplicarMontos(Proforma proforma, BigDecimal subtotal) {
        BigDecimal sub = subtotal.setScale(2, RoundingMode.HALF_UP);
        BigDecimal iva = sub.multiply(proforma.getIvaPorcentaje()).divide(CIEN, 2, RoundingMode.HALF_UP);
        proforma.setSubtotal(sub);
        proforma.setIva(iva);
        proforma.setTotal(sub.add(iva));
    }

    private BigDecimal disponible(Proforma proforma, List<Anticipo> anticipos) {
        return proforma.getTotal().subtract(sumar(anticipos.stream().filter(Anticipo::ocupaSaldo).toList()));
    }

    private boolean tieneAnticipos(Proforma proforma) {
        return anticipoRepository.findByProforma_IdOrderByIdAsc(proforma.getId()).stream().anyMatch(Anticipo::ocupaSaldo);
    }

    private static BigDecimal sumar(List<Anticipo> anticipos) {
        return anticipos.stream().map(Anticipo::getMonto).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private Map<Long, List<Anticipo>> anticiposPorProforma(List<Proforma> proformas) {
        if (proformas.isEmpty()) return Map.of();
        return anticipoRepository.findByProforma_IdIn(proformas.stream().map(Proforma::getId).toList()).stream()
                .collect(Collectors.groupingBy(a -> a.getProforma().getId()));
    }

    private List<ProformaResponse> respuestas(List<Proforma> proformas) {
        Map<Long, List<Anticipo>> porProforma = anticiposPorProforma(proformas);
        Map<Long, BigDecimal> saldos = proformas.stream().map(p -> p.getCliente().getId()).distinct()
                .collect(Collectors.toMap(Function.identity(), id -> saldoAFavor(id).monto()));
        return proformas.stream().map(p -> respuesta(p, porProforma.getOrDefault(p.getId(), List.of()),
                saldos.get(p.getCliente().getId()))).toList();
    }

    private ProformaResponse respuesta(Proforma p) {
        return respuesta(p, anticipoRepository.findByProforma_IdOrderByIdAsc(p.getId()),
                saldoAFavor(p.getCliente().getId()).monto());
    }

    private ProformaResponse respuesta(Proforma p, List<Anticipo> anticipos, BigDecimal saldoAFavor) {
        Evaluacion e = evaluar(p, anticipos);
        Viaje v = p.getViaje();
        BigDecimal saldoPendiente = p.getTotal().subtract(e.confirmado());
        boolean habilitado = p.getEstado() != EstadoProforma.VIGENTE || v.getEstado() != EstadoViaje.PROGRAMADO || e.habilitado();
        String mensaje = p.getEstado() == EstadoProforma.ANULADA ? "Proforma anulada: " + p.getMotivoAnulacion()
                : p.getEstado() == EstadoProforma.FACTURADA ? "Convertida en la factura " + p.getFactura().getNumero() + "."
                : v.getEstado() != EstadoViaje.PROGRAMADO ? "El viaje ya salió."
                : e.habilitado() ? e.mensaje() : "No puede salir: " + e.mensaje();
        return new ProformaResponse(p.getId(), p.getNumero(), p.getEstado(),
                v.getId(), v.getOrigen(), v.getDestino(), v.getEstado(), v.getFechaSalida(),
                p.getCliente().getId(), p.getCliente().getNombre(),
                p.getSubtotal(), p.getIvaPorcentaje(), p.getIva(), p.getTotal(),
                e.porcentajeMinimo(), e.minimo(), e.confirmado(), e.enVerificacion(), e.falta(), saldoPendiente,
                disponible(p, anticipos), e.porcentajePagado(), habilitado, mensaje,
                p.isAutorizadaSinAnticipo(), p.getMotivoAutorizacion(), p.getAutorizadoPor(), p.getFechaAutorizacion(),
                p.getMotivoAnulacion(),
                p.getFactura() == null ? null : p.getFactura().getId(),
                p.getFactura() == null ? null : p.getFactura().getNumero(),
                p.getFechaCreacion(), p.getCreadoPor(), saldoAFavor,
                anticipos.stream().map(AnticipoResponse::from).toList());
    }

    private Proforma buscar(Long id) {
        return proformaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Proforma no encontrada: " + id));
    }

    private Anticipo buscarAnticipo(Long id) {
        return anticipoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pago no encontrado: " + id));
    }

    private Cliente clienteDe(String username) {
        Usuario usuario = usuarioRepository.findByUsernameIgnoreCase(username)
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + username));
        if (usuario.getCliente() == null) {
            throw new ConflictException("Este usuario no tiene un cliente asociado.");
        }
        return usuario.getCliente();
    }

    private static String limpiar(String texto) {
        if (texto == null) return null;
        String limpio = texto.trim();
        return limpio.isEmpty() ? null : limpio;
    }
}
