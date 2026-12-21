(function () {
  // Ver el mismo comentario en js/vehiculos.js. "clientes" es de
  // Administrador unicamente (ni Coordinador lo tiene, ver roles.js).
  if (trailersysGetSession()?.role !== "administrador") return;
  const ESTADO_BADGE = {
    Activo: "badge-success",
    Inactivo: "badge-neutral",
  };
  const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

  // Cache del ultimo listado cargado desde la API, para que los botones de
  // editar/eliminar de cada tarjeta no dependan de una segunda peticion.
  let clientesCache = [];
  let currentPage = 0;
  let pageMeta = null;

  // --- Referencias del DOM ---
  const btnNuevo = document.getElementById("btnNuevoCliente");
  const grid = document.getElementById("clienteGrid");
  const emptyState = document.getElementById("clienteEmptyState");
  const emptyTitle = document.getElementById("clienteEmptyTitle");
  const emptyText = document.getElementById("clienteEmptyText");
  const resultsCount = document.getElementById("clienteResultsCount");

  const inputBuscar = document.getElementById("clienteBuscar");
  const filtroEstado = document.getElementById("clienteFiltroEstado");

  const modalOverlay = document.getElementById("clienteModalOverlay");
  const modalTitle = document.getElementById("clienteModalTitle");
  const form = document.getElementById("clienteForm");
  const btnCerrarModal = document.getElementById("clienteModalClose");
  const btnCancelar = document.getElementById("clienteCancelar");

  const inputId = document.getElementById("clienteId");
  const inputNombre = document.getElementById("clienteNombre");
  const inputIdentificacion = document.getElementById("clienteIdentificacion");
  const selectEstado = document.getElementById("clienteEstado");
  const inputTelefono = document.getElementById("clienteTelefono");
  const inputCorreo = document.getElementById("clienteCorreo");
  const inputDireccion = document.getElementById("clienteDireccion");
  const inputServicios = document.getElementById("clienteServicios");
  const inputObservaciones = document.getElementById("clienteObservaciones");
  const inputAnticipo = document.getElementById("clientePorcentajeAnticipo");

  // Solo digitos: evita que se puedan escribir letras o simbolos en estos
  // dos campos (ver trailersysSoloDigitos en ui-helpers.js).
  trailersysSoloDigitos(inputIdentificacion, 13);
  trailersysSoloDigitos(inputTelefono, 10);

  let session = null;

  function escapeHtml(value) {
    return String(value ?? "").replace(/[&<>"']/g, (char) => ({
      "&": "&amp;",
      "<": "&lt;",
      ">": "&gt;",
      '"': "&quot;",
      "'": "&#39;",
    }[char]));
  }

  function initials(name) {
    return name
      .trim()
      .split(/\s+/)
      .slice(0, 2)
      .map((part) => part[0])
      .join("")
      .toUpperCase();
  }

  function setFieldError(fieldWrapId, message) {
    const wrap = document.getElementById(fieldWrapId);
    wrap.classList.toggle("has-error", Boolean(message));
    wrap.querySelector(".field-error").textContent = message || "";
  }

  function clearFieldErrors() {
    ["fieldClienteNombre", "fieldClienteIdentificacion", "fieldClienteTelefono",
      "fieldClienteCorreo", "fieldClienteDireccion"]
      .forEach((id) => setFieldError(id, ""));
  }

  function serviciosTags(servicios) {
    if (!servicios) return "";
    const tags = servicios.split(",").map((s) => s.trim()).filter(Boolean);
    if (tags.length === 0) return "";
    return `<div class="tag-list">${tags.map((tag) => `<span class="tag-pill">${escapeHtml(tag)}</span>`).join("")}</div>`;
  }

  // --- Ficha de cada cliente ---
  const UI = trailersysModUI;
  let actividadPorCliente = new Map();

  function bloqueActividad(cliente) {
    const a = actividadPorCliente.get(cliente.id);
    if (a === undefined) return `<div class="pp-activity is-loading">Cargando actividad…</div>`;
    const debe = (a?.porCobrar || 0) > 0;
    return `<div class="pp-activity">
        <div class="pp-kpis">
          <div><strong>${UI.numero(a?.viajesTotal || 0)}</strong><span>viajes</span></div>
          <div class="${a?.viajesActivos ? "is-live" : ""}"><strong>${UI.numero(a?.viajesActivos || 0)}</strong><span>activos ahora</span></div>
          <div><strong>${UI.numero(a?.viajesMes || 0)}</strong><span>este mes</span></div>
        </div>
        <div class="pp-money">
          <div><span>Facturado</span><strong>${UI.dinero(a?.facturado || 0)}</strong></div>
          <div class="${debe ? "is-debt" : "is-clear"}"><span>Por cobrar</span><strong>${debe ? UI.dinero(a.porCobrar) : "Al día"}</strong></div>
        </div>
        <small class="pp-last">${a?.ultimoViaje ? `Último viaje ${UI.hace(a.ultimoViaje)} (${UI.fechaCorta(a.ultimoViaje)})` : "Sin viajes registrados"}</small>
      </div>`;
  }

  function renderCard(cliente, canManage, i) {
    const badgeClass = ESTADO_BADGE[cliente.estado] || "badge-neutral";

    const actions = canManage
      ? `<div class="person-actions">
          <button type="button" class="icon-btn" data-action="editar" data-id="${cliente.id}" title="Editar">
            <i class="bi bi-pencil"></i>
          </button>
          <button type="button" class="icon-btn danger" data-action="eliminar" data-id="${cliente.id}" title="Eliminar">
            <i class="bi bi-trash3"></i>
          </button>
        </div>`
      : "";

    return `
      <article class="card person-card pp-card estado-${cliente.estado === "Activo" ? "disponible" : "inactivo"}" data-id="${cliente.id}" style="--i:${i || 0}">
        <div class="person-header">
          <div class="person-avatar">${initials(cliente.nombre)}</div>
          <div class="person-identity">
            <div class="person-name">${escapeHtml(cliente.nombre)}</div>
            <div class="person-id">${escapeHtml(cliente.identificacion)}</div>
          </div>
          <span class="badge ${badgeClass}">${escapeHtml(cliente.estado)}</span>
        </div>
        <div class="pp-activity-slot" data-actividad="${cliente.id}">${bloqueActividad(cliente)}</div>
        <div class="person-meta">
          <span><i class="bi bi-telephone"></i>${escapeHtml(cliente.telefono)}</span>
          ${cliente.correo ? `<span><i class="bi bi-envelope"></i>${escapeHtml(cliente.correo)}</span>` : ""}
          <span><i class="bi bi-geo-alt"></i>${escapeHtml(cliente.direccion)}</span>
        </div>
        ${serviciosTags(cliente.servicios)}
        ${actions}
      </article>`;
  }

  async function cargarActividad(clientes) {
    const pendientes = clientes.filter((c) => !actividadPorCliente.has(c.id));
    if (pendientes.length) {
      try {
        const datos = await trailersysApiRequest("GET", `/clientes/actividad?ids=${pendientes.map((c) => c.id).join(",")}`);
        pendientes.forEach((c) => actividadPorCliente.set(c.id, null));
        datos.forEach((d) => actividadPorCliente.set(d.clienteId, d));
      } catch {
        pendientes.forEach((c) => actividadPorCliente.set(c.id, null));
      }
    }
    clientes.forEach((c) => {
      const slot = grid.querySelector(`[data-actividad="${c.id}"]`);
      if (slot) slot.innerHTML = bloqueActividad(c);
    });
  }

  // --- Indicadores (GET /clientes/resumen) ---
  const statsEl = document.getElementById("clienteStats");
  const heroLive = document.getElementById("clienteHeroLive");

  async function renderIndicadores() {
    try {
      const d = await trailersysApiRequest("GET", "/clientes/resumen");
      UI.pintarStats(statsEl, [
        { estado: "", icono: "bi-people", tono: "teal", valor: d.total, etiqueta: "Todos los clientes" },
        { estado: "Activo", icono: "bi-person-check", tono: "green", valor: d.activos, etiqueta: "Activos" },
        { estado: "Inactivo", icono: "bi-person-dash", tono: "gray", valor: d.inactivos, etiqueta: "Inactivos" },
        { estado: null, icono: "bi-signpost-split", tono: "blue", valor: d.conViajesActivos, etiqueta: "Con viajes activos" },
        { estado: null, icono: "bi-receipt", tono: "teal", valor: d.facturado, etiqueta: "Facturado", dinero: true },
        { estado: null, icono: "bi-cash-coin", tono: d.porCobrar > 0 ? "amber" : "gray", valor: d.porCobrar, etiqueta: "Por cobrar", dinero: true,
          extra: d.clientesConDeuda ? `${UI.numero(d.clientesConDeuda)} clientes con saldo` : "Nadie debe", alerta: d.clientesConDeuda > 0 },
      ], { activo: filtroEstado.value, animar: true });
      heroLive.lastElementChild.textContent = `${UI.numero(d.conViajesActivos)} con viajes activos`;
      heroLive.hidden = false;
    } catch (error) {
      statsEl.innerHTML = `<div class="dashboard-empty">${escapeHtml(error.message)}</div>`;
    }
  }

  async function render() {
    const canManage = trailersysCanManage(session, "clientes");
    btnNuevo.hidden = !canManage;

    let clientes;
    try {
      pageMeta = await trailersysPagedRequest("clientes", currentPage, 24, {
        search: inputBuscar.value.trim(),
        estado: filtroEstado.value,
      });
      clientes = pageMeta.content;
    } catch (error) {
      grid.hidden = true;
      emptyState.hidden = false;
      resultsCount.textContent = "";
      trailersysRenderPager(resultsCount, null);
      emptyTitle.textContent = "No se pudo cargar los clientes";
      emptyText.textContent = error.message || "Ocurrió un error al conectar con el servidor.";
      return;
    }
    clientesCache = clientes;

    const filtrados = clientes;

    if (filtrados.length === 0) {
      grid.hidden = true;
      emptyState.hidden = false;
      resultsCount.textContent = "";
      trailersysRenderPager(resultsCount, null);
      if (clientes.length === 0) {
        emptyTitle.textContent = "Todavía no hay clientes registrados";
        emptyText.textContent = canManage
          ? 'Usa "Nuevo cliente" para registrar el primero.'
          : "Cuando se registren clientes, aparecerán aquí.";
      } else {
        emptyTitle.textContent = "Sin resultados";
        emptyText.textContent = "Ningún cliente coincide con la búsqueda o el filtro aplicado.";
      }
      return;
    }

    grid.hidden = false;
    emptyState.hidden = true;
    resultsCount.textContent = `${Number(pageMeta.totalElements).toLocaleString("es-EC")} cliente${pageMeta.totalElements === 1 ? "" : "s"}`;
    trailersysRenderPager(resultsCount, pageMeta, (page) => { currentPage = page; render(); });
    grid.innerHTML = filtrados.map((c, i) => renderCard(c, canManage, i)).join("");
    cargarActividad(filtrados);
  }

  // --- Modal de alta / edicion ---
  function openForm(cliente) {
    clearFieldErrors();
    form.reset();
    inputIdentificacion.dataset.original = "";
    selectEstado.value = "Activo";

    if (cliente) {
      modalTitle.textContent = "Editar cliente";
      inputId.value = cliente.id;
      inputNombre.value = cliente.nombre;
      inputIdentificacion.value = cliente.identificacion;
      inputIdentificacion.dataset.original = cliente.identificacion;
      selectEstado.value = cliente.estado;
      inputTelefono.value = cliente.telefono;
      inputCorreo.value = cliente.correo || "";
      inputDireccion.value = cliente.direccion;
      inputServicios.value = cliente.servicios || "";
      inputObservaciones.value = cliente.observaciones || "";
      inputAnticipo.value = cliente.porcentajeAnticipo ?? "";
    } else {
      modalTitle.textContent = "Nuevo cliente";
      inputId.value = "";
    }

    trailersysOpenModal(modalOverlay);
    inputNombre.focus();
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

  // --- Validacion y guardado ---
  function validate(data) {
    clearFieldErrors();
    let valid = true;

    function fail(fieldId, message) {
      setFieldError(fieldId, message);
      valid = false;
    }

    if (!data.nombre) fail("fieldClienteNombre", "El nombre o razón social es obligatorio.");
    if (!data.identificacion) {
      fail("fieldClienteIdentificacion", "La identificación es obligatoria.");
    } else if (data.identificacion !== inputIdentificacion.dataset.original && !/^\d{10}(\d{3})?$/.test(data.identificacion)) {
      // Solo se exige el formato si es nueva o se cambio: los registros de
      // demostracion traen identificaciones sinteticas que se pueden editar.
      fail("fieldClienteIdentificacion", "Debe ser una cédula de 10 dígitos o un RUC de 13, solo números.");
    }
    if (!data.telefono) {
      fail("fieldClienteTelefono", "El teléfono es obligatorio.");
    } else if (!/^0\d{8,9}$/.test(data.telefono)) {
      fail("fieldClienteTelefono", "Debe tener 10 dígitos (celular 09…) o 9 (fijo con código de provincia).");
    }

    if (data.correo && !EMAIL_REGEX.test(data.correo)) {
      fail("fieldClienteCorreo", "Ingresa un correo válido.");
    }

    if (!data.direccion) fail("fieldClienteDireccion", "La dirección es obligatoria.");
    if (data.porcentajeAnticipo != null && (!Number.isInteger(data.porcentajeAnticipo)
        || data.porcentajeAnticipo < 0 || data.porcentajeAnticipo > 100)) {
      fail("fieldClienteAnticipo", "Ingresa un porcentaje entero entre 0 y 100.");
    }

    return valid;
  }

  const submitBtn = form.querySelector('button[type="submit"]');

  form.addEventListener("submit", async (event) => {
    event.preventDefault();

    const data = {
      nombre: inputNombre.value.trim(),
      identificacion: inputIdentificacion.value.trim(),
      estado: selectEstado.value === "Inactivo" ? "Inactivo" : "Activo",
      telefono: inputTelefono.value.trim(),
      correo: inputCorreo.value.trim(),
      direccion: inputDireccion.value.trim(),
      servicios: inputServicios.value.trim(),
      observaciones: inputObservaciones.value.trim(),
      porcentajeAnticipo: inputAnticipo.value === "" ? null : Number(inputAnticipo.value),
    };

    if (!validate(data)) return;

    const id = inputId.value || null;
    submitBtn.disabled = true;
    try {
      if (id) {
        await trailersysApiRequest("PUT", `/clientes/${id}`, data);
      } else {
        await trailersysApiRequest("POST", "/clientes", data);
      }
      closeForm();
      trailersysToast(id ? "Cliente actualizado." : "Cliente registrado.");
      actividadPorCliente = new Map();
      await render();
      renderIndicadores();
    } catch (error) {
      if (/identificaci/i.test(error.message || "")) {
        setFieldError("fieldClienteIdentificacion", error.message);
      } else {
        trailersysToast(error.message || "No se pudo guardar el cliente.", { type: "error" });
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
    const cliente = clientesCache.find((c) => String(c.id) === id);
    if (!cliente) return;

    if (action === "editar") {
      openForm(cliente);
    } else if (action === "eliminar") {
      trailersysConfirm({
        title: "Eliminar cliente",
        text: `¿Seguro que deseas eliminar a ${cliente.nombre}? Esta acción no se puede deshacer.`,
        acceptLabel: "Eliminar",
        onAccept: async () => {
          try {
            await trailersysApiRequest("DELETE", `/clientes/${id}`);
            await render();
            renderIndicadores();
            trailersysToast("Cliente eliminado.");
          } catch (error) {
            trailersysToast(error.message || "No se pudo eliminar el cliente.", { type: "error" });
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
  UI.conectarFiltro({
    stats: statsEl,
    chips: document.getElementById("clienteChips"),
    select: filtroEstado,
    onCambio: () => { currentPage = 0; render(); },
  });
  window.addEventListener("trailersys:module-activated", (event) => {
    if (event.detail?.module === "clientes") { actividadPorCliente = new Map(); render(); renderIndicadores(); }
  });

  session = trailersysGetSession();
  render();
  renderIndicadores();
})();
