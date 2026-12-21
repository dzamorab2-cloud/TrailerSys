/**
 * "Mi jornada" - Dashboard del Conductor (pensado tambien para celular):
 *  - Encabezado verde con su estado y acceso a Mis viajes.
 *  - Aviso si su licencia esta vencida o vence en los proximos 30 dias.
 *  - Su viaje actual (en curso o el proximo programado): ruta en el mapa,
 *    camion en su ultima ubicacion reportada (o estimada por el tiempo),
 *    avance, llegada estimada, cliente y carga, y botones para reportar un
 *    evento, confirmar la llegada o ver la guia (abren el detalle de Mis
 *    viajes, que ya tiene esa logica).
 *  - Indicadores, su perfil y su camion, viajes por mes y recientes.
 * Datos: GET /mis-viajes/perfil, /resumen, /activo, /mis-viajes y
 * /seguimiento/eventos/ubicacion-reportada (solo de sus propios viajes).
 */
(function () {
  const session = trailersysGetSession();
  if (session?.role !== "conductor") return;

  const $ = (id) => document.getElementById(id);
  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const num = (v) => Number(v || 0).toLocaleString("es-EC");
  const MAX_PHOTO_BYTES = 3 * 1024 * 1024;
  const ESTADO_BADGE = { Programado: "badge-info", "En Curso": "badge-warning", Finalizado: "badge-success", Cancelado: "badge-danger" };

  $("dashboardGenericView").hidden = true;
  $("dashboardConductorView").hidden = false;

  let mapa = null;
  let perfilActual = null;

  function initials(name) {
    return String(name || "").trim().split(/\s+/).slice(0, 2).map((p) => p[0]).join("").toUpperCase();
  }

  function abrirViaje(id) {
    if (trailersysIrAModulo("mis-viajes")) window.trailersysAbrirMiViaje?.(id);
  }

  // ---------- Encabezado ----------
  function renderHero(perfil, activo) {
    const nombre = (perfil?.nombres || session.username || "").split(" ")[0];
    const estado = perfil?.estado;
    trailersysRenderHero($("conductorHero"), {
      kicker: `${trailersysSaludoHora()}, ${nombre}`,
      titulo: "Mi jornada",
      texto: trailersysFechaLarga(),
      live: estado ? { texto: activo?.estado === "En Curso" ? "En ruta ahora" : estado, tono: estado === "Inactivo" ? "danger" : null } : null,
      acciones: [
        { icono: "bi-signpost-split", texto: "Mis viajes", modulo: "mis-viajes" },
        ...(activo ? [{ icono: "bi-geo-alt", texto: "Abrir mi viaje", primario: true, onClick: () => abrirViaje(activo.id) }] : []),
      ],
    });
  }

  // ---------- Perfil y camion ----------
  function renderPerfil(p) {
    $("conductorPerfilNombre").textContent = p.nombres;
    $("conductorPerfilEstado").textContent = p.estado;
    $("conductorPerfilEstado").className = `badge ${{ Disponible: "badge-success", "En Ruta": "badge-info", Descanso: "badge-warning", Inactivo: "badge-neutral" }[p.estado] || "badge-neutral"}`;
    $("conductorPerfilTelefono").textContent = p.telefono || "—";
    $("conductorPerfilEdad").textContent = p.edad != null ? `${p.edad} años` : "Edad no registrada";
    $("conductorPerfilLicencia").textContent = `${p.licenciaNumero || "—"} · ${p.licenciaCategoria || "—"}`;
    $("conductorPerfilVencimiento").textContent = p.licenciaVencimiento
      ? `Licencia vence ${new Date(`${p.licenciaVencimiento}T00:00:00`).toLocaleDateString("es-EC", { day: "2-digit", month: "short", year: "numeric" })}${p.licenciaVencida ? " (vencida)" : ""}`
      : "Sin vencimiento registrado";

    $("conductorPerfilFotoPreview").innerHTML = p.foto
      ? `<img src="${esc(p.foto)}" alt="Foto de ${esc(p.nombres)}" />`
      : `<span class="photo-preview-initials">${esc(initials(p.nombres))}</span>`;

    const vehiculoFoto = $("conductorVehiculoFotoPreview");
    if (p.vehiculoId) {
      $("conductorVehiculoNombre").textContent = `${p.vehiculoMarca} ${p.vehiculoModelo}`;
      $("conductorVehiculoEstado").hidden = false;
      $("conductorVehiculoEstado").textContent = p.vehiculoEstado;
      $("conductorVehiculoEstado").className = `badge ${{ Disponible: "badge-success", "En Ruta": "badge-info", Mantenimiento: "badge-warning", "Fuera de Servicio": "badge-danger" }[p.vehiculoEstado] || "badge-neutral"}`;
      $("conductorVehiculoPlaca").textContent = p.vehiculoPlaca || "—";
      $("conductorVehiculoAnio").textContent = p.vehiculoAnio || "—";
      $("conductorVehiculoColor").textContent = p.vehiculoColor || "—";
      $("conductorVehiculoCapacidad").textContent = p.vehiculoCapacidad != null ? `${num(p.vehiculoCapacidad)} kg` : "—";
      vehiculoFoto.innerHTML = p.vehiculoFoto ? `<img src="${esc(p.vehiculoFoto)}" alt="Foto del vehículo" />` : `<i class="bi bi-truck"></i>`;
    } else {
      $("conductorVehiculoNombre").textContent = "Sin vehículo asignado";
      $("conductorVehiculoEstado").hidden = true;
      ["conductorVehiculoPlaca", "conductorVehiculoAnio", "conductorVehiculoColor", "conductorVehiculoCapacidad"].forEach((id) => { $(id).textContent = "—"; });
      vehiculoFoto.innerHTML = `<i class="bi bi-truck"></i>`;
    }

    // Aviso de licencia: vencida, o vence en 30 dias o menos.
    const alerta = $("conductorLicenciaAlerta");
    if (!p.licenciaVencimiento) { alerta.hidden = true; return; }
    const hoy = new Date(); hoy.setHours(0, 0, 0, 0);
    const dias = Math.round((new Date(`${p.licenciaVencimiento}T00:00:00`) - hoy) / 86400000);
    if (p.licenciaVencida || dias < 0) {
      alerta.hidden = false;
      alerta.className = "alert-item level-danger conductor-licencia-alerta";
      $("conductorLicenciaAlertaTitulo").textContent = "Tu licencia está vencida";
      $("conductorLicenciaAlertaTexto").textContent = "Renuévala y avisa a la oficina para que actualicen tus datos; sin licencia vigente no te pueden asignar viajes.";
    } else if (dias <= 30) {
      alerta.hidden = false;
      alerta.className = "alert-item level-warning conductor-licencia-alerta";
      $("conductorLicenciaAlertaTitulo").textContent = dias === 0 ? "Tu licencia vence hoy" : `Tu licencia vence en ${dias} ${dias === 1 ? "día" : "días"}`;
      $("conductorLicenciaAlertaTexto").textContent = "Renuévala a tiempo y avisa a la oficina cuando la tengas.";
    } else {
      alerta.hidden = true;
    }
  }

  $("conductorPerfilFoto").addEventListener("change", async () => {
    const input = $("conductorPerfilFoto");
    const file = input.files[0];
    if (!file) return;
    if (file.size > MAX_PHOTO_BYTES) {
      trailersysToast("La imagen es muy grande. El tamaño máximo permitido es 3 MB.", { type: "warning" });
      input.value = "";
      return;
    }
    const dataUrl = await new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(reader.result);
      reader.onerror = reject;
      reader.readAsDataURL(file);
    });
    try {
      const actualizado = await trailersysApiRequest("PUT", "/mis-viajes/perfil/foto", { foto: dataUrl });
      $("conductorPerfilFotoPreview").innerHTML = `<img src="${esc(actualizado.foto)}" alt="Foto de perfil" />`;
    } catch (error) {
      trailersysToast(error.message || "No se pudo actualizar la foto.", { type: "error" });
    } finally {
      input.value = "";
    }
  });

  // ---------- Viaje actual ----------
  function trazado(v) {
    const r = v.ruta;
    if (!r) return null;
    if (r.path && r.path.length > 1) return r.path.map((p) => [p.lat, p.lng]);
    if (r.origenLat != null && r.destinoLat != null) return [[r.origenLat, r.origenLng], [r.destinoLat, r.destinoLng]];
    return null;
  }

  // Sin trazado guardado, la ruta se pide por carretera (OSRM, igual que en
  // Viajes y Seguimiento) en vez de dibujar una linea recta entre los dos
  // puntos. Se guarda por viaje para no repetir la consulta en cada recarga.
  const rutasPorViaje = {};
  async function trazadoPorCarretera(v) {
    const base = trazado(v);
    if (!base || base.length > 2 || typeof trailersysGetRoute !== "function") return base;
    if (rutasPorViaje[v.id]) return rutasPorViaje[v.id];
    const ruta = await trailersysGetRoute({ lat: base[0][0], lng: base[0][1] }, { lat: base[1][0], lng: base[1][1] }).catch(() => null);
    if (ruta?.path?.length > 1) { rutasPorViaje[v.id] = ruta.path; return ruta.path; }
    return base;
  }

  function posicionSobreRuta(puntos, fraccion) {
    if (puntos.length < 2) return puntos[0];
    const tramos = [];
    let total = 0;
    for (let i = 1; i < puntos.length; i++) {
      const d = Math.hypot(puntos[i][0] - puntos[i - 1][0], puntos[i][1] - puntos[i - 1][1]);
      tramos.push(d); total += d;
    }
    let resto = fraccion * total;
    for (let i = 0; i < tramos.length; i++) {
      if (resto <= tramos[i] || i === tramos.length - 1) {
        const f = tramos[i] ? Math.min(1, resto / tramos[i]) : 0;
        return [puntos[i][0] + (puntos[i + 1][0] - puntos[i][0]) * f, puntos[i][1] + (puntos[i + 1][1] - puntos[i][1]) * f];
      }
      resto -= tramos[i];
    }
    return puntos[puntos.length - 1];
  }

  function fraccionMasCercana(puntos, lat, lng) {
    let mejor = 0, mejorD = Infinity;
    puntos.forEach((p, i) => { const d = Math.hypot(p[0] - lat, p[1] - lng); if (d < mejorD) { mejorD = d; mejor = i; } });
    return puntos.length > 1 ? mejor / (puntos.length - 1) : 0;
  }

  function horaCorta(fecha) {
    return fecha.toLocaleString("es-EC", { weekday: "short", day: "2-digit", month: "short", hour: "2-digit", minute: "2-digit" });
  }

  function dibujarMapa(v, puntos, camion) {
    const cont = $("conductorViajeMapa");
    if (typeof L === "undefined" || !puntos) { cont.hidden = true; return; }
    cont.hidden = false;
    if (mapa) { mapa.remove(); mapa = null; }
    mapa = L.map(cont, { scrollWheelZoom: false, zoomControl: true, attributionControl: true });
    mapa.attributionControl.setPrefix(false);
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", { attribution: "&copy; OpenStreetMap", maxZoom: 17, className: "mapa-rutas-tiles" }).addTo(mapa);
    L.polyline(puntos, { color: "#fff", weight: 8, opacity: 0.9 }).addTo(mapa);
    L.polyline(puntos, { color: "#1f7a6c", weight: 5, opacity: 0.95, lineJoin: "round" }).addTo(mapa);
    L.circleMarker(puntos[0], { radius: 6, color: "#fff", weight: 2, fillColor: "#1f7a6c", fillOpacity: 1 }).bindTooltip(`Origen: ${esc(v.origen)}`).addTo(mapa);
    L.marker(puntos[puntos.length - 1], {
      icon: L.divIcon({ className: "dash-pin", html: '<span style="--c:#dc2626"><i class="bi bi-geo-alt-fill"></i></span>', iconSize: [26, 30], iconAnchor: [13, 28] }),
    }).bindTooltip(`Destino: ${esc(v.destino)}`).addTo(mapa);
    if (camion) {
      L.marker(camion, {
        zIndexOffset: 1000,
        icon: L.divIcon({ className: "mapa-camion dash-camion", html: '<span style="--c:#2563eb"><i class="bi bi-truck-front-fill"></i></span>', iconSize: [30, 30], iconAnchor: [15, 15] }),
      }).bindTooltip("Tu camión").addTo(mapa);
    }
    mapa.fitBounds(L.latLngBounds(puntos), { padding: [28, 28] });
    setTimeout(() => mapa && mapa.invalidateSize(), 150);
  }

  async function renderViajeActual(v) {
    const cuerpo = $("conductorViajeCuerpo");
    const panel = $("conductorViajeActual");
    if (!v) {
      $("conductorViajeTitulo").textContent = "Sin viaje asignado";
      $("conductorViajeSub").textContent = "Cuando te asignen un viaje lo verás aquí";
      cuerpo.innerHTML = `<div class="alerts-empty"><i class="bi bi-cup-hot"></i>No tienes viajes en curso ni programados. Revisa tu historial en Mis viajes.</div>`;
      panel.classList.remove("con-mapa");
      $("conductorViajeMapa").hidden = true;
      if (mapa) { mapa.remove(); mapa = null; }
      return;
    }

    const enCurso = v.estado === "En Curso";
    const puntos = await trazadoPorCarretera(v);
    const salida = new Date(v.fechaSalida);
    const durMin = v.ruta?.duracionMin || 0;
    const llegada = durMin ? new Date(salida.getTime() + durMin * 60000) : null;

    // Avance: ultima ubicacion que reporto el conductor (si hay) o el
    // tiempo transcurrido sobre la duracion estimada de la ruta.
    let progreso = 0;
    let fuente = "";
    let camion = null;
    if (enCurso && puntos && v.entregaConfirmada) {
      // Ya confirmo la llegada: el avance es 100% aunque el viaje siga
      // "En Curso" esperando la validacion.
      progreso = 1;
      camion = puntos[puntos.length - 1];
      fuente = "Llegada confirmada en destino";
    } else if (enCurso && puntos) {
      const reportada = await trailersysApiRequest("GET", `/seguimiento/eventos/ubicacion-reportada?viajeId=${v.id}`).catch(() => null);
      if (reportada && reportada.latitudReportada != null) {
        progreso = fraccionMasCercana(puntos, reportada.latitudReportada, reportada.longitudReportada);
        camion = [reportada.latitudReportada, reportada.longitudReportada];
        fuente = "Según tu último reporte de ubicación";
      } else if (durMin) {
        progreso = Math.min(1, Math.max(0, (Date.now() - salida.getTime()) / (durMin * 60000)));
        camion = posicionSobreRuta(puntos, progreso);
        fuente = "Estimado por el tiempo de viaje";
      }
    }
    const pct = Math.round(progreso * 100);
    const faltanKm = v.ruta?.distanciaKm ? Math.max(0, v.ruta.distanciaKm * (1 - progreso)) : null;

    $("conductorViajeTitulo").textContent = enCurso ? "Tu viaje en curso" : "Tu próximo viaje";
    $("conductorViajeSub").textContent = enCurso
      ? (v.entregaConfirmada ? "Llegada confirmada · esperando validación" : `Salió ${horaCorta(salida)}`)
      : `Sale ${horaCorta(salida)}`;

    const datos = [
      v.ruta?.distanciaKm ? ["bi-signpost", "Distancia", `${num(Math.round(v.ruta.distanciaKm))} km`] : null,
      durMin ? ["bi-stopwatch", "Duración estimada", trailersysFormatDuration(durMin)] : null,
      llegada ? ["bi-flag", enCurso ? "Llegada estimada" : "Llegaría", horaCorta(llegada)] : null,
      ["bi-truck", "Camión", v.vehiculoPlaca],
      ["bi-building", "Cliente", v.clienteNombre],
      v.cargaDescripcion ? ["bi-box-seam", "Carga", `${v.cargaDescripcion}${v.cargaPeso ? ` · ${num(v.cargaPeso)} kg` : ""}`] : null,
    ].filter(Boolean);

    const puedeConfirmar = enCurso && !v.entregaConfirmada;
    // Viaje programado: ¿el cliente ya pago el anticipo? (sin montos)
    const habilitacion = v.estado === "Programado"
      ? await trailersysApiRequest("GET", `/mis-viajes/${v.id}/habilitacion`).catch(() => null)
      : null;
    const salidaHtml = habilitacion && habilitacion.tieneProforma
      ? `<div class="salida-estado ${habilitacion.habilitado ? "is-ok" : "is-wait"}" id="conductorEstadoSalida">
          <i class="bi ${habilitacion.habilitado ? "bi-check-circle-fill" : "bi-hourglass-split"}"></i>
          <span><strong>${habilitacion.habilitado ? "Habilitado para salir" : "Esperando anticipo"}</strong> · ${esc(habilitacion.mensaje)}</span>
        </div>`
      : "";
    cuerpo.innerHTML = `
      <div class="cond-ruta">
        <span class="cond-ruta-punto"><i class="bi bi-circle-fill"></i>${esc(v.origen)}</span>
        <i class="bi bi-arrow-right cond-ruta-flecha"></i>
        <span class="cond-ruta-punto destino"><i class="bi bi-geo-alt-fill"></i>${esc(v.destino)}</span>
        <span class="badge ${ESTADO_BADGE[v.estado] || "badge-neutral"}">${esc(v.estado)}</span>
      </div>
      ${salidaHtml}
      ${enCurso ? `
      <div class="cond-avance">
        <div class="cond-avance-top"><strong>${pct}% del recorrido</strong>${faltanKm != null ? `<span>Faltan ~${num(Math.round(faltanKm))} km</span>` : ""}</div>
        <div class="dash-popup-bar cond-avance-bar"><span style="width:${pct}%"></span></div>
        ${fuente ? `<small>${esc(fuente)}</small>` : ""}
      </div>` : ""}
      <div class="cond-datos">${datos.map(([i, k, val]) => `<div><i class="bi ${i}"></i><span>${esc(k)}</span><strong>${esc(val)}</strong></div>`).join("")}</div>
      <div class="cond-acciones">
        ${enCurso ? '<button type="button" class="btn btn-ghost" data-accion="evento"><i class="bi bi-megaphone"></i> Reportar evento</button>' : ""}
        ${puedeConfirmar ? '<button type="button" class="btn btn-primary" data-accion="llegada"><i class="bi bi-flag-fill"></i> Confirmar llegada</button>' : ""}
        <button type="button" class="btn btn-ghost" data-accion="detalle"><i class="bi bi-file-earmark-text"></i> Ver detalle y guía</button>
      </div>`;
    cuerpo.querySelectorAll("button[data-accion]").forEach((b) => b.addEventListener("click", () => abrirViaje(v.id)));

    panel.classList.toggle("con-mapa", Boolean(puntos));
    dibujarMapa(v, puntos, camion);
  }

  // ---------- Indicadores, tendencia y recientes ----------
  function renderStats(r) {
    trailersysRenderStats($("conductorStats"), [
      { icono: "bi-calendar2-check", valor: r.viajesProgramados, etiqueta: "Programados", tono: "sky", modulo: "mis-viajes" },
      { icono: "bi-truck", valor: r.viajesEnCurso, etiqueta: "En curso", tono: "blue", modulo: "mis-viajes" },
      { icono: "bi-check-circle", valor: r.viajesFinalizados, etiqueta: "Finalizados", tono: "green", modulo: "mis-viajes" },
      { icono: "bi-speedometer2", valor: Math.round(r.kmRecorridos || 0), etiqueta: "Km recorridos", tono: "teal" },
    ]);
  }

  function renderRecientes(viajes) {
    const cont = $("conductorViajesRecientes");
    cont.innerHTML = viajes.length
      ? viajes.map((v) => `
        <button type="button" class="dashboard-trip cond-reciente" data-id="${v.id}">
          <div>
            <div class="dashboard-trip-route">${esc(v.origen)} → ${esc(v.destino)}</div>
            <div class="dashboard-trip-meta"><span class="badge ${ESTADO_BADGE[v.estado] || "badge-neutral"}">${esc(v.estado)}</span> ${esc(v.vehiculoPlaca)}</div>
          </div>
          <div class="dashboard-trip-when">${trailersysFormatDateTime(v.fechaSalida)}</div>
        </button>`).join("")
      : '<div class="dashboard-empty">Todavía no tienes viajes registrados.</div>';
    cont.querySelectorAll(".cond-reciente").forEach((b) => b.addEventListener("click", () => abrirViaje(b.dataset.id)));
  }

  async function cargar() {
    renderHero(perfilActual, null);
    try {
      const [perfil, resumen, activo, recientes] = await Promise.all([
        trailersysApiRequest("GET", "/mis-viajes/perfil"),
        trailersysApiRequest("GET", "/mis-viajes/resumen"),
        trailersysApiRequest("GET", "/mis-viajes/activo"),
        trailersysApiRequest("GET", "/mis-viajes?page=0&size=5"),
      ]);
      perfilActual = perfil;
      renderHero(perfil, activo);
      // Sin camion fijo asignado en su ficha, la tarjeta muestra el camion
      // del viaje que esta haciendo ahora (antes decia "Sin vehiculo asignado"
      // aunque estuviera manejando uno).
      renderPerfil(!perfil.vehiculoId && activo?.vehiculoId ? {
        ...perfil, vehiculoId: activo.vehiculoId, vehiculoPlaca: activo.vehiculoPlaca, vehiculoMarca: activo.vehiculoMarca,
        vehiculoModelo: activo.vehiculoModelo, vehiculoAnio: activo.vehiculoAnio, vehiculoColor: activo.vehiculoColor,
        vehiculoCapacidad: activo.vehiculoCapacidad, vehiculoEstado: "En Ruta",
      } : perfil);
      renderStats(resumen);
      trailersysRenderAreaChart($("conductorBarChart"),
        resumen.viajesPorMes.map((m) => ({ label: m.mes, value: m.cantidad })), { color: "var(--color-primary)" });
      $("conductorKmRecorridos").textContent = `${num(Math.round(resumen.kmRecorridos || 0))} km recorridos en total`;
      renderRecientes(recientes.content);
      await renderViajeActual(activo);
    } catch (error) {
      $("conductorViajeCuerpo").innerHTML = `<div class="dashboard-empty">${esc(error.message || "No se pudo cargar tu información.")}</div>`;
    }
  }

  window.addEventListener("trailersys:module-activated", (e) => { if (e.detail?.module === "dashboard") cargar(); });
  // Tras confirmar la llegada o reportar algo en Mis viajes.
  window.addEventListener("trailersys:data-changed", (e) => { if (e.detail?.resource === "viajes") cargar(); });
})();
