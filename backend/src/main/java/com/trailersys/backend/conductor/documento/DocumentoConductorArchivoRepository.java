package com.trailersys.backend.conductor.documento;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentoConductorArchivoRepository extends JpaRepository<DocumentoConductorArchivo, Long> {

    Optional<DocumentoConductorArchivo> findByDocumento_Id(Long documentoId);

    void deleteByDocumento_Id(Long documentoId);
}
