package com.trailersys.backend.conductor.documento;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/** Archivo escaneado (PDF o foto) de un documento del conductor, en tabla aparte y sin auditoria. */
@Entity
@Table(name = "conductor_documento_archivos")
public class DocumentoConductorArchivo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(optional = false)
    @JoinColumn(name = "documento_id", nullable = false, unique = true)
    private DocumentoConductor documento;

    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] contenido;

    protected DocumentoConductorArchivo() {
    }

    public DocumentoConductorArchivo(DocumentoConductor documento, byte[] contenido) {
        this.documento = documento;
        this.contenido = contenido;
    }

    public Long getId() { return id; }
    public DocumentoConductor getDocumento() { return documento; }
    public byte[] getContenido() { return contenido; }
    public void setContenido(byte[] contenido) { this.contenido = contenido; }
}
