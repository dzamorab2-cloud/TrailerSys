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

    public DemoOperacionController(DemoOperacionService service) {
        this.service = service;
    }

    @PostMapping("/operacion")
    public DemoOperacionService.Resultado generar(@RequestParam(defaultValue = "15") int enCurso,
                                                  @RequestParam(defaultValue = "3") int programados) {
        return service.generar(Math.max(0, Math.min(enCurso, 30)), Math.max(0, Math.min(programados, 10)));
    }
}
