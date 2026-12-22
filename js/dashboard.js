(function () {
  // El conductor, el supervisor y mantenimiento tienen su propio Dashboard
  // personalizado (js/conductor-dashboard.js, js/supervisor-dashboard.js,
  // js/mantenimiento-dashboard.js); el cliente no tiene "dashboard" en su
  // lista de modulos y nunca llega a ver esta seccion (queda oculta toda la
  // sesion). Sin esta guarda, este IIFE pediria /dashboard/resumen igual
  // (403 silencioso para cliente) e inicializaria un mapa de Leaflet real
  // sobre un contenedor que jamas se muestra.
  const session = trailersysGetSession();
  // El Supervisor usa este Dashboard general (con su panel "Pendientes",
  // js/dashboard-pendientes.js) desde que se rehizo el suyo propio.
  if (["conductor", "mantenimiento", "cliente"].includes(session?.role)) return;

  const $ = (id) => document.getElementById(id);
  const stats = $("dashboardStats");
  const alerts = $("dashboardAlertas");
  const trips = $("dashboardViajes");
  const reducirMovimiento = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const num = (v) => Number(v || 0).toLocaleString("es-EC");

  // ---------- Navegacion a otros modulos (botones e indicadores) ----------
  // Se reutiliza el enlace del menu lateral: si el rol no tiene ese modulo,
  // el enlace esta oculto y el boton/indicador no lleva a ningun lado.
  function enlaceModulo(modulo) {
    const link = document.querySelector(`.nav-link[data-module="${modulo}"]`);
    return link && !link.hidden ? link : null;
  }
  function irA(modulo) {
    const link = enlaceModulo(modulo);
    if (link) link.click();
  }
  // navigation.js (que oculta los modulos que el rol no tiene) carga al
  // final: se espera a que termine para decidir que botones mostrar. Antes
  // el Coordinador veia "Reportes" aunque no tiene ese modulo.
  document.querySelectorAll(".dash-hero-btn[data-goto]").forEach((btn) => {
    btn.addEventListener("click", () => irA(btn.dataset.goto));
  });
  const ajustarBotonesHero = () => document.querySelectorAll(".dash-hero-btn[data-goto]").forEach((btn) => {
    btn.hidden = !enlaceModulo(btn.dataset.goto);
  });
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", ajustarBotonesHero);
  else setTimeout(ajustarBotonesHero, 0);

  // ---------- Encabezado de bienvenida ----------
  function renderHero(resumen) {
    const hora = new Date().getHours();
    const saludo = hora >= 5 && hora < 12 ? "Buenos días" : hora >= 12 && hora < 19 ? "Buenas tardes" : "Buenas noches";
    const nombre = (session?.nombre || session?.username || "").split(" ")[0];
    $("dashHeroSaludo").textContent = `${saludo}, ${nombre}`;
    const fecha = new Date().toLocaleDateString("es-EC", { weekday: "long", day: "numeric", month: "long", year: "numeric" });
    $("dashHeroFecha").textContent = fecha.charAt(0).toUpperCase() + fecha.slice(1);
    const live = $("dashHeroEnRuta");
    if (resumen) {
      const n = resumen.viajesEnCurso || 0;
      live.lastElementChild.textContent = n === 1 ? "1 viaje en ruta ahora" : `${num(n)} viajes en ruta ahora`;
      live.hidden = false;
    }
  }
  renderHero(null);

  // ---------- Indicadores ----------
  // Cada indicador puede llevar a su modulo; el numero sube con animacion.
  const INDICADORES = [
    { clave: "vehiculos", icono: "bi-truck", etiqueta: "Vehículos", tono: "teal", modulo: "vehiculos" },
    { clave: "vehiculosDisponibles", icono: "bi-check-circle", etiqueta: "Disponibles", tono: "green", modulo: "vehiculos" },
    { clave: "conductoresActivos", icono: "bi-person-badge", etiqueta: "Conductores activos", tono: "violet", modulo: "conductores" },
    { clave: "viajesEnCurso", icono: "bi-signpost-split", etiqueta: "Viajes en curso", tono: "blue", modulo: "seguimiento" },
    { clave: "viajesProgramados", icono: "bi-calendar2-check", etiqueta: "Programados", tono: "sky", modulo: "viajes" },
    { clave: "mantenimientosVencidos", icono: "bi-tools", etiqueta: "Servicios vencidos", tono: "red", modulo: "mantenimientos", alertaSi: (v) => v > 0 },
    { clave: "entregasPendientes", icono: "bi-patch-check", etiqueta: "Entregas por validar", tono: "amber", modulo: "seguimiento", alertaSi: (v) => v > 0 },
  ];

  function contarHasta(el, destino) {
    if (reducirMovimiento || destino <= 0) { el.textContent = num(destino); return; }
    const duracion = 900;
    const inicio = performance.now();
    const paso = (ahora) => {
      const t = Math.min(1, (ahora - inicio) / duracion);
      const suave = 1 - Math.pow(1 - t, 3);
      el.textContent = num(Math.round(destino * suave));
      if (t < 1) requestAnimationFrame(paso);
    };
    requestAnimationFrame(paso);
  }

  function renderIndicadores(d) {
    stats.innerHTML = INDICADORES.map((ind, i) => {
      const valor = d[ind.clave] || 0;
      const alerta = ind.alertaSi && ind.alertaSi(valor);
      const navegable = Boolean(enlaceModulo(ind.modulo));
      return `<${navegable ? "button type=\"button\"" : "div"} class="stat-card dash-stat tone-${ind.tono}${alerta ? " is-alert" : ""}" data-goto="${ind.modulo}" style="--i:${i}">
          <div class="stat-card-icon"><i class="bi ${ind.icono}"></i></div>
          <div><div class="stat-card-value" data-valor="${valor}">0</div><div class="stat-card-label">${ind.etiqueta}</div></div>
          ${navegable ? '<i class="bi bi-arrow-right-short dash-stat-go"></i>' : ""}
        </${navegable ? "button" : "div"}>`;
    }).join("");
    stats.querySelectorAll(".stat-card-value").forEach((el) => contarHasta(el, Number(el.dataset.valor)));
    stats.querySelectorAll("button.dash-stat").forEach((btn) => btn.addEventListener("click", () => irA(btn.dataset.goto)));
  }

  async function render() {
    if (!stats.children.length) stats.innerHTML = '<div class="dashboard-empty">Cargando indicadores…</div>';
    try {
      const d = await trailersysApiRequest("GET", "/dashboard/resumen");
      renderHero(d);
      renderIndicadores(d);

      trailersysRenderProgressRing($("dashboardConductoresRing"), {
        valor: d.conductores > 0 ? (d.conductoresActivos / d.conductores) * 100 : 0,
        etiqueta: "Personal activo",
        color: "var(--color-info)",
      });

      const warnings = [];
      if (d.mantenimientosVencidos) warnings.push(`<button type="button" class="alert-item level-warning dash-alert" data-goto="mantenimientos"><i class="bi bi-tools"></i><div class="alert-text"><strong>${num(d.mantenimientosVencidos)}</strong> servicios requieren atención.</div><i class="bi bi-chevron-right"></i></button>`);
      if (d.entregasPendientes) warnings.push(`<button type="button" class="alert-item level-info dash-alert" data-goto="seguimiento"><i class="bi bi-patch-check"></i><div class="alert-text"><strong>${num(d.entregasPendientes)}</strong> entregas esperan validación.</div><i class="bi bi-chevron-right"></i></button>`);
      alerts.innerHTML = warnings.length ? warnings.join("") : '<div class="alerts-empty"><i class="bi bi-check-circle"></i>No hay alertas críticas.</div>';
      // Una alerta de un modulo que el rol no tiene (ej. Mantenimientos para
      // Coordinador/Supervisor) se muestra solo como aviso, sin flecha.
      alerts.querySelectorAll("[data-goto]").forEach((el) => {
        if (!enlaceModulo(el.dataset.goto)) { el.classList.add("is-info-only"); el.disabled = true; return; }
        el.addEventListener("click", () => irA(el.dataset.goto));
      });

      trips.innerHTML = d.proximosViajes.length
        ? d.proximosViajes.map((v) => {
            const f = new Date(v.fechaSalida);
            const dia = f.toLocaleDateString("es-EC", { day: "2-digit" });
            const mes = f.toLocaleDateString("es-EC", { month: "short" }).replace(".", "");
            const hora = f.toLocaleTimeString("es-EC", { hour: "2-digit", minute: "2-digit" });
            return `<div class="dashboard-trip dash-trip">
                <div class="dash-trip-date"><strong>${dia}</strong><span>${esc(mes)}</span></div>
                <div class="dash-trip-info">
                  <div class="dashboard-trip-route">${esc(v.origen)} <i class="bi bi-arrow-right"></i> ${esc(v.destino)}</div>
                  <div class="dashboard-trip-meta"><i class="bi bi-truck"></i> ${esc(v.placa)} · <i class="bi bi-person"></i> ${esc(v.conductor)}</div>
                </div>
                <div class="dashboard-trip-when">${esc(hora)}</div>
              </div>`;
          }).join("")
        : '<div class="dashboard-empty"><i class="bi bi-calendar-x"></i><br>No hay viajes programados.</div>';
    } catch (e) {
      stats.innerHTML = `<div class="dashboard-empty">${esc(e.message)}</div>`;
    }
  }

  // ---------- Grafico de tendencia (7 dias / 30 dias / 12 meses) ----------
  const TITULOS = { "7d": "Viajes de los últimos 7 días", "30d": "Viajes de los últimos 30 días", "12m": "Viajes de los últimos 12 meses" };
  // Se recuerda el ultimo periodo elegido en este navegador.
  let periodo = "7d";
  try {
    const guardado = localStorage.getItem("trailersys_dash_periodo");
    if (TITULOS[guardado]) periodo = guardado;
  } catch { /* sin almacenamiento: se usa 7 dias */ }
  document.querySelectorAll(".dash-segmented button").forEach((b) => b.classList.toggle("active", b.dataset.periodo === periodo));
  let ultimaTendencia = null;

  // Tope del eje Y: el siguiente valor "redondo" que se divide bien en 4
  // lineas de guia (ej. 21.232 -> 24.000, con guias cada 6.000).
  function escalaBonita(max) {
    if (max <= 4) return 4;
    const exp = Math.pow(10, Math.floor(Math.log10(max)));
    const f = max / exp;
    const paso = [1, 1.2, 1.6, 2, 2.4, 3, 4, 5, 6, 8, 10].find((c) => f <= c);
    return Math.round(paso * exp);
  }

  function dibujarTendencia(d) {
    const cont = $("dashboardTendenciaChart");
    const puntos = d.viajesPorDia || [];
    const ancho = Math.max(cont.clientWidth, 300);
    const alto = 220;
    const m = { top: 16, right: 12, bottom: 30, left: 44 };
    const w = ancho - m.left - m.right;
    const h = alto - m.top - m.bottom;
    const maxReal = Math.max(0, ...puntos.map((p) => p.cantidad));
    const maxY = escalaBonita(maxReal);
    const x = (i) => m.left + (puntos.length > 1 ? (i * w) / (puntos.length - 1) : w / 2);
    const y = (v) => m.top + h - (v / maxY) * h;

    let linea = "";
    puntos.forEach((p, i) => {
      const px = x(i), py = y(p.cantidad);
      if (i === 0) { linea = `M${px},${py}`; return; }
      const prevX = x(i - 1), prevY = y(puntos[i - 1].cantidad);
      const cx = (prevX + px) / 2;
      linea += ` C${cx},${prevY} ${cx},${py} ${px},${py}`;
    });
    const area = `${linea} L${x(puntos.length - 1)},${m.top + h} L${x(0)},${m.top + h} Z`;

    const ticks = [0, 0.25, 0.5, 0.75, 1].map((f) => Math.round(maxY * f));
    const saltoEtiquetas = puntos.length > 14 ? Math.ceil(puntos.length / 10) : 1;

    cont.innerHTML = `
      <svg class="dash-chart-svg" width="${ancho}" height="${alto}" viewBox="0 0 ${ancho} ${alto}">
        <defs>
          <linearGradient id="dashAreaGrad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="#268977" stop-opacity="0.35"/>
            <stop offset="100%" stop-color="#268977" stop-opacity="0"/>
          </linearGradient>
          <linearGradient id="dashLineGrad" x1="0" y1="0" x2="1" y2="0">
            <stop offset="0%" stop-color="#1f7a6c"/>
            <stop offset="100%" stop-color="#4f8f52"/>
          </linearGradient>
        </defs>
        ${ticks.map((t) => `<g class="dash-chart-grid"><line x1="${m.left}" x2="${ancho - m.right}" y1="${y(t)}" y2="${y(t)}"/><text x="${m.left - 8}" y="${y(t) + 4}" text-anchor="end">${num(t)}</text></g>`).join("")}
        <path class="dash-chart-area" d="${area}" fill="url(#dashAreaGrad)"/>
        <path class="dash-chart-line" d="${linea}" fill="none" stroke="url(#dashLineGrad)" stroke-width="3" stroke-linecap="round"/>
        ${puntos.map((p, i) => i % saltoEtiquetas === 0 || i === puntos.length - 1
          ? `<text class="dash-chart-xlabel" x="${x(i)}" y="${alto - 8}" text-anchor="middle">${esc(p.etiqueta)}</text>` : "").join("")}
        ${puntos.map((p, i) => `<circle class="dash-chart-dot" cx="${x(i)}" cy="${y(p.cantidad)}" r="4" data-i="${i}"/>`).join("")}
        <line class="dash-chart-cursor" x1="0" x2="0" y1="${m.top}" y2="${m.top + h}" visibility="hidden"/>
      </svg>
      <div class="dash-chart-tip" hidden></div>
      ${d.total === 0 ? `<div class="dash-chart-empty"><i class="bi bi-calendar-x"></i><strong>No hubo viajes en este período</strong>${periodo !== "12m" ? '<button type="button" class="btn btn-ghost" data-ver="12m">Ver los últimos 12 meses</button>' : ""}</div>` : ""}`;

    // Tooltip: el punto mas cercano al mouse.
    const svg = cont.querySelector("svg");
    const tip = cont.querySelector(".dash-chart-tip");
    const cursor = cont.querySelector(".dash-chart-cursor");
    const dots = Array.from(cont.querySelectorAll(".dash-chart-dot"));
    svg.addEventListener("mousemove", (ev) => {
      const r = svg.getBoundingClientRect();
      const mx = ev.clientX - r.left;
      let i = puntos.length > 1 ? Math.round(((mx - m.left) / w) * (puntos.length - 1)) : 0;
      i = Math.max(0, Math.min(puntos.length - 1, i));
      const p = puntos[i];
      dots.forEach((dot, k) => dot.classList.toggle("active", k === i));
      cursor.setAttribute("x1", x(i)); cursor.setAttribute("x2", x(i)); cursor.setAttribute("visibility", "visible");
      tip.innerHTML = `<strong>${num(p.cantidad)}</strong> ${p.cantidad === 1 ? "viaje" : "viajes"}<span>${esc(p.etiqueta)}</span>`;
      tip.hidden = false;
      const left = Math.min(Math.max(x(i), 60), ancho - 60);
      tip.style.left = `${left}px`;
      tip.style.top = `${y(p.cantidad) - 12}px`;
    });
    svg.addEventListener("mouseleave", () => {
      tip.hidden = true;
      cursor.setAttribute("visibility", "hidden");
      dots.forEach((dot) => dot.classList.remove("active"));
    });
    const ver = cont.querySelector("[data-ver]");
    if (ver) ver.addEventListener("click", () => cambiarPeriodo(ver.dataset.ver));
  }

  async function renderTendencia() {
    const cont = $("dashboardTendenciaChart");
    $("dashTendenciaTitulo").textContent = TITULOS[periodo];
    cont.classList.add("is-loading");
    try {
      const d = await trailersysApiRequest("GET", `/dashboard/tendencia?periodo=${periodo}`);
      ultimaTendencia = d;
      const total = d.total ?? (d.viajesPorDia || []).reduce((s, p) => s + p.cantidad, 0);
      d.total = total;
      $("dashTendenciaTotal").textContent = `${num(total)} ${total === 1 ? "viaje" : "viajes"} en el período`;
      dibujarTendencia(d);
    } catch (e) {
      cont.innerHTML = `<div class="dashboard-empty">${esc(e.message)}</div>`;
    } finally {
      cont.classList.remove("is-loading");
    }
  }

  function cambiarPeriodo(nuevo) {
    periodo = nuevo;
    try { localStorage.setItem("trailersys_dash_periodo", nuevo); } catch { /* opcional */ }
    document.querySelectorAll(".dash-segmented button").forEach((b) => b.classList.toggle("active", b.dataset.periodo === nuevo));
    renderTendencia();
  }
  document.querySelectorAll(".dash-segmented button").forEach((b) => b.addEventListener("click", () => cambiarPeriodo(b.dataset.periodo)));

  // Al cambiar el tamano de la ventana se redibujan las graficas (ver mas
  // abajo, junto a "Analisis de la operacion").
  let temporizadorResize;

  // ---------- Flota disponible ----------
  // Necesita el desglose por estado (no solo disponibles/total), asi que usa
  // /dashboard/disponibilidad (la misma fuente del Panel de disponibilidad).
  async function renderFlotaRing() {
    const contenedor = $("dashboardFlotaRing");
    try {
      const d = await trailersysApiRequest("GET", "/dashboard/disponibilidad");
      trailersysRenderMultiRing(contenedor, [
        ["Disponible", d.vehiculosDisponibles, "var(--color-success)"],
        ["En Ruta", d.vehiculosEnRuta, "var(--color-info)"],
        ["Mantenimiento", d.vehiculosMantenimiento, "var(--color-warning)"],
        ["Fuera de Servicio", d.vehiculosFueraServicio, "var(--color-danger)"],
      ]);
    } catch (e) {
      contenedor.innerHTML = `<div class="dashboard-empty">${esc(e.message)}</div>`;
    }
  }

  // ---------- Mapa: viajes en ruta ----------
  // Muestra hasta 7 viajes En Curso reales (GET /dashboard/viajes-en-ruta)
  // con su ruta por carretera y el camion donde va. La forma de la ruta:
  //  1) el trazado guardado en el viaje, si lo tiene;
  //  2) si no, la ruta por carretera de OSRM entre origen y destino (la
  //     misma fuente que usa Viajes), guardada en este navegador para no
  //     volver a pedirla;
  //  3) mientras tanto o si OSRM falla, una linea recta punteada.
  // La posicion del camion sigue la misma regla que Seguimiento: con la
  // simulacion encendida se estima por el tiempo transcurrido (corregido
  // con la ultima ubicacion reportada por el conductor); con la simulacion
  // apagada (produccion) solo se muestra la ubicacion reportada.
  const COLORES_RUTA = ["#16a34a", "#2563eb", "#f97316", "#db2777", "#7c3aed", "#0891b2", "#ca8a04"];
  const LIMITES_ECUADOR = typeof L !== "undefined" ? L.latLngBounds([-4.4, -81.0], [1.15, -76.6]) : null;
  let mapa = null;
  let capaViajes = null;
  let viajesMapa = [];
  let temporizadorMapa = null;

  function crearMapa() {
    const cont = $("dashboardEcuadorMap");
    mapa = L.map(cont, { scrollWheelZoom: false, zoomSnap: 0.1 });
    mapa.attributionControl.setPrefix(false);
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; colaboradores de OpenStreetMap",
      maxZoom: 16,
      className: "mapa-rutas-tiles",
    }).addTo(mapa);
    capaViajes = L.layerGroup().addTo(mapa);
    mapa.fitBounds(LIMITES_ECUADOR, { padding: [16, 16], animate: false });
    if ("ResizeObserver" in window) {
      let t;
      new ResizeObserver(() => {
        clearTimeout(t);
        t = setTimeout(() => { if (cont.offsetParent) { mapa.invalidateSize(false); encuadrarViajes(); } }, 120);
      }).observe(cont);
    }
  }

  function encuadrarViajes() {
    if (!mapa) return;
    const puntos = viajesMapa.flatMap((v) => v.trazado);
    if (puntos.length) mapa.fitBounds(L.latLngBounds(puntos), { padding: [40, 40], animate: false, maxZoom: 9 });
    else mapa.fitBounds(LIMITES_ECUADOR, { padding: [16, 16], animate: false });
  }

  // Ruta por carretera guardada en este navegador (clave: origen-destino).
  function claveRuta(v) { return `trailersys_ruta_${v.origenLat.toFixed(3)},${v.origenLng.toFixed(3)}_${v.destinoLat.toFixed(3)},${v.destinoLng.toFixed(3)}`; }
  function rutaGuardada(v) { try { return JSON.parse(localStorage.getItem(claveRuta(v)) || "null"); } catch { return null; } }
  function guardarRuta(v, path) {
    const paso = Math.max(1, Math.ceil(path.length / 250));
    const reducido = path.filter((_, i) => i % paso === 0 || i === path.length - 1).map(([a, b]) => [+a.toFixed(4), +b.toFixed(4)]);
    try { localStorage.setItem(claveRuta(v), JSON.stringify(reducido)); } catch { /* sin espacio: se pedira otra vez */ }
    return reducido;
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

  // Devuelve { pos, progreso } o null si no hay como ubicar el camion.
  function ubicarCamion(v, simulacion) {
    const duracionMs = (v.duracionMin || 0) * 60000;
    const tieneReporte = v.reportadaLat != null && v.reportadaLng != null;
    if (!simulacion) {
      if (!tieneReporte) return null;
      return { pos: [v.reportadaLat, v.reportadaLng], progreso: fraccionMasCercana(v.trazado, v.reportadaLat, v.reportadaLng), reportada: true };
    }
    let progreso = 0;
    if (tieneReporte) {
      const avance = duracionMs > 0 ? (Date.now() - new Date(v.reportadaEn).getTime()) / duracionMs : 0;
      progreso = fraccionMasCercana(v.trazado, v.reportadaLat, v.reportadaLng) + Math.max(0, avance);
    } else if (duracionMs > 0) {
      progreso = (Date.now() - new Date(v.fechaSalida).getTime()) / duracionMs;
    }
    progreso = Math.min(1, Math.max(0, progreso));
    return { pos: posicionSobreRuta(v.trazado, progreso), progreso, reportada: tieneReporte };
  }

  function dibujarViajes(simulacion) {
    capaViajes.clearLayers();
    viajesMapa.forEach((v) => {
      const recta = !v.rutaReal;
      L.polyline(v.trazado, { color: "#fff", weight: 7, opacity: 0.9, interactive: false }).addTo(capaViajes);
      L.polyline(v.trazado, {
        color: v.color, weight: 4, opacity: 0.95, lineJoin: "round",
        dashArray: recta ? "2 8" : "10 8", className: "mapa-ruta", interactive: false,
      }).addTo(capaViajes);

      L.circleMarker(v.trazado[0], { radius: 5, color: "#fff", weight: 2, fillColor: v.color, fillOpacity: 1 })
        .bindTooltip(`Origen: ${esc(v.origen)}`, { direction: "top" }).addTo(capaViajes);
      L.marker(v.trazado[v.trazado.length - 1], {
        icon: L.divIcon({ className: "dash-pin", html: `<span style="--c:${v.color}"><i class="bi bi-geo-alt-fill"></i></span>`, iconSize: [26, 30], iconAnchor: [13, 28] }),
      }).bindTooltip(`Destino: ${esc(v.destino)}`, { direction: "top", offset: [0, -24] }).addTo(capaViajes);

      const ubicacion = ubicarCamion(v, simulacion);
      v.progreso = ubicacion ? ubicacion.progreso : null;
      if (ubicacion) {
        const pct = Math.round(ubicacion.progreso * 100);
        const fuente = ubicacion.reportada ? "Ubicación reportada por el conductor" : "Posición estimada por el tiempo de viaje";
        const estado = ubicacion.progreso >= 1
          ? `<small class="dash-popup-aviso"><i class="bi bi-exclamation-triangle"></i> Ya debió llegar: salió ${haceCuanto(v.fechaSalida)} y sigue En Curso.</small>`
          : `<small>Salió ${haceCuanto(v.fechaSalida)}</small>`;
        L.marker(ubicacion.pos, {
          zIndexOffset: 1000,
          icon: L.divIcon({ className: "mapa-camion dash-camion", html: `<span style="--c:${v.color}"><i class="bi bi-truck-front-fill"></i></span>`, iconSize: [30, 30], iconAnchor: [15, 15] }),
        }).bindPopup(`<div class="dash-popup"><strong>${esc(v.origen)} → ${esc(v.destino)}</strong>
            <span><i class="bi bi-truck"></i> ${esc(v.placa)} · <i class="bi bi-person"></i> ${esc(v.conductor)}</span>
            <div class="dash-popup-bar"><span style="width:${pct}%;background:${v.color}"></span></div>
            <small>${pct}% del recorrido · ${fuente}</small>${estado}</div>`).addTo(capaViajes);
      }
    });
    renderListaViajes();
  }

  function renderListaViajes() {
    const lista = $("dashMapaLista");
    lista.innerHTML = viajesMapa.map((v, i) => `
      <button type="button" class="dash-map-item" data-i="${i}" style="--c:${v.color}">
        <span class="dash-map-item-color"></span>
        <span class="dash-map-item-text"><strong>${esc(v.origen)} → ${esc(v.destino)}</strong><small>${esc(v.placa)}${v.progreso == null ? "" : v.progreso >= 1 ? ' · <span class="dash-map-item-aviso">en destino, sin finalizar</span>' : ` · ${Math.round(v.progreso * 100)}%`}</small></span>
      </button>`).join("");
    lista.querySelectorAll(".dash-map-item").forEach((btn) => btn.addEventListener("click", () => {
      const v = viajesMapa[Number(btn.dataset.i)];
      mapa.fitBounds(L.latLngBounds(v.trazado), { padding: [50, 50], maxZoom: 10 });
    }));
  }

  // Pide a OSRM, de a una y con pausa (el servidor publico pide ~1 por
  // segundo), las rutas que faltan; cada una se redibuja al llegar.
  async function completarRutasPorCarretera(simulacion) {
    for (const v of viajesMapa) {
      if (v.rutaReal || typeof trailersysGetRoute !== "function") continue;
      const ruta = await trailersysGetRoute({ lat: v.origenLat, lng: v.origenLng }, { lat: v.destinoLat, lng: v.destinoLng });
      if (ruta && ruta.path && ruta.path.length > 1) {
        v.trazado = guardarRuta(v, ruta.path);
        v.rutaReal = true;
        if (!v.duracionMin && ruta.durationMin) v.duracionMin = ruta.durationMin;
        dibujarViajes(simulacion);
      }
      await new Promise((r) => setTimeout(r, 1100));
    }
  }

  async function renderMapa() {
    const cont = $("dashboardEcuadorMap");
    if (!cont || !cont.offsetParent) return;
    if (typeof L === "undefined") {
      cont.innerHTML = '<div class="route-map-placeholder"><i class="bi bi-wifi-off"></i><p>No se pudo cargar el mapa. Verifica la conexión a internet.</p></div>';
      return;
    }
    if (!mapa) crearMapa();
    else setTimeout(() => mapa.invalidateSize(false), 50);

    try {
      const [viajes, resumen, config] = await Promise.all([
        trailersysApiRequest("GET", "/dashboard/viajes-en-ruta?limite=7"),
        trailersysApiRequest("GET", "/dashboard/resumen").catch(() => null),
        trailersysObtenerConfigPublica().catch(() => ({ simulacionHabilitada: false })),
      ]);
      const simulacion = Boolean(config && config.simulacionHabilitada);
      viajesMapa = viajes.map((v, i) => {
        const guardada = v.path && v.path.length > 1 ? null : rutaGuardada(v);
        const trazado = v.path && v.path.length > 1 ? v.path : guardada || [[v.origenLat, v.origenLng], [v.destinoLat, v.destinoLng]];
        return { ...v, color: COLORES_RUTA[i % COLORES_RUTA.length], trazado, rutaReal: Boolean((v.path && v.path.length > 1) || guardada) };
      });

      const enCurso = resumen ? resumen.viajesEnCurso : viajesMapa.length;
      $("dashMapaResumen").innerHTML = `<span class="dash-live-dot"></span> ${viajesMapa.length < enCurso ? `Mostrando ${viajesMapa.length} de ${num(enCurso)}` : `${viajesMapa.length} ${viajesMapa.length === 1 ? "viaje" : "viajes"}`} en curso`;
      $("dashMapaVacio").hidden = viajesMapa.length > 0;

      dibujarViajes(simulacion);
      encuadrarViajes();
      completarRutasPorCarretera(simulacion);

      // Los camiones se reubican cada 30 s mientras el Dashboard este a la vista.
      clearInterval(temporizadorMapa);
      temporizadorMapa = setInterval(() => { if (cont.offsetParent && !document.hidden) dibujarViajes(simulacion); }, 30000);
    } catch (e) {
      $("dashMapaResumen").textContent = "Sin datos";
      $("dashMapaLista").innerHTML = `<div class="dashboard-empty">${esc(e.message)}</div>`;
    }
  }

  // ---------- Analisis de la operacion (GET /dashboard/analitica) ----------
  // Indicadores de los ultimos 12 meses y cinco graficas: viajes por estado,
  // km por mes, costo de mantenimiento por mes, rutas frecuentes y carga por
  // tipo. Todo en SVG/HTML propio, sin librerias, con el estilo del resto.
  const COLOR_PREV = "#4f8f52";
  const COLOR_CORR = "#e0803a";
  const ESTADOS = [
    { clave: "finalizados", etiqueta: "Finalizados", color: "#4f8f52" },
    { clave: "enCurso", etiqueta: "En curso", color: "#2563eb" },
    { clave: "programados", etiqueta: "Programados", color: "#0ea5e9" },
    { clave: "cancelados", etiqueta: "Cancelados", color: "#dc2626" },
  ];
  let ultimaAnalitica = null;

  // 1.234.567 -> "1,2 M"; 45.300 -> "45,3 mil" (para ejes y totales grandes).
  function corto(v) {
    const n = Number(v || 0);
    if (Math.abs(n) >= 1e6) return `${(n / 1e6).toLocaleString("es-EC", { maximumFractionDigits: 1 })} M`;
    if (Math.abs(n) >= 1e4) return `${(n / 1e3).toLocaleString("es-EC", { maximumFractionDigits: 1 })} mil`;
    return n.toLocaleString("es-EC", { maximumFractionDigits: 0 });
  }
  const dinero = (v) => `$${Number(v || 0).toLocaleString("es-EC", { maximumFractionDigits: 0 })}`;
  const dineroCorto = (v) => `$${corto(v)}`;

  function renderKpisAnalitica(d) {
    const e = d.viajesPorEstado;
    const cerrados = e.finalizados + e.cancelados;
    const cumplimiento = cerrados ? (e.finalizados / cerrados) * 100 : 0;
    const km = d.kmPorMes.reduce((s, p) => s + p.km, 0);
    const viajes = d.kmPorMes.reduce((s, p) => s + p.viajes, 0);
    const costo = d.mantenimientoPorMes.reduce((s, p) => s + p.preventivo + p.correctivo, 0);
    const correctivo = d.mantenimientoPorMes.reduce((s, p) => s + p.correctivo, 0);
    const facturado = (d.facturacionPorMes || []).reduce((s, p) => s + p.facturado, 0);
    const cobrado = (d.facturacionPorMes || []).reduce((s, p) => s + p.cobrado, 0);
    const kpis = [
      { icono: "bi-check2-circle", tono: "green", valor: `${cumplimiento.toLocaleString("es-EC", { maximumFractionDigits: 1 })}%`, etiqueta: "Viajes cumplidos", detalle: `${num(e.finalizados)} finalizados de ${num(cerrados)} cerrados` },
      { icono: "bi-signpost-split", tono: "teal", valor: corto(viajes), etiqueta: "Viajes finalizados", detalle: "En los últimos 12 meses" },
      { icono: "bi-speedometer", tono: "blue", valor: `${corto(km)} km`, etiqueta: "Recorridos", detalle: viajes ? `${num(Math.round(km / viajes))} km por viaje en promedio` : "Sin viajes finalizados" },
      { icono: "bi-wrench-adjustable", tono: "amber", valor: dineroCorto(costo), etiqueta: "Costo de mantenimiento", detalle: costo ? `${Math.round((correctivo / costo) * 100)}% fue correctivo` : "Sin registros" },
      { icono: "bi-receipt", tono: "teal", valor: dineroCorto(facturado), etiqueta: "Facturado", detalle: facturado ? `${Math.round((cobrado / facturado) * 100)}% ya cobrado` : "Aún no hay facturas" },
      { icono: "bi-cash-coin", tono: "violet", valor: km ? `$${(costo / km).toLocaleString("es-EC", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}` : "—", etiqueta: "Mantenimiento por km", detalle: "Costo de mantenimiento ÷ km recorridos" },
    ];
    $("dashAnaliticaKpis").innerHTML = kpis.map((k, i) => `
      <div class="dash-kpi tone-${k.tono}" style="--i:${i}">
        <div class="stat-card-icon"><i class="bi ${k.icono}"></i></div>
        <div class="dash-kpi-body"><strong>${esc(k.valor)}</strong><span>${esc(k.etiqueta)}</span><small>${esc(k.detalle)}</small></div>
      </div>`).join("");
  }

  // Dona de viajes por estado; el centro muestra el total.
  function renderEstados(e) {
    const cont = $("dashEstadosChart");
    const datos = ESTADOS.map((s) => ({ ...s, valor: e[s.clave] || 0 }));
    const total = datos.reduce((s, x) => s + x.valor, 0);
    if (!total) { cont.innerHTML = '<div class="dashboard-empty">Aún no hay viajes registrados.</div>'; return; }
    const r = 70, grosor = 22, c = 2 * Math.PI * r;
    let acumulado = 0;
    const arcos = datos.filter((x) => x.valor > 0).map((x) => {
      // Un minimo visible para estados muy pequenos (ej. 1 programado entre 250 mil).
      const frac = Math.max(x.valor / total, 0.006);
      const arco = `<circle class="dash-donut-seg" cx="90" cy="90" r="${r}" fill="none" stroke="${x.color}" stroke-width="${grosor}"
          stroke-dasharray="${(frac * c).toFixed(2)} ${c.toFixed(2)}" stroke-dashoffset="${(-acumulado * c).toFixed(2)}"
          transform="rotate(-90 90 90)"><title>${esc(x.etiqueta)}: ${num(x.valor)}</title></circle>`;
      acumulado += frac;
      return arco;
    }).join("");
    cont.innerHTML = `
      <div class="dash-donut-wrap">
        <svg viewBox="0 0 180 180" class="dash-donut-svg" role="img" aria-label="Viajes por estado">
          <circle cx="90" cy="90" r="${r}" fill="none" stroke="var(--color-border)" stroke-width="${grosor}"/>
          ${arcos}
          <text x="90" y="86" text-anchor="middle" class="dash-donut-num">${esc(corto(total))}</text>
          <text x="90" y="106" text-anchor="middle" class="dash-donut-lbl">viajes</text>
        </svg>
        <ul class="dash-donut-legend">
          ${datos.map((x) => `<li><span class="dash-dot" style="--c:${x.color}"></span><span>${esc(x.etiqueta)}</span>
            <strong>${num(x.valor)}</strong><small>${(x.valor / total * 100).toLocaleString("es-EC", { maximumFractionDigits: x.valor / total < 0.01 && x.valor ? 2 : 1 })}%</small></li>`).join("")}
        </ul>
      </div>`;
  }

  // Barras verticales en SVG con etiqueta al pasar el mouse: apiladas (por
  // defecto) o una al lado de otra (agrupar: true, cuando las series no se
  // suman, como facturado y cobrado).
  // series: [{ clave, color, nombre }]; formato: funcion para los valores.
  function dibujarBarras(cont, puntos, series, { formato = num, formatoEje = corto, detalle, agrupar = false, vacio } = {}) {
    const totales = puntos.map((p) => agrupar
      ? Math.max(0, ...series.map((se) => p[se.clave] || 0))
      : series.reduce((s, se) => s + (p[se.clave] || 0), 0));
    if (!totales.some((t) => t > 0)) {
      cont.innerHTML = vacio || '<div class="dashboard-empty"><i class="bi bi-bar-chart"></i><br>Sin datos en los últimos 12 meses.</div>';
      return;
    }
    const ancho = Math.max(cont.clientWidth, 280);
    const alto = 220;
    const m = { top: 14, right: 8, bottom: 28, left: 52 };
    const w = ancho - m.left - m.right;
    const h = alto - m.top - m.bottom;
    const maxY = escalaBonita(Math.max(...totales));
    const banda = w / puntos.length;
    const barra = Math.max(6, Math.min(34, banda * 0.62));
    const y = (v) => m.top + h - (v / maxY) * h;
    const ticks = [0, 0.25, 0.5, 0.75, 1].map((f) => maxY * f);
    const salto = banda < 44 ? 2 : 1;

    const barras = puntos.map((p, i) => {
      const x = m.left + i * banda + (banda - barra) / 2;
      let base = 0;
      const rects = agrupar ? series.map((se, k) => {
        const v = p[se.clave] || 0;
        if (v <= 0) return "";
        const ancho1 = barra / series.length;
        return `<rect x="${(x + k * ancho1).toFixed(1)}" y="${y(v).toFixed(1)}" width="${Math.max(2, ancho1 - 2).toFixed(1)}" height="${Math.max(0, y(0) - y(v)).toFixed(1)}" fill="${se.color}" rx="3"/>`;
      }).join("") : series.map((se, k) => {
        const v = p[se.clave] || 0;
        if (v <= 0) return "";
        const y1 = y(base + v), y0 = y(base);
        base += v;
        const arriba = k === series.length - 1 || series.slice(k + 1).every((s2) => !(p[s2.clave] > 0));
        return `<rect x="${x.toFixed(1)}" y="${y1.toFixed(1)}" width="${barra.toFixed(1)}" height="${Math.max(0, y0 - y1).toFixed(1)}" fill="${se.color}" rx="${arriba ? 4 : 0}"/>`;
      }).join("");
      return `<g class="dash-bar" data-i="${i}" style="--i:${i}">
          <rect class="dash-bar-hit" x="${(m.left + i * banda).toFixed(1)}" y="${m.top}" width="${banda.toFixed(1)}" height="${h}"/>
          ${rects}
        </g>`;
    }).join("");

    cont.innerHTML = `
      <svg class="dash-chart-svg" width="${ancho}" height="${alto}" viewBox="0 0 ${ancho} ${alto}">
        ${ticks.map((t) => `<g class="dash-chart-grid"><line x1="${m.left}" x2="${ancho - m.right}" y1="${y(t)}" y2="${y(t)}"/><text x="${m.left - 8}" y="${y(t) + 4}" text-anchor="end">${esc(formatoEje(t))}</text></g>`).join("")}
        ${barras}
        ${puntos.map((p, i) => (puntos.length - 1 - i) % salto === 0
          ? `<text class="dash-chart-xlabel" x="${m.left + i * banda + banda / 2}" y="${alto - 8}" text-anchor="middle">${esc(p.etiqueta)}</text>` : "").join("")}
      </svg>
      <div class="dash-chart-tip" hidden></div>`;

    const tip = cont.querySelector(".dash-chart-tip");
    cont.querySelectorAll(".dash-bar").forEach((g) => {
      g.addEventListener("mouseenter", () => {
        const i = Number(g.dataset.i);
        const p = puntos[i];
        const filas = series.length > 1
          ? series.map((se) => `<span><i class="dash-dot" style="--c:${se.color}"></i> ${esc(se.nombre)}: ${esc(formato(p[se.clave] || 0))}</span>`).join("")
          : "";
        tip.innerHTML = `${agrupar ? "" : `<strong>${esc(formato(totales[i]))}</strong>`}${filas}${detalle ? `<span>${esc(detalle(p))}</span>` : ""}<span>${esc(p.etiqueta)}</span>`;
        tip.hidden = false;
        tip.style.left = `${Math.min(Math.max(m.left + i * banda + banda / 2, 70), ancho - 70)}px`;
        tip.style.top = `${y(totales[i]) - 10}px`;
        g.classList.add("active");
      });
      g.addEventListener("mouseleave", () => { tip.hidden = true; g.classList.remove("active"); });
    });
  }

  // Barras horizontales en HTML (ranking).
  function dibujarRanking(cont, filas, { vacio, formato = num, sufijo = "" }) {
    if (!filas.length) { cont.innerHTML = `<div class="dashboard-empty">${esc(vacio)}</div>`; return; }
    const max = Math.max(...filas.map((f) => f.valor), 1);
    cont.innerHTML = filas.map((f, i) => `
      <div class="dash-hbar" style="--i:${i}" title="${esc(f.titulo || f.etiqueta)}">
        <div class="dash-hbar-top"><span class="dash-hbar-rank">${i + 1}</span><span class="dash-hbar-label">${f.etiqueta}</span><strong>${esc(formato(f.valor))}${sufijo}</strong></div>
        <div class="dash-hbar-track"><span style="width:${Math.max(2, (f.valor / max) * 100).toFixed(1)}%"></span></div>
        ${f.detalle ? `<small>${esc(f.detalle)}</small>` : ""}
      </div>`).join("");
  }

  function dibujarAnalitica(d) {
    renderKpisAnalitica(d);
    renderEstados(d.viajesPorEstado);

    const km = d.kmPorMes.reduce((s, p) => s + p.km, 0);
    $("dashKmTotal").textContent = `${num(Math.round(km))} km en 12 meses`;
    dibujarBarras($("dashKmChart"), d.kmPorMes, [{ clave: "km", color: "#268977", nombre: "Km" }], {
      formato: (v) => `${num(Math.round(v))} km`,
      detalle: (p) => `${num(p.viajes)} ${p.viajes === 1 ? "viaje finalizado" : "viajes finalizados"}`,
    });

    const costo = d.mantenimientoPorMes.reduce((s, p) => s + p.preventivo + p.correctivo, 0);
    $("dashMantTotal").textContent = `${dinero(costo)} en 12 meses`;
    dibujarBarras($("dashMantChart"), d.mantenimientoPorMes, [
      { clave: "preventivo", color: COLOR_PREV, nombre: "Preventivo" },
      { clave: "correctivo", color: COLOR_CORR, nombre: "Correctivo" },
    ], { formato: dinero, formatoEje: dineroCorto });

    dibujarFacturacion(d);

    dibujarRanking($("dashRutasChart"), d.rutasFrecuentes.map((r) => ({
      etiqueta: `${esc(r.origen)} <i class="bi bi-arrow-right"></i> ${esc(r.destino)}`,
      titulo: `${r.origen} → ${r.destino}`,
      valor: r.viajes,
    })), { vacio: "Aún no hay viajes.", sufijo: " viajes" });

    dibujarRanking($("dashCargaChart"), d.cargaPorTipo.map((c) => ({
      etiqueta: esc(c.tipo),
      valor: c.pesoKg / 1000,
      detalle: `${num(c.cargas)} ${c.cargas === 1 ? "carga" : "cargas"}`,
    })), { vacio: "Aún no hay cargas.", formato: corto, sufijo: " t" });
  }

  // Facturacion por mes (facturado vs cobrado) y resumen de cobros.
  function dibujarFacturacion(d) {
    const meses = d.facturacionPorMes || [];
    const facturado = meses.reduce((s, p) => s + p.facturado, 0);
    const cobrado = meses.reduce((s, p) => s + p.cobrado, 0);
    const porCobrar = d.porCobrar || 0;
    const puedeIr = Boolean(enlaceModulo("facturacion"));
    const irFacturacion = puedeIr ? '<button type="button" class="btn btn-ghost" data-goto="facturacion"><i class="bi bi-receipt"></i> Ir a Facturación</button>' : "";

    $("dashFacTotal").textContent = facturado ? `${dinero(facturado)} facturado en 12 meses` : "Últimos 12 meses";
    dibujarBarras($("dashFacChart"), meses, [
      { clave: "facturado", color: "#1f7a6c", nombre: "Facturado" },
      { clave: "cobrado", color: "#8fc493", nombre: "Cobrado" },
    ], {
      agrupar: true, formato: dinero, formatoEje: dineroCorto,
      vacio: `<div class="dash-empty-cta"><i class="bi bi-receipt"></i><strong>Aún no hay facturas emitidas</strong><span>Cuando emitas facturas, aquí verás lo facturado y lo cobrado cada mes.</span>${irFacturacion}</div>`,
    });

    const cobros = $("dashCobros");
    if (!facturado && !porCobrar) {
      cobros.innerHTML = `<div class="dash-empty-cta"><i class="bi bi-wallet2"></i><strong>Sin cobros todavía</strong><span>El saldo por cobrar aparecerá aquí.</span></div>`;
    } else {
      const pct = facturado ? Math.min(100, (cobrado / facturado) * 100) : 0;
      cobros.innerHTML = `
        <div class="dash-cobro-pct"><strong>${Math.round(pct)}%</strong><span>de lo facturado en 12 meses ya se cobró</span></div>
        <div class="dash-hbar-track dash-cobro-bar"><span style="width:${pct.toFixed(1)}%"></span></div>
        <dl class="dash-cobro-list">
          <div><dt><span class="dash-dot" style="--c:#1f7a6c"></span>Facturado (12 meses)</dt><dd>${dinero(facturado)}</dd></div>
          <div><dt><span class="dash-dot" style="--c:#8fc493"></span>Cobrado (12 meses)</dt><dd>${dinero(cobrado)}</dd></div>
          <div class="is-pend"><dt><span class="dash-dot" style="--c:#d97706"></span>Por cobrar hoy</dt><dd>${dinero(porCobrar)}</dd></div>
        </dl>
        ${irFacturacion}`;
    }
    document.querySelectorAll("#dashboardFacturacionPanel [data-goto], #dashCobros [data-goto]").forEach((b) => b.addEventListener("click", () => irA(b.dataset.goto)));
  }

  async function renderAnalitica() {
    try {
      const d = await trailersysApiRequest("GET", "/dashboard/analitica");
      ultimaAnalitica = d;
      dibujarAnalitica(d);
    } catch (e) {
      $("dashAnaliticaKpis").innerHTML = `<div class="dashboard-empty">${esc(e.message)}</div>`;
    }
  }

  window.addEventListener("resize", () => {
    clearTimeout(temporizadorResize);
    temporizadorResize = setTimeout(() => {
      if (!$("dashKmChart").offsetParent) return;
      if (ultimaTendencia) dibujarTendencia(ultimaTendencia);
      if (ultimaAnalitica) dibujarAnalitica(ultimaAnalitica);
    }, 150);
  });

  function renderTodo() {
    render();
    renderTendencia();
    renderFlotaRing();
    renderMapa();
    renderAnalitica();
  }

  window.addEventListener("trailersys:data-changed", (e) => { if (e.detail?.resource === "mantenimientos") { render(); renderFlotaRing(); renderAnalitica(); } });
  // navigation.js activa "dashboard" al cargar la app (y cada vez que se
  // vuelve a el), asi que este evento basta para la primera carga tambien.
  window.addEventListener("trailersys:module-activated", (e) => { if (e.detail?.module === "dashboard") renderTodo(); });

  // --- Operacion de demo (solo Administrador): POST /demo/operacion ---
  const btnDemo = document.getElementById("btnDemoOperacion");
  if (btnDemo && session?.role === "administrador") {
    // En produccion el servidor la desactiva: el boton ni se muestra.
    trailersysObtenerConfigPublica().then((c) => { btnDemo.hidden = !c.demoHabilitada; });
    btnDemo.addEventListener("click", () => {
      trailersysConfirm({
        title: "Generar operación de demo",
        text: "Se crearán 15 viajes En Curso que salieron hoy y 3 Programados para las próximas horas (con sus cargas, usando camiones y conductores disponibles), y se reprogramarán los próximos servicios vencidos. Son datos de prueba y quedan marcados como \"Operación de demo\".",
        acceptLabel: "Generar",
        variant: "primary",
        onAccept: async () => {
          btnDemo.disabled = true;
          try {
            const r = await trailersysApiRequest("POST", "/demo/operacion");
            trailersysToast(`Listo: ${r.viajesEnCurso} viajes en curso, ${r.viajesProgramados} programados y ${r.serviciosReprogramados.toLocaleString("es-EC")} servicios reprogramados.`);
            ["viajes", "vehiculos", "mantenimientos"].forEach((resource) =>
              window.dispatchEvent(new CustomEvent("trailersys:data-changed", { detail: { resource } })));
            renderTodo();
          } catch (error) {
            trailersysToast(error.message || "No se pudo generar la operación de demo.", { type: "error" });
          } finally {
            btnDemo.disabled = false;
          }
        },
      });
    });
  }
})();

(function () {
  const container = document.getElementById("dashboardDisponibilidad");
  const panel = document.getElementById("dashboardDisponibilidadPanel");
  const session = trailersysGetSession();
  if (!["administrador", "coordinador", "supervisor"].includes(session?.role)) { panel.hidden = true; return; }
  const item = (icon, label, value, tone = "") => `<div class="availability-item ${tone}"><i class="bi ${icon}"></i><div><strong>${Number(value).toLocaleString("es-EC")}</strong><span>${label}</span></div></div>`;
  function renderAvailability() { trailersysApiRequest("GET", "/dashboard/disponibilidad").then((d) => {
    container.innerHTML = `
      <div class="availability-group"><h4>Vehículos</h4><div class="availability-items">
        ${item("bi-check-circle", "Disponibles", d.vehiculosDisponibles, "ok")}${item("bi-signpost", "En ruta", d.vehiculosEnRuta)}
        ${item("bi-tools", "En mantenimiento", d.vehiculosMantenimiento, "warning")}${item("bi-x-octagon", "Fuera de servicio", d.vehiculosFueraServicio, "danger")}
      </div></div>
      <div class="availability-group"><h4>Conductores</h4><div class="availability-items">
        ${item("bi-person-check", "Disponibles", d.conductoresDisponibles, "ok")}${item("bi-person-workspace", "En ruta", d.conductoresEnRuta)}
        ${item("bi-moon-stars", "En descanso", d.conductoresDescanso)}${item("bi-person-x", "Inactivos", d.conductoresInactivos, "danger")}
        ${item("bi-person-vcard", "Licencias vencidas", d.licenciasVencidas, "warning")}
      </div></div>`;
  }).catch((error) => { container.innerHTML = `<div class="dashboard-empty">${error.message}</div>`; }); }
  window.addEventListener("trailersys:data-changed",e=>{if(e.detail?.resource==="mantenimientos")renderAvailability();});
  window.addEventListener("trailersys:module-activated",e=>{if(e.detail?.module==="dashboard")renderAvailability();});
  renderAvailability();
})();
