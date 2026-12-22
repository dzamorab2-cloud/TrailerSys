package com.trailersys.backend.conductor.documento;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocumentoConductorRepository extends JpaRepository<DocumentoConductor, Long> {

    List<DocumentoConductor> findByConductor_IdOrderByFechaVencimientoAsc(Long conductorId);

    boolean existsByConductor_IdAndTipoAndIdNot(Long conductorId, String tipo, Long id);

    boolean existsByConductor_IdAndTipo(Long conductorId, String tipo);

    long countByConductor_Id(Long conductorId);

    /** Vencidos o que vencen hasta "limite", de todos los conductores (con el conductor cargado). */
    @Query("""
            SELECT d FROM DocumentoConductor d JOIN FETCH d.conductor v
            WHERE d.fechaVencimiento <= :limite
            ORDER BY d.fechaVencimiento ASC, v.nombres ASC""")
    List<DocumentoConductor> vencenHasta(@Param("limite") LocalDate limite);
}
