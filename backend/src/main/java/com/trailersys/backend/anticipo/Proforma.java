package com.trailersys.backend.anticipo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.facturacion.Factura;
import com.trailersys.backend.viaje.Viaje;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/**
 * Proforma (cotizacion) de un viaje: se crea al programarlo, con el valor del
 * servicio. Recibe los anticipos del cliente y, al finalizar el viaje, se
 * convierte en la factura final, que descuenta esos anticipos.
 */
@Entity
@Table(name = "proformas", indexes = {
        @Index(name = "idx_proformas_cliente_estado", columnList = "cliente_id, estado")
})
public class Proforma {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 20, unique = true)
    private String numero;

    @OneToOne(optional = false)
    @JoinColumn(name = "viaje_id", nullable = false, unique = true)
    private Viaje viaje;

    @ManyToOne(optional = false)
    @JoinColumn(name = "cliente_id", nullable = false)
    private Cliente cliente;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotal;

    @Column(name = "iva_porcentaje", nullable = false, precision = 5, scale = 2)
    private BigDecimal ivaPorcentaje;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal iva;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoProforma estado = EstadoProforma.VIGENTE;

    @ManyToOne
    @JoinColumn(name = "factura_id")
    private Factura factura;

    @Column(name = "fecha_creacion", nullable = false)
    private LocalDateTime fechaCreacion;

    @Column(name = "creado_por", length = 60)
    private String creadoPor;

    @Column(name = "autorizada_sin_anticipo", nullable = false)
    private boolean autorizadaSinAnticipo;

    @Column(name = "motivo_autorizacion", length = 500)
    private String motivoAutorizacion;

    @Column(name = "autorizado_por", length = 60)
    private String autorizadoPor;

    @Column(name = "fecha_autorizacion")
    private LocalDateTime fechaAutorizacion;

    @Column(name = "motivo_anulacion", length = 255)
    private String motivoAnulacion;

    @Column(name = "fecha_anulacion")
    private LocalDateTime fechaAnulacion;

    protected Proforma() {
    }

    public Proforma(Viaje viaje, Cliente cliente, BigDecimal ivaPorcentaje, String creadoPor) {
        this.viaje = viaje;
        this.cliente = cliente;
        this.ivaPorcentaje = ivaPorcentaje;
        this.creadoPor = creadoPor;
        this.fechaCreacion = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getNumero() { return numero; }
    public void setNumero(String numero) { this.numero = numero; }
    public Viaje getViaje() { return viaje; }
    public Cliente getCliente() { return cliente; }
    public void setCliente(Cliente cliente) { this.cliente = cliente; }
    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }
    public BigDecimal getIvaPorcentaje() { return ivaPorcentaje; }
    public BigDecimal getIva() { return iva; }
    public void setIva(BigDecimal iva) { this.iva = iva; }
    public BigDecimal getTotal() { return total; }
    public void setTotal(BigDecimal total) { this.total = total; }
    public EstadoProforma getEstado() { return estado; }
    public void setEstado(EstadoProforma estado) { this.estado = estado; }
    public Factura getFactura() { return factura; }
    public void setFactura(Factura factura) { this.factura = factura; }
    public LocalDateTime getFechaCreacion() { return fechaCreacion; }
    public String getCreadoPor() { return creadoPor; }
    public boolean isAutorizadaSinAnticipo() { return autorizadaSinAnticipo; }
    public String getMotivoAutorizacion() { return motivoAutorizacion; }
    public String getAutorizadoPor() { return autorizadoPor; }
    public LocalDateTime getFechaAutorizacion() { return fechaAutorizacion; }
    public String getMotivoAnulacion() { return motivoAnulacion; }
    public LocalDateTime getFechaAnulacion() { return fechaAnulacion; }

    public void autorizarSinAnticipo(String motivo, String usuario) {
        this.autorizadaSinAnticipo = true;
        this.motivoAutorizacion = motivo;
        this.autorizadoPor = usuario;
        this.fechaAutorizacion = LocalDateTime.now();
    }

    public void anular(String motivo) {
        this.estado = EstadoProforma.ANULADA;
        this.motivoAnulacion = motivo;
        this.fechaAnulacion = LocalDateTime.now();
    }

    public void reabrir() {
        this.estado = EstadoProforma.VIGENTE;
        this.motivoAnulacion = null;
        this.fechaAnulacion = null;
    }
}
