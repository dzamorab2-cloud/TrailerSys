/*
 * Cabecera de la pantalla de Mantenimientos (GET /mantenimientos/resumen):
 * indicadores por vehiculo, "lo que toca esta semana" y gasto por mes.
 * Al hacer clic en un vehiculo de la agenda se busca en los registros.
 */
(function () {
  if (!["administrador", "mantenimiento"].includes(trailersysGetSession()?.role)) return;
  const UI = trailersysModUI;
  const $ = (id) => document.getElementById(id);
  const statsEl = $("mantResumenStats");
  if (!statsEl) return;
  let ultimo = null;
  let combustibleMes = null; // gasto de combustible por mes (js/combustible.js)

  function diaCorto(iso) {
    const dias = UI.diasHasta(iso);
    if (dias === 0) return "Hoy";
    if (dias === 1) return "Mañana";
    if (dias < 0) return `Hace ${UI.numero(-dias)} d`;
    const d = new Date(`${iso}T00:00:00`);
    return d.toLocaleDateString("es-EC", { weekday: "short", day: "numeric" }).replace(".", "");
  }

  function item(s, vencido) {
    return `<button type="button" class="mt-item${vencido ? " is-late" : ""}" data-placa="${UI.esc(s.placa)}" title="Ver los registros de ${UI.esc(s.placa)}">
        <span class="mt-day">${UI.esc(diaCorto(s.proximoServicio))}</span>
        <span class="mt-veh"><strong>${UI.esc(s.placa)}</strong><small>${UI.esc(s.marca)} ${UI.esc(s.modelo)}</small></span>
        <span class="mt-date">${UI.esc(UI.fechaCorta(s.proximoServicio))}</span>
      </button>`;
  }

  function dibujar(animar) {
    const d = ultimo;
    if (!d) return;
    UI.pintarStats(statsEl, [
      { icono: "bi-exclamation-octagon", tono: d.vencidos ? "red" : "gray", valor: d.vencidos, etiqueta: "Servicio vencido", extra: "vehículos", alerta: d.vencidos > 0 },
      { icono: "bi-calendar-week", tono: "amber", valor: d.proximos7, etiqueta: "Toca esta semana", extra: "próximos 7 días" },
      { icono: "bi-calendar3", tono: "blue", valor: d.proximos30, etiqueta: "Vence en 30 días" },
      { icono: "bi-check-circle", tono: "green", valor: d.alDia, etiqueta: "Al día", extra: d.sinProgramar ? `${UI.numero(d.sinProgramar)} sin programar` : "" },
      { icono: "bi-cash-stack", tono: "teal", valor: d.gastoMes, dinero: true, etiqueta: "Gasto del mes", extra: `${UI.numero(d.registrosMes)} mantenimientos` },
      { icono: "bi-graph-up", tono: "teal", valor: d.gastoAnio, dinero: true, etiqueta: "Gasto del año", extra: `${UI.dinero(d.costoPromedio)} en promedio` },
    ], { animar });

    const live = $("mantHeroLive");
    live.lastElementChild.textContent = d.proximos7 ? `${UI.numero(d.proximos7)} servicios esta semana` : "Nada pendiente esta semana";
    live.hidden = false;

    $("mantSemanaSub").textContent = d.proximos7 > d.estaSemana.length
      ? `Próximos 7 días · mostrando ${d.estaSemana.length} de ${UI.numero(d.proximos7)}`
      : "Próximos 7 días";
    $("mantSemana").innerHTML = `
      ${d.estaSemana.length ? d.estaSemana.map((s) => item(s, false)).join("") : '<div class="dashboard-empty">No hay servicios programados para esta semana.</div>'}
      ${d.vencidosRecientes.length ? `<h4 class="mt-subtitle"><i class="bi bi-exclamation-triangle"></i> Vencidos más recientes</h4>${d.vencidosRecientes.map((s) => item(s, true)).join("")}` : ""}`;

    const total = d.gastoPorMes.reduce((s, m) => s + m.preventivo + m.correctivo, 0);
    $("mantGastoSub").textContent = `Últimos 12 meses · ${UI.dinero(total)}`;
    // El combustible se suma al gasto del camion (mismos 12 meses, mismo orden).
    const puntos = d.gastoPorMes.map((m, i) => ({ ...m, combustible: Number(combustibleMes?.[i]?.gasto || 0) }));
    const totalComb = puntos.reduce((s, m) => s + m.combustible, 0);
    $("mantGastoSub").textContent = `Últimos 12 meses · ${UI.dinero(total + totalComb)}${totalComb ? ` (${UI.dinero(totalComb)} en combustible)` : ""}`;
    UI.barras($("mantGastoChart"), puntos, [
      { clave: "preventivo", nombre: "Preventivo", color: "#1f7a6c" },
      { clave: "correctivo", nombre: "Correctivo", color: "#e8833a" },
      { clave: "combustible", nombre: "Combustible", color: "#4f7fd1" },
    ], { formato: UI.dinero, formatoEje: (v) => `$${UI.corto(v)}` });
  }

  async function cargar() {
    try {
      ultimo = await trailersysApiRequest("GET", "/mantenimientos/resumen");
      dibujar(true);
    } catch (error) {
      statsEl.innerHTML = `<div class="dashboard-empty">${UI.esc(error.message)}</div>`;
    }
  }

  $("mantSemana").addEventListener("click", (e) => {
    const b = e.target.closest(".mt-item[data-placa]");
    if (!b) return;
    document.querySelector('#maintenanceTabs [data-view="listado"]')?.click();
    const buscar = $("mantenimientoBuscar");
    buscar.value = b.dataset.placa;
    buscar.dispatchEvent(new Event("input", { bubbles: true }));
    buscar.scrollIntoView({ behavior: "smooth", block: "center" });
  });

  let redibujo;
  window.addEventListener("resize", () => {
    clearTimeout(redibujo);
    redibujo = setTimeout(() => { if (statsEl.offsetParent) dibujar(false); }, 150);
  });
  window.addEventListener("trailersys:module-activated", (e) => { if (e.detail?.module === "mantenimientos") cargar(); });
  window.addEventListener("trailersys:combustible-resumen", (e) => { combustibleMes = e.detail?.porMes || null; dibujar(false); });
  window.addEventListener("trailersys:data-changed", (e) => { if (e.detail?.resource === "mantenimientos") cargar(); });
})();
