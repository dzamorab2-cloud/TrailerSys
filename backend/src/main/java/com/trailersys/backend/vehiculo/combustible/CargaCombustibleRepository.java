package com.trailersys.backend.vehiculo.combustible;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CargaCombustibleRepository extends JpaRepository<CargaCombustible, Long> {

    @Query("SELECT c FROM CargaCombustible c LEFT JOIN FETCH c.conductor WHERE c.vehiculo.id = :vehiculoId ORDER BY c.kilometraje ASC")
    List<CargaCombustible> deVehiculo(@Param("vehiculoId") Long vehiculoId);

    @Query("SELECT c FROM CargaCombustible c JOIN FETCH c.vehiculo ORDER BY c.vehiculo.id, c.kilometraje")
    List<CargaCombustible> todasConVehiculo();

    @Modifying
    @Query("UPDATE CargaCombustible c SET c.conductor = null WHERE c.conductor.id = :conductorId")
    void quitarConductor(@Param("conductorId") Long conductorId);

    @Modifying
    @Query("DELETE FROM CargaCombustible c WHERE c.vehiculo.id = :vehiculoId")
    void borrarDeVehiculo(@Param("vehiculoId") Long vehiculoId);
}
