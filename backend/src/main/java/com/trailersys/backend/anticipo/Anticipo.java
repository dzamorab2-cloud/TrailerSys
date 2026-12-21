package com.trailersys.backend.anticipo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.facturacion.MetodoPago;
import com.trailersys.backend.facturacion.Pago;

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
import jakarta.persistence.Table;

/**
 * Pago adelantado contra una proforma. Un viaje puede recibir varios, con
 * formas y bancos distintos (transferencia, efectivo, cheque...). Solo los
 * CONFIRMADOS cuentan para el minimo que habilita la salida. La foto del
 * comprobante se guarda aparte (AnticipoComprobante) para no inflar la
 * auditoria de esta tabla.
 */
@Entity
@Table(name = "anticipos", indexes = {
        @Index(name = "idx_anticipos_proforma", columnList = "proforma_id"),
        @Index(name = "idx_anticipos_cliente_estado", columnList = "cliente_id, estado")
})
public class Anticipo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 20, unique = true)
    private String numero;

    @ManyToOne(optional = false)
    @JoinColumn(name = "proforma_id", nullable = false)
    private Proforma proforma;

    @ManyToOne(optional = false)
    @JoinColumn(name = "cliente_id", nullable = false)
    private Cliente cliente;

    @Column(nullable = false)
    private LocalDate fecha;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MetodoPago metodo;

    @Column(length = 80)
    private String banco;

    @Column(length = 120)
    private String referencia;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoAnticipo estado;

    @Column(name = "reportado_por_cliente", nullable = false)
    private boolean reportadoPorCliente;

    @Column(name = "tiene_comprobante", nullable = false)
    private boolean tieneComprobante;

    @Column(length = 500)
    private String observacion;

    @Column(name = "registrado_por", length = 60)
    private String registradoPor;

    @Column(name = "fecha_registro", nullable = false)
    private LocalDateTime fechaRegistro;

    @Column(name = "verificado_por", length = 60)
    private String verificadoPor;

    @Column(name = "fecha_verificacion")
    private LocalDateTime fechaVerificacion;

    @Column(name = "motivo_rechazo", length = 255)
    private String motivoRechazo;

    /** Pago de la factura final en el que se convirtio este anticipo. */
    @ManyToOne
    @JoinColumn(name = "pago_id")
    private Pago pago;

    protected Anticipo() {
    }

    public Anticipo(Proforma proforma, LocalDate fecha, BigDecimal monto, MetodoPago metodo, String banco,
                    String referencia, String observacion, EstadoAnticipo estado, boolean reportadoPorCliente,
                    String registradoPor) {
        this.proforma = proforma;
        this.cliente = proforma.getCliente();
        this.fecha = fecha;
        this.monto = monto;
        this.metodo = metodo;
        this.banco = banco;
        this.referencia = referencia;
        this.observacion = observacion;
        this.estado = estado;
        this.reportadoPorCliente = reportadoPorCliente;
        this.registradoPor = registradoPor;
        this.fechaRegistro = LocalDateTime.now();
    }

    /** Copia de una parte de este anticipo (para trasladar solo una parte del saldo a favor). */
    Anticipo dividir(Proforma destino, BigDecimal parte, String usuario) {
        Anticipo copia = new Anticipo(destino, fecha, parte, metodo, banco, referencia,
                "Saldo a favor trasladado desde " + proforma.getNumero() + " (" + numero + ")",
                EstadoAnticipo.CONFIRMADO, false, usuario);
        copia.verificadoPor = usuario;
        copia.fechaVerificacion = LocalDateTime.now();
        this.monto = this.monto.subtract(parte);
        return copia;
    }

    public Long getId() { return id; }
    public String getNumero() { return numero; }
    public void setNumero(String numero) { this.numero = numero; }
    public Proforma getProforma() { return proforma; }
    public void setProforma(Proforma proforma) { this.proforma = proforma; }
    public Cliente getCliente() { return cliente; }
    public LocalDate getFecha() { return fecha; }
    public BigDecimal getMonto() { return monto; }
    public MetodoPago getMetodo() { return metodo; }
    public String getBanco() { return banco; }
    public String getReferencia() { return referencia; }
    public EstadoAnticipo getEstado() { return estado; }
    public void setEstado(EstadoAnticipo estado) { this.estado = estado; }
    public boolean isReportadoPorCliente() { return reportadoPorCliente; }
    public boolean isTieneComprobante() { return tieneComprobante; }
    public void setTieneComprobante(boolean tieneComprobante) { this.tieneComprobante = tieneComprobante; }
    public String getObservacion() { return observacion; }
    public void setObservacion(String observacion) { this.observacion = observacion; }
    public String getRegistradoPor() { return registradoPor; }
    public LocalDateTime getFechaRegistro() { return fechaRegistro; }
    public String getVerificadoPor() { return verificadoPor; }
    public LocalDateTime getFechaVerificacion() { return fechaVerificacion; }
    public String getMotivoRechazo() { return motivoRechazo; }
    public Pago getPago() { return pago; }
    public void setPago(Pago pago) { this.pago = pago; }

    public void marcarVerificado(EstadoAnticipo nuevo, String usuario) {
        this.estado = nuevo;
        this.verificadoPor = usuario;
        this.fechaVerificacion = LocalDateTime.now();
    }

    public void rechazar(String motivo, String usuario) {
        this.estado = EstadoAnticipo.RECHAZADO;
        this.motivoRechazo = motivo;
        this.verificadoPor = usuario;
        this.fechaVerificacion = LocalDateTime.now();
    }

    /** Cuenta para el tope de la proforma (todo lo que no fue rechazado). */
    public boolean ocupaSaldo() {
        return estado != EstadoAnticipo.RECHAZADO;
    }
}
