package com.trailersys.backend.anticipo;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AnticipoRepository extends JpaRepository<Anticipo, Long> {

    List<Anticipo> findByProforma_IdOrderByIdAsc(Long proformaId);

    List<Anticipo> findByProforma_IdIn(Collection<Long> proformaIds);

    /** Saldo a favor: anticipos confirmados de proformas anuladas (viaje cancelado). */
    List<Anticipo> findByCliente_IdAndEstadoAndProforma_EstadoOrderByFechaAscIdAsc(
            Long clienteId, EstadoAnticipo estado, EstadoProforma estadoProforma);

    long countByEstado(EstadoAnticipo estado);
}
