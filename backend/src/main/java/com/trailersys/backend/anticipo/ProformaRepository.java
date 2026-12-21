package com.trailersys.backend.anticipo;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProformaRepository extends JpaRepository<Proforma, Long> {

    Optional<Proforma> findByViaje_Id(Long viajeId);

    List<Proforma> findByViaje_IdIn(Collection<Long> viajeIds);

    List<Proforma> findByFactura_Id(Long facturaId);

    List<Proforma> findByCliente_IdOrderByIdDesc(Long clienteId);

    @Query("""
            select p from Proforma p
            where (:clienteId = 0 or p.cliente.id = :clienteId)
              and p.estado in :estados
            order by p.id desc
            """)
    List<Proforma> buscar(@Param("clienteId") Long clienteId, @Param("estados") Collection<EstadoProforma> estados,
                          Pageable pageable);
}
