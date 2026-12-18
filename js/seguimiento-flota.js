/**
 * Seguimiento: indicadores, mapa grande con todos los camiones en ruta y la
 * lista con el avance de cada viaje. La lista general de viajes, el detalle
 * y los eventos siguen en js/seguimiento.js.
 *
 * Datos:
 *  - GET /viajes/resumen              -> en curso, atrasados, salen hoy
 *  - GET /dashboard/resumen           -> entregas por validar
 *  - GET /seguimiento/alertas         -> cantidad de alertas
 *  - GET /dashboard/viajes-en-ruta    -> viajes En Curso con coordenadas,
 *                                        trazado y ultima ubicacion reportada
 *
 * La posicion del camion sigue la misma regla del Dashboard: con la
 * simulacion encendida se estima por el tiempo transcurrido (corregido con
 * la ultima ubicacion reportada por el conductor); con la simulacion
 * apagada (produccion) solo se muestra la ubicacion reportada.
 */
(function () {
  if (!["administrador", "coordinador", "supervisor"].includes(trailersysGetSession()?.role)) return;

  const $ = (id) => document.getElementById(id);
  const statsEl = $("seguimientoStats");
  const mapaEl = $("seguimientoMapaGeneral");
  const listaEl = $("seguimientoFlotaLista");
  const filtroEl = $("seguimientoFlotaFiltro");
  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const num = (v) => Number(v || 0).toLocaleString("es-EC");
  const COLOR_A_TIEMPO = "#2563eb";
  const COLOR_ATRASADO = "#d97706";
  const COLOR_SIN_POSICION = "#64748b";
  const LIMITES_ECUADOR = typeof L !== "undefined" ? L.latLngBounds([-4.4, -81.0], [1.15, -76.6]) : null;

  let mapa = null;
  let capa = null;
  let viajes = [];
  let simulacion = false;
  let filtro = "";
  let seleccionado = null;
  let marcadores = new Map();
  let temporizador = null;
  let pidiendoRutas = false;

  // ---------- Indicadores ----------
  function contarHasta(el, destino) {
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches || destino <= 0) { el.textContent = num(destino); return; }
    const inicio = performance.now();
    const paso = (ahora) => {
      const t = Math.min(1, (ahora - inicio) / 900);
      el.textContent = num(Math.round(destino * (1 - Math.pow(1 - t, 3))));
      if (t < 1) requestAnimationFrame(paso);
    };
    requestAnimationFrame(paso);
  }

  async function renderIndicadores() {
    const [resumen, dash, alertas] = await Promise.all([
      trailersysApiRequest("GET", "/viajes/resumen").catch(() => null),
      trailersysApiRequest("GET", "/dashboard/resumen").catch(() => null),
      trailersysApiRequest("GET", "/seguimiento/alertas").catch(() => null),
    ]);
    const enCurso = resumen ? resumen.enCurso : 0;
    const atrasados = resumen ? resumen.atrasados : 0;
    const items = [
      { icono: "bi-truck", tono: "blue", valor: enCurso, etiqueta: "En ruta ahora", extra: enCurso ? `${num(enCurso - atrasados)} a tiempo` : "" },
      { icono: "bi-exclamation-triangle", tono: atrasados ? "amber" : "gray", valor: atrasados, etiqueta: "Ya debieron llegar", extra: atrasados ? "Siguen En Curso" : "Ninguno atrasado", alerta: atrasados > 0 },
      { icono: "bi-calendar2-check", tono: "sky", valor: resumen ? resumen.salenHoy : 0, etiqueta: "Salen hoy", extra: resumen ? `${num(resumen.programados)} programados en total` : "" },
      { icono: "bi-patch-check", tono: "violet", valor: dash ? dash.entregasPendientes : 0, etiqueta: "Entregas por validar" },
      { icono: "bi-bell", tono: alertas && alertas.length ? "red" : "green", valor: alertas ? alertas.length : 0, etiqueta: "Alertas activas", extra: alertas && !alertas.length ? "Todo en orden" : "" },
    ];
    statsEl.innerHTML = items.map((k, i) => `
      <div class="mod-stat tone-${k.tono}" style="--i:${i}">
        <div class="mod-stat-icon"><i class="bi ${k.icono}"></i></div>
        <div class="mod-stat-body">
          <span class="mod-stat-value" data-valor="${k.valor}">0</span>
          <span class="mod-stat-label">${k.etiqueta}</span>
          ${k.extra ? `<span class="mod-stat-extra${k.alerta ? " is-alert" : ""}">${esc(k.extra)}</span>` : ""}
        </div>
      </div>`).join("");
    statsEl.querySelectorAll(".mod-stat-value").forEach((el) => contarHasta(el, Number(el.dataset.valor)));

    const live = $("seguimientoHeroLive");
    if (enCurso) {
      live.lastElementChild.textContent = enCurso === 1 ? "1 camión en ruta ahora" : `${num(enCurso)} camiones en ruta ahora`;
      live.hidden = false;
    } else {
      live.hidden = true;
    }
  }

  // ---------- Posicion de cada camion ----------
  function posicionSobreRuta(trazado, fraccion) {
    if (trazado.length < 2) return trazado[0];
    const tramos = [];
    let total = 0;
    for (let i = 1; i < trazado.length; i++) {
      const d = Math.hypot(trazado[i][0] - trazado[i - 1][0], trazado[i][1] - trazado[i - 1][1]);
      tramos.push(d); total += d;
    }
    let resto = fraccion * total;
    for (let i = 0; i < tramos.length; i++) {
      if (resto <= tramos[i] || i === tramos.length - 1) {
        const f = tramos[i] ? Math.min(1, resto / tramos[i]) : 0;
        const a = trazado[i], b = trazado[i + 1];
        return [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f];
      }
      resto -= tramos[i];
    }
    return trazado[trazado.length - 1];
  }

  function fraccionMasCercana(trazado, lat, lng) {
    let mejor = 0, mejorD = Infinity;
    trazado.forEach((p, i) => { const d = Math.hypot(p[0] - lat, p[1] - lng); if (d < mejorD) { mejorD = d; mejor = i; } });
    return trazado.length > 1 ? mejor / (trazado.length - 1) : 0;
  }

  // Avance por tiempo (sin tope: >= 1 significa que ya debio llegar).
  function avancePorTiempo(v) {
    const duracionMs = (v.duracionMin || 0) * 60000;
    if (!duracionMs) return null;
    return Math.max(0, (Date.now() - new Date(v.fechaSalida).getTime()) / duracionMs);
  }

  function ubicar(v) {
    const tieneReporte = v.reportadaLat != null && v.reportadaLng != null;
    const porTiempo = avancePorTiempo(v);
    if (!simulacion) {
      if (!tieneReporte) return { pos: null, progreso: null, porTiempo, reportada: false };
      return { pos: [v.reportadaLat, v.reportadaLng], progreso: fraccionMasCercana(v.trazado, v.reportadaLat, v.reportadaLng), porTiempo, reportada: true };
    }
    let progreso = porTiempo == null ? 0 : porTiempo;
    if (tieneReporte) {
      const duracionMs = (v.duracionMin || 0) * 60000;
      const extra = duracionMs ? (Date.now() - new Date(v.reportadaEn).getTime()) / duracionMs : 0;
      progreso = fraccionMasCercana(v.trazado, v.reportadaLat, v.reportadaLng) + Math.max(0, extra);
    }
    const acotado = Math.min(1, Math.max(0, progreso));
    return { pos: posicionSobreRuta(v.trazado, acotado), progreso: acotado, porTiempo, reportada: tieneReporte };
  }

  function haceCuanto(fecha) {
    const min = Math.max(0, Math.round((Date.now() - new Date(fecha).getTime()) / 60000));
    if (min < 60) return `hace ${min} min`;
    const h = Math.round(min / 60);
    if (h < 48) return `hace ${h} h`;
    const d = Math.round(h / 24);
    if (d < 60) return `hace ${d} días`;
    return `hace ${Math.round(d / 30)} meses`;
  }

  // ---------- Mapa ----------
  function crearMapa() {
    mapa = L.map(mapaEl, { scrollWheelZoom: true, zoomSnap: 0.1 });
    mapa.attributionControl.setPrefix(false);
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; colaboradores de OpenStreetMap", maxZoom: 16, className: "mapa-rutas-tiles",
    }).addTo(mapa);
    capa = L.layerGroup().addTo(mapa);
    mapa.fitBounds(LIMITES_ECUADOR, { padding: [16, 16], animate: false });
    if ("ResizeObserver" in window) {
      let t;
      new ResizeObserver(() => { clearTimeout(t); t = setTimeout(() => { if (mapaEl.offsetParent) mapa.invalidateSize(false); }, 120); }).observe(mapaEl);
    }
  }

  function claveRuta(v) { return `trailersys_ruta_${v.origenLat.toFixed(3)},${v.origenLng.toFixed(3)}_${v.destinoLat.toFixed(3)},${v.destinoLng.toFixed(3)}`; }
  function rutaGuardada(v) { try { return JSON.parse(localStorage.getItem(claveRuta(v)) || "null"); } catch { return null; } }
  function guardarRuta(v, path) {
    const paso = Math.max(1, Math.ceil(path.length / 250));
    const reducido = path.filter((_, i) => i % paso === 0 || i === path.length - 1).map(([a, b]) => [+a.toFixed(4), +b.toFixed(4)]);
    try { localStorage.setItem(claveRuta(v), JSON.stringify(reducido)); } catch { /* sin espacio */ }
    return reducido;
  }

  function visibles() {
    return viajes.filter((v) => !filtro || (filtro === "atrasado" ? v.atrasado : !v.atrasado));
  }

  function dibujar() {
    if (!mapa) return;
    capa.clearLayers();
    marcadores = new Map();
    viajes.forEach((v) => {
      const u = ubicar(v);
      v.ubicacion = u;
      v.atrasado = u.porTiempo != null && u.porTiempo >= 1;
      v.color = !u.pos ? COLOR_SIN_POSICION : v.atrasado ? COLOR_ATRASADO : COLOR_A_TIEMPO;
    });
    visibles().forEach((v) => {
      const elegido = seleccionado === v.id;
      const u = v.ubicacion;
      L.polyline(v.trazado, {
        color: v.color, weight: elegido ? 5 : 2.5, opacity: elegido ? 0.95 : 0.35,
        dashArray: v.rutaReal ? null : "2 7", lineJoin: "round", interactive: false,
      }).addTo(capa);
      if (elegido) {
        L.circleMarker(v.trazado[0], { radius: 5, color: "#fff", weight: 2, fillColor: v.color, fillOpacity: 1 })
          .bindTooltip(`Origen: ${esc(v.origen)}`, { direction: "top" }).addTo(capa);
        L.marker(v.trazado[v.trazado.length - 1], {
          icon: L.divIcon({ className: "mod-pin", html: `<span style="--c:${v.color}"><i class="bi bi-geo-alt-fill"></i></span>`, iconSize: [26, 30], iconAnchor: [13, 28] }),
        }).bindTooltip(`Destino: ${esc(v.destino)}`, { direction: "top", offset: [0, -24] }).addTo(capa);
      }
      if (u.pos) {
        const pct = Math.round((u.progreso || 0) * 100);
        const fuente = u.reportada ? "Ubicación reportada por el conductor" : "Posición estimada por el tiempo de viaje";
        const marcador = L.marker(u.pos, {
          zIndexOffset: elegido ? 2000 : v.atrasado ? 500 : 1000,
          icon: L.divIcon({ className: `mapa-camion sg-camion${elegido ? " is-selected" : ""}`, html: `<span style="--c:${v.color}"><i class="bi bi-truck-front-fill"></i></span>`, iconSize: [28, 28], iconAnchor: [14, 14] }),
        }).bindPopup(`<div class="dash-popup"><strong>${esc(v.origen)} → ${esc(v.destino)}</strong>
            <span><i class="bi bi-truck"></i> ${esc(v.placa)} · <i class="bi bi-person"></i> ${esc(v.conductor)}</span>
            <div class="dash-popup-bar"><span style="width:${pct}%;background:${v.color}"></span></div>
            <small>${pct}% del recorrido · ${fuente}</small>
            ${v.atrasado ? `<small class="dash-popup-aviso"><i class="bi bi-exclamation-triangle"></i> Ya debió llegar: salió ${haceCuanto(v.fechaSalida)} y sigue En Curso.</small>` : `<small>Salió ${haceCuanto(v.fechaSalida)}</small>`}</div>`)
          .on("click", () => seleccionar(v.id, false))
          .addTo(capa);
        marcadores.set(v.id, marcador);
      }
    });
    renderLista();
  }

  function renderLista() {
    const lista = visibles();
    const atrasados = viajes.filter((v) => v.atrasado).length;
    filtroEl.querySelector('[data-f=""]').textContent = `Todos (${viajes.length})`;
    filtroEl.querySelector('[data-f="atiempo"]').textContent = `A tiempo (${viajes.length - atrasados})`;
    filtroEl.querySelector('[data-f="atrasado"]').textContent = `Atrasados (${atrasados})`;
    if (!lista.length) {
      listaEl.innerHTML = `<div class="dashboard-empty">${viajes.length ? "Ningún viaje en este grupo." : "No hay viajes en curso."}</div>`;
      return;
    }
    // Primero los atrasados (lo que hay que atender), luego por avance.
    const orden = [...lista].sort((a, b) => (b.atrasado - a.atrasado) || ((b.ubicacion?.progreso || 0) - (a.ubicacion?.progreso || 0)));
    listaEl.innerHTML = orden.map((v) => {
      const u = v.ubicacion || {};
      const pct = u.progreso == null ? null : Math.round(u.progreso * 100);
      const estado = v.atrasado
        ? `<span class="sg-fleet-late"><i class="bi bi-exclamation-triangle"></i> Ya debió llegar</span>`
        : pct == null ? "<span>Sin posición reportada</span>" : `<span>${pct}% · llega ${v.duracionMin ? trailersysFormatDateTime(new Date(new Date(v.fechaSalida).getTime() + v.duracionMin * 60000)) : "—"}</span>`;
      return `<button type="button" class="sg-fleet-item${seleccionado === v.id ? " is-selected" : ""}" data-id="${v.id}" style="--c:${v.color}">
          <span class="sg-fleet-icon"><i class="bi bi-truck-front-fill"></i></span>
          <span class="sg-fleet-text">
            <strong>${esc(v.origen)} → ${esc(v.destino)}</strong>
            <small>${esc(v.placa)} · ${esc(v.conductor)}</small>
            <span class="mod-progress${v.atrasado ? " is-late" : ""}"><span style="width:${pct == null ? 0 : pct}%"></span></span>
            <small class="sg-fleet-state">${estado}</small>
          </span>
        </button>`;
    }).join("");
  }

  function seleccionar(id, centrar = true) {
    seleccionado = seleccionado === id && centrar ? null : id;
    dibujar();
    const v = viajes.find((x) => x.id === seleccionado);
    if (v && centrar) {
      mapa.fitBounds(L.latLngBounds(v.trazado), { padding: [50, 50], maxZoom: 10 });
      const m = marcadores.get(v.id);
      if (m) setTimeout(() => m.openPopup(), 350);
    }
    const item = listaEl.querySelector(`.sg-fleet-item[data-id="${seleccionado}"]`);
    if (item && !centrar) item.scrollIntoView({ block: "nearest", behavior: "smooth" });
  }

  listaEl.addEventListener("click", (event) => {
    const b = event.target.closest(".sg-fleet-item");
    if (b) seleccionar(Number(b.dataset.id));
  });
  filtroEl.addEventListener("click", (event) => {
    const b = event.target.closest(".mod-chip[data-f]");
    if (!b) return;
    filtro = b.dataset.f;
    filtroEl.querySelectorAll(".mod-chip").forEach((c) => c.classList.toggle("active", c === b));
    dibujar();
    const puntos = visibles().flatMap((v) => v.trazado);
    if (puntos.length) mapa.fitBounds(L.latLngBounds(puntos), { padding: [30, 30], maxZoom: 9 });
  });

  // Pide a OSRM, de a una y con pausa (~1 por segundo), las rutas que
  // faltan; se guardan en este navegador (misma clave que el Dashboard).
  async function completarRutas() {
    if (pidiendoRutas || typeof trailersysGetRoute !== "function") return;
    pidiendoRutas = true;
    try {
      for (const v of viajes) {
        if (v.rutaReal) continue;
        if (!mapaEl.offsetParent) break;
        const ruta = await trailersysGetRoute({ lat: v.origenLat, lng: v.origenLng }, { lat: v.destinoLat, lng: v.destinoLng }).catch(() => null);
        if (ruta && ruta.path && ruta.path.length > 1) {
          v.trazado = guardarRuta(v, ruta.path);
          v.rutaReal = true;
          if (!v.duracionMin && ruta.durationMin) v.duracionMin = ruta.durationMin;
          dibujar();
        }
        await new Promise((r) => setTimeout(r, 1100));
      }
    } finally {
      pidiendoRutas = false;
    }
  }

  async function renderMapa() {
    if (typeof L === "undefined") {
      mapaEl.innerHTML = '<div class="route-map-placeholder"><i class="bi bi-wifi-off"></i><p>No se pudo cargar el mapa. Verifica la conexión a internet.</p></div>';
      return;
    }
    if (!mapa) crearMapa();
    else setTimeout(() => mapa.invalidateSize(false), 50);
    try {
      const [datos, config] = await Promise.all([
        trailersysApiRequest("GET", "/dashboard/viajes-en-ruta?limite=60"),
        trailersysObtenerConfigPublica().catch(() => ({ simulacionHabilitada: false })),
      ]);
      simulacion = Boolean(config && config.simulacionHabilitada);
      viajes = datos.map((v) => {
        const guardada = v.path && v.path.length > 1 ? null : rutaGuardada(v);
        const trazado = v.path && v.path.length > 1 ? v.path : guardada || [[v.origenLat, v.origenLng], [v.destinoLat, v.destinoLng]];
        return { ...v, trazado, rutaReal: Boolean((v.path && v.path.length > 1) || guardada) };
      });
      $("seguimientoMapaVacio").hidden = viajes.length > 0;
      $("seguimientoMapaChip").hidden = !viajes.length;
      $("seguimientoMapaSub").textContent = viajes.length
        ? `${num(viajes.length)} ${viajes.length === 1 ? "viaje" : "viajes"} en curso con ruta · ${simulacion ? "posición estimada por tiempo" : "ubicación reportada"}`
        : "Sin viajes en curso";
      dibujar();
      const puntos = viajes.flatMap((v) => v.trazado);
      if (puntos.length) mapa.fitBounds(L.latLngBounds(puntos), { padding: [30, 30], animate: false, maxZoom: 9 });
      completarRutas();
    } catch (e) {
      $("seguimientoMapaSub").textContent = "Sin datos";
      listaEl.innerHTML = `<div class="dashboard-empty">${esc(e.message)}</div>`;
    }
  }

  function activar() {
    renderIndicadores();
    renderMapa();
    // Los camiones se reubican cada 30 s mientras la pantalla este a la vista.
    clearInterval(temporizador);
    temporizador = setInterval(() => { if (mapaEl.offsetParent && !document.hidden) dibujar(); }, 30000);
  }

  window.addEventListener("trailersys:module-activated", (e) => { if (e.detail?.module === "seguimiento") activar(); });
  window.addEventListener("trailersys:data-changed", () => { if (mapaEl.offsetParent) renderIndicadores(); });
})();
