package com.trailersys.backend.vehiculo.documento;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentoVehiculoArchivoRepository extends JpaRepository<DocumentoVehiculoArchivo, Long> {

    Optional<DocumentoVehiculoArchivo> findByDocumento_Id(Long documentoId);

    void deleteByDocumento_Id(Long documentoId);
}
