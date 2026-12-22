package com.trailersys.backend.vehiculo.combustible;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CargaCombustibleReciboRepository extends JpaRepository<CargaCombustibleRecibo, Long> {

    Optional<CargaCombustibleRecibo> findByCarga_Id(Long cargaId);

    void deleteByCarga_Id(Long cargaId);

    @Modifying
    @Query("DELETE FROM CargaCombustibleRecibo r WHERE r.carga.id IN (SELECT c.id FROM CargaCombustible c WHERE c.vehiculo.id = :vehiculoId)")
    void borrarDeVehiculo(@Param("vehiculoId") Long vehiculoId);
}
