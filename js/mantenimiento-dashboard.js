/**
 * Dashboard del Responsable de Mantenimiento: lo que toca hoy y esta semana.
 *  - Encabezado verde con accesos (registrar servicio, mantenimientos,
 *    vehiculos) e indicadores con icono, igual que el Dashboard general.
 *  - Agenda del taller: vehiculos con el servicio vencido y los que vencen
 *    en los proximos 7 dias, con "Registrar servicio" (abre el formulario de
 *    Mantenimientos con el vehiculo ya elegido) y su ficha.
 *  - Gasto por mes (preventivo/correctivo), vehiculos con mas gasto, por
 *    tipo y la tendencia de servicios.
 * Datos: GET /mantenimientos/resumen, /mantenimientos/reportes,
 * /mantenimientos/reportes/tendencia y /dashboard/disponibilidad. Su cuenta
 * y foto de perfil pasaron a Configuracion.
 */
(function () {
  const session = trailersysGetSession();
  if (session?.role !== "mantenimiento") return;

  const $ = (id) => document.getElementById(id);
  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const num = (v) => Number(v || 0).toLocaleString("es-EC");
  const dinero = (v) => `$${Number(v || 0).toLocaleString("es-EC", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
  const dineroCorto = (v) => {
    const n = Number(v || 0);
    if (n >= 1e6) return `$${(n / 1e6).toLocaleString("es-EC", { maximumFractionDigits: 1 })} M`;
    if (n >= 1e4) return `$${(n / 1e3).toLocaleString("es-EC", { maximumFractionDigits: 1 })} mil`;
    return `$${n.toLocaleString("es-EC", { maximumFractionDigits: 0 })}`;
  };

  $("dashboardGenericView").hidden = true;
  $("dashboardMantenimientoView").hidden = false;

  let resumen = null;
  let pestana = "vencidos";

  function nuevoServicio(vehiculo) {
    if (trailersysIrAModulo("mantenimientos")) {
      window.dispatchEvent(new CustomEvent("trailersys:nuevo-mantenimiento", { detail: { vehiculo } }));
    }
  }

  function renderHero(r) {
    const nombre = (session.nombre || session.username || "").split(" ")[0];
    trailersysRenderHero($("mantenimientoHero"), {
      kicker: `${trailersysSaludoHora()}, ${nombre}`,
      titulo: "Taller y mantenimiento",
      texto: trailersysFechaLarga(),
      live: r
        ? (r.vencidos > 0
          ? { texto: `${num(r.vencidos)} ${r.vencidos === 1 ? "servicio vencido" : "servicios vencidos"}`, tono: "danger" }
          : { texto: "Flota al día" })
        : null,
      acciones: [
        { icono: "bi-plus-lg", texto: "Registrar servicio", primario: true, onClick: () => nuevoServicio(null) },
        { icono: "bi-tools", texto: "Mantenimientos", modulo: "mantenimientos" },
        { icono: "bi-truck", texto: "Vehículos", modulo: "vehiculos" },
      ],
    });
  }

  function renderStats(r, disp) {
    trailersysRenderStats($("mantenimientoStats"), [
      { icono: "bi-exclamation-octagon", valor: r.vencidos, etiqueta: "Servicios vencidos", tono: "red", alerta: r.vencidos > 0, onClick: () => cambiarPestana("vencidos") },
      { icono: "bi-calendar-week", valor: r.proximos7, etiqueta: "Vencen esta semana", tono: "amber", alerta: r.proximos7 > 0, onClick: () => cambiarPestana("semana") },
      { icono: "bi-calendar3", valor: r.proximos30, etiqueta: "Próximos 30 días", tono: "sky", modulo: "mantenimientos" },
      { icono: "bi-check-circle", valor: r.alDia, etiqueta: "Al día", tono: "green", modulo: "vehiculos" },
      { icono: "bi-wrench-adjustable", valor: disp ? disp.vehiculosMantenimiento : 0, etiqueta: "En taller ahora", tono: "violet", modulo: "vehiculos" },
      { icono: "bi-cash-coin", valor: r.gastoMes, etiqueta: "Gasto del mes", detalle: `${num(r.registrosMes)} ${r.registrosMes === 1 ? "servicio" : "servicios"}`, tono: "teal", formato: dineroCorto, modulo: "mantenimientos" },
    ]);
  }

  // --- Agenda: vencidos (los mas recientes primero) y esta semana ---
  function diasHasta(fecha) {
    const hoy = new Date(); hoy.setHours(0, 0, 0, 0);
    const f = new Date(`${fecha}T00:00:00`);
    return Math.round((f - hoy) / 86400000);
  }

  function etiquetaDias(d) {
    if (d < 0) return { texto: d === -1 ? "Venció ayer" : `Vencido hace ${num(-d)} días`, clase: "badge-danger" };
    if (d === 0) return { texto: "Vence hoy", clase: "badge-warning" };
    if (d === 1) return { texto: "Vence mañana", clase: "badge-warning" };
    return { texto: `En ${d} días`, clase: "badge-info" };
  }

  function renderAgenda() {
    if (!resumen) return;
    document.querySelectorAll("#mantenimientoAgendaTabs button").forEach((b) => {
      const n = b.dataset.tab === "vencidos" ? resumen.vencidos : resumen.proximos7;
      b.classList.toggle("active", b.dataset.tab === pestana);
      b.innerHTML = `${b.dataset.tab === "vencidos" ? "Vencidos" : "Esta semana"}${n ? ` <span class="dash-pend-count">${num(n)}</span>` : ""}`;
    });
    const lista = pestana === "vencidos" ? resumen.vencidosRecientes : resumen.estaSemana;
    const total = pestana === "vencidos" ? resumen.vencidos : resumen.proximos7;
    $("mantenimientoAgendaResumen").textContent = pestana === "vencidos"
      ? "Vehículos que ya pasaron su fecha de servicio"
      : "Servicios que vencen en los próximos 7 días";

    let html = lista.length
      ? lista.map((s, i) => {
          const d = etiquetaDias(diasHasta(s.proximoServicio));
          const fecha = new Date(`${s.proximoServicio}T00:00:00`).toLocaleDateString("es-EC", { day: "2-digit", month: "short", year: "numeric" });
          return `<div class="dash-pend-item">
              <div class="dash-pend-icon tone-${diasHasta(s.proximoServicio) < 0 ? "red" : "amber"}"><i class="bi bi-truck"></i></div>
              <div class="dash-pend-info">
                <strong><button type="button" class="link-btn" data-ficha="vehiculo" data-id="${s.vehiculoId}">${esc(s.placa)}</button> · ${esc(s.marca)} ${esc(s.modelo)}</strong>
                <span><i class="bi bi-calendar-event"></i> Próximo servicio: ${esc(fecha)} · ${esc(s.estadoVehiculo)}</span>
              </div>
              <span class="badge ${d.clase}">${esc(d.texto)}</span>
              <button type="button" class="btn btn-primary btn-sm" data-i="${i}"><i class="bi bi-wrench"></i> Registrar servicio</button>
            </div>`;
        }).join("")
      : `<div class="alerts-empty"><i class="bi bi-check-circle"></i>${pestana === "vencidos" ? "No hay servicios vencidos." : "Nada vence esta semana."}</div>`;
    if (total > lista.length) {
      html += `<button type="button" class="dash-pend-mas" data-goto="mantenimientos">Ver los ${num(total)} en Mantenimientos <i class="bi bi-arrow-right"></i></button>`;
    }
    $("mantenimientoAgenda").innerHTML = html;
  }

  function cambiarPestana(p) {
    pestana = p;
    renderAgenda();
    $("mantenimientoAgenda").scrollIntoView({ behavior: "smooth", block: "nearest" });
  }

  $("mantenimientoAgendaTabs").addEventListener("click", (e) => {
    const b = e.target.closest("button[data-tab]");
    if (b) { pestana = b.dataset.tab; renderAgenda(); }
  });

  $("mantenimientoAgenda").addEventListener("click", (e) => {
    const b = e.target.closest("button[data-i]");
    if (b) {
      const lista = pestana === "vencidos" ? resumen.vencidosRecientes : resumen.estaSemana;
      const s = lista[Number(b.dataset.i)];
      if (s) nuevoServicio({ id: s.vehiculoId, placa: s.placa, marca: s.marca, modelo: s.modelo, estado: s.estadoVehiculo });
      return;
    }
    const g = e.target.closest("button[data-goto]");
    if (g) trailersysIrAModulo(g.dataset.goto);
  });

  // --- Graficas ---
  function renderDonut(datos) {
    const total = datos.reduce((s, [, n]) => s + n, 0);
    const donut = $("mantenimientoTipoDonut");
    const legend = $("mantenimientoTipoLegend");
    if (total === 0) {
      donut.style.background = "var(--color-border, #e5e5e5)";
      legend.innerHTML = '<p class="dashboard-empty">Todavía no hay mantenimientos registrados.</p>';
      return;
    }
    let acumulado = 0;
    donut.style.background = `conic-gradient(${datos.filter(([, n]) => n > 0).map(([, n, color]) => {
      const inicio = (acumulado / total) * 360; acumulado += n;
      return `${color} ${inicio}deg ${(acumulado / total) * 360}deg`;
    }).join(", ")})`;
    legend.innerHTML = datos.map(([etiqueta, n, color]) => `
      <div class="dashboard-donut-legend-item">
        <span class="dashboard-donut-dot" style="background:${color}"></span>
        <span>${esc(etiqueta)}</span>
        <strong>${num(n)} <small>(${Math.round((n / total) * 100)}%)</small></strong>
      </div>`).join("");
  }

  // Barras apiladas preventivo/correctivo por mes, en HTML (sin libreria).
  function renderGasto(meses) {
    const cont = $("mantenimientoGastoChart");
    const totales = meses.map((m) => m.preventivo + m.correctivo);
    const max = Math.max(1, ...totales);
    $("mantenimientoGastoTotal").textContent = `${dinero(totales.reduce((a, b) => a + b, 0))} en ${meses.length} meses`;
    if (!totales.some((t) => t > 0)) {
      cont.innerHTML = '<p class="dashboard-empty">Todavía no hay gastos registrados.</p>';
      return;
    }
    cont.innerHTML = meses.map((m, i) => `
      <div class="mant-barra" title="${esc(m.etiqueta)}: ${dinero(totales[i])} (preventivo ${dinero(m.preventivo)}, correctivo ${dinero(m.correctivo)})">
        <span class="mant-barra-valor">${dineroCorto(totales[i])}</span>
        <div class="mant-barra-col" style="height:${Math.max(2, (totales[i] / max) * 100)}%">
          <span style="flex:${m.correctivo};background:#e0803a"></span>
          <span style="flex:${m.preventivo};background:#4f8f52"></span>
        </div>
        <span class="mant-barra-mes">${esc(m.etiqueta)}</span>
      </div>`).join("");
  }

  function renderCostos(lista) {
    const cont = $("mantenimientoCostos");
    const max = Math.max(1, ...lista.map((v) => Number(v.costo) || 0));
    cont.innerHTML = lista.length
      ? lista.slice(0, 5).map((v) => `
        <div class="dash-rank-item">
          <div class="dash-rank-top">
            <span class="dash-rank-name">${esc(v.placa)}</span>
            <strong>${dinero(v.costo)}</strong>
          </div>
          <div class="dash-rank-bar"><span style="width:${(Number(v.costo) / max) * 100}%"></span></div>
          <small>${num(v.cantidad)} servicio${v.cantidad === 1 ? "" : "s"}</small>
        </div>`).join("")
      : '<div class="dashboard-empty">Todavía no hay mantenimientos registrados.</div>';
  }

  async function cargar() {
    renderHero(resumen);
    try {
      const [r, reporte, disp] = await Promise.all([
        trailersysApiRequest("GET", "/mantenimientos/resumen"),
        trailersysApiRequest("GET", "/mantenimientos/reportes"),
        trailersysApiRequest("GET", "/dashboard/disponibilidad").catch(() => null),
      ]);
      resumen = r;
      renderHero(r);
      renderStats(r, disp);
      renderAgenda();

      // "Al dia" se cuenta por vehiculo (su proximo servicio es el del ultimo
      // registro), igual que el Dashboard general y Mantenimientos.
      const conPlan = r.vencidos + r.proximos30 + r.alDia;
      trailersysRenderProgressRing($("mantenimientoAlDiaRing"), {
        valor: conPlan > 0 ? ((conPlan - r.vencidos) / conPlan) * 100 : 0,
        etiqueta: "De los vehículos con plan de servicio",
        color: "var(--color-success)",
      });
      $("mantenimientoSinPlan").textContent = r.sinProgramar
        ? `${num(r.sinProgramar)} vehículos sin próximo servicio programado`
        : "Todos los vehículos tienen su próximo servicio programado";

      renderDonut([["Preventivo", reporte.preventivos, "#4f8f52"], ["Correctivo", reporte.correctivos, "#e0803a"]]);
      renderGasto(r.gastoPorMes || []);
      renderCostos(reporte.costosPorVehiculo || []);

      const tendencia = await trailersysApiRequest("GET", "/mantenimientos/reportes/tendencia");
      trailersysRenderAreaChart($("mantenimientoTendenciaChart"),
        tendencia.mantenimientosPorMes.map((p) => ({ label: p.etiqueta, value: p.cantidad })),
        { color: "var(--color-primary)" });
    } catch (error) {
      $("mantenimientoAgenda").innerHTML = `<div class="dashboard-empty">${esc(error.message || "No se pudo cargar el resumen.")}</div>`;
    }
  }

  window.addEventListener("trailersys:module-activated", (e) => { if (e.detail?.module === "dashboard") cargar(); });
  window.addEventListener("trailersys:data-changed", (e) => { if (e.detail?.resource === "mantenimientos") cargar(); });
})();
