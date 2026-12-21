/**
 * Panel "Pendientes de hoy" del Dashboard general (GET /dashboard/pendientes).
 * Cada rol ve las pestañas de su trabajo diario:
 *  - Coordinador: cargas por asignar (crear el viaje con camion y conductor)
 *    y viajes atrasados.
 *  - Supervisor: entregas por validar y viajes atrasados.
 *  - Administrador: las tres.
 * Los botones llevan al modulo que corresponde y abren directamente el
 * viaje o el formulario (eventos que escuchan seguimiento.js y viajes.js).
 */
(function () {
  const session = trailersysGetSession();
  const PESTANAS_POR_ROL = {
    administrador: ["porValidar", "atrasados", "cargas"],
    coordinador: ["cargas", "atrasados"],
    supervisor: ["porValidar", "atrasados"],
  };
  const pestanasRol = PESTANAS_POR_ROL[session?.role];
  const panel = document.getElementById("dashPendientes");
  if (!pestanasRol || !panel) return;

  const $ = (id) => document.getElementById(id);
  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const num = (v) => Number(v || 0).toLocaleString("es-EC");

  const PESTANAS = {
    porValidar: { titulo: "Entregas por validar", icono: "bi-patch-check", total: "porValidarTotal", lista: "porValidar" },
    atrasados: { titulo: "Viajes atrasados", icono: "bi-hourglass-split", total: "atrasadosTotal", lista: "atrasados" },
    cargas: { titulo: "Cargas por asignar", icono: "bi-box-seam", total: "cargasPorAsignarTotal", lista: "cargasPorAsignar" },
  };

  let datos = null;
  let actual = pestanasRol[0];

  function duracion(min) {
    const m = Math.max(0, Number(min) || 0);
    if (m < 60) return `${m} min`;
    const h = Math.round(m / 60);
    if (h < 48) return `${h} h`;
    const d = Math.round(h / 24);
    return d < 60 ? `${d} días` : `${Math.round(d / 30)} meses`;
  }

  function fechaCorta(iso) {
    if (!iso) return "";
    return new Date(iso).toLocaleDateString("es-EC", { day: "2-digit", month: "short" }).replace(".", "");
  }

  function filaViaje(v, tipo) {
    const espera = tipo === "porValidar"
      ? `<span class="badge ${v.minutos > 24 * 60 ? "badge-warning" : "badge-info"}">Espera ${duracion(v.minutos)}</span>`
      : `<span class="badge badge-danger">${duracion(v.minutos)} de atraso</span>`;
    const boton = tipo === "porValidar" && ["supervisor", "administrador"].includes(session.role)
      ? '<i class="bi bi-patch-check"></i> Revisar y validar'
      : '<i class="bi bi-geo-alt"></i> Ver en seguimiento';
    return `<div class="dash-pend-item">
        <div class="dash-pend-icon tone-${tipo === "porValidar" ? "amber" : "red"}"><i class="bi ${PESTANAS[tipo].icono}"></i></div>
        <div class="dash-pend-info">
          <strong>#${v.id} · ${esc(v.origen)} <i class="bi bi-arrow-right"></i> ${esc(v.destino)}</strong>
          <span><i class="bi bi-truck"></i> ${esc(v.placa)} · <i class="bi bi-person"></i> ${esc(v.conductor)} · <i class="bi bi-building"></i> ${esc(v.cliente)}</span>
        </div>
        ${espera}
        <button type="button" class="btn btn-ghost btn-sm" data-viaje="${v.id}">${boton}</button>
      </div>`;
  }

  function filaCarga(c) {
    const kg = `${num(c.peso)} kg`;
    const desde = c.fechaCreacion ? `<span class="badge badge-info">Desde ${fechaCorta(c.fechaCreacion)}</span>` : "";
    return `<div class="dash-pend-item">
        <div class="dash-pend-icon tone-teal"><i class="bi bi-box-seam"></i></div>
        <div class="dash-pend-info">
          <strong>#${c.id} · ${esc(c.descripcion)}</strong>
          <span><i class="bi bi-building"></i> ${esc(c.cliente)} · ${esc(c.origen)} <i class="bi bi-arrow-right"></i> ${esc(c.destino)} · ${kg}</span>
        </div>
        ${desde}
        <button type="button" class="btn btn-primary btn-sm" data-carga="${c.id}"><i class="bi bi-plus-lg"></i> Crear viaje</button>
      </div>`;
  }

  function vacio(tipo) {
    const textos = {
      porValidar: "No hay entregas esperando validación.",
      atrasados: "Ningún viaje en curso va atrasado.",
      cargas: "Todas las cargas tienen viaje asignado.",
    };
    return `<div class="alerts-empty"><i class="bi bi-check-circle"></i>${textos[tipo]}</div>`;
  }

  function render() {
    if (!datos) return;
    $("dashPendTabs").innerHTML = pestanasRol.map((p) => {
      const n = datos[PESTANAS[p].total] || 0;
      return `<button type="button" role="tab" data-p="${p}" class="${p === actual ? "active" : ""}" aria-selected="${p === actual}">${PESTANAS[p].titulo}${n ? ` <span class="dash-pend-count">${num(n)}</span>` : ""}</button>`;
    }).join("");

    const def = PESTANAS[actual];
    const filas = datos[def.lista] || [];
    const total = datos[def.total] || 0;
    let html = filas.length
      ? filas.map((f) => (actual === "cargas" ? filaCarga(f) : filaViaje(f, actual))).join("")
      : vacio(actual);
    if (total > filas.length) {
      const modulo = actual === "cargas" ? "cargas" : "seguimiento";
      html += `<button type="button" class="dash-pend-mas" data-goto="${modulo}">Ver los ${num(total)} en ${actual === "cargas" ? "Cargas" : "Seguimiento"} <i class="bi bi-arrow-right"></i></button>`;
    }
    $("dashPendLista").innerHTML = html;

    const urgentes = pestanasRol.reduce((s, p) => s + (datos[PESTANAS[p].total] || 0), 0);
    $("dashPendResumen").textContent = urgentes
      ? `${num(urgentes)} ${urgentes === 1 ? "tarea espera" : "tareas esperan"} tu atención`
      : "Todo al día";
  }

  $("dashPendTabs").addEventListener("click", (e) => {
    const b = e.target.closest("button[data-p]");
    if (!b) return;
    actual = b.dataset.p;
    render();
  });

  $("dashPendLista").addEventListener("click", (e) => {
    const bv = e.target.closest("button[data-viaje]");
    const bc = e.target.closest("button[data-carga]");
    const bm = e.target.closest("button[data-goto]");
    if (bv) {
      if (trailersysIrAModulo("seguimiento")) {
        window.dispatchEvent(new CustomEvent("trailersys:abrir-viaje-seguimiento", { detail: { id: Number(bv.dataset.viaje) } }));
      }
    } else if (bc) {
      const carga = (datos.cargasPorAsignar || []).find((c) => String(c.id) === bc.dataset.carga);
      if (trailersysIrAModulo("viajes")) {
        window.dispatchEvent(new CustomEvent("trailersys:nuevo-viaje-desde-carga", { detail: { carga } }));
      }
    } else if (bm) {
      trailersysIrAModulo(bm.dataset.goto);
    }
  });

  async function cargar() {
    try {
      datos = await trailersysApiRequest("GET", "/dashboard/pendientes");
      panel.hidden = false;
      // Abre en la primera pestaña que tenga algo, si la actual esta vacia.
      if (!(datos[PESTANAS[actual].total] > 0)) {
        actual = pestanasRol.find((p) => datos[PESTANAS[p].total] > 0) || actual;
      }
      render();
    } catch (error) {
      panel.hidden = false;
      $("dashPendLista").innerHTML = `<div class="dashboard-empty">${esc(error.message || "No se pudieron cargar los pendientes.")}</div>`;
    }
  }

  window.addEventListener("trailersys:module-activated", (e) => { if (e.detail?.module === "dashboard") cargar(); });
  window.addEventListener("trailersys:data-changed", (e) => { if (["viajes", "cargas"].includes(e.detail?.resource)) cargar(); });
})();
