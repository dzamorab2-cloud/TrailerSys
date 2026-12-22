package com.trailersys.backend.vehiculo.combustible;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import com.trailersys.backend.conductor.Conductor;
import com.trailersys.backend.vehiculo.Vehiculo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Carga de combustible de un camion. Se guarda siempre en galones (si se
 * registra en litros se convierte) y el odometro de ese momento, que sirve para
 * calcular el rendimiento (km por galon) contra la carga anterior.
 * La foto del recibo va en otra tabla (vehiculo_combustible_recibos).
 */
@Entity
@Table(name = "vehiculo_combustible", indexes = {
        @Index(name = "idx_vehiculo_combustible_vehiculo", columnList = "vehiculo_id, kilometraje"),
        @Index(name = "idx_vehiculo_combustible_fecha", columnList = "fecha") },
        uniqueConstraints = @jakarta.persistence.UniqueConstraint(name = "ux_vehiculo_combustible_odometro",
                columnNames = { "vehiculo_id", "kilometraje" }))
public class CargaCombustible {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "vehiculo_id", nullable = false)
    private Vehiculo vehiculo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "conductor_id")
    private Conductor conductor;

    @Column(nullable = false)
    private LocalDate fecha;

    @Column(nullable = false)
    private Integer kilometraje;

    @Column(nullable = false, precision = 10, scale = 3)
    private BigDecimal galones;

    /** Unidad en la que se registro (GALONES o LITROS), solo para mostrarla igual. */
    @Column(name = "unidad_registro", nullable = false, length = 10)
    private String unidadRegistro;

    @Column(name = "precio_galon", nullable = false, precision = 10, scale = 3)
    private BigDecimal precioGalon;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    @Column(length = 120)
    private String estacion;

    @Column(length = 300)
    private String observacion;

    @Column(name = "recibo_nombre", length = 200)
    private String reciboNombre;

    @Column(name = "recibo_tipo", length = 60)
    private String reciboTipo;

    @Column(name = "registrado_por", length = 80)
    private String registradoPor;

    @Column(name = "fecha_registro", nullable = false)
    private LocalDateTime fechaRegistro;

    @Column(name = "actualizado_por", length = 80)
    private String actualizadoPor;

    @Column(name = "fecha_actualizacion")
    private LocalDateTime fechaActualizacion;

    protected CargaCombustible() {
    }

    public CargaCombustible(Vehiculo vehiculo, String registradoPor) {
        this.vehiculo = vehiculo;
        this.registradoPor = registradoPor;
        this.fechaRegistro = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public Vehiculo getVehiculo() { return vehiculo; }
    public Conductor getConductor() { return conductor; }
    public void setConductor(Conductor conductor) { this.conductor = conductor; }
    public LocalDate getFecha() { return fecha; }
    public void setFecha(LocalDate fecha) { this.fecha = fecha; }
    public Integer getKilometraje() { return kilometraje; }
    public void setKilometraje(Integer kilometraje) { this.kilometraje = kilometraje; }
    public BigDecimal getGalones() { return galones; }
    public void setGalones(BigDecimal galones) { this.galones = galones; }
    public String getUnidadRegistro() { return unidadRegistro; }
    public void setUnidadRegistro(String unidadRegistro) { this.unidadRegistro = unidadRegistro; }
    public BigDecimal getPrecioGalon() { return precioGalon; }
    public void setPrecioGalon(BigDecimal precioGalon) { this.precioGalon = precioGalon; }
    public BigDecimal getTotal() { return total; }
    public void setTotal(BigDecimal total) { this.total = total; }
    public String getEstacion() { return estacion; }
    public void setEstacion(String estacion) { this.estacion = estacion; }
    public String getObservacion() { return observacion; }
    public void setObservacion(String observacion) { this.observacion = observacion; }
    public String getReciboNombre() { return reciboNombre; }
    public String getReciboTipo() { return reciboTipo; }
    public void setRecibo(String nombre, String tipo) { this.reciboNombre = nombre; this.reciboTipo = tipo; }
    public String getRegistradoPor() { return registradoPor; }
    public LocalDateTime getFechaRegistro() { return fechaRegistro; }
    public void marcarActualizado(String usuario) {
        this.actualizadoPor = usuario;
        this.fechaActualizacion = LocalDateTime.now();
    }
}
