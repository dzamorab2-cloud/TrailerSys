package com.trailersys.backend.facturacion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trailersys.backend.anticipo.Anticipo;
import com.trailersys.backend.anticipo.AnticipoRepository;
import com.trailersys.backend.anticipo.EstadoAnticipo;
import com.trailersys.backend.anticipo.EstadoProforma;
import com.trailersys.backend.anticipo.Proforma;
import com.trailersys.backend.anticipo.ProformaRepository;
import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.cliente.ClienteRepository;
import com.trailersys.backend.common.ConflictException;
import com.trailersys.backend.common.ResourceNotFoundException;
import com.trailersys.backend.facturacion.dto.AnularFacturaRequest;
import com.trailersys.backend.facturacion.dto.CarteraResumenResponse;
import com.trailersys.backend.facturacion.dto.CrearFacturaRequest;
import com.trailersys.backend.facturacion.dto.FacturaResponse;
import com.trailersys.backend.facturacion.dto.ItemFacturaRequest;
import com.trailersys.backend.facturacion.dto.PagoClienteRequest;
import com.trailersys.backend.facturacion.dto.PagoClienteResponse;
import com.trailersys.backend.facturacion.dto.RegistrarPagoRequest;
import com.trailersys.backend.facturacion.dto.ViajeFacturableResponse;
import com.trailersys.backend.usuario.Usuario;
import com.trailersys.backend.usuario.UsuarioRepository;
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.Viaje;
import com.trailersys.backend.viaje.ViajeRepository;

/**
 * Facturacion interna y cuentas por cobrar. Reglas:
 * - Solo se facturan viajes FINALIZADOS del mismo cliente, y un viaje no
 *   puede estar en dos facturas vigentes (una anulada lo libera).
 * - Los pagos no pueden superar el saldo; al llegar a 0 la factura queda PAGADA.
 * - Una factura con pagos no se anula (habria que revertir el cobro primero).
 * - Un viaje con proforma se factura por el valor de su proforma (mismo IVA) y
 *   sus anticipos confirmados entran como pagos de la factura. Anular esa
 *   factura (solo si no tiene pagos) devuelve la proforma a "Vigente".
 */
@Service
public class FacturacionService {

    private static final int LIMITE_LISTADO = 500;
    private static final int LIMITE_FACTURABLES = 200;
    private static final Set<EstadoFactura> ABIERTAS = EnumSet.of(EstadoFactura.PENDIENTE, EstadoFactura.PARCIAL);
    private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final FacturaRepository facturaRepository;
    private final DetalleFacturaRepository detalleRepository;
    private final PagoRepository pagoRepository;
    private final ClienteRepository clienteRepository;
    private final ViajeRepository viajeRepository;
    private final UsuarioRepository usuarioRepository;
    private final ProformaRepository proformaRepository;
    private final AnticipoRepository anticipoRepository;
    private final BigDecimal ivaPorDefecto;
    private final int diasCreditoPorDefecto;

    public FacturacionService(FacturaRepository facturaRepository, DetalleFacturaRepository detalleRepository,
                              PagoRepository pagoRepository, ClienteRepository clienteRepository,
                              ViajeRepository viajeRepository, UsuarioRepository usuarioRepository,
                              ProformaRepository proformaRepository, AnticipoRepository anticipoRepository,
                              @Value("${trailersys.facturacion.iva-porcentaje:15}") BigDecimal ivaPorDefecto,
                              @Value("${trailersys.facturacion.dias-credito:30}") int diasCreditoPorDefecto) {
        this.facturaRepository = facturaRepository;
        this.detalleRepository = detalleRepository;
        this.pagoRepository = pagoRepository;
        this.clienteRepository = clienteRepository;
        this.viajeRepository = viajeRepository;
        this.usuarioRepository = usuarioRepository;
        this.proformaRepository = proformaRepository;
        this.anticipoRepository = anticipoRepository;
        this.ivaPorDefecto = ivaPorDefecto;
        this.diasCreditoPorDefecto = diasCreditoPorDefecto;
    }

    public BigDecimal getIvaPorDefecto() {
        return ivaPorDefecto;
    }

    public int getDiasCreditoPorDefecto() {
        return diasCreditoPorDefecto;
    }

    @Transactional(readOnly = true)
    public List<FacturaResponse> listar(Long clienteId, String estado, String search) {
        LocalDate hoy = LocalDate.now();
        Set<EstadoFactura> estados = EnumSet.allOf(EstadoFactura.class);
        boolean soloVencidas = false;
        boolean excluirVencidas = false;
        if (estado != null && !estado.isBlank()) {
            EstadoFactura filtro = EstadoFactura.desdeEtiqueta(estado.trim());
            switch (filtro) {
                case VENCIDA -> {
                    estados = ABIERTAS;
                    soloVencidas = true;
                }
                case PENDIENTE, PARCIAL -> {
                    estados = EnumSet.of(filtro);
                    excluirVencidas = true;
                }
                default -> estados = EnumSet.of(filtro);
            }
        }
        return facturaRepository.buscar(clienteId == null ? 0L : clienteId, estados, soloVencidas, excluirVencidas,
                        hoy, search == null ? "" : search.trim(), PageRequest.of(0, LIMITE_LISTADO))
                .stream().map(f -> FacturaResponse.from(f, hoy)).toList();
    }

    @Transactional(readOnly = true)
    public FacturaResponse obtener(Long id) {
        return FacturaResponse.from(buscar(id), LocalDate.now());
    }

    @Transactional(readOnly = true)
    public List<ViajeFacturableResponse> viajesFacturables(Long clienteId) {
        return detalleRepository.viajesFacturables(clienteId, PageRequest.of(0, LIMITE_FACTURABLES))
                .stream().map(ViajeFacturableResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public CarteraResumenResponse resumen() {
        LocalDate hoy = LocalDate.now();
        LocalDate inicioMes = hoy.withDayOfMonth(1);
        return new CarteraResumenResponse(
                facturaRepository.sumarSaldo(ABIERTAS),
                facturaRepository.sumarSaldoVencido(ABIERTAS, hoy),
                facturaRepository.countByEstadoIn(ABIERTAS),
                facturaRepository.contarVencidas(ABIERTAS, hoy),
                facturaRepository.sumarFacturadoDesde(inicioMes),
                pagoRepository.sumarCobradoDesde(inicioMes));
    }

    @Transactional
    public FacturaResponse crear(CrearFacturaRequest request, String usuario) {
        Cliente cliente = clienteRepository.findById(request.clienteId())
                .orElseThrow(() -> new ResourceNotFoundException("Cliente no encontrado: " + request.clienteId()));
        // Viajes con proforma vigente: se facturan por el valor de la proforma y
        // con su mismo IVA, para que los anticipos (calculados sobre ese total)
        // nunca superen la factura.
        List<Proforma> proformas = new java.util.ArrayList<>();
        for (ItemFacturaRequest item : request.items()) {
            proformaRepository.findByViaje_Id(item.viajeId())
                    .filter(p -> p.getEstado() == EstadoProforma.VIGENTE)
                    .ifPresent(proformas::add);
        }
        BigDecimal ivaProforma = null;
        for (Proforma p : proformas) {
            if (ivaProforma != null && ivaProforma.compareTo(p.getIvaPorcentaje()) != 0) {
                throw new ConflictException("Las proformas de estos viajes tienen IVA distinto: factúralos por separado.");
            }
            ivaProforma = p.getIvaPorcentaje();
        }
        if (ivaProforma != null && request.ivaPorcentaje() != null
                && request.ivaPorcentaje().compareTo(ivaProforma) != 0) {
            throw new ConflictException("La proforma " + proformas.get(0).getNumero() + " se emitió con IVA "
                    + ivaProforma.stripTrailingZeros().toPlainString() + "%: la factura debe usar el mismo IVA.");
        }
        BigDecimal ivaPorcentaje = ivaProforma != null ? ivaProforma
                : request.ivaPorcentaje() == null ? ivaPorDefecto : request.ivaPorcentaje();
        int diasCredito = request.diasCredito() == null ? diasCreditoPorDefecto : request.diasCredito();
        LocalDate hoy = LocalDate.now();

        Factura factura = new Factura(cliente, hoy, hoy.plusDays(diasCredito),
                ivaPorcentaje.setScale(2, RoundingMode.HALF_UP), limpiar(request.observaciones()), usuario);

        Set<Long> vistos = new HashSet<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (ItemFacturaRequest item : request.items()) {
            if (!vistos.add(item.viajeId())) {
                throw new ConflictException("El viaje #" + item.viajeId() + " está repetido en la factura.");
            }
            Viaje viaje = viajeRepository.findById(item.viajeId())
                    .orElseThrow(() -> new ResourceNotFoundException("Viaje no encontrado: " + item.viajeId()));
            if (!viaje.getCliente().getId().equals(cliente.getId())) {
                throw new ConflictException("El viaje #" + viaje.getId() + " no pertenece a " + cliente.getNombre() + ".");
            }
            if (viaje.getEstado() != EstadoViaje.FINALIZADO) {
                throw new ConflictException("Solo se pueden facturar viajes finalizados (el viaje #"
                        + viaje.getId() + " está " + viaje.getEstado().getEtiqueta() + ").");
            }
            if (detalleRepository.existsByViaje_IdAndFactura_EstadoNot(viaje.getId(), EstadoFactura.ANULADA)) {
                throw new ConflictException("El viaje #" + viaje.getId() + " ya está facturado.");
            }
            BigDecimal monto = proformas.stream().filter(p -> p.getViaje().getId().equals(viaje.getId()))
                    .map(Proforma::getSubtotal).findFirst()
                    .orElse(item.monto()).setScale(2, RoundingMode.HALF_UP);
            String descripcion = limpiar(item.descripcion());
            if (descripcion == null) {
                descripcion = descripcionPorDefecto(viaje);
            }
            factura.agregarDetalle(new DetalleFactura(factura, viaje, descripcion, monto));
            subtotal = subtotal.add(monto);
        }

        BigDecimal iva = subtotal.multiply(factura.getIvaPorcentaje())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal total = subtotal.add(iva);
        factura.setSubtotal(subtotal);
        factura.setIva(iva);
        factura.setTotal(total);
        factura.setSaldo(total);

        factura = facturaRepository.save(factura);
        factura.setNumero(String.format("FAC-%06d", factura.getId()));
        for (Proforma proforma : proformas) {
            proforma.setFactura(factura);
            proforma.setEstado(EstadoProforma.FACTURADA);
            for (Anticipo anticipo : anticipoRepository.findByProforma_IdOrderByIdAsc(proforma.getId())) {
                if (anticipo.getEstado() == EstadoAnticipo.CONFIRMADO && anticipo.getPago() == null) {
                    aplicarAnticipo(factura, anticipo, usuario);
                }
            }
        }
        return FacturaResponse.from(factura, hoy);
    }

    /** Factura final de una proforma (al finalizar su viaje). */
    @Transactional
    public FacturaResponse facturarProforma(Proforma proforma, String usuario) {
        CrearFacturaRequest request = new CrearFacturaRequest(proforma.getCliente().getId(), null,
                proforma.getIvaPorcentaje(), "Factura final de la proforma " + proforma.getNumero(),
                List.of(new ItemFacturaRequest(proforma.getViaje().getId(), null, proforma.getSubtotal())));
        return crear(request, usuario);
    }

    /**
     * Convierte un anticipo confirmado en un pago de la factura (con su fecha,
     * forma de pago, banco y comprobante). Si la factura ya no tiene saldo,
     * no hace nada: el anticipo queda sin aplicar.
     */
    @Transactional
    public void aplicarAnticipo(Factura factura, Anticipo anticipo, String usuario) {
        if (factura == null || factura.getEstado() == EstadoFactura.ANULADA || factura.getSaldo().signum() <= 0) {
            return;
        }
        BigDecimal monto = anticipo.getMonto().min(factura.getSaldo());
        StringBuilder ref = new StringBuilder("Anticipo ").append(anticipo.getNumero());
        if (anticipo.getBanco() != null) ref.append(" · ").append(anticipo.getBanco());
        if (anticipo.getReferencia() != null) ref.append(" · Comp. ").append(anticipo.getReferencia());
        String referencia = ref.length() > 120 ? ref.substring(0, 120) : ref.toString();
        // persist directo (no merge en cascada desde la factura): el anticipo
        // tiene que apuntar a la misma instancia del pago ya guardada.
        Pago pago = pagoRepository.save(new Pago(factura, anticipo.getFecha(), monto, anticipo.getMetodo(),
                referencia, usuario));
        factura.agregarPago(pago);
        factura.setSaldo(factura.getSaldo().subtract(monto));
        factura.setEstado(factura.getSaldo().signum() == 0 ? EstadoFactura.PAGADA : EstadoFactura.PARCIAL);
        anticipo.setPago(pago);
    }

    @Transactional
    public FacturaResponse registrarPago(Long id, RegistrarPagoRequest request, String usuario) {
        Factura factura = buscar(id);
        if (factura.getEstado() == EstadoFactura.ANULADA) {
            throw new ConflictException("No se pueden registrar pagos en una factura anulada.");
        }
        if (factura.getEstado() == EstadoFactura.PAGADA) {
            throw new ConflictException("La factura ya está pagada.");
        }
        LocalDate hoy = LocalDate.now();
        LocalDate fecha = request.fecha() == null ? hoy : request.fecha();
        if (fecha.isAfter(hoy)) {
            throw new ConflictException("La fecha del pago no puede ser futura.");
        }
        if (fecha.isBefore(factura.getFechaEmision())) {
            throw new ConflictException("La fecha del pago no puede ser anterior a la emisión de la factura.");
        }
        BigDecimal monto = request.monto().setScale(2, RoundingMode.HALF_UP);
        if (monto.compareTo(factura.getSaldo()) > 0) {
            throw new ConflictException("El pago ($" + monto + ") supera el saldo pendiente ($" + factura.getSaldo() + ").");
        }
        factura.agregarPago(new Pago(factura, fecha, monto, request.metodo(), limpiar(request.referencia()), usuario));
        factura.setSaldo(factura.getSaldo().subtract(monto));
        factura.setEstado(factura.getSaldo().signum() == 0 ? EstadoFactura.PAGADA : EstadoFactura.PARCIAL);
        return FacturaResponse.from(facturaRepository.save(factura), hoy);
    }

    /**
     * Abono de un cliente repartido entre sus facturas abiertas (Pendiente o
     * Parcial), de la que vence primero a la ultima, hasta agotar el monto.
     * Cada parte se registra como un pago normal de esa factura (mismas
     * reglas que registrarPago), asi que el saldo y el estado (Parcial o
     * Pagada) de cada factura quedan como si se hubieran pagado una a una.
     * Solo cuentan las facturas emitidas hasta la fecha del pago.
     */
    @Transactional
    public PagoClienteResponse registrarPagoCliente(PagoClienteRequest request, String usuario) {
        Cliente cliente = clienteRepository.findById(request.clienteId())
                .orElseThrow(() -> new ResourceNotFoundException("Cliente no encontrado: " + request.clienteId()));
        LocalDate hoy = LocalDate.now();
        LocalDate fecha = request.fecha() == null ? hoy : request.fecha();
        if (fecha.isAfter(hoy)) {
            throw new ConflictException("La fecha del pago no puede ser futura.");
        }
        List<Factura> abiertas = facturaRepository.findByCliente_IdOrderByFechaEmisionDescIdDesc(cliente.getId()).stream()
                .filter(f -> ABIERTAS.contains(f.getEstado()) && f.getSaldo().signum() > 0
                        && !f.getFechaEmision().isAfter(fecha))
                .sorted(java.util.Comparator.comparing(Factura::getFechaVencimiento).thenComparing(Factura::getId))
                .toList();
        BigDecimal saldoCliente = abiertas.stream().map(Factura::getSaldo).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (abiertas.isEmpty()) {
            throw new ConflictException(cliente.getNombre() + " no tiene facturas con saldo pendiente.");
        }
        BigDecimal restante = request.monto().setScale(2, RoundingMode.HALF_UP);
        if (restante.compareTo(saldoCliente) > 0) {
            throw new ConflictException("El pago ($" + restante + ") supera el saldo pendiente del cliente ($" + saldoCliente + ").");
        }
        BigDecimal aplicado = restante;
        List<PagoClienteResponse.Aplicacion> partes = new java.util.ArrayList<>();
        for (Factura f : abiertas) {
            if (restante.signum() <= 0) {
                break;
            }
            BigDecimal parte = restante.min(f.getSaldo());
            FacturaResponse r = registrarPago(f.getId(),
                    new RegistrarPagoRequest(parte, fecha, request.metodo(), request.referencia()), usuario);
            partes.add(new PagoClienteResponse.Aplicacion(f.getId(), f.getNumero(), parte, r.saldo(), r.estado().getEtiqueta()));
            restante = restante.subtract(parte);
        }
        return new PagoClienteResponse(aplicado, saldoCliente.subtract(aplicado), partes);
    }

    @Transactional
    public FacturaResponse anular(Long id, AnularFacturaRequest request) {
        Factura factura = buscar(id);
        if (factura.getEstado() == EstadoFactura.ANULADA) {
            throw new ConflictException("La factura ya está anulada.");
        }
        if (!factura.getPagos().isEmpty()) {
            throw new ConflictException("No se puede anular una factura que ya tiene pagos registrados.");
        }
        factura.setEstado(EstadoFactura.ANULADA);
        factura.setMotivoAnulacion(request.motivo().trim());
        factura.setFechaAnulacion(LocalDateTime.now());
        // La proforma vuelve a quedar por facturar (con sus anticipos intactos).
        for (Proforma proforma : proformaRepository.findByFactura_Id(factura.getId())) {
            proforma.setFactura(null);
            proforma.reabrir();
        }
        return FacturaResponse.from(facturaRepository.save(factura), LocalDate.now());
    }

    /** Autoservicio: facturas del cliente vinculado a la cuenta (sin anuladas). */
    @Transactional(readOnly = true)
    public List<FacturaResponse> misFacturas(String username) {
        Usuario usuario = usuarioRepository.findByUsernameIgnoreCase(username)
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + username));
        Cliente cliente = usuario.getCliente();
        if (cliente == null) {
            throw new ConflictException("Este usuario no tiene un cliente asociado.");
        }
        LocalDate hoy = LocalDate.now();
        return facturaRepository.findByCliente_IdOrderByFechaEmisionDescIdDesc(cliente.getId()).stream()
                .filter(f -> f.getEstado() != EstadoFactura.ANULADA)
                .map(f -> FacturaResponse.from(f, hoy)).toList();
    }

    /** Una factura del cliente de la cuenta (para su PDF); la de otro cliente o anulada "no existe". */
    @Transactional(readOnly = true)
    public FacturaResponse obtenerDeCliente(String username, Long id) {
        return misFacturas(username).stream().filter(f -> f.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Factura no encontrada: " + id));
    }

    private Factura buscar(Long id) {
        return facturaRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Factura no encontrada: " + id));
    }

    private static String descripcionPorDefecto(Viaje viaje) {
        String fecha = viaje.getFechaSalida() == null ? "" : " (" + viaje.getFechaSalida().format(FORMATO_FECHA) + ")";
        return "Transporte " + viaje.getOrigen() + " → " + viaje.getDestino() + fecha + " · Viaje #" + viaje.getId();
    }

    private static String limpiar(String texto) {
        if (texto == null) return null;
        String limpio = texto.trim();
        return limpio.isEmpty() ? null : limpio;
    }
}
