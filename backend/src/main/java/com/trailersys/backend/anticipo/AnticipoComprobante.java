package com.trailersys.backend.anticipo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/** Foto del comprobante de un anticipo (data URL), en tabla aparte de "anticipos". */
@Entity
@Table(name = "anticipo_comprobantes")
public class AnticipoComprobante {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(optional = false)
    @JoinColumn(name = "anticipo_id", nullable = false, unique = true)
    private Anticipo anticipo;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String imagen;

    protected AnticipoComprobante() {
    }

    public AnticipoComprobante(Anticipo anticipo, String imagen) {
        this.anticipo = anticipo;
        this.imagen = imagen;
    }

    public Long getId() { return id; }
    public Anticipo getAnticipo() { return anticipo; }
    public String getImagen() { return imagen; }
}
