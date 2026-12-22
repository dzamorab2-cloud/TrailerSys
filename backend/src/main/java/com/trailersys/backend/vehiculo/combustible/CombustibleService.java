package com.trailersys.backend.vehiculo.combustible;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trailersys.backend.common.ResourceNotFoundException;
import com.trailersys.backend.conductor.Conductor;
import com.trailersys.backend.conductor.ConductorRepository;
import com.trailersys.backend.vehiculo.Vehiculo;
import com.trailersys.backend.vehiculo.VehiculoRepository;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.Anormal;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.CargaRequest;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.CargaResponse;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.CombustibleVehiculo;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.Mes;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.PorVehiculo;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.ResumenFlota;
import com.trailersys.backend.vehiculo.combustible.CombustibleDtos.ResumenVehiculo;

/**
 * Cargas de combustible por camion. El odometro tiene que crecer con la fecha:
 * una carga no puede marcar menos km que una anterior ni mas que una posterior.
 * El rendimiento de cada carga es km recorridos desde la carga anterior entre
 * los galones cargados (llenando el tanque cada vez, que es como se trabaja).
 * Una carga es anormal si rinde menos del 75% o mas del 140% del promedio del
 * mismo camion (sin contarla), cuando hay al menos 3 cargas para comparar.
 */
@Service
public class CombustibleService {

    public static final long MAX_RECIBO = 10L * 1024 * 1024;
    static final BigDecimal LITROS_POR_GALON = new BigDecimal("3.785411784");
    private static final BigDecimal MAX_GALONES = new BigDecimal("500");
    private static final BigDecimal MAX_PRECIO_GALON = new BigDecimal("50");
    private static final double BAJO = 0.75;
    private static final double ALTO = 1.40;
    private static final int MINIMO_PARA_COMPARAR = 3;
    private static final Set<String> TIPOS_RECIBO = Set.of("application/pdf", "image/jpeg", "image/png", "image/webp");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final CargaCombustibleRepository repository;
    private final CargaCombustibleReciboRepository reciboRepository;
    private final VehiculoRepository vehiculoRepository;
    private final ConductorRepository conductorRepository;

    public CombustibleService(CargaCombustibleRepository repository, CargaCombustibleReciboRepository reciboRepository,
                              VehiculoRepository vehiculoRepository, ConductorRepository conductorRepository) {
        this.repository = repository;
        this.reciboRepository = reciboRepository;
        this.vehiculoRepository = vehiculoRepository;
        this.conductorRepository = conductorRepository;
    }

    // ------------------------------------------------------------------ consultas

    @Transactional(readOnly = true)
    public CombustibleVehiculo deVehiculo(Long vehiculoId) {
        vehiculo(vehiculoId);
        List<Calculo> calculos = analizar(repository.deVehiculo(vehiculoId));
        LocalDate hoy = LocalDate.now();
        BigDecimal galones = BigDecimal.ZERO, gasto = BigDecimal.ZERO, gastoMes = BigDecimal.ZERO, gastoAnio = BigDecimal.ZERO;
        for (Calculo c : calculos) {
            CargaCombustible k = c.carga();
            galones = galones.add(k.getGalones());
            gasto = gasto.add(k.getTotal());
            if (YearMonth.from(k.getFecha()).equals(YearMonth.from(hoy))) gastoMes = gastoMes.add(k.getTotal());
            if (k.getFecha().getYear() == hoy.getYear()) gastoAnio = gastoAnio.add(k.getTotal());
        }
        Promedio p = promedio(calculos, null);
        ResumenVehiculo resumen = new ResumenVehiculo(calculos.size(), galones.setScale(2, RoundingMode.HALF_UP), gasto,
                gastoMes, gastoAnio, p.rendimiento(), p.costoKm(), calculos.stream().filter(Calculo::anormal).count());
        List<CargaResponse> cargas = new ArrayList<>(calculos.stream().map(this::respuesta).toList());
        cargas.sort(Comparator.comparing(CargaResponse::fecha).thenComparing(CargaResponse::kilometraje).reversed());
        return new CombustibleVehiculo(resumen, cargas);
    }

    @Transactional(readOnly = true)
    public ResumenFlota resumenFlota() {
        LocalDate hoy = LocalDate.now();
        YearMonth actual = YearMonth.from(hoy);
        Map<YearMonth, BigDecimal[]> meses = new LinkedHashMap<>();
        for (int i = 11; i >= 0; i--) meses.put(actual.minusMonths(i), new BigDecimal[] { BigDecimal.ZERO, BigDecimal.ZERO });
        Map<Long, List<CargaCombustible>> porCamion = new LinkedHashMap<>();
        for (CargaCombustible c : repository.todasConVehiculo()) {
            porCamion.computeIfAbsent(c.getVehiculo().getId(), k -> new ArrayList<>()).add(c);
        }
        List<PorVehiculo> porVehiculo = new ArrayList<>();
        List<Anormal> anormales = new ArrayList<>();
        List<Calculo> todos = new ArrayList<>();
        BigDecimal gastoAnio = BigDecimal.ZERO;
        for (List<CargaCombustible> cargas : porCamion.values()) {
            List<Calculo> calculos = analizar(cargas);
            todos.addAll(calculos);
            Vehiculo v = cargas.get(0).getVehiculo();
            BigDecimal gasto12 = BigDecimal.ZERO;
            for (Calculo c : calculos) {
                CargaCombustible k = c.carga();
                BigDecimal[] mes = meses.get(YearMonth.from(k.getFecha()));
                if (mes != null) {
                    mes[0] = mes[0].add(k.getTotal());
                    mes[1] = mes[1].add(k.getGalones());
                    gasto12 = gasto12.add(k.getTotal());
                }
                if (k.getFecha().getYear() == hoy.getYear()) gastoAnio = gastoAnio.add(k.getTotal());
                if (c.anormal() && !k.getFecha().isBefore(hoy.minusDays(30))) {
                    anormales.add(new Anormal(v.getId(), v.getPlaca(), k.getId(), k.getFecha(), c.rendimiento(),
                            c.promedioComparado(), c.motivo()));
                }
            }
            Promedio p = promedio(calculos, null);
            porVehiculo.add(new PorVehiculo(v.getId(), v.getPlaca(), calculos.size(), gasto12, p.rendimiento(),
                    p.costoKm(), calculos.stream().filter(Calculo::anormal).count()));
        }
        porVehiculo.sort(Comparator.comparing(PorVehiculo::gasto12Meses).reversed());
        anormales.sort(Comparator.comparing(Anormal::fecha).reversed());
        Locale es = Locale.forLanguageTag("es-EC");
        List<Mes> porMes = meses.entrySet().stream().map(e -> {
            String nombre = e.getKey().getMonth().getDisplayName(TextStyle.SHORT, es).replace(".", "");
            return new Mes(nombre.substring(0, 1).toUpperCase(es) + nombre.substring(1) + " " + (e.getKey().getYear() % 100),
                    e.getValue()[0], e.getValue()[1].setScale(2, RoundingMode.HALF_UP));
        }).toList();
        BigDecimal[] esteMes = meses.get(actual);
        Promedio flota = promedio(todos, null);
        return new ResumenFlota(esteMes[0], gastoAnio, esteMes[1].setScale(2, RoundingMode.HALF_UP), flota.rendimiento(),
                flota.costoKm(), porMes, porVehiculo, anormales);
    }

    /** Cargas anormales de los ultimos dias (para la campana). */
    @Transactional(readOnly = true)
    public long contarAnormalesRecientes(int dias) {
        LocalDate desde = LocalDate.now().minusDays(dias);
        Map<Long, List<CargaCombustible>> porCamion = new LinkedHashMap<>();
        for (CargaCombustible c : repository.todasConVehiculo()) {
            porCamion.computeIfAbsent(c.getVehiculo().getId(), k -> new ArrayList<>()).add(c);
        }
        return porCamion.values().stream().flatMap(l -> analizar(l).stream())
                .filter(c -> c.anormal() && !c.carga().getFecha().isBefore(desde)).count();
    }

    // ------------------------------------------------------------------ escritura

    @Transactional
    public CargaResponse crear(Long vehiculoId, CargaRequest r, String usuario) {
        Vehiculo v = vehiculo(vehiculoId);
        CargaCombustible c = new CargaCombustible(v, usuario);
        aplicar(c, r, null);
        repository.save(c);
        actualizarOdometro(v, c.getKilometraje());
        return buscarRespuesta(vehiculoId, c.getId());
    }

    @Transactional
    public CargaResponse actualizar(Long vehiculoId, Long id, CargaRequest r, String usuario) {
        CargaCombustible c = buscar(vehiculoId, id);
        aplicar(c, r, id);
        c.marcarActualizado(usuario);
        actualizarOdometro(c.getVehiculo(), c.getKilometraje());
        return buscarRespuesta(vehiculoId, id);
    }

    @Transactional
    public void eliminar(Long vehiculoId, Long id) {
        CargaCombustible c = buscar(vehiculoId, id);
        reciboRepository.deleteByCarga_Id(id);
        repository.delete(c);
    }

    /** Al borrar un camion se van sus cargas y recibos. */
    @Transactional
    public void eliminarDeVehiculo(Long vehiculoId) {
        reciboRepository.borrarDeVehiculo(vehiculoId);
        repository.borrarDeVehiculo(vehiculoId);
    }

    @Transactional
    public CargaResponse subirRecibo(Long vehiculoId, Long id, String nombre, String tipo, byte[] contenido) {
        CargaCombustible c = buscar(vehiculoId, id);
        if (contenido == null || contenido.length == 0 || contenido.length > MAX_RECIBO) {
            throw new IllegalArgumentException("El recibo debe pesar entre 1 byte y 10 MB.");
        }
        if (tipo == null || !TIPOS_RECIBO.contains(tipo)
                || !com.trailersys.backend.vehiculo.documento.DocumentoVehiculoService.coincideConElContenido(tipo, contenido)) {
            throw new IllegalArgumentException("El recibo debe ser una foto (JPG, PNG o WEBP) o un PDF.");
        }
        CargaCombustibleRecibo recibo = reciboRepository.findByCarga_Id(id).orElse(null);
        if (recibo == null) {
            reciboRepository.save(new CargaCombustibleRecibo(c, contenido));
        } else {
            recibo.setContenido(contenido);
        }
        String limpio = nombre == null || nombre.isBlank() ? "recibo" : nombre.replaceAll("[\\\\/:*?\"<>|]", "_");
        c.setRecibo(limpio.length() > 200 ? limpio.substring(limpio.length() - 200) : limpio, tipo);
        return buscarRespuesta(vehiculoId, id);
    }

    public record Recibo(String nombre, String tipo, byte[] contenido) {
    }

    @Transactional(readOnly = true)
    public Recibo recibo(Long vehiculoId, Long id) {
        CargaCombustible c = buscar(vehiculoId, id);
        CargaCombustibleRecibo r = reciboRepository.findByCarga_Id(id)
                .orElseThrow(() -> new ResourceNotFoundException("Esta carga no tiene recibo adjunto."));
        return new Recibo(c.getReciboNombre(), c.getReciboTipo(), r.getContenido());
    }

    // ------------------------------------------------------------------ reglas

    private void aplicar(CargaCombustible c, CargaRequest r, Long idActual) {
        LocalDate hoy = LocalDate.now();
        if (r.fecha().isAfter(hoy)) {
            throw new IllegalArgumentException("La fecha de la carga no puede ser futura.");
        }
        if (r.fecha().isBefore(hoy.minusYears(5))) {
            throw new IllegalArgumentException("Revisa la fecha: es de hace más de 5 años.");
        }
        if (r.kilometraje() < 0 || r.kilometraje() > 5_000_000) {
            throw new IllegalArgumentException("El odómetro debe estar entre 0 y 5.000.000 km.");
        }
        String unidad = r.unidad() == null || r.unidad().isBlank() ? "GALONES" : r.unidad().trim().toUpperCase(Locale.ROOT);
        if (!unidad.equals("GALONES") && !unidad.equals("LITROS")) {
            throw new IllegalArgumentException("La unidad debe ser galones o litros.");
        }
        if (r.cantidad().signum() <= 0) {
            throw new IllegalArgumentException("La cantidad cargada debe ser mayor que cero.");
        }
        if (r.precioUnitario().signum() <= 0) {
            throw new IllegalArgumentException("El precio debe ser mayor que cero.");
        }
        boolean litros = unidad.equals("LITROS");
        BigDecimal galones = litros ? r.cantidad().divide(LITROS_POR_GALON, 3, RoundingMode.HALF_UP)
                : r.cantidad().setScale(3, RoundingMode.HALF_UP);
        if (galones.compareTo(MAX_GALONES) > 0) {
            throw new IllegalArgumentException("Revisa la cantidad: son más de 500 galones en una sola carga.");
        }
        BigDecimal total = r.cantidad().multiply(r.precioUnitario()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal precioGalon = total.divide(galones, 3, RoundingMode.HALF_UP);
        if (precioGalon.compareTo(MAX_PRECIO_GALON) > 0) {
            throw new IllegalArgumentException("Revisa el precio: sale a más de $50 por galón.");
        }
        validarOdometro(c.getVehiculo().getId(), idActual, r.fecha(), r.kilometraje());

        Conductor conductor = null;
        if (r.conductorId() != null) {
            conductor = conductorRepository.findById(r.conductorId())
                    .orElseThrow(() -> new ResourceNotFoundException("Conductor no encontrado: " + r.conductorId()));
        }
        c.setFecha(r.fecha());
        c.setKilometraje(r.kilometraje());
        c.setGalones(galones);
        c.setUnidadRegistro(unidad);
        c.setPrecioGalon(precioGalon);
        c.setTotal(total);
        c.setConductor(conductor);
        c.setEstacion(limpiar(r.estacion()));
        c.setObservacion(limpiar(r.observacion()));
    }

    private void validarOdometro(Long vehiculoId, Long idActual, LocalDate fecha, int km) {
        for (CargaCombustible o : repository.deVehiculo(vehiculoId)) {
            if (o.getId().equals(idActual)) continue;
            int cmp = o.getFecha().compareTo(fecha);
            if (o.getKilometraje() == km) {
                throw new IllegalArgumentException("Ya hay una carga con " + km(km) + " en el odómetro ("
                        + o.getFecha().format(FECHA) + ").");
            }
            if (cmp < 0 && o.getKilometraje() > km) {
                throw new IllegalArgumentException("El odómetro no puede bajar: la carga del " + o.getFecha().format(FECHA)
                        + " ya marcaba " + km(o.getKilometraje()) + ".");
            }
            if (cmp > 0 && o.getKilometraje() < km) {
                throw new IllegalArgumentException("El odómetro no cuadra: la carga posterior del "
                        + o.getFecha().format(FECHA) + " marca " + km(o.getKilometraje()) + ".");
            }
        }
    }

    private void actualizarOdometro(Vehiculo v, int km) {
        if (v.getKilometraje() == null || v.getKilometraje() < km) {
            v.setKilometraje(km);
        }
    }

    // ------------------------------------------------------------------ calculos

    record Calculo(CargaCombustible carga, Integer km, BigDecimal rendimiento, BigDecimal costoKm, boolean anormal,
                   String motivo, BigDecimal promedioComparado) {
    }

    private record Promedio(BigDecimal rendimiento, BigDecimal costoKm) {
    }

    /** cargas ordenadas por odometro ascendente, de un solo camion. */
    static List<Calculo> analizar(List<CargaCombustible> cargas) {
        List<CargaCombustible> orden = new ArrayList<>(cargas);
        orden.sort(Comparator.comparing(CargaCombustible::getKilometraje));
        List<Calculo> base = new ArrayList<>();
        for (int i = 0; i < orden.size(); i++) {
            CargaCombustible c = orden.get(i);
            if (i == 0) {
                base.add(new Calculo(c, null, null, null, false, null, null));
                continue;
            }
            int km = c.getKilometraje() - orden.get(i - 1).getKilometraje();
            BigDecimal rend = BigDecimal.valueOf(km).divide(c.getGalones(), 2, RoundingMode.HALF_UP);
            BigDecimal costo = km == 0 ? null : c.getTotal().divide(BigDecimal.valueOf(km), 3, RoundingMode.HALF_UP);
            base.add(new Calculo(c, km, rend, costo, false, null, null));
        }
        List<Calculo> resultado = new ArrayList<>();
        for (Calculo c : base) {
            if (c.km() == null) {
                resultado.add(c);
                continue;
            }
            List<Calculo> otros = base.stream().filter(o -> o.km() != null && o != c).toList();
            if (otros.size() < MINIMO_PARA_COMPARAR) {
                resultado.add(c);
                continue;
            }
            BigDecimal prom = promedio(otros, null).rendimiento();
            double r = c.rendimiento().doubleValue();
            String motivo = null;
            if (r < prom.doubleValue() * BAJO) {
                motivo = "Consumo alto: rindió " + c.rendimiento() + " km/gal y el camión suele rendir " + prom
                        + ". Revisa fugas, la conducción o el registro.";
            } else if (r > prom.doubleValue() * ALTO) {
                motivo = "Rendimiento inusual: " + c.rendimiento() + " km/gal frente a " + prom
                        + " de costumbre. ¿Faltó registrar una carga anterior?";
            }
            resultado.add(new Calculo(c.carga(), c.km(), c.rendimiento(), c.costoKm(), motivo != null, motivo, prom));
        }
        return resultado;
    }

    private static Promedio promedio(List<Calculo> calculos, Object ignorado) {
        long km = 0;
        BigDecimal galones = BigDecimal.ZERO, total = BigDecimal.ZERO;
        for (Calculo c : calculos) {
            if (c.km() == null) continue;
            km += c.km();
            galones = galones.add(c.carga().getGalones());
            total = total.add(c.carga().getTotal());
        }
        if (km == 0 || galones.signum() == 0) return new Promedio(null, null);
        return new Promedio(BigDecimal.valueOf(km).divide(galones, 2, RoundingMode.HALF_UP),
                total.divide(BigDecimal.valueOf(km), 3, RoundingMode.HALF_UP));
    }

    private CargaResponse respuesta(Calculo c) {
        CargaCombustible k = c.carga();
        Conductor d = k.getConductor();
        return new CargaResponse(k.getId(), k.getVehiculo().getId(), k.getFecha(), k.getKilometraje(),
                k.getGalones().setScale(2, RoundingMode.HALF_UP),
                k.getGalones().multiply(LITROS_POR_GALON).setScale(2, RoundingMode.HALF_UP),
                k.getUnidadRegistro(), k.getPrecioGalon(), k.getTotal(), k.getEstacion(),
                d == null ? null : d.getId(), d == null ? null : d.getNombres(), k.getObservacion(),
                k.getReciboNombre() != null, k.getReciboNombre(), c.km(), c.rendimiento(), c.costoKm(), c.anormal(),
                c.motivo(), k.getRegistradoPor());
    }

    private CargaResponse buscarRespuesta(Long vehiculoId, Long id) {
        repository.flush();
        return analizar(repository.deVehiculo(vehiculoId)).stream().filter(c -> c.carga().getId().equals(id))
                .map(this::respuesta).findFirst().orElseThrow();
    }

    private Vehiculo vehiculo(Long id) {
        return vehiculoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Vehículo no encontrado: " + id));
    }

    private CargaCombustible buscar(Long vehiculoId, Long id) {
        return repository.findById(id).filter(c -> c.getVehiculo().getId().equals(vehiculoId))
                .orElseThrow(() -> new ResourceNotFoundException("Carga de combustible no encontrada: " + id));
    }

    private static String km(int km) {
        return String.format(Locale.forLanguageTag("es-EC"), "%,d km", km);
    }

    private static String limpiar(String texto) {
        if (texto == null) return null;
        String t = texto.trim().replaceAll("\\s+", " ");
        return t.isEmpty() ? null : t;
    }
}
