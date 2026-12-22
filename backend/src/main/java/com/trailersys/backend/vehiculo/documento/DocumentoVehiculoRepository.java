package com.trailersys.backend.vehiculo.documento;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocumentoVehiculoRepository extends JpaRepository<DocumentoVehiculo, Long> {

    List<DocumentoVehiculo> findByVehiculo_IdOrderByFechaVencimientoAsc(Long vehiculoId);

    boolean existsByVehiculo_IdAndTipoAndIdNot(Long vehiculoId, String tipo, Long id);

    boolean existsByVehiculo_IdAndTipo(Long vehiculoId, String tipo);

    long countByVehiculo_Id(Long vehiculoId);

    /** Vencidos o que vencen hasta "limite", de toda la flota (con el camion cargado). */
    @Query("""
            SELECT d FROM DocumentoVehiculo d JOIN FETCH d.vehiculo v
            WHERE d.fechaVencimiento <= :limite
            ORDER BY d.fechaVencimiento ASC, v.placa ASC""")
    List<DocumentoVehiculo> vencenHasta(@Param("limite") LocalDate limite);
}
