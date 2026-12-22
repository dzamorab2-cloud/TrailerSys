(function () {
  // Ver el mismo comentario en js/vehiculos.js. Conductor no entra aqui:
  // tiene su propio "mis-viajes" (autoservicio, acotado a lo suyo) en vez
  // de este modulo general.
  if (!["administrador", "coordinador", "supervisor"].includes(trailersysGetSession()?.role)) return;
  const ESTADOS = ["Programado", "En Curso", "Finalizado", "Cancelado"];
  const ESTADO_BADGE = {
    Programado: "badge-info",
    "En Curso": "badge-warning",
    Finalizado: "badge-success",
    Cancelado: "badge-danger",
  };

  // Convierte la "ruta" del backend (origenLat/origenLng/... + path como
  // {lat,lng}) a la forma interna que ya usaba este modulo con Leaflet
  // (origenCoords/destinoCoords + path como [lat,lng]), y viceversa.
  function fromApiRuta(rutaDto) {
    if (!rutaDto) return null;
    return {
      origenCoords: { lat: rutaDto.origenLat, lng: rutaDto.origenLng },
      destinoCoords: { lat: rutaDto.destinoLat, lng: rutaDto.destinoLng },
      distanciaKm: rutaDto.distanciaKm,
      duracionMin: rutaDto.duracionMin,
      path: rutaDto.path ? rutaDto.path.map((p) => [p.lat, p.lng]) : null,
    };
  }

  function toApiRuta(ruta) {
    if (!ruta) return null;
    return {
      origenLat: ruta.origenCoords.lat,
      origenLng: ruta.origenCoords.lng,
      destinoLat: ruta.destinoCoords.lat,
      destinoLng: ruta.destinoCoords.lng,
      distanciaKm: ruta.distanciaKm,
      duracionMin: ruta.duracionMin,
      path: ruta.path ? ruta.path.map(([lat, lng]) => ({ lat, lng })) : null,
    };
  }

  // --- Referencias del DOM ---
  const btnNuevo = document.getElementById("btnNuevoViaje");
  const grid = document.getElementById("viajeGrid");
  const emptyState = document.getElementById("viajeEmptyState");
  const emptyTitle = document.getElementById("viajeEmptyTitle");
  const emptyText = document.getElementById("viajeEmptyText");
  const resultsCount = document.getElementById("viajeResultsCount");

  const inputBuscar = document.getElementById("viajeBuscar");
  const filtroEstado = document.getElementById("viajeFiltroEstado");

  const modalOverlay = document.getElementById("viajeModalOverlay");
  const modalTitle = document.getElementById("viajeModalTitle");
  const form = document.getElementById("viajeForm");
  const btnCerrarModal = document.getElementById("viajeModalClose");
  const btnCancelar = document.getElementById("viajeCancelar");

  const inputId = document.getElementById("viajeId");
  const inputVehiculo = document.getElementById("viajeVehiculo");
  const inputVehiculoBuscar = document.getElementById("viajeVehiculoBuscar");
  const resultadosVehiculo = document.getElementById("viajeVehiculoResultados");
  const inputConductor = document.getElementById("viajeConductor");
  const inputConductorBuscar = document.getElementById("viajeConductorBuscar");
  const resultadosConductor = document.getElementById("viajeConductorResultados");
  const inputCliente = document.getElementById("viajeCliente");
  const inputClienteBuscar = document.getElementById("viajeClienteBuscar");
  const resultadosCliente = document.getElementById("viajeClienteResultados");
  const selectCarga = document.getElementById("viajeCarga");
  const inputOrigen = document.getElementById("viajeOrigen");
  const inputDestino = document.getElementById("viajeDestino");
  const inputFechaSalida = document.getElementById("viajeFechaSalida");
  const selectEstado = document.getElementById("viajeEstado");
  const inputObservaciones = document.getElementById("viajeObservaciones");
  // Valor del servicio -> proforma del viaje (ver js/anticipos.js)
  const inputValor = document.getElementById("viajeValorServicio");
  const btnValorSugerido = document.getElementById("viajeValorSugerido");
  const valorHint = document.getElementById("viajeValorHint");
  const valorObligatorio = document.getElementById("viajeValorObligatorio");
  const VALOR_HINT = valorHint.textContent;
  let exigirValor = true;
  let proformaEnEdicion = null;
  const veAnticipos = () => Boolean(TRAILERSYS_ROLES[session?.role]?.modules.includes("facturacion"));

  const btnCalcularRuta = document.getElementById("viajeCalcularRuta");
  const rutaStatus = document.getElementById("viajeRutaStatus");

  const mapaModalOverlay = document.getElementById("viajeMapaModalOverlay");
  const mapaTitle = document.getElementById("viajeMapaTitle");
  const mapaContainer = document.getElementById("viajeMapaContainer");
  const mapaResumen = document.getElementById("viajeMapaResumen");
  const mapaMeta = document.getElementById("viajeMapaMeta");
  const btnMapaClose = document.getElementById("viajeMapaClose");
  const btnMapaCerrarBtn = document.getElementById("viajeMapaCerrarBtn");
  const btnMapaRecalcular = document.getElementById("viajeMapaRecalcular");
  const btnMapaVerGuia = document.getElementById("viajeMapaVerGuia");
  const historialOverlay = document.getElementById("viajeHistorialModalOverlay");
  const historialTitle = document.getElementById("viajeHistorialTitle");
  const historialContent = document.getElementById("viajeHistorialContent");

  let session = null;
  let rutaCalculada = null;
  let leafletMapInstance = null;
  let mapaViajeActualId = null;

  // Cache del ultimo listado de viajes cargado desde la API.
  let viajesCache = [];
  let currentPage = 0;
  let pageMeta = null;

  // Cache del catalogo de cargas, usado solo para poblar el selector de
  // carga del formulario de alta/edicion. Vehiculo, conductor y cliente ya
  // no se cachean: con decenas de miles de registros reales, un <select>
  // con una lista fija es inutil, asi que usan un buscador con
  // autocompletado (ver trailersysAutocomplete en ui-helpers.js) en vez de
  // precargarse aqui.
  let cargasCache = [];

  const vehiculoAutocomplete = trailersysAutocomplete({
    input: inputVehiculoBuscar,
    hidden: inputVehiculo,
    resultados: resultadosVehiculo,
    recurso: "vehiculos",
    etiqueta: (v) => `${v.placa} · ${v.marca} ${v.modelo}`,
    detalle: (v) => v.estado,
    extraParams: { estado: "Disponible" },
  });

  const conductorAutocomplete = trailersysAutocomplete({
    input: inputConductorBuscar,
    hidden: inputConductor,
    resultados: resultadosConductor,
    recurso: "conductores",
    etiqueta: (c) => c.nombres,
    detalle: (c) => c.estado,
    extraParams: { estado: "Disponible" },
  });

  const clienteAutocomplete = trailersysAutocomplete({
    input: inputClienteBuscar,
    hidden: inputCliente,
    resultados: resultadosCliente,
    recurso: "clientes",
    etiqueta: (c) => c.nombre,
    detalle: (c) => (c.telefono ? `${c.identificacion} · ${c.telefono}` : c.identificacion),
  });

  function escapeHtml(value) {
    return String(value ?? "").replace(/[&<>"']/g, (char) => ({
      "&": "&amp;",
      "<": "&lt;",
      ">": "&gt;",
      '"': "&quot;",
      "'": "&#39;",
    }[char]));
  }

  function nowForInput() {
    const d = new Date();
    const pad = (n) => String(n).padStart(2, "0");
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
  }

  function formatPesoDoble(kg) {
    const kilos = Number(kg) || 0;
    const libras = kilos * 2.2046226218;
    return `${kilos.toLocaleString("es-EC")} kg / ${libras.toLocaleString("es-EC", { maximumFractionDigits: 2 })} lb`;
  }

  function setFieldError(fieldWrapId, message) {
    const wrap = document.getElementById(fieldWrapId);
    wrap.classList.toggle("has-error", Boolean(message));
    wrap.querySelector(".field-error").textContent = message || "";
  }

  function clearFieldErrors() {
    ["fieldViajeVehiculo", "fieldViajeConductor", "fieldViajeCliente",
      "fieldViajeOrigen", "fieldViajeDestino", "fieldViajeFechaSalida"]
      .forEach((id) => setFieldError(id, ""));
  }

  function setRutaStatus(text, kind) {
    rutaStatus.textContent = text;
    rutaStatus.classList.remove("status-success", "status-error", "status-loading");
    if (kind) rutaStatus.classList.add(`status-${kind}`);
  }

  function eta(viaje) {
    if (!viaje.ruta || !viaje.fechaSalida) return null;
    const salida = new Date(viaje.fechaSalida);
    if (Number.isNaN(salida.getTime())) return null;
    return new Date(salida.getTime() + viaje.ruta.duracionMin * 60000);
  }

  // --- Selects relacionados ---
  function fillSelect(select, items, labelFn, placeholder) {
    const current = select.value;
    select.innerHTML = `<option value="">${placeholder}</option>`;
    items.forEach((item) => {
      const option = document.createElement("option");
      option.value = item.id;
      option.textContent = labelFn(item);
      select.appendChild(option);
    });
    if (items.some((item) => String(item.id) === current)) select.value = current;
  }

  async function refreshCaches() {
    // Filtrado por estado en el propio backend (no en el cliente): antes
    // se pedian hasta 100 cargas SIN filtrar y se recortaba a "Pendiente"
    // en el navegador, así que con más de 100 cargas en la tabla podían
    // quedar pedidos pendientes fuera de este selector sin que se notara.
    cargasCache = await trailersysPagedRequest("cargas", 0, 100, { estado: "Pendiente" }).then((d) => d.content).catch(() => []);
  }

  // Deja pasar solo los recursos libres (estado === estadoLibre), mas el
  // que ya tiene asignado este viaje (si se esta editando), para no perder
  // la seleccion actual aunque su estado ya no sea "libre".
  function filtrarDisponibles(items, estadoLibre, currentId) {
    return items.filter((item) => item.estado === estadoLibre || String(item.id) === String(currentId));
  }

  async function refreshRelationOptions(viaje) {
    await refreshCaches();
    if (viaje?.cargaId && !cargasCache.some((c) => String(c.id) === String(viaje.cargaId))) {
      const actual = await trailersysApiRequest("GET", `/cargas/${viaje.cargaId}`).catch(() => null);
      if (actual) cargasCache.push(actual);
    }
    // Vehiculo, conductor y cliente: el buscador con autocompletado consulta
    // el backend en vivo en vez de precargarse aqui; ver openForm(), que
    // muestra la seleccion actual usando los campos ya denormalizados del
    // propio viaje (vehiculoPlaca/conductorNombres/clienteNombre).
    fillSelect(selectCarga, filtrarDisponibles(cargasCache, "Pendiente", viaje?.cargaId),
      (c) => c.descripcion, "Sin carga asociada");
  }

  // --- Tarjetas ---
  const ESTADO_CLASE = { Programado: "programado", "En Curso": "en-curso", Finalizado: "finalizado", Cancelado: "cancelado" };
  const ESTADO_COLOR = { Programado: "#0ea5e9", "En Curso": "#2563eb", Finalizado: "#16a34a", Cancelado: "#dc2626" };

  // Avance estimado (0-1) de un viaje En Curso por el tiempo transcurrido
  // desde la salida frente a la duracion estimada de la ruta; null si no se
  // puede estimar. Puede pasar de 1: el viaje ya debio llegar.
  function avanceEstimado(viaje) {
    if (viaje.estado !== "En Curso" || !viaje.ruta || !viaje.ruta.duracionMin || !viaje.fechaSalida) return null;
    const salida = new Date(viaje.fechaSalida).getTime();
    if (Number.isNaN(salida)) return null;
    return Math.max(0, (Date.now() - salida) / (viaje.ruta.duracionMin * 60000));
  }

  function renderCard(viaje, canManage, i) {
    const estadoClase = ESTADO_CLASE[viaje.estado] || "otro";
    const salida = viaje.fechaSalida ? new Date(viaje.fechaSalida) : null;
    const dia = salida ? salida.toLocaleDateString("es-EC", { day: "2-digit" }) : "—";
    const mes = salida ? salida.toLocaleDateString("es-EC", { month: "short" }).replace(".", "") : "";
    const hora = salida ? salida.toLocaleTimeString("es-EC", { hour: "2-digit", minute: "2-digit" }) : "";
    const anio = salida && salida.getFullYear() !== new Date().getFullYear() ? ` ${salida.getFullYear()}` : "";

    const distanciaLabel = viaje.estado === "Finalizado" ? "recorridos" : "por recorrer";
    const etaDate = eta(viaje);
    const avance = avanceEstimado(viaje);
    const pct = avance == null ? null : Math.min(100, Math.round(avance * 100));
    const atrasado = avance != null && avance >= 1;

    const gestionActions = canManage
      ? `<button type="button" class="icon-btn" data-action="editar" data-id="${viaje.id}" title="Editar">
          <i class="bi bi-pencil"></i>
        </button>
        <button type="button" class="icon-btn danger" data-action="eliminar" data-id="${viaje.id}" title="Eliminar">
          <i class="bi bi-trash3"></i>
        </button>`
      : "";

    const badges = [
      viaje.entregaValidada
        ? `<span class="badge badge-info"><i class="bi bi-patch-check"></i> Validada</span>`
        : viaje.entregaConfirmada
          ? `<span class="badge badge-success"><i class="bi bi-check-circle"></i> Entrega confirmada</span>`
          : "",
      viaje.entregaConfirmadaCliente
        ? (viaje.estadoReclamoCliente && viaje.estadoReclamoCliente !== "RESUELTO"
            ? `<span class="badge badge-warning"><i class="bi bi-exclamation-triangle"></i> Reclamo del cliente</span>`
            : `<span class="badge badge-success"><i class="bi bi-check-circle-fill"></i> Verificada por el cliente</span>`)
        : "",
    ].join("");

    return `
      <article class="card item-card vj-card estado-${estadoClase}${String(viaje.id) === String(viajeSeleccionadoId) ? " is-selected" : ""}" data-id="${viaje.id}" style="--i:${i || 0}" tabindex="0" aria-label="Viaje ${escapeHtml(viaje.origen)} a ${escapeHtml(viaje.destino)}">
        <div class="vj-head">
          <div class="vj-date" title="Salida"><strong>${escapeHtml(dia)}</strong><span>${escapeHtml(mes)}${escapeHtml(anio)}</span></div>
          <div class="vj-route">
            <div class="vj-route-line">${escapeHtml(viaje.origen)} <i class="bi bi-arrow-right"></i> ${escapeHtml(viaje.destino)}</div>
            <div class="vj-route-sub">Viaje #${viaje.id}${hora ? ` · sale ${escapeHtml(hora)}` : ""}</div>
          </div>
          <span class="vj-estado">${escapeHtml(viaje.estado)}</span>
        </div>
        <div class="vj-body">
          <div class="vj-people">
            <span title="Vehículo"><i class="bi bi-truck"></i><em>${escapeHtml(viaje.vehiculoPlaca)}</em></span>
            <span title="Conductor"><i class="bi bi-person"></i><em>${escapeHtml(viaje.conductorNombres)}</em></span>
            <span title="Cliente"><i class="bi bi-building"></i><em>${escapeHtml(viaje.clienteNombre)}</em></span>
            ${viaje.cargaDescripcion ? `<span title="Carga"><i class="bi bi-box-seam"></i><em>${escapeHtml(viaje.cargaDescripcion)}</em></span>` : ""}
          </div>
          <div class="vj-facts">
            <span><i class="bi bi-signpost"></i>${viaje.ruta ? `${viaje.ruta.distanciaKm.toFixed(0)} km ${distanciaLabel}` : "Ruta no calculada"}</span>
            ${viaje.ruta ? `<span><i class="bi bi-clock-history"></i>${trailersysFormatDuration(viaje.ruta.duracionMin)}</span>` : ""}
            ${etaDate && viaje.estado !== "Finalizado" && viaje.estado !== "Cancelado" ? `<span><i class="bi bi-flag"></i>Llega ${trailersysFormatDateTime(etaDate)}</span>` : ""}
          </div>
          ${pct != null ? `<div class="vj-progress-row${atrasado ? " is-late" : ""}">
              <div class="mod-progress${atrasado ? " is-late" : ""}"><span style="width:${pct}%"></span></div>
              <span>${atrasado ? '<i class="bi bi-exclamation-triangle"></i> Ya debió llegar' : `${pct}%`}</span>
            </div>` : ""}
          <div class="vj-badges"${badges ? "" : " hidden"}>${badges}</div>
        </div>
        <div class="item-actions">
          <button type="button" class="icon-btn" data-action="historial" data-id="${viaje.id}" title="Ver historial del viaje">
            <i class="bi bi-clock-history"></i>
          </button>
          ${veAnticipos() ? `<button type="button" class="icon-btn" data-action="anticipo" data-id="${viaje.id}" title="Proforma y anticipos">
            <i class="bi bi-cash-coin"></i>
          </button>` : ""}
          <button type="button" class="icon-btn" data-action="guia" data-id="${viaje.id}" title="Ver e imprimir guía">
            <i class="bi bi-file-earmark-text"></i>
          </button>
          <button type="button" class="icon-btn" data-action="mapa" data-id="${viaje.id}" title="Ver mapa de la ruta en grande">
            <i class="bi bi-arrows-fullscreen"></i>
          </button>
          ${gestionActions}
        </div>
      </article>`;
  }

  // --- Indicadores (GET /viajes/resumen) ---
  const statsEl = document.getElementById("viajeStats");
  const chipsEl = document.getElementById("viajeChips");
  const heroLive = document.getElementById("viajeHeroLive");
  const INDICADORES_VIAJE = [
    { clave: "total", estado: "", icono: "bi-signpost-split", etiqueta: "Todos los viajes", tono: "teal" },
    { clave: "programados", estado: "Programado", icono: "bi-calendar2-check", etiqueta: "Programados", tono: "sky",
      extra: (d) => d.salenHoy ? `${d.salenHoy.toLocaleString("es-EC")} salen hoy` : "" },
    { clave: "enCurso", estado: "En Curso", icono: "bi-truck", etiqueta: "En curso", tono: "blue",
      extra: (d) => d.atrasados ? `${d.atrasados.toLocaleString("es-EC")} ya debieron llegar` : "", alerta: (d) => d.atrasados > 0 },
    { clave: "finalizados", estado: "Finalizado", icono: "bi-check2-circle", etiqueta: "Finalizados", tono: "green",
      extra: (d) => { const c = d.finalizados + d.cancelados; return c ? `${Math.round((d.finalizados / c) * 100)}% de cumplimiento` : ""; } },
    { clave: "cancelados", estado: "Cancelado", icono: "bi-x-circle", etiqueta: "Cancelados", tono: "red" },
  ];
  let ultimoResumen = null;

  function contarHasta(el, destino) {
    const n = (v) => Number(v || 0).toLocaleString("es-EC");
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches || destino <= 0) { el.textContent = n(destino); return; }
    const inicio = performance.now();
    const paso = (ahora) => {
      const t = Math.min(1, (ahora - inicio) / 900);
      el.textContent = n(Math.round(destino * (1 - Math.pow(1 - t, 3))));
      if (t < 1) requestAnimationFrame(paso);
    };
    requestAnimationFrame(paso);
  }

  function pintarIndicadores(animar) {
    const d = ultimoResumen;
    if (!d) return;
    statsEl.innerHTML = INDICADORES_VIAJE.map((ind, i) => {
      const extra = ind.extra ? ind.extra(d) : "";
      return `<button type="button" class="mod-stat tone-${ind.tono}${filtroEstado.value === ind.estado ? " active" : ""}" data-estado="${ind.estado}" style="--i:${i}" title="Ver ${ind.etiqueta.toLowerCase()}">
          <div class="mod-stat-icon"><i class="bi ${ind.icono}"></i></div>
          <div class="mod-stat-body">
            <span class="mod-stat-value" data-valor="${d[ind.clave] || 0}">${animar ? "0" : Number(d[ind.clave] || 0).toLocaleString("es-EC")}</span>
            <span class="mod-stat-label">${ind.etiqueta}</span>
            ${extra ? `<span class="mod-stat-extra${ind.alerta && ind.alerta(d) ? " is-alert" : ""}">${escapeHtml(extra)}</span>` : ""}
          </div>
        </button>`;
    }).join("");
    if (animar) statsEl.querySelectorAll(".mod-stat-value").forEach((el) => contarHasta(el, Number(el.dataset.valor)));
    if (d.enCurso) {
      heroLive.lastElementChild.textContent = d.enCurso === 1 ? "1 viaje en ruta ahora" : `${d.enCurso.toLocaleString("es-EC")} viajes en ruta ahora`;
      heroLive.hidden = false;
    } else {
      heroLive.hidden = true;
    }
  }

  async function renderIndicadores() {
    try {
      ultimoResumen = await trailersysApiRequest("GET", "/viajes/resumen");
      pintarIndicadores(true);
    } catch (error) {
      statsEl.innerHTML = `<div class="dashboard-empty">${escapeHtml(error.message)}</div>`;
    }
  }

  function aplicarFiltroEstado(estado) {
    filtroEstado.value = estado;
    chipsEl.querySelectorAll(".mod-chip").forEach((c) => c.classList.toggle("active", c.dataset.estado === estado));
    pintarIndicadores(false);
    currentPage = 0;
    render();
  }

  statsEl.addEventListener("click", (event) => {
    const b = event.target.closest(".mod-stat[data-estado]");
    if (b) aplicarFiltroEstado(b.dataset.estado);
  });
  chipsEl.addEventListener("click", (event) => {
    const b = event.target.closest(".mod-chip[data-estado]");
    if (b) aplicarFiltroEstado(b.dataset.estado);
  });

  // --- Mapa lateral: ruta del viaje seleccionado ---
  const mapaLateralEl = document.getElementById("viajeMapaLateral");
  const mapaLateralVacio = document.getElementById("viajeMapaLateralVacio");
  const mapaLateralTitulo = document.getElementById("viajeMapaPanelTitulo");
  const mapaLateralSub = document.getElementById("viajeMapaPanelSub");
  const mapaLateralStats = document.getElementById("viajeMapaLateralStats");
  const LIMITES_ECUADOR = typeof L !== "undefined" ? L.latLngBounds([-4.4, -81.0], [1.15, -76.6]) : null;
  let mapaLateral = null;
  let capaLateral = null;
  let viajeSeleccionadoId = null;
  let simulacionHabilitada = null;
  // Ultimo encuadre pedido para el mapa lateral. El modulo se dibuja una
  // vez al cargar la app, cuando la pantalla de Viajes todavia esta oculta
  // (mapa de 0x0): un fitBounds en ese momento deja el mapa con un zoom
  // cualquiera y sin la ruta a la vista. Por eso se recuerda el encuadre y
  // se vuelve a aplicar cuando el mapa ya tiene tamaño.
  let encuadreLateral = null;

  function encuadrarLateral(limites, opciones) {
    encuadreLateral = { limites, opciones };
    // Se aplica siempre (Leaflet necesita una vista para dibujar capas);
    // si el mapa aun no tiene tamaño, reajustarLateral() lo corrige luego.
    if (mapaLateral) mapaLateral.fitBounds(limites, { ...opciones, animate: false });
  }

  function reajustarLateral() {
    if (!mapaLateral || !mapaLateralEl.offsetParent || !mapaLateralEl.clientWidth) return;
    mapaLateral.invalidateSize(false);
    if (encuadreLateral) mapaLateral.fitBounds(encuadreLateral.limites, { ...encuadreLateral.opciones, animate: false });
  }

  function crearMapaLateral() {
    if (mapaLateral || typeof L === "undefined") return;
    mapaLateral = L.map(mapaLateralEl, { scrollWheelZoom: false, zoomSnap: 0.1 });
    mapaLateral.attributionControl.setPrefix(false);
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; colaboradores de OpenStreetMap", maxZoom: 16, className: "mapa-rutas-tiles",
    }).addTo(mapaLateral);
    capaLateral = L.layerGroup().addTo(mapaLateral);
    encuadrarLateral(LIMITES_ECUADOR, { padding: [12, 12] });
    if ("ResizeObserver" in window) {
      let t;
      new ResizeObserver(() => { clearTimeout(t); t = setTimeout(reajustarLateral, 80); }).observe(mapaLateralEl);
    }
  }

  function puntoSobreTrazado(trazado, fraccion) {
    if (trazado.length < 2) return trazado[0];
    const tramos = [];
    let total = 0;
    for (let k = 1; k < trazado.length; k++) {
      const d = Math.hypot(trazado[k][0] - trazado[k - 1][0], trazado[k][1] - trazado[k - 1][1]);
      tramos.push(d); total += d;
    }
    let resto = fraccion * total;
    for (let k = 0; k < tramos.length; k++) {
      if (resto <= tramos[k] || k === tramos.length - 1) {
        const f = tramos[k] ? Math.min(1, resto / tramos[k]) : 0;
        const a = trazado[k], b = trazado[k + 1];
        return [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f];
      }
      resto -= tramos[k];
    }
    return trazado[trazado.length - 1];
  }

  function statLateral(etiqueta, valor, ancho) {
    return `<div class="mod-map-stat${ancho ? " wide" : ""}"><span>${etiqueta}</span><strong>${valor}</strong></div>`;
  }

  async function seleccionarViaje(viaje, { centrar = true } = {}) {
    viajeSeleccionadoId = viaje ? viaje.id : null;
    grid.querySelectorAll(".vj-card").forEach((c) => c.classList.toggle("is-selected", c.dataset.id === String(viajeSeleccionadoId)));
    crearMapaLateral();
    if (!viaje) {
      mapaLateralTitulo.textContent = "Ruta del viaje";
      mapaLateralSub.textContent = "Elige un viaje de la lista";
      mapaLateralStats.innerHTML = "";
      mapaLateralVacio.hidden = false;
      if (capaLateral) capaLateral.clearLayers();
      return;
    }
    mapaLateralTitulo.textContent = `${viaje.origen} → ${viaje.destino}`;
    mapaLateralSub.textContent = `Viaje #${viaje.id} · ${viaje.estado} · ${viaje.vehiculoPlaca}`;

    const etaDate = eta(viaje);
    const avance = avanceEstimado(viaje);
    mapaLateralStats.innerHTML = [
      statLateral(viaje.estado === "Finalizado" ? "Distancia recorrida" : "Distancia", viaje.ruta ? `${viaje.ruta.distanciaKm.toFixed(1)} km` : "—"),
      statLateral("Duración estimada", viaje.ruta ? trailersysFormatDuration(viaje.ruta.duracionMin) : "—"),
      statLateral("Salida", viaje.fechaSalida ? trailersysFormatDateTime(viaje.fechaSalida) : "—"),
      statLateral("Llegada estimada", etaDate ? trailersysFormatDateTime(etaDate) : "—"),
      avance != null
        ? `<div class="mod-map-stat wide"><span>Avance estimado por tiempo</span><strong>${avance >= 1 ? "Ya debió llegar y sigue En Curso" : `${Math.round(avance * 100)}% del recorrido`}</strong>
            <div class="mod-progress${avance >= 1 ? " is-late" : ""}"><span style="width:${Math.min(100, Math.round(avance * 100))}%"></span></div></div>`
        : "",
    ].join("");

    if (!mapaLateral) return;
    capaLateral.clearLayers();
    setTimeout(() => mapaLateral.invalidateSize(false), 30);
    if (!viaje.ruta || viaje.ruta.origenCoords?.lat == null) {
      mapaLateralVacio.hidden = false;
      mapaLateralVacio.innerHTML = `<i class="bi bi-map"></i><strong>Ruta sin calcular</strong><span>Abre el mapa en grande para calcularla.</span>`;
      encuadrarLateral(LIMITES_ECUADOR, { padding: [12, 12] });
      return;
    }
    mapaLateralVacio.hidden = true;

    // Trazado guardado; si falta, la ruta por carretera de OSRM (sin guardar).
    let trazado = viaje.ruta.path && viaje.ruta.path.length > 1 ? viaje.ruta.path : null;
    const recta = [[viaje.ruta.origenCoords.lat, viaje.ruta.origenCoords.lng], [viaje.ruta.destinoCoords.lat, viaje.ruta.destinoCoords.lng]];
    const color = ESTADO_COLOR[viaje.estado] || "#1f7a6c";
    const dibujar = (puntos, esRecta) => {
      capaLateral.clearLayers();
      L.polyline(puntos, { color: "#fff", weight: 8, opacity: 0.9, interactive: false }).addTo(capaLateral);
      L.polyline(puntos, { color, weight: 4.5, opacity: 0.95, lineJoin: "round", dashArray: esRecta ? "2 8" : viaje.estado === "En Curso" ? "10 8" : null, className: viaje.estado === "En Curso" ? "mapa-ruta" : "", interactive: false }).addTo(capaLateral);
      L.circleMarker(puntos[0], { radius: 6, color: "#fff", weight: 2, fillColor: color, fillOpacity: 1 })
        .bindTooltip(`Origen: ${escapeHtml(viaje.origen)}`, { direction: "top" }).addTo(capaLateral);
      L.marker(puntos[puntos.length - 1], {
        icon: L.divIcon({ className: "mod-pin", html: `<span style="--c:${color}"><i class="bi bi-geo-alt-fill"></i></span>`, iconSize: [26, 30], iconAnchor: [13, 28] }),
      }).bindTooltip(`Destino: ${escapeHtml(viaje.destino)}`, { direction: "top", offset: [0, -24] }).addTo(capaLateral);
      if (avance != null && simulacionHabilitada) {
        L.marker(puntoSobreTrazado(puntos, Math.min(1, avance)), {
          zIndexOffset: 1000,
          icon: L.divIcon({ className: "mapa-camion dash-camion", html: `<span style="--c:${color}"><i class="bi bi-truck-front-fill"></i></span>`, iconSize: [30, 30], iconAnchor: [15, 15] }),
        }).bindTooltip(`${escapeHtml(viaje.vehiculoPlaca)} · posición estimada`, { direction: "top" }).addTo(capaLateral);
      }
      if (centrar) encuadrarLateral(L.latLngBounds(puntos), { padding: [30, 30], maxZoom: 11 });
    };
    if (simulacionHabilitada === null) {
      simulacionHabilitada = await trailersysObtenerConfigPublica().then((c) => Boolean(c && c.simulacionHabilitada)).catch(() => false);
    }
    dibujar(trazado || recta, !trazado);
    if (!trazado && typeof trailersysGetRoute === "function") {
      const ruta = await trailersysGetRoute(viaje.ruta.origenCoords, viaje.ruta.destinoCoords).catch(() => null);
      if (ruta && ruta.path && ruta.path.length > 1 && String(viajeSeleccionadoId) === String(viaje.id)) {
        viaje.ruta.path = ruta.path;
        dibujar(ruta.path, false);
      }
    }
  }

  async function showViajeGuide(viaje) {
    // Los datos de conductor/vehiculo/carga vienen ya incluidos en el propio
    // viaje (el backend los denormaliza en ViajeResponse) en vez de pedirse
    // por separado a /conductores/{id}, /vehiculos/{id} y /cargas/{id}: esos
    // 3 endpoints solo permiten Administrador/Coordinador (vehiculos ademas
    // Mantenimiento/Supervisor), asi que para los roles Conductor y
    // Supervisor -que si pueden ver este viaje- esas llamadas devolvian 403
    // en silencio y la guia salia casi vacia (solo "—" en la mayoria de
    // campos). Usando los campos del propio viaje, la guia sale completa
    // sin importar el rol de quien la abra.
    trailersysShowGuide({
      tipo: "Viaje", id: viaje.id, estado: viaje.estado,
      secciones: [
        { titulo: "Conductor", icono: "bi-person-badge", campos: [
          ["Nombre completo", viaje.conductorNombres],
          ["Identificación", viaje.conductorIdentificacion], ["Teléfono", viaje.conductorTelefono],
          ["Licencia", viaje.conductorLicenciaNumero], ["Categoría", viaje.conductorLicenciaCategoria],
          ["Vencimiento", viaje.conductorLicenciaVencimiento]
        ] },
        { titulo: "Vehículo", icono: "bi-truck", campos: [
          ["Placa", viaje.vehiculoPlaca], ["Marca", viaje.vehiculoMarca],
          ["Modelo", viaje.vehiculoModelo], ["Tipo", viaje.vehiculoTipo], ["Año", viaje.vehiculoAnio],
          ["Color", viaje.vehiculoColor], ["Capacidad", viaje.vehiculoCapacidad != null ? formatPesoDoble(viaje.vehiculoCapacidad) : "—"]
        ] },
        { titulo: "Carga transportada", icono: "bi-box-seam", campos: [
          ["Mercancía", viaje.cargaDescripcion || "Viaje sin carga asociada"],
          ["Tipo", viaje.cargaTipo], ["Peso", viaje.cargaPeso != null ? formatPesoDoble(viaje.cargaPeso) : "—"],
          ["Cliente", viaje.clienteNombre]
        ] },
        { titulo: "Ruta y despacho", icono: "bi-signpost-split", campos: [
          ["Origen", viaje.origen], ["Destino", viaje.destino],
          ["Fecha de salida", trailersysFormatDateTime(viaje.fechaSalida)],
          ["Distancia estimada", viaje.ruta ? `${viaje.ruta.distanciaKm.toFixed(1)} km` : "Sin ruta calculada"],
          ["Duración estimada", viaje.ruta ? trailersysFormatDuration(viaje.ruta.duracionMin) : "Sin ruta calculada"],
          ["Observaciones", viaje.observaciones || "Sin observaciones"],
          ...(viaje.docsAutorizadoPor ? [["Autorizado con documentos vencidos",
            `${viaje.docsAutorizacionMotivo} (${viaje.docsAutorizadoPor}, ${trailersysFormatDateTime(viaje.docsAutorizadoEn)})`]] : [])
        ] }
      ]
    });
  }

  async function openHistorial(viaje) {
    historialTitle.textContent = `Historial del viaje #${viaje.id}`;
    historialContent.innerHTML = '<div class="dashboard-empty">Cargando historial…</div>';
    trailersysOpenModal(historialOverlay);
    const items = await trailersysApiRequest("GET", `/viajes/${viaje.id}/historial`);
    historialContent.innerHTML = items.length ? items.map((item) => `
      <div class="timeline-item timeline-${String(item.tipo).toLowerCase()}">
        <div class="timeline-dot"><i class="bi bi-circle-fill"></i></div>
        <div class="timeline-body"><div class="timeline-date">${trailersysFormatDateTime(item.fecha)}</div><h4>${escapeHtml(item.titulo)}</h4><p>${escapeHtml(item.detalle || "Sin observaciones")}</p></div>
      </div>`).join("") : '<div class="dashboard-empty">Este viaje todavía no tiene eventos registrados.</div>';
  }

  const closeHistorial = () => trailersysCloseModal(historialOverlay);
  document.getElementById("viajeHistorialClose").addEventListener("click", closeHistorial);
  document.getElementById("viajeHistorialCerrarBtn").addEventListener("click", closeHistorial);
  historialOverlay.addEventListener("click", (event) => { if (event.target === historialOverlay) closeHistorial(); });

  async function render() {
    const canManage = trailersysCanManage(session, "viajes");
    btnNuevo.hidden = !canManage;

    let viajes;
    try {
      pageMeta = await trailersysPagedRequest("viajes", currentPage, 24, {
        search: inputBuscar.value.trim(),
        estado: filtroEstado.value,
      });
      viajes = pageMeta.content;
    } catch (error) {
      grid.hidden = true;
      emptyState.hidden = false;
      resultsCount.textContent = "";
      trailersysRenderPager(resultsCount, null);
      emptyTitle.textContent = "No se pudo cargar los viajes";
      emptyText.textContent = error.message || "Ocurrió un error al conectar con el servidor.";
      return;
    }
    viajes.forEach((viaje) => {
      viaje.ruta = fromApiRuta(viaje.ruta);
    });
    viajesCache = viajes;

    const filtrados = viajes;

    if (filtrados.length === 0) {
      grid.hidden = true;
      emptyState.hidden = false;
      resultsCount.textContent = "";
      trailersysRenderPager(resultsCount, null);
      seleccionarViaje(null);
      if (viajes.length === 0) {
        emptyTitle.textContent = "Todavía no hay viajes registrados";
        emptyText.textContent = canManage
          ? 'Usa "Nuevo viaje" para registrar el primero.'
          : "Cuando se registren viajes, aparecerán aquí.";
      } else {
        emptyTitle.textContent = "Sin resultados";
        emptyText.textContent = "Ningún viaje coincide con la búsqueda o el filtro aplicado.";
      }
      return;
    }

    grid.hidden = false;
    emptyState.hidden = true;
    resultsCount.textContent = `${Number(pageMeta.totalElements).toLocaleString("es-EC")} viaje${pageMeta.totalElements === 1 ? "" : "s"}`;
    trailersysRenderPager(resultsCount, pageMeta, (page) => { currentPage = page; render(); });
    grid.innerHTML = filtrados.map((v, i) => renderCard(v, canManage, i)).join("");
    pintarInsigniasAnticipo(filtrados);
    // Mantiene el viaje elegido si sigue en la pagina; si no, elige el
    // primero (preferentemente uno En Curso) para que el mapa nunca quede vacio.
    const sigue = filtrados.find((v) => String(v.id) === String(viajeSeleccionadoId));
    seleccionarViaje(sigue || filtrados.find((v) => v.estado === "En Curso") || filtrados[0], { centrar: !sigue });
  }

  async function pintarInsigniasAnticipo(viajes) {
    if (!veAnticipos() || !viajes.length) return;
    let resumen;
    try {
      resumen = await trailersysAnticipos.resumen(viajes.map((v) => v.id));
    } catch {
      return;
    }
    viajes.forEach((v) => {
      const r = resumen[String(v.id)];
      if (!r) return;
      const card = grid.querySelector(`.vj-card[data-id="${v.id}"]`);
      const cont = card && card.querySelector(".vj-badges");
      if (!cont || cont.querySelector(".anticipo-insignia")) return;
      cont.insertAdjacentHTML("afterbegin", trailersysAnticipos.insignia(r, v.estado));
      const insignia = cont.querySelector(".anticipo-insignia");
      insignia.dataset.action = "anticipo";
      insignia.dataset.id = v.id;
      insignia.setAttribute("role", "button");
      cont.hidden = false;
    });
  }

  // Origen/Destino son un <select> con las 65 ciudades del catalogo
  // compartido (ecuador-locations.js), poblado una sola vez al cargar la
  // pagina - pero el origen/destino real de un viaje (o de la carga que lo
  // origino) no siempre es exactamente el texto de una de esas 65 opciones
  // (los datos sembrados con SQL usan libremente "Ciudad, Ecuador", no el
  // nombre pelado que espera el select). Sin esto, el select quedaba en
  // blanco al editar un viaje asi - y guardar sin darse cuenta le cambiaba
  // el origen/destino real a otra ciudad distinta (mismo problema, mismo
  // arreglo, que ya se aplico en cargas.js).
  function asegurarOpcionLugar(select, valor) {
    if (!valor || [...select.options].some((o) => o.value === valor)) return;
    const opcion = document.createElement("option");
    opcion.value = valor;
    opcion.textContent = valor;
    select.appendChild(opcion);
  }

  // --- Modal de alta / edicion ---
  async function openForm(viaje) {
    clearFieldErrors();
    form.reset();
    selectEstado.value = "Programado";
    proformaEnEdicion = null;
    inputValor.disabled = false;
    btnValorSugerido.disabled = false;
    valorHint.textContent = VALOR_HINT;
    valorObligatorio.hidden = !exigirValor;
    vehiculoAutocomplete.ocultar();
    conductorAutocomplete.ocultar();
    clienteAutocomplete.ocultar();
    await refreshRelationOptions(viaje);
    // Reinicia el select al catalogo completo: puede haber quedado con una
    // opcion "extra" (ver asegurarOpcionLugar) de una edicion anterior.
    trailersysPoblarLugaresEcuador(inputOrigen);
    trailersysPoblarLugaresEcuador(inputDestino);

    if (viaje) {
      modalTitle.textContent = "Editar viaje";
      inputId.value = viaje.id;
      // Vehiculo, conductor y cliente ya vienen denormalizados en el viaje
      // (vehiculoPlaca/conductorNombres/clienteNombre), asi que no hace
      // falta otra peticion para mostrar la seleccion actual al editar.
      inputVehiculo.value = viaje.vehiculoId;
      inputVehiculoBuscar.value = viaje.vehiculoPlaca || "";
      inputConductor.value = viaje.conductorId;
      inputConductorBuscar.value = viaje.conductorNombres || "";
      inputCliente.value = viaje.clienteId;
      inputClienteBuscar.value = viaje.clienteNombre || "";
      selectCarga.value = viaje.cargaId || "";
      asegurarOpcionLugar(inputOrigen, viaje.origen);
      asegurarOpcionLugar(inputDestino, viaje.destino);
      inputOrigen.value = viaje.origen;
      inputDestino.value = viaje.destino;
      inputFechaSalida.value = viaje.fechaSalida ? viaje.fechaSalida.slice(0, 16) : "";
      inputFechaSalida.removeAttribute("min");
      selectEstado.value = viaje.estado;
      inputObservaciones.value = viaje.observaciones || "";
      rutaCalculada = viaje.ruta || null;
      valorObligatorio.hidden = true;
      try {
        proformaEnEdicion = veAnticipos() ? await trailersysApiRequest("GET", `/proformas/por-viaje/${viaje.id}`) : null;
      } catch {
        proformaEnEdicion = null;
      }
      if (proformaEnEdicion) {
        inputValor.value = Number(proformaEnEdicion.subtotal).toFixed(2);
        const editable = proformaEnEdicion.estado === "Vigente";
        inputValor.disabled = !editable;
        btnValorSugerido.disabled = !editable;
        valorHint.textContent = editable
          ? `Proforma ${proformaEnEdicion.numero}: total ${trailersysAnticipos.dinero(proformaEnEdicion.total)} con IVA, pagado ${trailersysAnticipos.dinero(proformaEnEdicion.pagadoConfirmado)}.`
          : `Proforma ${proformaEnEdicion.numero} ${proformaEnEdicion.estado.toLowerCase()}: el valor ya no se puede cambiar.`;
      } else {
        valorHint.textContent = "Este viaje no tiene proforma. Si está Programado y le pones valor, se genera su proforma y su salida esperará el anticipo.";
      }
    } else {
      modalTitle.textContent = "Nuevo viaje";
      inputId.value = "";
      inputVehiculo.value = "";
      inputVehiculoBuscar.value = "";
      inputConductor.value = "";
      inputConductorBuscar.value = "";
      inputCliente.value = "";
      inputClienteBuscar.value = "";
      // Solo para viajes nuevos: no tiene sentido bloquear la edicion de
      // uno ya existente (por ejemplo uno Finalizado con fecha pasada).
      inputFechaSalida.min = nowForInput();
      rutaCalculada = null;
    }

    if (rutaCalculada) {
      setRutaStatus(`${rutaCalculada.distanciaKm.toFixed(1)} km · ${trailersysFormatDuration(rutaCalculada.duracionMin)} estimado.`, "success");
    } else {
      setRutaStatus("Sin ruta calculada todavía.", null);
    }

    trailersysOpenModal(modalOverlay);
    inputVehiculoBuscar.focus();
  }

  function closeForm() {
    trailersysCloseModal(modalOverlay);
  }

  btnNuevo.addEventListener("click", () => openForm(null));
  btnCerrarModal.addEventListener("click", closeForm);
  btnCancelar.addEventListener("click", closeForm);
  modalOverlay.addEventListener("click", (event) => {
    if (event.target === modalOverlay) closeForm();
  });

  selectCarga.addEventListener("change", () => {
    if (!selectCarga.value) return;
    const carga = cargasCache.find((c) => String(c.id) === selectCarga.value);
    if (!carga) return;
    asegurarOpcionLugar(inputOrigen, carga.origen);
    asegurarOpcionLugar(inputDestino, carga.destino);
    inputOrigen.value = carga.origen;
    inputDestino.value = carga.destino;
    if (carga.clienteId) {
      inputCliente.value = carga.clienteId;
      inputClienteBuscar.value = carga.clienteNombre || "";
      clienteAutocomplete.ocultar();
    }
    rutaCalculada = null;
    setRutaStatus("Origen/destino actualizados desde la carga. Calcula la ruta nuevamente.", null);
  });

  [inputOrigen, inputDestino].forEach((input) => {
    input.addEventListener("input", () => {
      if (rutaCalculada) {
        rutaCalculada = null;
        setRutaStatus("Origen/destino modificados. Calcula la ruta nuevamente.", null);
      }
    });
  });

  btnCalcularRuta.addEventListener("click", async () => {
    const origenTexto = inputOrigen.value.trim();
    const destinoTexto = inputDestino.value.trim();

    if (!origenTexto || !destinoTexto) {
      setRutaStatus("Ingresa origen y destino antes de calcular.", "error");
      return;
    }

    btnCalcularRuta.disabled = true;
    setRutaStatus("Calculando ruta con el mapa gratuito (OpenStreetMap)...", "loading");

    const origenCoords = await trailersysGeocode(trailersysLugarParaGeocodificar(origenTexto));
    if (!origenCoords) {
      setRutaStatus(`No se encontró "${origenTexto}". Intenta ser más específico (ej. "Quito, Ecuador").`, "error");
      btnCalcularRuta.disabled = false;
      return;
    }

    const destinoCoords = await trailersysGeocode(trailersysLugarParaGeocodificar(destinoTexto));
    if (!destinoCoords) {
      setRutaStatus(`No se encontró "${destinoTexto}". Intenta ser más específico (ej. "Guayaquil, Ecuador").`, "error");
      btnCalcularRuta.disabled = false;
      return;
    }

    const ruta = await trailersysGetRoute(origenCoords, destinoCoords);
    btnCalcularRuta.disabled = false;

    if (!ruta) {
      setRutaStatus("No se pudo calcular la ruta por carretera entre esos puntos.", "error");
      return;
    }

    rutaCalculada = {
      origenCoords: { lat: origenCoords.lat, lng: origenCoords.lng },
      destinoCoords: { lat: destinoCoords.lat, lng: destinoCoords.lng },
      distanciaKm: ruta.distanceKm,
      duracionMin: ruta.durationMin,
      path: ruta.path,
    };
    setRutaStatus(`${ruta.distanceKm.toFixed(1)} km · ${trailersysFormatDuration(ruta.durationMin)} estimado.`, "success");
  });

  // --- Validacion y guardado ---
  function validate(data) {
    clearFieldErrors();
    let valid = true;

    function fail(fieldId, message) {
      setFieldError(fieldId, message);
      valid = false;
    }

    if (!data.vehiculoId) fail("fieldViajeVehiculo", "Selecciona un vehículo.");
    if (!data.conductorId) fail("fieldViajeConductor", "Selecciona un conductor.");
    if (!data.clienteId) fail("fieldViajeCliente", "Selecciona un cliente.");
    if (!data.origen) fail("fieldViajeOrigen", "El origen es obligatorio.");
    if (!data.destino) fail("fieldViajeDestino", "El destino es obligatorio.");
    else if (data.origen && data.origen.toLowerCase() === data.destino.toLowerCase()) {
      fail("fieldViajeDestino", "El destino debe ser distinto del origen.");
    }
    if (data.valorServicio != null && !(data.valorServicio > 0)) {
      fail("fieldViajeValor", "El valor del servicio debe ser mayor a 0.");
    } else if (data.valorServicio != null && Math.round(data.valorServicio * 100) / 100 !== data.valorServicio) {
      fail("fieldViajeValor", "Usa como máximo 2 decimales.");
    } else if (!inputId.value && exigirValor && data.valorServicio == null
        && (data.estado === "Programado" || data.estado === "En Curso")) {
      fail("fieldViajeValor", "Ingresa el valor del servicio: con él se genera la proforma.");
    }
    if (!data.fechaSalida) {
      fail("fieldViajeFechaSalida", "La fecha de salida es obligatoria.");
    } else if (!inputId.value && new Date(data.fechaSalida) < new Date()) {
      fail("fieldViajeFechaSalida", "La fecha de salida no puede estar en el pasado.");
    }

    return valid;
  }

  const submitBtn = form.querySelector('button[type="submit"]');

  form.addEventListener("submit", async (event) => {
    event.preventDefault();

    const data = {
      vehiculoId: inputVehiculo.value ? Number(inputVehiculo.value) : null,
      conductorId: inputConductor.value ? Number(inputConductor.value) : null,
      clienteId: inputCliente.value ? Number(inputCliente.value) : null,
      cargaId: selectCarga.value ? Number(selectCarga.value) : null,
      origen: inputOrigen.value.trim(),
      destino: inputDestino.value.trim(),
      fechaSalida: inputFechaSalida.value,
      estado: ESTADOS.includes(selectEstado.value) ? selectEstado.value : ESTADOS[0],
      observaciones: inputObservaciones.value.trim(),
      ruta: toApiRuta(rutaCalculada),
      valorServicio: inputValor.disabled || inputValor.value === "" ? null : Number(inputValor.value),
    };

    if (!validate(data)) return;

    const id = inputId.value || null;
    submitBtn.disabled = true;
    const enviar = () => (id
      ? trailersysApiRequest("PUT", `/viajes/${id}`, data)
      : trailersysApiRequest("POST", "/viajes", data));
    try {
      let guardado;
      try {
        guardado = await enviar();
      } catch (error) {
        // Documentos vencidos (camion o conductor): el administrador puede
        // autorizar el viaje escribiendo el motivo, que queda guardado.
        const esAdmin = trailersysGetSession()?.role === "administrador";
        if (!esAdmin || !/documentos vencidos/i.test(error.message || "")) throw error;
        const motivo = await trailersysPrompt({
          title: "Autorizar viaje con documentos vencidos",
          text: String(error.message).replace(/\s*Renuévalos o autoriza.*$/, ""),
          label: "Motivo de la autorización (queda registrado en el viaje)",
          placeholder: "Ej. El SOAT ya está pagado y el documento llega mañana",
          required: true, acceptLabel: "Autorizar y guardar", variant: "danger",
        });
        if (motivo == null) return;
        if (motivo.trim().length < 10) throw new Error("Explica el motivo de la autorización (mínimo 10 caracteres).");
        data.motivoDocumentosVencidos = motivo.trim();
        guardado = await enviar();
      }
      closeForm();
      trailersysToast(id ? "Viaje actualizado." : "Viaje registrado.");
      await render();
      renderIndicadores();
      if (!id && guardado) {
        guardado.ruta = fromApiRuta(guardado.ruta);
        await showViajeGuide(guardado);
      }
    } catch (error) {
      trailersysToast(error.message || "No se pudo guardar el viaje.", { type: "error" });
    } finally {
      submitBtn.disabled = false;
    }
  });

  // --- Acciones sobre las tarjetas (editar / eliminar / mapa) ---
  grid.addEventListener("click", (event) => {
    const button = event.target.closest("button[data-action], .anticipo-insignia[data-action]");
    if (!button) {
      const card = event.target.closest(".vj-card");
      const elegido = card && viajesCache.find((v) => String(v.id) === card.dataset.id);
      if (elegido) seleccionarViaje(elegido);
      return;
    }
    const { action, id } = button.dataset;
    const viaje = viajesCache.find((v) => String(v.id) === id);
    if (!viaje) return;

    if (action === "guia") {
      showViajeGuide(viaje).catch((error) => trailersysToast(error.message || "No se pudo generar la guía.", { type: "error" }));
    } else if (action === "historial") {
      openHistorial(viaje).catch((error) => { historialContent.innerHTML = `<div class="dashboard-empty">${escapeHtml(error.message)}</div>`; });
    } else if (action === "anticipo") {
      trailersysAnticipos.abrirPorViaje(viaje.id);
    } else if (action === "editar") {
      openForm(viaje);
    } else if (action === "mapa") {
      openMapModal(viaje);
    } else if (action === "eliminar") {
      trailersysConfirm({
        title: "Eliminar viaje",
        text: `¿Seguro que deseas eliminar el viaje de ${viaje.origen} a ${viaje.destino}? Esta acción no se puede deshacer.`,
        acceptLabel: "Eliminar",
        onAccept: async () => {
          try {
            await trailersysApiRequest("DELETE", `/viajes/${id}`);
            await render();
            renderIndicadores();
            trailersysToast("Viaje eliminado.");
          } catch (error) {
            trailersysToast(error.message || "No se pudo eliminar el viaje.", { type: "error" });
          }
        },
      });
    }
  });

  // --- Busqueda y filtros ---
  let buscarTimer;
  inputBuscar.addEventListener("input", () => {
    clearTimeout(buscarTimer);
    buscarTimer = setTimeout(() => { currentPage = 0; render(); }, 300);
  });
  filtroEstado.addEventListener("change", () => aplicarFiltroEstado(filtroEstado.value));
  grid.addEventListener("keydown", (event) => {
    if (event.key !== "Enter" || !event.target.classList.contains("vj-card")) return;
    const elegido = viajesCache.find((v) => String(v.id) === event.target.dataset.id);
    if (elegido) seleccionarViaje(elegido);
  });

  // --- Visor de mapa ---
  function renderMapaResumen(viaje) {
    const distanciaLabel = viaje.estado === "Finalizado" ? "Distancia recorrida" : "Distancia por recorrer";
    const distanciaText = viaje.ruta ? `${viaje.ruta.distanciaKm.toFixed(1)} km` : "—";
    const duracionText = viaje.ruta ? trailersysFormatDuration(viaje.ruta.duracionMin) : "—";
    const salidaText = viaje.fechaSalida ? trailersysFormatDateTime(viaje.fechaSalida) : "—";
    const etaDate = eta(viaje);
    const etaText = etaDate ? trailersysFormatDateTime(etaDate) : "—";

    mapaResumen.innerHTML = `
      <div class="route-stat"><div class="route-stat-label">${distanciaLabel}</div><div class="route-stat-value">${distanciaText}</div></div>
      <div class="route-stat"><div class="route-stat-label">Duración estimada</div><div class="route-stat-value">${duracionText}</div></div>
      <div class="route-stat"><div class="route-stat-label">Salida</div><div class="route-stat-value">${salidaText}</div></div>
      <div class="route-stat"><div class="route-stat-label">Llegada estimada (ETA)</div><div class="route-stat-value">${etaText}</div></div>
    `;
  }

  function destroyLeafletMap() {
    if (leafletMapInstance) {
      leafletMapInstance.remove();
      leafletMapInstance = null;
    }
  }

  function drawLeafletRoute(viaje) {
    destroyLeafletMap();
    mapaContainer.innerHTML = "";

    if (typeof L === "undefined") {
      mapaContainer.innerHTML = '<div class="route-map-placeholder"><i class="bi bi-wifi-off"></i><p>No se pudo cargar el mapa. Verifica la conexión a internet y recarga la página.</p></div>';
      return;
    }

    leafletMapInstance = L.map(mapaContainer, { scrollWheelZoom: true });
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; colaboradores de OpenStreetMap",
      maxZoom: 18,
    }).addTo(leafletMapInstance);

    const origenLatLng = [viaje.ruta.origenCoords.lat, viaje.ruta.origenCoords.lng];
    const destinoLatLng = [viaje.ruta.destinoCoords.lat, viaje.ruta.destinoCoords.lng];

    L.marker(origenLatLng).addTo(leafletMapInstance).bindPopup(`Origen: ${escapeHtml(viaje.origen)}`);
    L.marker(destinoLatLng).addTo(leafletMapInstance).bindPopup(`Destino: ${escapeHtml(viaje.destino)}`);

    if (viaje.ruta.path && viaje.ruta.path.length) {
      const polyline = L.polyline(viaje.ruta.path, { color: "#f2874b", weight: 4 }).addTo(leafletMapInstance);
      leafletMapInstance.fitBounds(polyline.getBounds(), { padding: [24, 24] });
    } else {
      leafletMapInstance.fitBounds(L.latLngBounds([origenLatLng, destinoLatLng]), { padding: [24, 24] });
    }

    setTimeout(() => {
      if (leafletMapInstance) leafletMapInstance.invalidateSize();
    }, 200);
  }

  function showMapaPlaceholder(mensaje, mostrarBoton) {
    mapaContainer.innerHTML = `
      <div class="route-map-placeholder">
        <i class="bi bi-map"></i>
        <p>${escapeHtml(mensaje)}</p>
        ${mostrarBoton ? `<button type="button" class="btn btn-primary" id="viajeMapaCalcularInline">Calcular ruta ahora</button>` : ""}
      </div>`;

    if (mostrarBoton) {
      document.getElementById("viajeMapaCalcularInline").addEventListener("click", async () => {
        const viaje = viajesCache.find((v) => String(v.id) === String(mapaViajeActualId));
        if (!viaje) return;
        await calcularYGuardarRuta(viaje);
      });
    }
  }

  async function persistirRuta(viaje) {
    await trailersysApiRequest("PUT", `/viajes/${viaje.id}`, {
      vehiculoId: viaje.vehiculoId,
      conductorId: viaje.conductorId,
      clienteId: viaje.clienteId,
      cargaId: viaje.cargaId || null,
      origen: viaje.origen,
      destino: viaje.destino,
      fechaSalida: viaje.fechaSalida,
      estado: viaje.estado,
      observaciones: viaje.observaciones,
      ruta: toApiRuta(viaje.ruta),
    });
  }

  async function calcularYGuardarRuta(viaje) {
    showMapaPlaceholder("Calculando ruta con el mapa gratuito (OpenStreetMap)...", false);

    const origenCoords = await trailersysGeocode(viaje.origen);
    const destinoCoords = origenCoords ? await trailersysGeocode(viaje.destino) : null;
    const ruta = destinoCoords ? await trailersysGetRoute(origenCoords, destinoCoords) : null;

    if (!origenCoords || !destinoCoords || !ruta) {
      showMapaPlaceholder("No se pudo calcular la ruta automáticamente para este origen/destino.", false);
      return;
    }

    viaje.ruta = {
      origenCoords: { lat: origenCoords.lat, lng: origenCoords.lng },
      destinoCoords: { lat: destinoCoords.lat, lng: destinoCoords.lng },
      distanciaKm: ruta.distanceKm,
      duracionMin: ruta.durationMin,
      path: ruta.path,
    };

    try {
      await persistirRuta(viaje);
    } catch (error) {
      showMapaPlaceholder(error.message || "No se pudo guardar la ruta calculada.", false);
      return;
    }

    renderMapaResumen(viaje);
    drawLeafletRoute(viaje);
    await render();
  }

  async function ensureMapaRendered(viaje) {
    if (!viaje.ruta) {
      showMapaPlaceholder("Esta ruta todavía no se ha calculado.", true);
      return;
    }

    if (!viaje.ruta.path) {
      const ruta = await trailersysGetRoute(viaje.ruta.origenCoords, viaje.ruta.destinoCoords);
      if (ruta) {
        viaje.ruta.path = ruta.path;
        try {
          await persistirRuta(viaje);
        } catch {
          // La ruta se sigue mostrando en el mapa aunque no se haya podido persistir.
        }
      }
    }

    drawLeafletRoute(viaje);
  }

  function openMapModal(viaje) {
    mapaViajeActualId = viaje.id;
    mapaTitle.textContent = `${viaje.origen} → ${viaje.destino}`;
    renderMapaResumen(viaje);
    trailersysRenderViajeSecciones(mapaMeta, viaje);
    trailersysOpenModal(mapaModalOverlay);
    ensureMapaRendered(viaje);
  }

  function closeMapModal() {
    trailersysCloseModal(mapaModalOverlay);
    destroyLeafletMap();
    mapaViajeActualId = null;
  }

  btnMapaClose.addEventListener("click", closeMapModal);
  btnMapaCerrarBtn.addEventListener("click", closeMapModal);
  mapaModalOverlay.addEventListener("click", (event) => {
    if (event.target === mapaModalOverlay) closeMapModal();
  });

  btnMapaRecalcular.addEventListener("click", async () => {
    const viaje = viajesCache.find((v) => String(v.id) === String(mapaViajeActualId));
    if (!viaje) return;
    await calcularYGuardarRuta(viaje);
  });

  btnMapaVerGuia.addEventListener("click", () => {
    const viaje = viajesCache.find((v) => String(v.id) === String(mapaViajeActualId));
    if (viaje) showViajeGuide(viaje).catch((error) => trailersysToast(error.message || "No se pudo generar la guía.", { type: "error" }));
  });

  // Dashboard -> "Pendientes de hoy" -> "Crear viaje": abre el formulario
  // con la carga ya elegida (origen, destino y cliente salen de ella); solo
  // falta escoger camion, conductor y fecha.
  window.addEventListener("trailersys:nuevo-viaje-desde-carga", async (e) => {
    const carga = e.detail?.carga;
    if (!carga || !trailersysCanManage(session, "viajes")) return;
    await openForm(null);
    if (!cargasCache.some((c) => String(c.id) === String(carga.id))) {
      const completa = await trailersysApiRequest("GET", `/cargas/${carga.id}`).catch(() => null);
      if (!completa) return;
      cargasCache.push(completa);
      const option = document.createElement("option");
      option.value = completa.id;
      option.textContent = `${completa.descripcion} (${completa.origen} → ${completa.destino})`;
      selectCarga.appendChild(option);
    }
    selectCarga.value = String(carga.id);
    selectCarga.dispatchEvent(new Event("change"));
    inputVehiculoBuscar.focus();
  });

  btnValorSugerido.addEventListener("click", async () => {
    if (!rutaCalculada) {
      setFieldError("fieldViajeValor", "Primero calcula la ruta: el valor sugerido usa los km.");
      return;
    }
    setFieldError("fieldViajeValor", "");
    let pesoKg = null;
    if (selectCarga.value) {
      const carga = cargasCache.find((c) => String(c.id) === selectCarga.value)
        || await trailersysApiRequest("GET", `/cargas/${selectCarga.value}`).catch(() => null);
      pesoKg = carga?.peso ?? null;
    }
    try {
      const params = new URLSearchParams({ km: rutaCalculada.distanciaKm.toFixed(1) });
      if (pesoKg != null) params.set("pesoKg", pesoKg);
      const s = await trailersysApiRequest("GET", `/proformas/sugerido?${params}`);
      inputValor.value = Number(s.valor).toFixed(2);
      valorHint.textContent = `Sugerido: ${s.detalle}. Puedes ajustarlo.`;
    } catch (error) {
      trailersysToast(error.message || "No se pudo calcular el valor sugerido.", { type: "error" });
    }
  });

  document.addEventListener("trailersys:anticipos-cambio", () => {
    if (document.getElementById("viajeGrid")?.offsetParent !== null) render();
  });

  session = trailersysGetSession();
  if (trailersysCanManage(session, "viajes") && veAnticipos()) {
    trailersysApiRequest("GET", "/proformas/configuracion")
      .then((c) => { exigirValor = c.exigirValor !== false; valorObligatorio.hidden = !exigirValor; })
      .catch(() => {});
  }
  render();
  renderIndicadores();
  window.addEventListener("trailersys:module-activated", (e) => {
    if (e.detail?.module !== "viajes") return;
    renderIndicadores();
    if (mapaLateral) setTimeout(reajustarLateral, 60);
  });
})();
