package com.trailersys.backend.vehiculo.combustible;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/** Foto o PDF del recibo de una carga de combustible, en tabla aparte y sin auditoria. */
@Entity
@Table(name = "vehiculo_combustible_recibos")
public class CargaCombustibleRecibo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(optional = false)
    @JoinColumn(name = "carga_id", nullable = false, unique = true)
    private CargaCombustible carga;

    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] contenido;

    protected CargaCombustibleRecibo() {
    }

    public CargaCombustibleRecibo(CargaCombustible carga, byte[] contenido) {
        this.carga = carga;
        this.contenido = contenido;
    }

    public CargaCombustible getCarga() { return carga; }
    public byte[] getContenido() { return contenido; }
    public void setContenido(byte[] contenido) { this.contenido = contenido; }
}
