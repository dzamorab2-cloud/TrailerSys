package com.trailersys.backend.demo;

import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.trailersys.backend.carga.Carga;
import com.trailersys.backend.carga.CargaRepository;
import com.trailersys.backend.carga.EstadoCarga;
import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.cliente.ClienteRepository;
import com.trailersys.backend.common.ConflictException;
import com.trailersys.backend.viaje.EstadoViaje;
import com.trailersys.backend.viaje.ViajeService;
import com.trailersys.backend.viaje.dto.RutaDto;
import com.trailersys.backend.viaje.dto.ViajeRequest;

/**
 * "Generar operacion de demo" (solo Administrador): deja el sistema con
 * movimiento para mostrarlo.
 *
 *  - Crea viajes En Curso que salieron hoy (a distintas alturas de su ruta,
 *    un par ya atrasados) y algunos Programados que salen en las proximas
 *    horas. Cada viaje lleva una carga nueva y usa vehiculos y conductores
 *    Disponibles; se crean con ViajeService.crear(), asi que pasan por las
 *    mismas validaciones y cambios de estado que un viaje hecho a mano
 *    (vehiculo y conductor a En Ruta, carga a En Transito, evento de salida).
 *  - Reprograma el proximo servicio de los vehiculos que lo tienen vencido,
 *    repartiendolo entre unos dias atras y los proximos meses.
 *
 * Todo lo creado lleva la marca {@link #MARCA} en observaciones.
 */
@Service
public class DemoOperacionService {

    public static final String MARCA = "Operación de demo";

    /** Ciudad con coordenadas (las mismas de js/ecuador-rutas.js). */
    record Ciudad(String nombre, double lat, double lng) {
    }

    private static final Ciudad QUITO = new Ciudad("Quito", -0.1807, -78.4678);
    private static final Ciudad GUAYAQUIL = new Ciudad("Guayaquil", -2.1709, -79.9224);
    private static final Ciudad CUENCA = new Ciudad("Cuenca", -2.9001, -79.0059);
    private static final Ciudad QUEVEDO = new Ciudad("Quevedo", -1.0286, -79.4635);
    private static final Ciudad SANTO_DOMINGO = new Ciudad("Santo Domingo", -0.2530, -79.1754);
    private static final Ciudad MANTA = new Ciudad("Manta", -0.9677, -80.7089);
    private static final Ciudad ESMERALDAS = new Ciudad("Esmeraldas", 0.9682, -79.6517);
    private static final Ciudad IBARRA = new Ciudad("Ibarra", 0.3517, -78.1223);
    private static final Ciudad AMBATO = new Ciudad("Ambato", -1.2491, -78.6168);
    private static final Ciudad RIOBAMBA = new Ciudad("Riobamba", -1.6636, -78.6546);
    private static final Ciudad MACHALA = new Ciudad("Machala", -3.2581, -79.9554);
    private static final Ciudad LOJA = new Ciudad("Loja", -3.9931, -79.2042);
    private static final Ciudad LATACUNGA = new Ciudad("Latacunga", -0.9352, -78.6155);
    private static final Ciudad BABAHOYO = new Ciudad("Babahoyo", -1.8022, -79.5344);
    private static final Ciudad PORTOVIEJO = new Ciudad("Portoviejo", -1.0546, -80.4545);
    private static final Ciudad TENA = new Ciudad("Tena", -0.9938, -77.8129);

    static final Ciudad[][] RUTAS = {
            {GUAYAQUIL, QUITO}, {QUITO, GUAYAQUIL}, {QUITO, CUENCA}, {GUAYAQUIL, CUENCA},
            {MANTA, GUAYAQUIL}, {GUAYAQUIL, MACHALA}, {QUITO, IBARRA}, {SANTO_DOMINGO, QUITO},
            {QUEVEDO, GUAYAQUIL}, {CUENCA, LOJA}, {AMBATO, RIOBAMBA}, {ESMERALDAS, SANTO_DOMINGO},
            {QUITO, LATACUNGA}, {BABAHOYO, GUAYAQUIL}, {PORTOVIEJO, QUEVEDO}, {QUITO, TENA},
            {MACHALA, CUENCA}, {RIOBAMBA, GUAYAQUIL},
    };

    private static final String[][] CARGAS = {
            {"Refrigerada", "Camarón congelado"}, {"Alimentos", "Arroz en sacos"}, {"Agrícola", "Banano de exportación"},
            {"Construcción", "Cemento en sacos"}, {"Electrodomésticos", "Refrigeradoras"}, {"Farmacéutica", "Medicamentos"},
            {"Agroindustrial", "Cacao en grano"}, {"Automotriz", "Repuestos"}, {"Alimentos", "Atún enlatado"},
            {"Refrigerada", "Flores de exportación"},
    };

    public record Resultado(int viajesEnCurso, int viajesProgramados, int serviciosReprogramados, List<Long> viajes) {
    }

    private final JdbcTemplate jdbc;
    private final ViajeService viajeService;
    private final CargaRepository cargaRepository;
    private final ClienteRepository clienteRepository;

    public DemoOperacionService(JdbcTemplate jdbc, ViajeService viajeService, CargaRepository cargaRepository,
                                ClienteRepository clienteRepository) {
        this.jdbc = jdbc;
        this.viajeService = viajeService;
        this.cargaRepository = cargaRepository;
        this.clienteRepository = clienteRepository;
    }

    @Transactional
    public Resultado generar(int enCurso, int programados) {
        Random azar = new Random();
        int total = enCurso + programados;

        List<long[]> parejas = parejasDisponibles(total);
        List<Long> clientes = jdbc.queryForList(
                "SELECT id FROM clientes WHERE estado = 'ACTIVO' ORDER BY RANDOM() LIMIT ?", Long.class, total);
        if (clientes.isEmpty()) {
            throw new ConflictException("No hay clientes activos para crear viajes de demo.");
        }

        LocalDateTime ahora = LocalDateTime.now().withNano(0);
        LocalDateTime inicioDelDia = ahora.toLocalDate().atStartOfDay();
        List<Long> creados = new ArrayList<>();
        int creadosEnCurso = 0;
        int creadosProgramados = 0;

        for (int i = 0; i < parejas.size(); i++) {
            boolean esEnCurso = i < enCurso;
            Ciudad[] ruta = RUTAS[(i + azar.nextInt(RUTAS.length)) % RUTAS.length];
            Ciudad origen = ruta[0];
            Ciudad destino = ruta[1];
            double km = Math.round(distanciaKm(origen, destino) * 1.3 * 10) / 10.0;
            double minutos = Math.round(km / 55.0 * 60.0 * 10) / 10.0;

            LocalDateTime salida;
            if (esEnCurso) {
                // Los dos primeros van atrasados; el resto, a distintas alturas de la ruta.
                double fraccion = i < 2 ? 1.15 + azar.nextDouble() * 0.2 : 0.08 + azar.nextDouble() * 0.8;
                salida = ahora.minusMinutes(Math.round(minutos * fraccion));
                if (salida.isBefore(inicioDelDia) && i >= 2) {
                    salida = inicioDelDia.plusMinutes(5);
                }
            } else {
                salida = ahora.plusMinutes(45 + azar.nextInt(240));
            }

            Cliente cliente = clienteRepository.findById(clientes.get(i % clientes.size())).orElseThrow();
            String[] tipoCarga = CARGAS[azar.nextInt(CARGAS.length)];
            Carga carga = cargaRepository.save(new Carga(tipoCarga[1], cliente, tipoCarga[0],
                    4000 + azar.nextInt(26) * 1000, origen.nombre(), destino.nombre(), EstadoCarga.PENDIENTE, MARCA));

            RutaDto rutaDto = new RutaDto(origen.lat(), origen.lng(), destino.lat(), destino.lng(), km, minutos, null);
            long[] pareja = parejas.get(i);
            ViajeRequest request = new ViajeRequest(pareja[0], pareja[1], cliente.getId(), carga.getId(),
                    origen.nombre(), destino.nombre(), salida,
                    esEnCurso ? EstadoViaje.EN_CURSO : EstadoViaje.PROGRAMADO, MARCA, rutaDto);
            creados.add(viajeService.crear(request).getId());
            if (esEnCurso) {
                creadosEnCurso++;
            } else {
                creadosProgramados++;
            }
        }

        return new Resultado(creadosEnCurso, creadosProgramados, reprogramarServiciosVencidos(azar), creados);
    }

    /**
     * Pares [vehiculoId, conductorId] Disponibles y sin viaje activo. Primero
     * los conductores con su propio camion asignado; si no alcanzan, se
     * completan con vehiculos y conductores libres sueltos.
     */
    private List<long[]> parejasDisponibles(int cantidad) {
        String sinViajeVehiculo = "NOT EXISTS (SELECT 1 FROM viajes vj WHERE vj.vehiculo_id = v.id AND vj.estado IN ('EN_CURSO','PROGRAMADO'))";
        String sinViajeConductor = "NOT EXISTS (SELECT 1 FROM viajes vj WHERE vj.conductor_id = c.id AND vj.estado IN ('EN_CURSO','PROGRAMADO'))";
        List<long[]> parejas = new ArrayList<>(jdbc.query("""
                SELECT v.id, c.id FROM conductores c JOIN vehiculos v ON v.id = c.vehiculo_id
                WHERE c.estado = 'DISPONIBLE' AND v.estado = 'DISPONIBLE' AND %s AND %s
                ORDER BY RANDOM() LIMIT ?
                """.formatted(sinViajeVehiculo, sinViajeConductor),
                (rs, n) -> new long[] {rs.getLong(1), rs.getLong(2)}, cantidad));
        if (parejas.size() < cantidad) {
            int faltan = cantidad - parejas.size();
            List<Long> usadosV = parejas.stream().map(p -> p[0]).toList();
            List<Long> usadosC = parejas.stream().map(p -> p[1]).toList();
            List<Long> vehiculos = jdbc.queryForList("SELECT v.id FROM vehiculos v WHERE v.estado = 'DISPONIBLE' AND "
                    + sinViajeVehiculo + " ORDER BY RANDOM() LIMIT ?", Long.class, cantidad * 2).stream()
                    .filter(id -> !usadosV.contains(id)).limit(faltan).toList();
            List<Long> conductores = jdbc.queryForList("SELECT c.id FROM conductores c WHERE c.estado = 'DISPONIBLE' AND "
                    + sinViajeConductor + " ORDER BY RANDOM() LIMIT ?", Long.class, cantidad * 2).stream()
                    .filter(id -> !usadosC.contains(id)).limit(faltan).toList();
            for (int i = 0; i < Math.min(vehiculos.size(), conductores.size()); i++) {
                parejas.add(new long[] {vehiculos.get(i), conductores.get(i)});
            }
        }
        if (parejas.isEmpty()) {
            throw new ConflictException("No hay vehículos y conductores disponibles para crear viajes de demo.");
        }
        return parejas;
    }

    /**
     * Para cada vehiculo cuyo proximo servicio (el mayor de sus
     * mantenimientos) ya paso, mueve esa fecha a un dia entre 10 dias atras
     * y unos 4 meses adelante. Asi queda una flota creible: unos pocos
     * vencidos, varios por vencer en el mes y el resto al dia.
     */
    int reprogramarServiciosVencidos(Random azar) {
        LocalDate hoy = LocalDate.now();
        List<Object[]> vencidos = jdbc.query("""
                SELECT m.vehiculo_id, MAX(m.proximo_servicio) FROM mantenimientos m
                WHERE m.proximo_servicio IS NOT NULL GROUP BY m.vehiculo_id
                HAVING MAX(m.proximo_servicio) < ?
                """, (rs, n) -> new Object[] {rs.getLong(1), rs.getDate(2)}, Date.valueOf(hoy));
        List<Object[]> cambios = new ArrayList<>(vencidos.size());
        for (Object[] fila : vencidos) {
            // ~8% queda vencido (hasta 10 dias), ~25% vence en el mes, el resto mas adelante.
            int dias = azar.nextInt(135) - 10;
            cambios.add(new Object[] {Date.valueOf(hoy.plusDays(dias)), fila[0], fila[1]});
        }
        int[][] resultado = jdbc.batchUpdate(
                "UPDATE mantenimientos SET proximo_servicio = ? WHERE vehiculo_id = ? AND proximo_servicio = ? AND fecha <= ?",
                cambios.stream().map(c -> new Object[] {c[0], c[1], c[2], c[0]}).toList(), 1000,
                (ps, c) -> {
                    ps.setDate(1, (Date) c[0]);
                    ps.setLong(2, (Long) c[1]);
                    ps.setDate(3, (Date) c[2]);
                    ps.setDate(4, (Date) c[3]);
                });
        int vehiculos = 0;
        for (int[] lote : resultado) {
            for (int filas : lote) {
                if (filas != 0) {
                    vehiculos++;
                }
            }
        }
        return vehiculos;
    }

    static double distanciaKm(Ciudad a, Ciudad b) {
        double r = 6371.0;
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.asin(Math.sqrt(h));
    }
}
