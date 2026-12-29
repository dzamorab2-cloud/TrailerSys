package com.trailersys.backend.security;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.trailersys.backend.usuario.EstadoSesion;
import com.trailersys.backend.usuario.UsuarioRepository;

/**
 * Consulta (con una cache corta) el estado de sesion de una cuenta para
 * JwtAuthenticationFilter. Sin cache, cada llamada a la API haria una
 * consulta extra a la base; con ella, como mucho una cada pocos segundos
 * por usuario.
 *
 * La cache NO retrasa una revocacion: quien cierra sesiones, desactiva una
 * cuenta o cambia su contraseña llama a invalidar(), que borra la entrada
 * al confirmarse la transaccion (no antes: si se borrara antes, otra
 * peticion podria volver a guardar el valor viejo mientras la transaccion
 * aun no termina). La app corre en una sola instancia, asi que esto basta.
 */
@Service
public class SesionService {

    private record Entrada(Optional<EstadoSesion> estado, long venceEn) {}

    private final UsuarioRepository usuarioRepository;
    private final long ttlMillis;
    private final Map<Long, Entrada> cache = new ConcurrentHashMap<>();

    public SesionService(UsuarioRepository usuarioRepository,
                         @Value("${trailersys.sesion.cache-segundos:10}") long cacheSegundos) {
        this.usuarioRepository = usuarioRepository;
        this.ttlMillis = cacheSegundos * 1000;
    }

    public Optional<EstadoSesion> estado(Long usuarioId) {
        long ahora = System.currentTimeMillis();
        Entrada entrada = cache.get(usuarioId);
        if (entrada != null && entrada.venceEn() > ahora) {
            return entrada.estado();
        }
        Optional<EstadoSesion> estado = usuarioRepository.buscarEstadoSesion(usuarioId);
        if (cache.size() > 10_000) {
            cache.clear();
        }
        cache.put(usuarioId, new Entrada(estado, ahora + ttlMillis));
        return estado;
    }

    public void invalidar(Long usuarioId) {
        despuesDelCommit(() -> cache.remove(usuarioId));
    }

    public void invalidarTodo() {
        despuesDelCommit(cache::clear);
    }

    private void despuesDelCommit(Runnable accion) {
        accion.run();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    accion.run();
                }
            });
        }
    }
}
