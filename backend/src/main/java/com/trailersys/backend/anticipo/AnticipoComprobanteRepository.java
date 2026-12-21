package com.trailersys.backend.anticipo;

import java.util.Collection;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AnticipoComprobanteRepository extends JpaRepository<AnticipoComprobante, Long> {

    Optional<AnticipoComprobante> findByAnticipo_Id(Long anticipoId);

    void deleteByAnticipo_IdIn(Collection<Long> anticipoIds);
}
