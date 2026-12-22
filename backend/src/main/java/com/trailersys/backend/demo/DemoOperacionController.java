package com.trailersys.backend.demo;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** POST /api/demo/operacion: ver {@link DemoOperacionService}. Solo Administrador. */
@RestController
@RequestMapping("/api/demo")
@PreAuthorize("hasRole('ADMINISTRADOR')")
public class DemoOperacionController {

    private final DemoOperacionService service;

    /** En produccion (perfil prod) no se generan datos de prueba sobre la operacion real. */
    private final boolean habilitada;

    public DemoOperacionController(DemoOperacionService service,
                                   @org.springframework.beans.factory.annotation.Value("${trailersys.demo.operacion-habilitada:true}") boolean habilitada) {
        this.service = service;
        this.habilitada = habilitada;
    }

    @PostMapping("/operacion")
    public DemoOperacionService.Resultado generar(@RequestParam(defaultValue = "15") int enCurso,
                                                  @RequestParam(defaultValue = "3") int programados) {
        if (!habilitada) {
            throw new com.trailersys.backend.common.ConflictException(
                    "La operación de demo está desactivada en este servidor (producción).");
        }
        return service.generar(Math.max(0, Math.min(enCurso, 30)), Math.max(0, Math.min(programados, 10)));
    }
}
