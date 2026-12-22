package com.trailersys.backend.vehiculo.documento;

import java.time.LocalDate;
import java.time.LocalDateTime;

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
 * Documento con vencimiento de un camion (SOAT, matricula, revision tecnica,
 * permiso de operacion, poliza de seguro u otro). El archivo escaneado va en
 * otra tabla (vehiculo_documento_archivos) para que listar no cargue PDFs.
 * El tipo es texto (no enum con CHECK) para poder sumar tipos sin migracion.
 */
@Entity
@Table(name = "vehiculo_documentos", indexes = {
        @Index(name = "idx_vehiculo_documentos_vehiculo", columnList = "vehiculo_id"),
        @Index(name = "idx_vehiculo_documentos_vencimiento", columnList = "fecha_vencimiento") })
public class DocumentoVehiculo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "vehiculo_id", nullable = false)
    private Vehiculo vehiculo;

    @Column(nullable = false, length = 30)
    private String tipo;

    /** Nombre del documento cuando el tipo es OTRO (ej. "Permiso de carga peligrosa"). */
    @Column(length = 80)
    private String nombre;

    @Column(length = 60)
    private String numero;

    @Column(name = "fecha_emision")
    private LocalDate fechaEmision;

    @Column(name = "fecha_vencimiento", nullable = false)
    private LocalDate fechaVencimiento;

    @Column(length = 300)
    private String observacion;

    @Column(name = "archivo_nombre", length = 200)
    private String archivoNombre;

    @Column(name = "archivo_tipo", length = 60)
    private String archivoTipo;

    @Column(name = "archivo_tamano")
    private Long archivoTamano;

    @Column(name = "registrado_por", length = 80)
    private String registradoPor;

    @Column(name = "fecha_registro", nullable = false)
    private LocalDateTime fechaRegistro;

    @Column(name = "actualizado_por", length = 80)
    private String actualizadoPor;

    @Column(name = "fecha_actualizacion")
    private LocalDateTime fechaActualizacion;

    protected DocumentoVehiculo() {
    }

    public DocumentoVehiculo(Vehiculo vehiculo, String registradoPor) {
        this.vehiculo = vehiculo;
        this.registradoPor = registradoPor;
        this.fechaRegistro = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public Vehiculo getVehiculo() { return vehiculo; }
    public String getTipo() { return tipo; }
    public void setTipo(String tipo) { this.tipo = tipo; }
    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }
    public String getNumero() { return numero; }
    public void setNumero(String numero) { this.numero = numero; }
    public LocalDate getFechaEmision() { return fechaEmision; }
    public void setFechaEmision(LocalDate fechaEmision) { this.fechaEmision = fechaEmision; }
    public LocalDate getFechaVencimiento() { return fechaVencimiento; }
    public void setFechaVencimiento(LocalDate fechaVencimiento) { this.fechaVencimiento = fechaVencimiento; }
    public String getObservacion() { return observacion; }
    public void setObservacion(String observacion) { this.observacion = observacion; }
    public String getArchivoNombre() { return archivoNombre; }
    public String getArchivoTipo() { return archivoTipo; }
    public Long getArchivoTamano() { return archivoTamano; }
    public String getRegistradoPor() { return registradoPor; }
    public LocalDateTime getFechaRegistro() { return fechaRegistro; }
    public String getActualizadoPor() { return actualizadoPor; }
    public LocalDateTime getFechaActualizacion() { return fechaActualizacion; }

    public void marcarActualizado(String usuario) {
        this.actualizadoPor = usuario;
        this.fechaActualizacion = LocalDateTime.now();
    }

    public void setArchivo(String nombre, String tipo, Long tamano) {
        this.archivoNombre = nombre;
        this.archivoTipo = tipo;
        this.archivoTamano = tamano;
    }
}
