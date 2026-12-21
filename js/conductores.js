(function () {
  // Ver el mismo comentario en js/vehiculos.js.
  if (!["administrador", "coordinador"].includes(trailersysGetSession()?.role)) return;
  const ESTADOS = ["Disponible", "En Ruta", "Descanso", "Inactivo"];
  const ESTADO_BADGE = {
    Disponible: "badge-success",
    "En Ruta": "badge-info",
    Descanso: "badge-warning",
    Inactivo: "badge-neutral",
  };
  const MAX_PHOTO_BYTES = 3 * 1024 * 1024;
  const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
  // Celular ecuatoriano: 10 digitos que empiezan en 09.
  const TELEFONO_REGEX = /^09\d{8}$/;

  // Cache del ultimo listado cargado desde la API, para que los botones de
  // editar/eliminar de cada tarjeta no dependan de una segunda peticion.
  let conductoresCache = [];
  let currentPage = 0;
  let pageMeta = null;

  // --- Referencias del DOM ---
  const btnNuevo = document.getElementById("btnNuevoConductor");
  const grid = document.getElementById("conductorGrid");
  const emptyState = document.getElementById("conductorEmptyState");
  const emptyTitle = document.getElementById("conductorEmptyTitle");
  const emptyText = document.getElementById("conductorEmptyText");
  const resultsCount = document.getElementById("conductorResultsCount");

  const inputBuscar = document.getElementById("conductorBuscar");
  const filtroEstado = document.getElementById("conductorFiltroEstado");

  const modalOverlay = document.getElementById("conductorModalOverlay");
  const modalTitle = document.getElementById("conductorModalTitle");
  const form = document.getElementById("conductorForm");
  const btnCerrarModal = document.getElementById("conductorModalClose");
  const btnCancelar = document.getElementById("conductorCancelar");

  const inputId = document.getElementById("conductorId");
  const inputNombres = document.getElementById("conductorNombres");
  const inputIdentificacion = document.getElementById("conductorIdentificacion");
  const inputTelefono = document.getElementById("conductorTelefono");
  const inputCorreo = document.getElementById("conductorCorreo");
  const inputLicenciaNumero = document.getElementById("conductorLicenciaNumero");
  const inputLicenciaCategoria = document.getElementById("conductorLicenciaCategoria");
  const inputLicenciaVencimiento = document.getElementById("conductorLicenciaVencimiento");
  const inputFechaNacimiento = document.getElementById("conductorFechaNacimiento");
  const selectEstado = document.getElementById("conductorEstado");
  const inputVehiculo = document.getElementById("conductorVehiculo");
  const inputVehiculoBuscar = document.getElementById("conductorVehiculoBuscar");
  const resultadosVehiculo = document.getElementById("conductorVehiculoResultados");
  const inputObservaciones = document.getElementById("conductorObservaciones");

  // Solo digitos: evita que se puedan escribir letras o simbolos en estos
  // dos campos (ver trailersysSoloDigitos en ui-helpers.js).
  trailersysSoloDigitos(inputIdentificacion, 10);
  trailersysSoloDigitos(inputTelefono, 10);

  const inputFoto = document.getElementById("conductorFoto");
  const fotoPreview = document.getElementById("conductorFotoPreview");
  const btnQuitarFoto = document.getElementById("conductorFotoQuitar");

  let fotoActual = "";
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
    ["fieldConductorNombres", "fieldConductorIdentificacion", "fieldConductorTelefono",
      "fieldConductorCorreo", "fieldConductorLicenciaNumero", "fieldConductorLicenciaCategoria",
      "fieldConductorLicenciaVencimiento", "fieldConductorVehiculo", "fieldConductorFechaNacimiento"]
      .forEach((id) => setFieldError(id, ""));
  }

  function setFotoPreview(dataUrl) {
    fotoActual = dataUrl || "";
    if (fotoActual) {
      fotoPreview.innerHTML = `<img src="${escapeHtml(fotoActual)}" alt="Vista previa del conductor" />`;
      btnQuitarFoto.hidden = false;
    } else {
      fotoPreview.innerHTML = `<i class="bi bi-person"></i>`;
      btnQuitarFoto.hidden = true;
    }
  }

  // Con decenas de miles de vehiculos reales, un <select> con una lista fija
  // es inutil. Se busca en el backend a medida que se escribe (ver
  // trailersysAutocomplete en ui-helpers.js).
  const vehiculoAutocomplete = trailersysAutocomplete({
    input: inputVehiculoBuscar,
    hidden: inputVehiculo,
    resultados: resultadosVehiculo,
    recurso: "vehiculos",
    etiqueta: (v) => `${v.placa} · ${v.marca} ${v.modelo}`,
    detalle: (v) => v.estado,
  });

  // --- Ficha de cada conductor ---
  const UI = trailersysModUI;
  const ESTADO_CLASE = { Disponible: "disponible", "En Ruta": "en-ruta", Descanso: "descanso", Inactivo: "inactivo" };
  let actividadPorConductor = new Map();

  function bloqueLicencia(conductor) {
    if (!conductor.licenciaVencimiento) return "";
    const dias = UI.diasHasta(conductor.licenciaVencimiento);
    const clase = dias < 0 ? "is-late" : dias <= 30 ? "is-soon" : "is-ok";
    const texto = dias < 0 ? `Vencida hace ${UI.numero(-dias)} ${dias === -1 ? "día" : "días"}`
      : dias === 0 ? "Vence hoy" : `Vence en ${UI.numero(dias)} ${dias === 1 ? "día" : "días"}`;
    return `<div class="vh-service ${clase}"><i class="bi ${dias < 0 ? "bi-exclamation-octagon" : "bi-card-checklist"}"></i><div>
        <span>Licencia ${escapeHtml(conductor.licenciaNumero)} · ${/^tipo/i.test(conductor.licenciaCategoria || "") ? "" : "Tipo "}${escapeHtml(conductor.licenciaCategoria)}</span>
        <strong>${texto}</strong><small>${UI.fechaCorta(conductor.licenciaVencimiento)}</small></div></div>`;
  }

  function bloqueActividad(conductor) {
    const a = actividadPorConductor.get(conductor.id);
    if (a === undefined) return `<div class="pp-activity is-loading">Cargando actividad…</div>`;
    const viajesMes = a?.viajesMes || 0;
    const activo = a?.viajeActivo;
    const actual = activo
      ? `<div class="pp-current ${activo.estado === "EN_CURSO" ? "is-route" : "is-next"}"><i class="bi ${activo.estado === "EN_CURSO" ? "bi-signpost-split" : "bi-calendar-event"}"></i>
          <span>${activo.estado === "EN_CURSO" ? "En ruta" : "Programado"}: <strong>${escapeHtml(activo.origen)} → ${escapeHtml(activo.destino)}</strong></span></div>`
      : "";
    return `<div class="pp-activity">
        <div class="pp-kpis">
          <div><strong>${UI.numero(viajesMes)}</strong><span>viajes este mes</span></div>
          <div><strong>${UI.numero(a?.kmMes || 0)}</strong><span>km este mes</span></div>
          <div><strong>${UI.numero(a?.viajesTotal || 0)}</strong><span>viajes en total</span></div>
        </div>
        ${actual}
        <small class="pp-last">${a?.ultimoViaje ? `Último viaje ${UI.hace(a.ultimoViaje)} (${UI.fechaCorta(a.ultimoViaje)})` : "Sin viajes registrados"}</small>
      </div>`;
  }

  function renderCard(conductor, canManage, i) {
    const badgeClass = ESTADO_BADGE[conductor.estado] || "badge-neutral";
    const avatarContent = conductor.foto
      ? `<img src="${escapeHtml(conductor.foto)}" alt="Foto de ${escapeHtml(conductor.nombres)}" />`
      : initials(conductor.nombres);

    const actions = `<div class="person-actions">
          <button type="button" class="icon-btn" data-ficha="conductor" data-id="${conductor.id}" title="Ver ficha completa"><i class="bi bi-person-lines-fill"></i></button>
          <button type="button" class="icon-btn" data-action="guia" data-id="${conductor.id}" title="Ver e imprimir guía del conductor"><i class="bi bi-file-earmark-person"></i></button>
          ${canManage ? `
          <button type="button" class="icon-btn" data-action="editar" data-id="${conductor.id}" title="Editar">
            <i class="bi bi-pencil"></i>
          </button>
          <button type="button" class="icon-btn danger" data-action="eliminar" data-id="${conductor.id}" title="Eliminar">
            <i class="bi bi-trash3"></i>
          </button>` : ""}
        </div>`;

    return `
      <article class="card person-card pp-card estado-${ESTADO_CLASE[conductor.estado] || "otro"}" data-id="${conductor.id}" style="--i:${i || 0}">
        <div class="person-header">
          <div class="person-avatar">${avatarContent}</div>
          <div class="person-identity">
            <div class="person-name">${escapeHtml(conductor.nombres)}</div>
            <div class="person-id">${escapeHtml(conductor.identificacion)}</div>
          </div>
          <span class="badge ${badgeClass}">${escapeHtml(conductor.estado)}</span>
        </div>
        ${bloqueLicencia(conductor)}
        <div class="pp-truck ${conductor.vehiculoPlaca ? "" : "is-none"}"><i class="bi bi-truck"></i>${conductor.vehiculoPlaca ? `Camión <strong>${escapeHtml(conductor.vehiculoPlaca)}</strong>` : "Sin camión asignado"}</div>
        <div class="pp-activity-slot" data-actividad="${conductor.id}">${bloqueActividad(conductor)}</div>
        <div class="person-meta">
          <span><i class="bi bi-telephone"></i>${escapeHtml(conductor.telefono)}</span>
          ${conductor.correo ? `<span><i class="bi bi-envelope"></i>${escapeHtml(conductor.correo)}</span>` : ""}
        </div>
        ${actions}
      </article>`;
  }

  async function cargarActividad(conductores) {
    const pendientes = conductores.filter((c) => !actividadPorConductor.has(c.id));
    if (pendientes.length) {
      try {
        const datos = await trailersysApiRequest("GET", `/conductores/actividad?ids=${pendientes.map((c) => c.id).join(",")}`);
        pendientes.forEach((c) => actividadPorConductor.set(c.id, null));
        datos.forEach((d) => actividadPorConductor.set(d.conductorId, d));
      } catch {
        pendientes.forEach((c) => actividadPorConductor.set(c.id, null));
      }
    }
    conductores.forEach((c) => {
      const slot = grid.querySelector(`[data-actividad="${c.id}"]`);
      if (slot) slot.innerHTML = bloqueActividad(c);
    });
  }

  // --- Indicadores (GET /conductores/resumen) ---
  const statsEl = document.getElementById("conductorStats");
  const heroLive = document.getElementById("conductorHeroLive");
  let ultimoResumen = null;

  function pintarIndicadores(animar) {
    const d = ultimoResumen;
    if (!d) return;
    const pct = (v) => (d.total ? `${Math.round((v / d.total) * 100)}% del total` : "");
    UI.pintarStats(statsEl, [
      { estado: "", icono: "bi-person-badge", tono: "teal", valor: d.total, etiqueta: "Todos los conductores" },
      { estado: "Disponible", icono: "bi-person-check", tono: "green", valor: d.disponibles, etiqueta: "Disponibles", extra: pct(d.disponibles) },
      { estado: "En Ruta", icono: "bi-signpost-split", tono: "blue", valor: d.enRuta, etiqueta: "En ruta ahora" },
      { estado: "Descanso", icono: "bi-moon-stars", tono: "amber", valor: d.descanso, etiqueta: "En descanso" },
      { estado: "Inactivo", icono: "bi-person-x", tono: "gray", valor: d.inactivos, etiqueta: "Inactivos" },
      { estado: null, icono: "bi-exclamation-triangle", tono: d.licenciasVencidas ? "red" : "gray", valor: d.licenciasVencidas, etiqueta: "Licencias vencidas",
        extra: d.licenciasPorVencer ? `${UI.numero(d.licenciasPorVencer)} vencen en 30 días` : "Ninguna vence en 30 días", alerta: d.licenciasPorVencer > 0 },
    ], { activo: filtroEstado.value, animar });
    heroLive.lastElementChild.textContent = `${UI.numero(d.enRuta)} en ruta ahora`;
    heroLive.hidden = false;
  }

  async function renderIndicadores() {
    try {
      ultimoResumen = await trailersysApiRequest("GET", "/conductores/resumen");
      pintarIndicadores(true);
    } catch (error) {
      statsEl.innerHTML = `<div class="dashboard-empty">${escapeHtml(error.message)}</div>`;
    }
  }

  async function showConductorGuide(conductor) {
    const vehiculo = conductor.vehiculoId ? await trailersysApiRequest("GET", `/vehiculos/${conductor.vehiculoId}`).catch(() => null) : null;
    trailersysShowGuide({ tipo: "Conductor", codigo: "CON", id: conductor.id, estado: conductor.estado, secciones: [
      { titulo: "Datos personales", icono: "bi-person-vcard", campos: [["Nombre completo", conductor.nombres], ["Identificación", conductor.identificacion], ["Teléfono", conductor.telefono], ["Correo", conductor.correo || "No registrado"], ["Edad", conductor.edad != null ? `${conductor.edad} años` : "No registrada"]] },
      { titulo: "Licencia profesional", icono: "bi-card-checklist", campos: [["Número", conductor.licenciaNumero], ["Categoría", conductor.licenciaCategoria], ["Vencimiento", conductor.licenciaVencimiento], ["Vigencia", conductor.licenciaVencida ? "Vencida" : "Vigente"]] },
      { titulo: "Asignación operativa", icono: "bi-truck", campos: [["Estado", conductor.estado], ["Vehículo", vehiculo ? `${vehiculo.marca} ${vehiculo.modelo}` : "Sin vehículo asignado"], ["Placa", vehiculo?.placa || conductor.vehiculoPlaca], ["Capacidad", vehiculo ? `${Number(vehiculo.capacidad).toLocaleString("es-EC")} kg` : "—"], ["Observaciones", conductor.observaciones || "Sin observaciones"]] }
    ] });
  }

  async function render() {
    const canManage = trailersysCanManage(session, "conductores");
    btnNuevo.hidden = !canManage;

    let conductores;
    try {
      const params = new URLSearchParams({
        page: currentPage,
        size: 24,
        search: inputBuscar.value.trim(),
      });
      if (filtroEstado.value) params.set("estado", filtroEstado.value);
      pageMeta = await trailersysApiRequest("GET", `/paginas/conductores?${params}`);
      conductores = pageMeta.content;
    } catch (error) {
      grid.hidden = true;
      emptyState.hidden = false;
      resultsCount.textContent = "";
      trailersysRenderPager(resultsCount, null);
      emptyTitle.textContent = "No se pudo cargar los conductores";
      emptyText.textContent = error.message || "Ocurrió un error al conectar con el servidor.";
      return;
    }
    conductoresCache = conductores;

    const filtrados = conductores;

    if (filtrados.length === 0) {
      grid.hidden = true;
      emptyState.hidden = false;
      resultsCount.textContent = "";
      trailersysRenderPager(resultsCount, null);
      if (conductores.length === 0) {
        emptyTitle.textContent = "Todavía no hay conductores registrados";
        emptyText.textContent = canManage
          ? 'Usa "Nuevo conductor" para registrar el primero.'
          : "Cuando se registren conductores, aparecerán aquí.";
      } else {
        emptyTitle.textContent = "Sin resultados";
        emptyText.textContent = "Ningún conductor coincide con la búsqueda o el filtro aplicado.";
      }
      return;
    }

    grid.hidden = false;
    emptyState.hidden = true;
    resultsCount.textContent = `${Number(pageMeta.totalElements).toLocaleString("es-EC")} conductor${pageMeta.totalElements === 1 ? "" : "es"}`;
    trailersysRenderPager(resultsCount, pageMeta, (page) => { currentPage = page; render(); });
    grid.innerHTML = filtrados.map((c, i) => renderCard(c, canManage, i)).join("");
    cargarActividad(filtrados);
  }

  // --- Modal de alta / edicion ---
  async function openForm(conductor) {
    clearFieldErrors();
    form.reset();
    inputIdentificacion.dataset.original = "";
    selectEstado.value = "Disponible";
    vehiculoAutocomplete.ocultar();

    if (conductor) {
      modalTitle.textContent = "Editar conductor";
      inputId.value = conductor.id;
      inputNombres.value = conductor.nombres;
      inputIdentificacion.value = conductor.identificacion;
      inputIdentificacion.dataset.original = conductor.identificacion;
      inputTelefono.value = conductor.telefono;
      inputCorreo.value = conductor.correo || "";
      inputLicenciaNumero.value = conductor.licenciaNumero;
      inputLicenciaCategoria.value = conductor.licenciaCategoria;
      inputLicenciaVencimiento.value = conductor.licenciaVencimiento;
      inputFechaNacimiento.value = conductor.fechaNacimiento || "";
      selectEstado.value = conductor.estado;
      // El vehiculo ya viene denormalizado en el conductor (vehiculoPlaca),
      // asi que no hace falta otra peticion para mostrar la seleccion actual.
      inputVehiculo.value = conductor.vehiculoId || "";
      inputVehiculoBuscar.value = conductor.vehiculoPlaca || "";
      inputObservaciones.value = conductor.observaciones || "";
      setFotoPreview(conductor.foto);
    } else {
      modalTitle.textContent = "Nuevo conductor";
      inputId.value = "";
      inputVehiculo.value = "";
      inputVehiculoBuscar.value = "";
      setFotoPreview("");
    }

    trailersysOpenModal(modalOverlay);
    inputNombres.focus();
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

  // --- Validacion y guardado ---
  function validate(data) {
    clearFieldErrors();
    let valid = true;

    function fail(fieldId, message) {
      setFieldError(fieldId, message);
      valid = false;
    }

    if (!data.nombres) fail("fieldConductorNombres", "El nombre es obligatorio.");
    if (!data.identificacion) {
      fail("fieldConductorIdentificacion", "La identificación es obligatoria.");
    } else if (data.identificacion !== inputIdentificacion.dataset.original && !/^\d{10}$/.test(data.identificacion)) {
      fail("fieldConductorIdentificacion", "La cédula debe tener 10 dígitos, solo números.");
    }
    if (!data.telefono) {
      fail("fieldConductorTelefono", "El teléfono es obligatorio.");
    } else if (!TELEFONO_REGEX.test(data.telefono)) {
      fail("fieldConductorTelefono", "El teléfono debe tener 10 dígitos y empezar con 09.");
    }

    if (data.correo && !EMAIL_REGEX.test(data.correo)) {
      fail("fieldConductorCorreo", "Ingresa un correo válido.");
    }

    if (!data.licenciaNumero) fail("fieldConductorLicenciaNumero", "El número de licencia es obligatorio.");
    if (!data.licenciaCategoria) fail("fieldConductorLicenciaCategoria", "La categoría es obligatoria.");
    if (!data.licenciaVencimiento) fail("fieldConductorLicenciaVencimiento", "La fecha de vencimiento es obligatoria.");
    if (data.fechaNacimiento) {
      const hoy = new Date();
      const limite = new Date(hoy.getFullYear() - 18, hoy.getMonth(), hoy.getDate()).toLocaleDateString("en-CA");
      if (data.fechaNacimiento >= hoy.toLocaleDateString("en-CA")) {
        fail("fieldConductorFechaNacimiento", "La fecha de nacimiento debe ser anterior a hoy.");
      } else if (data.fechaNacimiento > limite) {
        fail("fieldConductorFechaNacimiento", "El conductor debe tener al menos 18 años.");
      }
    }

    return valid;
  }

  const submitBtn = form.querySelector('button[type="submit"]');

  form.addEventListener("submit", async (event) => {
    event.preventDefault();

    const data = {
      nombres: inputNombres.value.trim(),
      identificacion: inputIdentificacion.value.trim(),
      telefono: inputTelefono.value.trim(),
      correo: inputCorreo.value.trim(),
      licenciaNumero: inputLicenciaNumero.value.trim(),
      licenciaCategoria: inputLicenciaCategoria.value.trim(),
      licenciaVencimiento: inputLicenciaVencimiento.value,
      fechaNacimiento: inputFechaNacimiento.value || null,
      estado: ESTADOS.includes(selectEstado.value) ? selectEstado.value : ESTADOS[0],
      vehiculoId: inputVehiculo.value ? Number(inputVehiculo.value) : null,
      observaciones: inputObservaciones.value.trim(),
      foto: fotoActual,
    };

    if (!validate(data)) return;

    const id = inputId.value || null;
    submitBtn.disabled = true;
    try {
      if (id) {
        await trailersysApiRequest("PUT", `/conductores/${id}`, data);
      } else {
        await trailersysApiRequest("POST", "/conductores", data);
      }
      closeForm();
      trailersysToast(id ? "Conductor actualizado." : "Conductor registrado.");
      actividadPorConductor = new Map();
      await render();
      renderIndicadores();
    } catch (error) {
      if (/identificaci/i.test(error.message || "")) {
        setFieldError("fieldConductorIdentificacion", error.message);
      } else if (/vehículo ya está asignado/i.test(error.message || "")) {
        setFieldError("fieldConductorVehiculo", error.message);
      } else {
        trailersysToast(error.message || "No se pudo guardar el conductor.", { type: "error" });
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
    const conductor = conductoresCache.find((c) => String(c.id) === id);
    if (!conductor) return;

    if (action === "guia") {
      showConductorGuide(conductor).catch((error) => trailersysToast(error.message || "No se pudo generar la guía.", { type: "error" }));
    } else if (action === "editar") {
      openForm(conductor);
    } else if (action === "eliminar") {
      trailersysConfirm({
        title: "Eliminar conductor",
        text: `¿Seguro que deseas eliminar a ${conductor.nombres}? Esta acción no se puede deshacer.`,
        acceptLabel: "Eliminar",
        onAccept: async () => {
          try {
            await trailersysApiRequest("DELETE", `/conductores/${id}`);
            await render();
            renderIndicadores();
            trailersysToast("Conductor eliminado.");
          } catch (error) {
            trailersysToast(error.message || "No se pudo eliminar el conductor.", { type: "error" });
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
    chips: document.getElementById("conductorChips"),
    select: filtroEstado,
    onCambio: () => { currentPage = 0; render(); },
  });
  window.addEventListener("trailersys:module-activated", (event) => {
    if (event.detail?.module === "conductores") { actividadPorConductor = new Map(); render(); renderIndicadores(); }
  });

  session = trailersysGetSession();
  render();
  renderIndicadores();
})();
