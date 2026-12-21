(function () {
  // Sin esta guarda, render() de mas abajo pedia /paginas/vehiculos igual
  // para cualquier sesion (Conductor, Cliente) apenas cargaba la pagina -
  // 403 silencioso (el backend ya lo rechaza) pero una peticion de red y un
  // error en consola de mas en cada login que no tuviera este modulo, para
  // una seccion que ademas queda oculta por navigation.js igual. Mismo
  // patron ya usado en js/dashboard.js, js/mis-viajes.js, etc.
  if (!["administrador", "coordinador", "mantenimiento", "supervisor"].includes(trailersysGetSession()?.role)) return;
  const ESTADOS = ["Disponible", "En Ruta", "Mantenimiento", "Fuera de Servicio"];
  const ESTADO_BADGE = {
    Disponible: "badge-success",
    "En Ruta": "badge-info",
    Mantenimiento: "badge-warning",
    "Fuera de Servicio": "badge-danger",
  };
  const MAX_PHOTO_BYTES = 3 * 1024 * 1024;
  const MODELOS_POR_MARCA = {
    Freightliner: ["Cascadia 126", "Cascadia 116", "M2 106"],
    Kenworth: ["T680 Next Gen", "W900L", "T880"],
    Peterbilt: ["Model 579", "Model 389X", "Model 567"],
    "Volvo Trucks": ["VNL 860", "VNR 660", "VHD 300"],
    Mack: ["Anthem 70-inch", "Pinnacle 64T", "Granite 64FR"],
    International: ["LT625", "RH613", "MV607"],
    Scania: ["R 500", "S 650", "G 410"],
    "Mercedes-Benz": ["Actros 2645", "Arocs 3345", "Atego 1726"],
    MAN: ["TGX 26.510", "TGS 33.480", "TGM 18.290"],
    DAF: ["XF 480", "XG 530", "CF 450"],
    Iveco: ["S-Way AS440S", "Stralis 480", "Eurocargo ML180"],
    "Renault Trucks": ["T High 520", "T 480", "C 440"],
    "Western Star": ["49X 600", "57X 600", "47X 500"],
    Isuzu: ["FVR 34K", "NPR 75L", "Giga CYZ"],
    Hino: ["Dutro 616", "500 FC", "700 SS"],
    Fuso: ["Canter 815", "Fighter 1627", "Super Great 6R20"],
    "UD Trucks": ["Quon GW", "Croner PKE", "Quester GWE"],
    Sinotruk: ["HOWO T7H 540", "HOWO TX 440", "HOWO A7 420"],
    Shacman: ["X6000 550", "X3000 430", "F3000 385"],
    JAC: ["Gallop K7 540", "Gallop K5 420", "N90"],
  };

  // Cache del ultimo listado cargado desde la API, para que los botones de
  // editar/eliminar de cada tarjeta no dependan de una segunda peticion.
  let vehiculosCache = [];
  let currentPage = 0;
  let pageMeta = null;

  // --- Referencias del DOM ---
  const btnNuevo = document.getElementById("btnNuevoVehiculo");
  const grid = document.getElementById("vehiculoGrid");
  const emptyState = document.getElementById("vehiculoEmptyState");
  const emptyTitle = document.getElementById("vehiculoEmptyTitle");
  const emptyText = document.getElementById("vehiculoEmptyText");
  const resultsCount = document.getElementById("vehiculoResultsCount");

  const inputBuscar = document.getElementById("vehiculoBuscar");
  const filtroEstado = document.getElementById("vehiculoFiltroEstado");
  const filtroTipo = document.getElementById("vehiculoFiltroTipo");
  const filtroMarca = document.getElementById("vehiculoFiltroMarca");

  const modalOverlay = document.getElementById("vehiculoModalOverlay");
  const modalTitle = document.getElementById("vehiculoModalTitle");
  const form = document.getElementById("vehiculoForm");
  const btnCerrarModal = document.getElementById("vehiculoModalClose");
  const btnCancelar = document.getElementById("vehiculoCancelar");

  const inputId = document.getElementById("vehiculoId");
  const inputPlaca = document.getElementById("vehiculoPlaca");
  const inputMarca = document.getElementById("vehiculoMarca");
  const inputModelo = document.getElementById("vehiculoModelo");
  const inputTipo = document.getElementById("vehiculoTipo");
  const inputAnio = document.getElementById("vehiculoAnio");
  const inputColor = document.getElementById("vehiculoColor");
  const inputColorPersonalizado = document.getElementById("vehiculoColorPersonalizado");
  const selectEstado = document.getElementById("vehiculoEstado");
  const inputKilometraje = document.getElementById("vehiculoKilometraje");
  const inputCapacidad = document.getElementById("vehiculoCapacidad");
  const selectCapacidadUnidad = document.getElementById("vehiculoCapacidadUnidad");
  const inputObservaciones = document.getElementById("vehiculoObservaciones");

  const inputFoto = document.getElementById("vehiculoFoto");
  const fotoPreview = document.getElementById("vehiculoFotoPreview");
  const btnQuitarFoto = document.getElementById("vehiculoFotoQuitar");

  let fotoActual = "";
  let session = null;
  let capacidadUnidadAnterior = "kg";

  function kgToLb(kg) {
    return Number(kg) * 2.2046226218;
  }

  function valorEnKg(valor, unidad) {
    return unidad === "lb" ? Number(valor) / 2.2046226218 : Number(valor);
  }

  function formatPesoDoble(kg) {
    const kilos = Number(kg) || 0;
    return `${kilos.toLocaleString("es-EC")} kg / ${kgToLb(kilos).toLocaleString("es-EC", { maximumFractionDigits: 2 })} lb`;
  }

  function escapeHtml(value) {
    return String(value ?? "").replace(/[&<>"']/g, (char) => ({
      "&": "&amp;",
      "<": "&lt;",
      ">": "&gt;",
      '"': "&quot;",
      "'": "&#39;",
    }[char]));
  }

  function setFieldError(fieldWrapId, message) {
    const wrap = document.getElementById(fieldWrapId);
    wrap.classList.toggle("has-error", Boolean(message));
    wrap.querySelector(".field-error").textContent = message || "";
  }

  function actualizarModelos(modeloSeleccionado = "") {
    const modelos = MODELOS_POR_MARCA[inputMarca.value] || [];
    inputModelo.innerHTML = `<option value="">${modelos.length ? "Selecciona un modelo" : "Primero selecciona una marca"}</option>`;
    modelos.forEach((modelo) => {
      const option = document.createElement("option");
      option.value = modelo;
      option.textContent = modelo;
      inputModelo.appendChild(option);
    });
    inputModelo.disabled = modelos.length === 0;
    if (modelos.includes(modeloSeleccionado)) inputModelo.value = modeloSeleccionado;
  }

  function clearFieldErrors() {
    ["fieldVehiculoPlaca", "fieldVehiculoMarca", "fieldVehiculoModelo", "fieldVehiculoTipo",
      "fieldVehiculoAnio", "fieldVehiculoColor", "fieldVehiculoKilometraje", "fieldVehiculoCapacidad"]
      .forEach((id) => setFieldError(id, ""));
  }

  function setFotoPreview(dataUrl) {
    fotoActual = dataUrl || "";
    if (fotoActual) {
      fotoPreview.innerHTML = `<img src="${escapeHtml(fotoActual)}" alt="Vista previa del vehículo" />`;
      btnQuitarFoto.hidden = false;
    } else {
      fotoPreview.innerHTML = `<i class="bi bi-truck"></i>`;
      btnQuitarFoto.hidden = true;
    }
  }

  // --- Filtros dinamicos segun los datos existentes ---
  function refreshFilterOptions(vehiculos) {
    function fillSelect(select, values) {
      const current = select.value;
      const firstOption = select.querySelector("option");
      select.innerHTML = "";
      select.appendChild(firstOption);
      values.forEach((value) => {
        const option = document.createElement("option");
        option.value = value;
        option.textContent = value;
        select.appendChild(option);
      });
      if (values.includes(current)) select.value = current;
    }

    const tipos = [...new Set(vehiculos.map((v) => v.tipo).filter(Boolean))].sort();
    const marcas = [...new Set(vehiculos.map((v) => v.marca).filter(Boolean))].sort();
    fillSelect(filtroTipo, tipos);
    fillSelect(filtroMarca, marcas);
  }

  // --- Ficha de cada camion ---
  // Una sola ".badge" por ficha (el estado): las pruebas E2E la leen con
  // .locator('.badge').toHaveText(...).
  const ESTADO_CLASE = { Disponible: "disponible", "En Ruta": "en-ruta", Mantenimiento: "mantenimiento", "Fuera de Servicio": "fuera" };
  let mantenimientoPorVehiculo = new Map();

  function fechaCorta(iso) {
    if (!iso) return "—";
    const [a, m, d] = iso.split("-").map(Number);
    return new Date(a, m - 1, d).toLocaleDateString("es-EC", { day: "numeric", month: "short", year: "numeric" }).replace(".", "");
  }

  function diasHasta(iso) {
    const [a, m, d] = iso.split("-").map(Number);
    const hoy = new Date(); hoy.setHours(0, 0, 0, 0);
    return Math.round((new Date(a, m - 1, d) - hoy) / 86400000);
  }

  function bloqueServicio(vehiculo) {
    const info = mantenimientoPorVehiculo.get(vehiculo.id);
    if (info === undefined) return `<div class="vh-service is-loading"><i class="bi bi-tools"></i><div><span>Próximo servicio</span><strong>Cargando…</strong></div></div>`;
    if (!info || !info.proximoServicio) {
      return `<div class="vh-service is-none"><i class="bi bi-tools"></i><div><span>Próximo servicio</span><strong>Sin programar</strong>${info && info.ultimoMantenimiento ? `<small>Último: ${fechaCorta(info.ultimoMantenimiento)}</small>` : "<small>Sin mantenimientos registrados</small>"}</div></div>`;
    }
    const dias = diasHasta(info.proximoServicio);
    const clase = dias < 0 ? "is-late" : dias <= 30 ? "is-soon" : "is-ok";
    const texto = dias < 0 ? `Vencido hace ${Math.abs(dias).toLocaleString("es-EC")} ${Math.abs(dias) === 1 ? "día" : "días"}`
      : dias === 0 ? "Es hoy" : `En ${dias.toLocaleString("es-EC")} ${dias === 1 ? "día" : "días"}`;
    const ultimo = info.ultimoMantenimiento
      ? `Último: ${fechaCorta(info.ultimoMantenimiento)}${info.ultimoTipo ? ` (${info.ultimoTipo === "PREVENTIVO" ? "preventivo" : "correctivo"})` : ""}`
      : "";
    return `<div class="vh-service ${clase}"><i class="bi ${dias < 0 ? "bi-exclamation-octagon" : "bi-tools"}"></i><div><span>Próximo servicio · ${fechaCorta(info.proximoServicio)}</span><strong>${texto}</strong>${ultimo ? `<small>${ultimo}</small>` : ""}</div></div>`;
  }

  function renderCard(vehiculo, canManage, i) {
    const badgeClass = ESTADO_BADGE[vehiculo.estado] || "badge-neutral";
    const photoContent = vehiculo.foto
      ? `<img src="${escapeHtml(vehiculo.foto)}" alt="Foto de ${escapeHtml(vehiculo.placa)}" />`
      : `<i class="bi bi-truck"></i>`;
    const km = Number(vehiculo.kilometraje) || 0;
    // Barra de kilometraje relativa a 500.000 km (vida util tipica de un camion).
    const kmPct = Math.min(100, (km / 500000) * 100);

    const actions = `<div class="vehicle-actions">
          <button type="button" class="icon-btn" data-ficha="vehiculo" data-id="${vehiculo.id}" title="Ver ficha completa"><i class="bi bi-card-list"></i></button>
          <button type="button" class="icon-btn" data-action="guia" data-id="${vehiculo.id}" title="Ver e imprimir guía del vehículo"><i class="bi bi-file-earmark-text"></i></button>
          ${canManage ? `
          <button type="button" class="icon-btn" data-action="editar" data-id="${vehiculo.id}" title="Editar">
            <i class="bi bi-pencil"></i>
          </button>
          <button type="button" class="icon-btn danger" data-action="eliminar" data-id="${vehiculo.id}" title="Eliminar">
            <i class="bi bi-trash3"></i>
          </button>` : ""}
        </div>`;

    return `
      <article class="card vehicle-card vh-card estado-${ESTADO_CLASE[vehiculo.estado] || "otro"}" data-id="${vehiculo.id}" style="--i:${i || 0}">
        <div class="vehicle-photo">${photoContent}<span class="vh-year">${escapeHtml(vehiculo.anio)}</span></div>
        <div class="vehicle-body">
          <div class="vehicle-plate-row">
            <span class="vehicle-plate">${escapeHtml(vehiculo.placa)}</span>
            <span class="badge ${badgeClass}">${escapeHtml(vehiculo.estado)}</span>
          </div>
          <span class="vehicle-model">${escapeHtml(vehiculo.marca)} ${escapeHtml(vehiculo.modelo)}</span>
          <div class="vh-km">
            <div><i class="bi bi-speedometer2"></i><strong>${km.toLocaleString("es-EC")} km</strong><span>recorridos</span></div>
            <div class="mod-progress"><span style="width:${kmPct.toFixed(1)}%"></span></div>
          </div>
          <div class="vh-service-slot" data-servicio="${vehiculo.id}">${bloqueServicio(vehiculo)}</div>
          <div class="vehicle-meta">
            <span><i class="bi bi-truck-front"></i>${escapeHtml(vehiculo.tipo)}</span>
            <span><i class="bi bi-palette"></i>${escapeHtml(vehiculo.color)}</span>
            <span><i class="bi bi-box-seam"></i>${formatPesoDoble(vehiculo.capacidad)}</span>
          </div>
          ${vehiculo.observaciones ? `<p class="vehicle-observations">${escapeHtml(vehiculo.observaciones)}</p>` : ""}
          ${actions}
        </div>
      </article>`;
  }

  // Ultimo y proximo mantenimiento de los vehiculos visibles (una sola
  // peticion por pagina); al llegar se completa cada ficha.
  async function cargarServicios(vehiculos) {
    const pendientes = vehiculos.filter((v) => !mantenimientoPorVehiculo.has(v.id));
    if (pendientes.length) {
      try {
        const datos = await trailersysApiRequest("GET", `/vehiculos/mantenimiento?ids=${pendientes.map((v) => v.id).join(",")}`);
        pendientes.forEach((v) => mantenimientoPorVehiculo.set(v.id, null));
        datos.forEach((d) => mantenimientoPorVehiculo.set(d.vehiculoId, d));
      } catch {
        pendientes.forEach((v) => mantenimientoPorVehiculo.set(v.id, null));
      }
    }
    vehiculos.forEach((v) => {
      const slot = grid.querySelector(`[data-servicio="${v.id}"]`);
      if (slot) slot.innerHTML = bloqueServicio(v);
    });
  }

  // --- Indicadores (GET /vehiculos/resumen) ---
  const statsEl = document.getElementById("vehiculoStats");
  const chipsEl = document.getElementById("vehiculoChips");
  const heroLive = document.getElementById("vehiculoHeroLive");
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
    const pct = (v) => { if (!d.total) return ""; const p = Math.round((v / d.total) * 100); return v > 0 && p === 0 ? "Menos del 1% de la flota" : `${p}% de la flota`; };
    const items = [
      { estado: "", icono: "bi-truck", tono: "teal", valor: d.total, etiqueta: "Toda la flota", extra: `${d.kilometrajePromedio.toLocaleString("es-EC")} km en promedio` },
      { estado: "Disponible", icono: "bi-check-circle", tono: "green", valor: d.disponibles, etiqueta: "Disponibles", extra: pct(d.disponibles) },
      { estado: "En Ruta", icono: "bi-signpost-split", tono: "blue", valor: d.enRuta, etiqueta: "En ruta", extra: pct(d.enRuta) },
      { estado: "Mantenimiento", icono: "bi-tools", tono: "amber", valor: d.mantenimiento, etiqueta: "En mantenimiento", extra: pct(d.mantenimiento) },
      { estado: "Fuera de Servicio", icono: "bi-x-octagon", tono: "red", valor: d.fueraServicio, etiqueta: "Fuera de servicio" },
      { estado: null, icono: "bi-exclamation-triangle", tono: d.serviciosVencidos ? "amber" : "gray", valor: d.serviciosVencidos, etiqueta: "Servicio vencido",
        extra: d.serviciosProximos ? `${d.serviciosProximos.toLocaleString("es-EC")} vencen en 30 días` : "Ninguno vence en 30 días", alerta: d.serviciosVencidos > 0 },
    ];
    statsEl.innerHTML = items.map((k, i) => {
      const tag = k.estado === null ? "div" : "button type=\"button\"";
      const cierre = k.estado === null ? "div" : "button";
      return `<${tag} class="mod-stat tone-${k.tono}${k.estado !== null && filtroEstado.value === k.estado ? " active" : ""}"${k.estado !== null ? ` data-estado="${k.estado}"` : ""} style="--i:${i}">
          <div class="mod-stat-icon"><i class="bi ${k.icono}"></i></div>
          <div class="mod-stat-body">
            <span class="mod-stat-value" data-valor="${k.valor}">${animar ? "0" : Number(k.valor).toLocaleString("es-EC")}</span>
            <span class="mod-stat-label">${k.etiqueta}</span>
            ${k.extra ? `<span class="mod-stat-extra${k.alerta ? " is-alert" : ""}">${escapeHtml(k.extra)}</span>` : ""}
          </div>
        </${cierre}>`;
    }).join("");
    if (animar) statsEl.querySelectorAll(".mod-stat-value").forEach((el) => contarHasta(el, Number(el.dataset.valor)));
    if (d.total) {
      heroLive.lastElementChild.textContent = `${Math.round((d.disponibles / d.total) * 100)}% de la flota disponible`;
      heroLive.hidden = false;
    }
  }

  async function renderIndicadores() {
    try {
      ultimoResumen = await trailersysApiRequest("GET", "/vehiculos/resumen");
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

  async function showVehiculoGuide(vehiculo) {
    // GET /conductores/por-vehiculo/{id} solo lo permite Administrador/
    // Coordinador; para Mantenimiento y Supervisor (que si pueden ver esta
    // guia) esa llamada devuelve 403, no un "no hay conductor". Antes ambos
    // casos caian en el mismo .catch(() => null) y mostraban el mismo
    // "Sin conductor asignado" - enganoso, porque un vehiculo SI podia tener
    // conductor asignado y solo no se le mostraba a ese rol. Aqui se
    // distingue: 204 (backend confirma que no hay conductor) vs 403
    // (backend lo oculta por rol).
    let conductor = null;
    let sinPermiso = false;
    try {
      conductor = await trailersysApiRequest("GET", `/conductores/por-vehiculo/${vehiculo.id}`);
    } catch (error) {
      if (error?.status === 403) sinPermiso = true;
    }
    const textoConductor = conductor?.nombres || (sinPermiso ? "No disponible para tu rol" : "Sin conductor asignado");
    trailersysShowGuide({ tipo: "Vehículo", codigo: "VEH", id: vehiculo.id, estado: vehiculo.estado, secciones: [
      { titulo: "Ficha técnica", icono: "bi-truck", campos: [["Placa", vehiculo.placa], ["Marca", vehiculo.marca], ["Modelo", vehiculo.modelo], ["Tipo", vehiculo.tipo], ["Año", vehiculo.anio], ["Color", vehiculo.color]] },
      { titulo: "Operación", icono: "bi-speedometer2", campos: [["Kilometraje", `${Number(vehiculo.kilometraje).toLocaleString("es-EC")} km`], ["Capacidad", formatPesoDoble(vehiculo.capacidad)], ["Estado", vehiculo.estado], ["Observaciones", vehiculo.observaciones || "Sin observaciones"]] },
      { titulo: "Conductor asignado", icono: "bi-person-badge", campos: [["Nombre", textoConductor], ["Identificación", conductor?.identificacion], ["Licencia", conductor?.licenciaNumero], ["Categoría", conductor?.licenciaCategoria], ["Vencimiento", conductor?.licenciaVencimiento]] }
    ] });
  }

  async function render() {
    const canManage = trailersysCanManage(session, "vehiculos");
    btnNuevo.hidden = !canManage;

    let vehiculos;
    try {
      pageMeta = await trailersysPagedRequest("vehiculos", currentPage, 24, {
        search: inputBuscar.value.trim(),
        estado: filtroEstado.value,
      });
      vehiculos = pageMeta.content;
    } catch (error) {
      grid.hidden = true;
      emptyState.hidden = false;
      resultsCount.textContent = "";
      trailersysRenderPager(resultsCount, null);
      emptyTitle.textContent = "No se pudo cargar la flota";
      emptyText.textContent = error.message || "Ocurrió un error al conectar con el servidor.";
      return;
    }
    vehiculosCache = vehiculos;
    refreshFilterOptions(vehiculos);

    const tipo = filtroTipo.value;
    const marca = filtroMarca.value;

    // El backend ya filtra por busqueda y estado; tipo/marca se afinan
    // localmente sobre la pagina ya filtrada (sus opciones se derivan de
    // los datos cargados, ver refreshFilterOptions).
    const filtrados = vehiculos.filter((v) => {
      const matchesTipo = !tipo || v.tipo === tipo;
      const matchesMarca = !marca || v.marca === marca;
      return matchesTipo && matchesMarca;
    });

    if (filtrados.length === 0) {
      grid.hidden = true;
      emptyState.hidden = false;
      resultsCount.textContent = "";
      trailersysRenderPager(resultsCount, null);
      if (vehiculos.length === 0) {
        emptyTitle.textContent = "Todavía no hay vehículos registrados";
        emptyText.textContent = canManage
          ? 'Usa "Nuevo vehículo" para registrar el primero de la flota.'
          : "Cuando se registren vehículos, aparecerán aquí.";
      } else {
        emptyTitle.textContent = "Sin resultados";
        emptyText.textContent = "Ningún vehículo coincide con la búsqueda o los filtros aplicados.";
      }
      return;
    }

    grid.hidden = false;
    emptyState.hidden = true;
    // vehiculos.length es solo el tamaño de la página actual (tipo/marca se
    // filtran localmente, ver comentario mas arriba) - comparar el conteo
    // filtrado contra eso, y no contra pageMeta.totalElements, hacia que el
    // texto dijera "24 de 24 vehículos" pareciendo el total de la flota
    // (contradiciendo el paginador justo debajo, que sí muestra el total
    // real). Se usa pageMeta.totalElements como en el resto de módulos, y
    // solo se aclara "en esta página" cuando tipo/marca redujo lo mostrado.
    const totalTexto = `${Number(pageMeta.totalElements).toLocaleString("es-EC")} vehículo${pageMeta.totalElements === 1 ? "" : "s"}`;
    resultsCount.textContent = filtrados.length === vehiculos.length
      ? totalTexto
      : `${filtrados.length} de ${vehiculos.length} en esta página · ${totalTexto} en total`;
    trailersysRenderPager(resultsCount, pageMeta, (page) => { currentPage = page; render(); });
    grid.innerHTML = filtrados.map((v, i) => renderCard(v, canManage, i)).join("");
    cargarServicios(filtrados);
  }

  // --- Modal de alta / edicion ---
  function openForm(vehiculo) {
    clearFieldErrors();
    form.reset();
    inputPlaca.dataset.original = "";
    actualizarModelos();
    selectEstado.value = "Disponible";
    selectCapacidadUnidad.value = "kg";
    capacidadUnidadAnterior = "kg";
    inputColorPersonalizado.hidden = true;

    if (vehiculo) {
      modalTitle.textContent = "Editar vehículo";
      inputId.value = vehiculo.id;
      inputPlaca.value = vehiculo.placa;
      inputPlaca.dataset.original = vehiculo.placa;
      inputMarca.value = vehiculo.marca;
      actualizarModelos(vehiculo.modelo);
      inputTipo.value = vehiculo.tipo;
      inputAnio.value = vehiculo.anio;
      const opcionColor = [...inputColor.options].some((opcion) => opcion.value === vehiculo.color);
      inputColor.value = opcionColor ? vehiculo.color : "__personalizado__";
      if (!opcionColor) {
        inputColorPersonalizado.value = /^#[0-9a-f]{6}$/i.test(vehiculo.color) ? vehiculo.color : "#ffffff";
        inputColorPersonalizado.hidden = false;
      }
      selectEstado.value = vehiculo.estado;
      inputKilometraje.value = vehiculo.kilometraje;
      inputCapacidad.value = vehiculo.capacidad;
      inputObservaciones.value = vehiculo.observaciones || "";
      setFotoPreview(vehiculo.foto);
    } else {
      modalTitle.textContent = "Nuevo vehículo";
      inputId.value = "";
      setFotoPreview("");
    }

    trailersysOpenModal(modalOverlay);
    inputPlaca.focus();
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

  inputFoto.addEventListener("change", () => {
    const file = inputFoto.files[0];
    if (!file) return;
    if (file.size > MAX_PHOTO_BYTES) {
      trailersysToast("La imagen es muy grande. El tamaño máximo permitido es 3 MB.", { type: "warning" });
      inputFoto.value = "";
      return;
    }
    const reader = new FileReader();
    reader.onload = () => setFotoPreview(reader.result);
    reader.readAsDataURL(file);
  });

  btnQuitarFoto.addEventListener("click", () => {
    inputFoto.value = "";
    setFotoPreview("");
  });

  inputMarca.addEventListener("change", () => actualizarModelos());

  inputColor.addEventListener("change", () => {
    inputColorPersonalizado.hidden = inputColor.value !== "__personalizado__";
  });

  selectCapacidadUnidad.addEventListener("change", () => {
    const valor = Number(inputCapacidad.value);
    if (!Number.isNaN(valor) && inputCapacidad.value !== "") {
      const kg = valorEnKg(valor, capacidadUnidadAnterior);
      inputCapacidad.value = (selectCapacidadUnidad.value === "lb" ? kgToLb(kg) : kg).toFixed(2).replace(/\.00$/, "");
    }
    capacidadUnidadAnterior = selectCapacidadUnidad.value;
  });

  // --- Validacion y guardado ---
  function validate(data) {
    clearFieldErrors();
    let valid = true;

    function fail(fieldId, message) {
      setFieldError(fieldId, message);
      valid = false;
    }

    if (!data.placa) {
      fail("fieldVehiculoPlaca", "La placa es obligatoria.");
    } else if (data.placa !== (inputPlaca.dataset.original || "").toUpperCase() && !/^[A-Z]{3}-\d{3,4}$/.test(data.placa)) {
      fail("fieldVehiculoPlaca", "Usa el formato ABC-1234 (3 letras, guion y 3 o 4 números).");
    }
    if (!data.marca) fail("fieldVehiculoMarca", "La marca es obligatoria.");
    if (!data.modelo) fail("fieldVehiculoModelo", "El modelo es obligatorio.");
    if (!data.tipo) fail("fieldVehiculoTipo", "El tipo es obligatorio.");
    if (!data.color) fail("fieldVehiculoColor", "El color es obligatorio.");

    const currentYear = new Date().getFullYear();
    if (!data.anio || Number.isNaN(data.anio) || data.anio < 1980 || data.anio > currentYear + 1) {
      fail("fieldVehiculoAnio", `Ingresa un año entre 1980 y ${currentYear + 1}.`);
    }

    if (data.kilometraje === "" || Number.isNaN(data.kilometraje) || data.kilometraje < 0) {
      fail("fieldVehiculoKilometraje", "Ingresa un kilometraje válido (0 o más).");
    } else if (data.kilometraje > 3000000) {
      fail("fieldVehiculoKilometraje", "El kilometraje no puede superar 3.000.000 km.");
    }

    if (data.capacidad === "" || Number.isNaN(data.capacidad) || data.capacidad <= 0) {
      fail("fieldVehiculoCapacidad", "Ingresa una capacidad mayor a 0.");
    } else if (data.capacidad > 100000) {
      fail("fieldVehiculoCapacidad", "La capacidad no puede superar 100.000 kg (220.462 lb).");
    }

    return valid;
  }

  const submitBtn = form.querySelector('button[type="submit"]');

  form.addEventListener("submit", async (event) => {
    event.preventDefault();

    const data = {
      placa: inputPlaca.value.trim().toUpperCase(),
      marca: inputMarca.value.trim(),
      modelo: inputModelo.value.trim(),
      tipo: inputTipo.value.trim(),
      anio: Number(inputAnio.value),
      color: inputColor.value === "__personalizado__" ? inputColorPersonalizado.value : inputColor.value,
      estado: ESTADOS.includes(selectEstado.value) ? selectEstado.value : ESTADOS[0],
      kilometraje: inputKilometraje.value === "" ? "" : Number(inputKilometraje.value),
      capacidad: inputCapacidad.value === "" ? "" : Math.round(valorEnKg(inputCapacidad.value, selectCapacidadUnidad.value)),
      observaciones: inputObservaciones.value.trim(),
      foto: fotoActual,
    };

    if (!validate(data)) return;

    const id = inputId.value || null;
    submitBtn.disabled = true;
    try {
      if (id) {
        await trailersysApiRequest("PUT", `/vehiculos/${id}`, data);
      } else {
        await trailersysApiRequest("POST", "/vehiculos", data);
      }
      closeForm();
      trailersysToast(id ? "Vehículo actualizado." : "Vehículo registrado.");
      mantenimientoPorVehiculo.delete(Number(id));
      await render();
      renderIndicadores();
    } catch (error) {
      if (/placa/i.test(error.message || "")) {
        setFieldError("fieldVehiculoPlaca", error.message);
      } else {
        trailersysToast(error.message || "No se pudo guardar el vehículo.", { type: "error" });
      }
    } finally {
      submitBtn.disabled = false;
    }
  });

  // --- Acciones sobre las tarjetas (editar / eliminar) ---
  grid.addEventListener("click", (event) => {
    const button = event.target.closest("button[data-action]");
    if (!button) return;
    const { action, id } = button.dataset;
    const vehiculo = vehiculosCache.find((v) => String(v.id) === id);
    if (!vehiculo) return;

    if (action === "guia") {
      showVehiculoGuide(vehiculo).catch((error) => trailersysToast(error.message || "No se pudo generar la guía.", { type: "error" }));
    } else if (action === "editar") {
      openForm(vehiculo);
    } else if (action === "eliminar") {
      trailersysConfirm({
        title: "Eliminar vehículo",
        text: `¿Seguro que deseas eliminar el vehículo con placa ${vehiculo.placa}? Esta acción no se puede deshacer.`,
        acceptLabel: "Eliminar",
        onAccept: async () => {
          try {
            await trailersysApiRequest("DELETE", `/vehiculos/${id}`);
            await render();
            renderIndicadores();
            trailersysToast("Vehículo eliminado.");
          } catch (error) {
            trailersysToast(error.message || "No se pudo eliminar el vehículo.", { type: "error" });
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
  filtroEstado.addEventListener("change", () => { currentPage = 0; render(); });
  [filtroTipo, filtroMarca].forEach((el) => {
    el.addEventListener("change", render);
  });

  session = trailersysGetSession();
  window.addEventListener("trailersys:data-changed", (event) => {
    if (event.detail?.resource === "mantenimientos") render();
  });
  window.addEventListener("trailersys:module-activated", (event) => {
    if (event.detail?.module === "vehiculos") { render(); renderIndicadores(); }
  });
  // Un mantenimiento nuevo cambia el proximo servicio: se vuelve a pedir.
  window.addEventListener("trailersys:data-changed", (event) => {
    if (event.detail?.resource === "mantenimientos") { mantenimientoPorVehiculo = new Map(); renderIndicadores(); }
  });
  render();
  renderIndicadores();
})();
