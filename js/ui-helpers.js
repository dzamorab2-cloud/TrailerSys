/**
 * Utilidades de UI compartidas entre modulos: apertura/cierre de modales
 * y un dialogo de confirmacion generico (reemplaza al confirm() nativo
 * para mantener la identidad visual del sistema).
 */
function trailersysOpenModal(overlayEl) {
  overlayEl.classList.add("open");
}

function trailersysCloseModal(overlayEl) {
  overlayEl.classList.remove("open");
}

const trailersysConfirm = (function () {
  const overlay = document.getElementById("confirmModalOverlay");
  const titleEl = document.getElementById("confirmModalTitle");
  const textEl = document.getElementById("confirmModalText");
  const acceptBtn = document.getElementById("confirmModalAccept");
  const cancelBtn = document.getElementById("confirmModalCancel");
  const closeBtn = document.getElementById("confirmModalClose");
  let pendingAccept = null;

  function close() {
    trailersysCloseModal(overlay);
    pendingAccept = null;
  }

  let pendingCancel = null;

  acceptBtn.addEventListener("click", () => {
    const accept = pendingAccept;
    pendingCancel = null;
    close();
    if (accept) accept();
  });
  function cancel() {
    const onCancel = pendingCancel;
    pendingCancel = null;
    close();
    if (onCancel) onCancel();
  }
  cancelBtn.addEventListener("click", cancel);
  closeBtn.addEventListener("click", cancel);
  overlay.addEventListener("click", (event) => {
    if (event.target === overlay) cancel();
  });
  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && overlay.classList.contains("open")) cancel();
  });

  return function trailersysConfirm({ title, text, acceptLabel = "Eliminar", variant = "danger", onAccept, onCancel }) {
    titleEl.textContent = title;
    textEl.textContent = text;
    acceptBtn.textContent = acceptLabel;
    acceptBtn.classList.toggle("btn-danger", variant === "danger");
    acceptBtn.classList.toggle("btn-primary", variant !== "danger");
    pendingAccept = onAccept;
    pendingCancel = onCancel || null;
    trailersysOpenModal(overlay);
    acceptBtn.focus();
  };
})();

/**
 * Igual que trailersysConfirm pero devuelve una Promise<boolean>, para usar
 * con await donde antes habia un window.confirm() nativo.
 */
function trailersysAsk({ title, text, acceptLabel = "Aceptar", variant = "primary" }) {
  return new Promise((resolve) => {
    trailersysConfirm({
      title, text, acceptLabel, variant,
      onAccept: () => resolve(true),
      onCancel: () => resolve(false),
    });
  });
}

/**
 * Notificaciones breves en la esquina (reemplazan al alert() nativo, que
 * bloquea la pagina y se ve distinto en cada navegador).
 * type: "success" | "error" | "warning" | "info".
 */
const trailersysToast = (function () {
  const ICONOS = { success: "bi-check-circle-fill", error: "bi-x-circle-fill", warning: "bi-exclamation-triangle-fill", info: "bi-info-circle-fill" };
  let contenedor = null;

  function asegurarContenedor() {
    if (contenedor && document.body.contains(contenedor)) return contenedor;
    contenedor = document.createElement("div");
    contenedor.className = "toast-stack";
    contenedor.setAttribute("aria-live", "polite");
    document.body.appendChild(contenedor);
    return contenedor;
  }

  return function trailersysToast(message, { type = "success", duration } = {}) {
    const tipo = ICONOS[type] ? type : "info";
    const toast = document.createElement("div");
    toast.className = `toast toast-${tipo}`;
    toast.setAttribute("role", tipo === "error" ? "alert" : "status");
    const icono = document.createElement("i");
    icono.className = `bi ${ICONOS[tipo]}`;
    const texto = document.createElement("span");
    texto.className = "toast-text";
    texto.textContent = String(message ?? "");
    const cerrar = document.createElement("button");
    cerrar.type = "button";
    cerrar.className = "toast-close";
    cerrar.setAttribute("aria-label", "Cerrar notificación");
    cerrar.innerHTML = '<i class="bi bi-x-lg"></i>';
    toast.append(icono, texto, cerrar);
    asegurarContenedor().appendChild(toast);
    requestAnimationFrame(() => toast.classList.add("visible"));

    let timer = null;
    const quitar = () => {
      clearTimeout(timer);
      toast.classList.remove("visible");
      setTimeout(() => toast.remove(), 250);
    };
    cerrar.addEventListener("click", quitar);
    const ms = duration ?? (tipo === "error" ? 7000 : 4000);
    const programar = () => { timer = setTimeout(quitar, ms); };
    toast.addEventListener("mouseenter", () => clearTimeout(timer));
    toast.addEventListener("mouseleave", programar);
    programar();
  };
})();

/**
 * Dialogo con campos (reemplaza al prompt() nativo). Devuelve una Promise
 * con un objeto {nombreCampo: valor} al aceptar, o null al cancelar.
 *
 * fields: [{ name, label, type: "text"|"textarea"|"select", options:[{value,label}],
 *            required, placeholder, value, help }]
 */
function trailersysFormDialog({ title, text, fields = [], acceptLabel = "Aceptar", variant = "primary" }) {
  return new Promise((resolve) => {
    const overlay = document.createElement("div");
    overlay.className = "modal-overlay";
    const modal = document.createElement("div");
    overlay.classList.add("dialog-overlay");
    modal.className = "modal-dialog dialog-sm";
    modal.setAttribute("role", "dialog");
    modal.setAttribute("aria-modal", "true");

    const header = document.createElement("div");
    header.className = "modal-header";
    const h3 = document.createElement("h3");
    h3.textContent = title;
    const btnX = document.createElement("button");
    btnX.type = "button";
    btnX.className = "modal-close";
    btnX.setAttribute("aria-label", "Cerrar");
    btnX.innerHTML = '<i class="bi bi-x-lg"></i>';
    header.append(h3, btnX);

    const form = document.createElement("form");
    form.className = "form-grid dialog-form";
    form.noValidate = true;
    if (text) {
      const p = document.createElement("p");
      p.className = "modal-text field-span-2";
      p.textContent = text;
      form.appendChild(p);
    }
    const inputs = {};
    fields.forEach((f, i) => {
      const id = `dlg-${Date.now()}-${i}`;
      const wrap = document.createElement("div");
      wrap.className = "field field-span-2";
      const label = document.createElement("label");
      label.htmlFor = id;
      label.textContent = f.label + (f.required ? " *" : "");
      let input;
      if (f.type === "textarea") {
        input = document.createElement("textarea");
        input.rows = 3;
      } else if (f.type === "select") {
        input = document.createElement("select");
        (f.options || []).forEach((o) => {
          const opt = document.createElement("option");
          opt.value = o.value;
          opt.textContent = o.label;
          input.appendChild(opt);
        });
      } else {
        input = document.createElement("input");
        input.type = "text";
      }
      input.id = id;
      if (f.placeholder) input.placeholder = f.placeholder;
      if (f.value !== undefined) input.value = f.value;
      const inputWrap = document.createElement("div");
      inputWrap.className = "input-wrap";
      inputWrap.appendChild(input);
      const error = document.createElement("span");
      error.className = "field-error";
      wrap.append(label, inputWrap);
      if (f.help) {
        const help = document.createElement("small");
        help.className = "field-help";
        help.textContent = f.help;
        wrap.appendChild(help);
      }
      wrap.appendChild(error);
      form.appendChild(wrap);
      inputs[f.name] = { input, error, field: f, wrap };
    });

    const footer = document.createElement("div");
    footer.className = "modal-footer field-span-2";
    const btnCancel = document.createElement("button");
    btnCancel.type = "button";
    btnCancel.className = "btn btn-ghost";
    btnCancel.textContent = "Cancelar";
    const btnOk = document.createElement("button");
    btnOk.type = "submit";
    btnOk.className = `btn ${variant === "danger" ? "btn-danger" : "btn-primary"}`;
    btnOk.textContent = acceptLabel;
    footer.append(btnCancel, btnOk);
    form.appendChild(footer);

    modal.append(header, form);
    overlay.appendChild(modal);
    document.body.appendChild(overlay);
    requestAnimationFrame(() => overlay.classList.add("open"));

    const terminar = (valor) => {
      document.removeEventListener("keydown", onKey);
      overlay.classList.remove("open");
      setTimeout(() => overlay.remove(), 200);
      resolve(valor);
    };
    const onKey = (event) => { if (event.key === "Escape") terminar(null); };
    document.addEventListener("keydown", onKey);
    btnX.addEventListener("click", () => terminar(null));
    btnCancel.addEventListener("click", () => terminar(null));
    overlay.addEventListener("click", (event) => { if (event.target === overlay) terminar(null); });

    form.addEventListener("submit", (event) => {
      event.preventDefault();
      const resultado = {};
      let valido = true;
      Object.entries(inputs).forEach(([name, { input, error, field, wrap }]) => {
        const valor = field.type === "select" ? input.value : input.value.trim();
        const falta = field.required && !valor;
        error.textContent = falta ? "Este campo es obligatorio." : "";
        wrap.classList.toggle("has-error", falta);
        if (falta) valido = false;
        resultado[name] = valor;
      });
      if (valido) terminar(resultado);
    });

    const primero = Object.values(inputs)[0];
    setTimeout(() => (primero ? primero.input.focus() : btnOk.focus()), 50);
  });
}

/** Atajo de trailersysFormDialog para pedir un solo texto. Devuelve string o null. */
async function trailersysPrompt({ title, label, text, placeholder, required = false, multiline = true, acceptLabel = "Aceptar", variant = "primary" }) {
  const r = await trailersysFormDialog({
    title, text, acceptLabel, variant,
    fields: [{ name: "valor", label, placeholder, required, type: multiline ? "textarea" : "text" }],
  });
  return r ? r.valor : null;
}

/**
 * Convierte un input de texto en un buscador con autocompletado contra un
 * endpoint paginado del backend (trailersysPagedRequest de api-client.js).
 * Pensado para catalogos demasiado grandes para precargar en un <select>
 * (decenas de miles de vehiculos/conductores/clientes reales): en vez de
 * una lista fija de las primeras N filas, busca en el backend a medida
 * que se escribe y solo muestra las coincidencias.
 *
 * Requiere en el HTML: el input visible, un input[type=hidden] junto a el
 * (donde queda el id elegido) y un contenedor .autocomplete-results (ver
 * css/cargas.css) posicionado dentro de un .autocomplete-wrap.
 *
 * @param {Object} opts
 * @param {HTMLInputElement} opts.input - campo de texto visible.
 * @param {HTMLInputElement} opts.hidden - campo oculto con el id elegido.
 * @param {HTMLElement} opts.resultados - contenedor de la lista de coincidencias.
 * @param {string} opts.recurso - nombre para trailersysPagedRequest (ej. "vehiculos").
 * @param {(item:any) => string} opts.etiqueta - texto principal de cada resultado
 *   (y valor que queda en el input al elegirlo).
 * @param {(item:any) => string} [opts.detalle] - texto secundario opcional.
 * @param {Object|() => Object} [opts.extraParams] - parametros fijos de busqueda
 *   (ej. {estado: "Disponible"}); puede ser una funcion si dependen de otro campo.
 * @param {(item:any) => boolean} [opts.filtro] - descarta resultados del lado
 *   del cliente antes de mostrarlos (ej. ocultar del selector de "Conductor
 *   asociado" a quien ya tiene una cuenta de usuario - un filtro que el
 *   backend de /conductores no conoce, porque no es un dato suyo). Se aplica
 *   sobre la pagina que ya llego (12 resultados como mucho), no sobre todo
 *   el catalogo: si una busqueda muy generica trae varias coincidencias ya
 *   descartadas, puede mostrar menos de 12 (o ninguna) aunque existan mas
 *   sin descartar mas adelante en el listado - se acepta ese limite en vez
 *   de complicar la busqueda con paginacion propia para este caso.
 * @param {(item:any) => void} [opts.onSeleccionar] - callback extra al elegir.
 * @returns {{ seleccionar(item), limpiar(), ocultar() }}
 */
function trailersysAutocomplete({ input, hidden, resultados, recurso, etiqueta, detalle, extraParams = {}, filtro, onSeleccionar }) {
  const escape = (value) => String(value ?? "").replace(/[&<>"']/g, (char) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
  }[char]));

  let timer;
  let actuales = [];

  function ocultar() {
    resultados.hidden = true;
    resultados.innerHTML = "";
    actuales = [];
  }

  function limpiar() {
    hidden.value = "";
  }

  function seleccionar(item) {
    hidden.value = item.id;
    input.value = etiqueta(item);
    ocultar();
    if (onSeleccionar) onSeleccionar(item);
  }

  function render(items) {
    actuales = items;
    resultados.innerHTML = items.length
      ? items.map((item, index) => `
        <div class="autocomplete-item" data-index="${index}">
          <span class="autocomplete-item-name">${escape(etiqueta(item))}</span>
          ${detalle ? `<span class="autocomplete-item-meta">${escape(detalle(item))}</span>` : ""}
        </div>`).join("")
      : '<div class="autocomplete-empty">Ninguna coincidencia.</div>';
    resultados.hidden = false;
  }

  async function buscar(query) {
    const params = typeof extraParams === "function" ? extraParams() : extraParams;
    try {
      const pagina = await trailersysPagedRequest(recurso, 0, 12, { ...params, search: query });
      // Las respuestas no llegan garantizadas en el mismo orden en que
      // salieron las peticiones: si la persona siguio escribiendo mientras
      // esta viajaba, puede llegar despues de una mas reciente y pisar
      // resultados validos con los de una busqueda vieja (ej. escribir
      // rapido "Comercial Andina" podia terminar mostrando "Ninguna
      // coincidencia" de una letra a medio escribir). Se descarta si el
      // input ya no coincide con lo que se pidio.
      if (input.value.trim() !== query) return;
      render(filtro ? pagina.content.filter(filtro) : pagina.content);
    } catch {
      if (input.value.trim() !== query) return;
      resultados.innerHTML = '<div class="autocomplete-empty">No se pudo buscar.</div>';
      resultados.hidden = false;
    }
  }

  input.addEventListener("input", () => {
    limpiar();
    const query = input.value.trim();
    clearTimeout(timer);
    if (!query) {
      ocultar();
      return;
    }
    timer = setTimeout(() => buscar(query), 250);
  });

  input.addEventListener("focus", () => {
    if (input.value.trim() && !hidden.value) buscar(input.value.trim());
  });

  // mousedown (no click) para que dispare antes que el blur del input.
  resultados.addEventListener("mousedown", (event) => {
    const item = event.target.closest(".autocomplete-item");
    if (!item) return;
    event.preventDefault();
    const elegido = actuales[Number(item.dataset.index)];
    if (elegido) seleccionar(elegido);
  });

  input.addEventListener("blur", () => setTimeout(ocultar, 150));

  return { seleccionar, limpiar, ocultar };
}

/**
 * Restringe un input de texto a solo digitos mientras se escribe o se pega
 * (telefono, cedula/RUC): borra cualquier caracter que no sea 0-9 en cuanto
 * aparece, en vez de dejar que se guarde con letras o simbolos y recien
 * avisar al enviar el formulario. No toca el valor si se precarga por
 * codigo (ej. al abrir un formulario de edicion), porque asignar
 * input.value = ... no dispara "input": solo actua sobre lo que la persona
 * realmente escribe o pega desde ese momento.
 *
 * @param {HTMLInputElement} input
 * @param {number} [maxLength] - longitud maxima opcional (ej. 10 para un
 *   celular ecuatoriano).
 */
function trailersysSoloDigitos(input, maxLength) {
  input.addEventListener("input", () => {
    const cursor = input.selectionStart;
    const limpio = input.value.replace(/\D/g, "");
    const recortado = maxLength ? limpio.slice(0, maxLength) : limpio;
    if (recortado !== input.value) {
      const diferencia = input.value.length - recortado.length;
      input.value = recortado;
      // Mantiene el cursor donde estaba en vez de mandarlo al final, para
      // no molestar si se está corrigiendo un caracter en medio del texto.
      if (cursor !== null) {
        const nuevaPos = Math.max(0, cursor - diferencia);
        input.setSelectionRange(nuevaPos, nuevaPos);
      }
    }
  });
}

/**
 * Secciones estandar de vehiculo/conductor/cliente y carga de un viaje
 * (recibe el shape ya denormalizado de ViajeResponse). Compartidas entre
 * la guia (trailersysShowGuide, que ademas agrega su propia seccion de
 * "Ruta y despacho") y el detalle "denso" que se muestra dentro de los
 * modales de Viajes, Seguimiento y Mis viajes (trailersysRenderViajeSecciones)
 * - antes esos modales solo mostraban 4 tarjetas de distancia/duracion/
 * salida/ETA y para ver que vehiculo o conductor era habia que cerrar el
 * modal y abrir la guia aparte.
 */
function trailersysViajeSecciones(viaje) {
  const peso = (kg) => kg == null ? null
    : `${Number(kg).toLocaleString("es-EC")} kg / ${(Number(kg) * 2.2046226218).toLocaleString("es-EC", { maximumFractionDigits: 2 })} lb`;
  return [
    { titulo: "Vehículo", icono: "bi-truck", campos: [
      ["Placa", viaje.vehiculoPlaca], ["Marca", viaje.vehiculoMarca], ["Modelo", viaje.vehiculoModelo],
      ["Tipo", viaje.vehiculoTipo], ["Año", viaje.vehiculoAnio], ["Color", viaje.vehiculoColor],
      ["Capacidad", peso(viaje.vehiculoCapacidad)],
    ] },
    { titulo: "Conductor", icono: "bi-person-badge", campos: [
      ["Nombre completo", viaje.conductorNombres], ["Identificación", viaje.conductorIdentificacion],
      ["Teléfono", viaje.conductorTelefono], ["Licencia", viaje.conductorLicenciaNumero],
      ["Categoría", viaje.conductorLicenciaCategoria], ["Vencimiento", viaje.conductorLicenciaVencimiento],
    ] },
    { titulo: "Cliente y carga", icono: "bi-box-seam", campos: [
      ["Cliente", viaje.clienteNombre],
      ["Mercancía", viaje.cargaDescripcion || (viaje.cargaId ? null : "Viaje sin carga asociada")],
      ["Tipo de carga", viaje.cargaTipo], ["Peso", peso(viaje.cargaPeso)],
      ["Observaciones", viaje.observaciones],
    ] },
  ];
}

/**
 * Pinta trailersysViajeSecciones() dentro de un contenedor, reusando la
 * misma marca/estilo .guia-section/.guia-fields que ya usa la guia (ver
 * css/modal.css) para que un vistazo rapido del detalle se vea igual de
 * prolijo sin tener que abrir la guia completa.
 */
function trailersysRenderViajeSecciones(container, viaje) {
  const escape = (value) => String(value ?? "").replace(/[&<>"']/g, (char) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  }[char]));
  const html = trailersysViajeSecciones(viaje)
    .map((seccion) => {
      const campos = seccion.campos.filter(([, valor]) => valor != null && valor !== "");
      if (!campos.length) return "";
      return `<section class="guia-section">
        <h4><i class="bi ${seccion.icono}"></i>${escape(seccion.titulo)}</h4>
        <div class="guia-fields">
          ${campos.map(([etiqueta, valor]) => `<div class="guia-field"><span>${escape(etiqueta)}</span><strong>${escape(valor)}</strong></div>`).join("")}
        </div>
      </section>`;
    })
    .filter(Boolean)
    .join("");
  container.innerHTML = html || '<p class="dashboard-empty">Sin información adicional.</p>';
}

/**
 * Mapa decorativo de Ecuador (Leaflet real, mismo mosaico de OpenStreetMap
 * que ya usan Viajes/Seguimiento/Mis viajes - una silueta dibujada a mano
 * no se veia como un mapa real), reutilizado en cada Dashboard
 * personalizado por rol que lo pida (Conductor, Supervisor, y el generico
 * de Administrador/Coordinador/Mantenimiento). Se guarda una instancia por
 * contenedor para no reinicializar Leaflet sobre el mismo div dos veces -
 * revienta con "Map container is already initialized" si se llama L.map()
 * de nuevo sobre el mismo elemento -, y la segunda vez en adelante (por
 * ejemplo al volver a activar el modulo Dashboard) solo se invalida el
 * tamaño.
 * @param {string} containerId - id del div donde va el mapa.
 */
const trailersysRenderEcuadorMap = (function () {
  const instancias = {};
  return function trailersysRenderEcuadorMap(containerId) {
    const container = document.getElementById(containerId);
    if (!container) return;
    if (typeof L === "undefined") {
      container.innerHTML = '<div class="route-map-placeholder"><i class="bi bi-wifi-off"></i><p>No se pudo cargar el mapa. Verifica la conexión a internet.</p></div>';
      return;
    }
    if (instancias[containerId]) {
      setTimeout(() => instancias[containerId].invalidateSize(), 100);
      return;
    }
    const mapa = L.map(container, { scrollWheelZoom: false }).setView([-1.55, -78.6], 6.3);
    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; colaboradores de OpenStreetMap",
      maxZoom: 18,
    }).addTo(mapa);

    // Un par de ciudades como referencia, nada mas - es decorativo, no una
    // ruta (esa vive en el mapa del detalle de cada viaje).
    [
      ["Quito", -0.1807, -78.4678, "var(--color-info)"],
      ["Guayaquil", -2.1894, -79.8891, "var(--color-warning)"],
      ["Cuenca", -2.9006, -79.0045, "var(--color-danger)"],
    ].forEach(([nombre, lat, lng, color]) => {
      L.circleMarker([lat, lng], { radius: 6, color, fillColor: color, fillOpacity: 1, weight: 2 })
        .addTo(mapa)
        .bindTooltip(nombre, { permanent: true, direction: "right", offset: [6, 0], className: "dashboard-map-tooltip" });
    });

    instancias[containerId] = mapa;
    setTimeout(() => mapa.invalidateSize(), 200);
  };
})();

/**
 * Anillo de progreso circular (SVG, sin libreria) para un solo porcentaje -
 * pensado para un indicador "de un vistazo" (ej. % de flota disponible, %
 * de licencias vigentes) en los Dashboards por rol. El valor siempre lo
 * calcula quien llama a partir de datos reales del backend, nunca se
 * inventa aqui.
 * @param {HTMLElement} container
 * @param {{valor:number, etiqueta:string, color?:string}} opts - valor 0-100.
 */
function trailersysRenderProgressRing(container, { valor, etiqueta, color = "var(--color-primary)" }) {
  const escape = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const pct = Number.isFinite(valor) ? Math.max(0, Math.min(100, valor)) : 0;
  const r = 42;
  const c = 2 * Math.PI * r;
  const dash = (pct / 100) * c;
  container.innerHTML = `
    <div class="progress-ring-wrap">
      <svg viewBox="0 0 100 100" class="progress-ring" role="img" aria-label="${escape(etiqueta)}: ${Math.round(pct)}%">
        <circle cx="50" cy="50" r="${r}" class="progress-ring-track"></circle>
        <circle cx="50" cy="50" r="${r}" class="progress-ring-fill" style="stroke:${color};stroke-dasharray:${dash.toFixed(1)} ${c.toFixed(1)}"></circle>
      </svg>
      <div class="progress-ring-center"><strong>${Math.round(pct)}%</strong></div>
    </div>
    <span class="progress-ring-label">${escape(etiqueta)}</span>`;
}

/**
 * Igual que trailersysRenderProgressRing, pero con el anillo dividido en
 * varios segmentos de colores (uno por categoria) en vez de un solo
 * porcentaje - para cuando "cuanto hay disponible" no alcanza y hace falta
 * ver tambien en que estado esta el resto (en ruta, en mantenimiento,
 * etc.), cada uno de un color distinto, con su leyenda debajo. El numero
 * grande al centro es el porcentaje de la primera categoria (la principal).
 * @param {HTMLElement} container
 * @param {[string, number, string][]} datos - [etiqueta, cantidad, color][].
 */
function trailersysRenderMultiRing(container, datos) {
  const escape = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const total = datos.reduce((sum, [, cantidad]) => sum + cantidad, 0);
  if (total === 0) {
    container.innerHTML = '<p class="dashboard-empty">Sin datos todavía.</p>';
    return;
  }
  const r = 42;
  const c = 2 * Math.PI * r;
  let acumulado = 0;
  const segmentos = datos
    .filter(([, cantidad]) => cantidad > 0)
    .map(([etiqueta, cantidad, color]) => {
      const pct = cantidad / total;
      const dashoffset = (-acumulado * c).toFixed(1);
      acumulado += pct;
      return `<circle cx="50" cy="50" r="${r}" class="progress-ring-segment" style="stroke:${color};stroke-dasharray:${(pct * c).toFixed(1)} ${c.toFixed(1)};stroke-dashoffset:${dashoffset}"><title>${escape(etiqueta)}: ${cantidad}</title></circle>`;
    })
    .join("");
  const pctPrincipal = Math.round((datos[0][1] / total) * 100);
  container.innerHTML = `
    <div class="dashboard-donut-wrap">
      <div class="progress-ring-wrap">
        <svg viewBox="0 0 100 100" class="progress-ring" role="img" aria-label="${escape(datos[0][0])}: ${pctPrincipal}%">
          <circle cx="50" cy="50" r="${r}" class="progress-ring-track"></circle>
          ${segmentos}
        </svg>
        <div class="progress-ring-center"><strong>${pctPrincipal}%</strong></div>
      </div>
      <div class="dashboard-donut-legend">
        ${datos.map(([etiqueta, cantidad, color]) => `
          <div class="dashboard-donut-legend-item">
            <span class="dashboard-donut-dot" style="background:${color}"></span>
            <span>${escape(etiqueta)}</span>
            <strong>${cantidad}</strong>
          </div>`).join("")}
      </div>
    </div>`;
}

/**
 * Grafica de area con linea suavizada (SVG, sin libreria) para una
 * tendencia a lo largo del tiempo - mismo espiritu que el donut/barras en
 * CSS puro que ya usaba el Dashboard, pero con una curva suave (tecnica de
 * suavizado por punto medio: cada segmento es una curva cuadratica hacia
 * el punto medio del siguiente, en vez de una linea recta entre puntos).
 * @param {HTMLElement} container
 * @param {{label:string, value:number}[]} puntos
 * @param {{color?:string}} [opts]
 */
function trailersysRenderAreaChart(container, puntos, { color = "var(--color-primary)", formato } = {}) {
  // Linea + area con puntos redondos. El SVG se estira a lo ancho
  // (preserveAspectRatio="none"), asi que los puntos y los valores van como
  // HTML encima: si fueran <circle> se verian como ovalos aplastados.
  const escape = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const fmt = formato || ((v) => Number(v || 0).toLocaleString("es-EC"));
  if (!puntos.length) {
    container.innerHTML = '<p class="dashboard-empty">Sin datos todavía.</p>';
    return;
  }
  const max = Math.max(1, ...puntos.map((p) => Number(p.value) || 0));
  const coords = puntos.map((p, i) => ({
    x: puntos.length > 1 ? (i / (puntos.length - 1)) * 100 : 50,
    y: 92 - ((Number(p.value) || 0) / max) * 78,
  }));
  // Curva que pasa por cada punto sin pasarse por arriba ni por abajo:
  // controles a mitad de camino en X, a la altura de cada punto.
  let linea = `M ${coords[0].x.toFixed(2)},${coords[0].y.toFixed(2)}`;
  for (let i = 1; i < coords.length; i++) {
    const a = coords[i - 1], b = coords[i], mx = (a.x + b.x) / 2;
    linea += ` C ${mx.toFixed(2)},${a.y.toFixed(2)} ${mx.toFixed(2)},${b.y.toFixed(2)} ${b.x.toFixed(2)},${b.y.toFixed(2)}`;
  }
  const area = `${linea} L ${coords[coords.length - 1].x.toFixed(2)},100 L ${coords[0].x.toFixed(2)},100 Z`;
  const gradId = `areaGrad${Math.random().toString(36).slice(2, 9)}`;
  const iMax = puntos.reduce((im, p, i) => ((Number(p.value) || 0) > (Number(puntos[im].value) || 0) ? i : im), 0);
  const cada = puntos.length > 12 ? Math.ceil(puntos.length / 8) : 1;

  container.innerHTML = `
    <div class="area-chart">
      <svg viewBox="0 0 100 100" preserveAspectRatio="none" class="area-chart-svg" aria-hidden="true">
        <defs>
          <linearGradient id="${gradId}" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="${color}" stop-opacity="0.30"></stop>
            <stop offset="100%" stop-color="${color}" stop-opacity="0"></stop>
          </linearGradient>
        </defs>
        ${[14, 40, 66, 92].map((y) => `<line x1="0" x2="100" y1="${y}" y2="${y}" class="area-chart-grid" vector-effect="non-scaling-stroke"></line>`).join("")}
        <path d="${area}" fill="url(#${gradId})" stroke="none"></path>
        <path d="${linea}" fill="none" stroke="${color}" stroke-width="2.2" vector-effect="non-scaling-stroke" stroke-linecap="round"></path>
      </svg>
      ${coords.map((c, i) => `<span class="area-chart-dot${i === iMax && puntos[i].value > 0 ? " is-max" : ""}" style="left:${c.x}%;top:${c.y}%;--c:${color}" tabindex="0"
          title="${escape(puntos[i].label)}: ${escape(fmt(puntos[i].value))}"><b>${escape(fmt(puntos[i].value))}</b></span>`).join("")}
    </div>
    <div class="area-chart-labels">${puntos.map((p, i) => `<span>${i % cada === 0 || i === puntos.length - 1 ? escape(p.label) : ""}</span>`).join("")}</div>`;
}

const trailersysShowGuide = (function () {
  const overlay = document.getElementById("guiaModalOverlay");
  const titleEl = document.getElementById("guiaModalTitle");
  const contentEl = document.getElementById("guiaModalContent");
  const closeBtn = document.getElementById("guiaModalClose");
  const closeFooterBtn = document.getElementById("guiaModalCerrarBtn");
  const printBtn = document.getElementById("guiaModalImprimir");

  const escapeHtml = (value) => String(value ?? "—").replace(/[&<>"']/g, (char) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  }[char]));

  function close() { trailersysCloseModal(overlay); }
  closeBtn.addEventListener("click", close);
  closeFooterBtn.addEventListener("click", close);
  printBtn.addEventListener("click", () => window.print());
  overlay.addEventListener("click", (event) => { if (event.target === overlay) close(); });

  return function trailersysShowGuide({ tipo, codigo, id, estado, secciones }) {
    const prefijo = codigo || (tipo === "Viaje" ? "VIA" : "CAR");
    const numero = `GUIA-${prefijo}-${String(id).padStart(6, "0")}`;
    titleEl.textContent = `Guía de ${tipo.toLowerCase()} ${numero}`;
    contentEl.innerHTML = `
      <div class="guia-summary">
        <div><span>Número de guía</span><strong>${escapeHtml(numero)}</strong></div>
        <div><span>Fecha de emisión</span><strong>${escapeHtml(new Date().toLocaleString("es-EC"))}</strong></div>
        <div><span>Estado</span><strong>${escapeHtml(estado)}</strong></div>
      </div>
      ${secciones.map((seccion) => `
        <section class="guia-section">
          <h4><i class="bi ${escapeHtml(seccion.icono || "bi-list-check")}"></i>${escapeHtml(seccion.titulo)}</h4>
          <div class="guia-fields">
            ${seccion.campos.map(([etiqueta, valor]) => `
              <div class="guia-field"><span>${escapeHtml(etiqueta)}</span><strong>${escapeHtml(valor || "—")}</strong></div>
            `).join("")}
          </div>
        </section>
      `).join("")}
      <div class="guia-signatures">
        <div><span>Firma del responsable de despacho</span></div>
        <div><span>Firma del conductor</span></div>
        <div><span>Firma de recepción</span></div>
      </div>`;
    trailersysOpenModal(overlay);
  };
})();

/**
 * Campos numericos sin negativos (los que tienen min="0" o mayor): no
 * dejan escribir "-", "+" ni la "e" de notacion cientifica, y si se pega
 * un valor negativo le quitan el signo. Los que tienen step="1" (enteros,
 * como kilometraje o dias de credito) tampoco aceptan punto ni coma.
 * Se aplica a todo el documento, incluidos los campos que se crean
 * despues (lineas de la factura, formulario de pago).
 */
(function trailersysNumerosSinNegativos() {
  const aplica = (el) => el instanceof HTMLInputElement && el.type === "number"
    && el.hasAttribute("min") && Number(el.min) >= 0;
  document.addEventListener("keydown", (e) => {
    const el = e.target;
    if (!aplica(el) || e.ctrlKey || e.metaKey) return;
    const entero = el.getAttribute("step") === "1";
    if (["-", "+", "e", "E"].includes(e.key) || (entero && [".", ","].includes(e.key))) e.preventDefault();
  }, true);
  document.addEventListener("input", (e) => {
    const el = e.target;
    if (!aplica(el)) return;
    if (el.value.startsWith("-")) el.value = el.value.slice(1);
  }, true);
  document.addEventListener("paste", (e) => {
    const el = e.target;
    if (!aplica(el)) return;
    const texto = (e.clipboardData || window.clipboardData)?.getData("text") || "";
    const limpio = texto.replace(/[^\d.,]/g, "").replace(",", ".");
    if (limpio !== texto) {
      e.preventDefault();
      el.value = limpio;
      el.dispatchEvent(new Event("input", { bubbles: true }));
    }
  }, true);
})();

// ---------- Piezas comunes de los dashboards por rol ----------
// Mismo encabezado verde e indicadores con icono que el Dashboard de
// Administrador (clases dash-hero / dash-stat de css/dashboard.css), para
// que Coordinador, Supervisor, Mantenimiento, Conductor y Cliente se vean
// igual sin copiar el HTML en cada archivo.
function trailersysModuloVisible(modulo) {
  const link = document.querySelector(`.nav-link[data-module="${modulo}"]`);
  return link && !link.hidden ? link : null;
}

function trailersysIrAModulo(modulo) {
  const link = trailersysModuloVisible(modulo);
  if (link) link.click();
  return Boolean(link);
}

function trailersysSaludoHora() {
  const h = new Date().getHours();
  return h >= 5 && h < 12 ? "Buenos días" : h >= 12 && h < 19 ? "Buenas tardes" : "Buenas noches";
}

function trailersysFechaLarga() {
  const f = new Date().toLocaleDateString("es-EC", { weekday: "long", day: "numeric", month: "long", year: "numeric" });
  return f.charAt(0).toUpperCase() + f.slice(1);
}

// acciones: [{ icono, texto, modulo?, onClick?, primario?, id? }] - una accion
// con modulo solo se muestra si el rol tiene ese modulo en el menu.
function trailersysRenderHero(el, { kicker, titulo, texto, live, acciones = [] }) {
  const e = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const visibles = acciones.filter((a) => !a.modulo || trailersysModuloVisible(a.modulo));
  el.classList.add("dash-hero");
  el.innerHTML = `
    <div class="dash-hero-text">
      <span class="dash-hero-saludo">${e(kicker)}</span>
      <h1>${e(titulo)}</h1>
      <p><span>${e(texto)}</span>${live ? `<span class="dash-hero-live${live.tono ? ` is-${e(live.tono)}` : ""}"><span class="dash-live-dot"></span><span>${e(live.texto)}</span></span>` : ""}</p>
    </div>
    <div class="dash-hero-actions">${visibles.map((a, i) => `<button type="button" class="dash-hero-btn${a.primario ? " mod-hero-primary" : ""}" data-i="${i}"${a.id ? ` id="${e(a.id)}"` : ""}><i class="bi ${e(a.icono)}"></i> ${e(a.texto)}</button>`).join("")}</div>`;
  el.querySelectorAll(".dash-hero-btn").forEach((btn) => {
    const a = visibles[Number(btn.dataset.i)];
    btn.addEventListener("click", () => (a.onClick ? a.onClick() : trailersysIrAModulo(a.modulo)));
  });
}

// items: [{ icono, valor, etiqueta, detalle?, tono, modulo?, onClick?, alerta?, formato? }]
function trailersysRenderStats(el, items) {
  const e = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const reducir = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  el.classList.add("stats-row", "dash-stats");
  el.innerHTML = items.map((it, i) => {
    const navegable = Boolean(it.onClick || (it.modulo && trailersysModuloVisible(it.modulo)));
    const tag = navegable ? 'button type="button"' : "div";
    const fin = navegable ? "button" : "div";
    const fmt = it.formato || ((v) => Number(v || 0).toLocaleString("es-EC"));
    return `<${tag} class="stat-card dash-stat tone-${e(it.tono || "teal")}${it.alerta ? " is-alert" : ""}" data-i="${i}" style="--i:${i}">
        <div class="stat-card-icon"><i class="bi ${e(it.icono)}"></i></div>
        <div><div class="stat-card-value" data-i="${i}">${reducir || typeof it.valor !== "number" ? e(fmt(it.valor)) : e(fmt(0))}</div><div class="stat-card-label">${e(it.etiqueta)}</div>${it.detalle ? `<div class="stat-card-detail">${e(it.detalle)}</div>` : ""}</div>
        ${navegable ? '<i class="bi bi-arrow-right-short dash-stat-go"></i>' : ""}
      </${fin}>`;
  }).join("");
  el.querySelectorAll("button.dash-stat").forEach((btn) => {
    const it = items[Number(btn.dataset.i)];
    btn.addEventListener("click", () => (it.onClick ? it.onClick() : trailersysIrAModulo(it.modulo)));
  });
  if (reducir) return;
  el.querySelectorAll(".stat-card-value").forEach((v) => {
    const it = items[Number(v.dataset.i)];
    if (typeof it.valor !== "number" || it.valor <= 0) return;
    const fmt = it.formato || ((x) => Number(x || 0).toLocaleString("es-EC"));
    const inicio = performance.now();
    const paso = (ahora) => {
      const t = Math.min(1, (ahora - inicio) / 800);
      const val = it.valor * (1 - Math.pow(1 - t, 3));
      v.textContent = fmt(Number.isInteger(it.valor) ? Math.round(val) : val);
      if (t < 1) requestAnimationFrame(paso);
    };
    requestAnimationFrame(paso);
  });
}
