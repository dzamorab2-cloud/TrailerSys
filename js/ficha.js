// Ficha completa de un camion o de un conductor ("Ver ficha" en las tarjetas
// de Vehiculos y Conductores). Pide /api/vehiculos/{id}/ficha o
// /api/conductores/{id}/ficha y arma, en un modal: indicadores, viajes y km
// por mes, gasto de mantenimiento (camion), clientes frecuentes (conductor)
// y los ultimos viajes y mantenimientos. Desde la ficha de un camion se
// puede saltar a la de su conductor y al reves.
(function () {
  const overlay = document.getElementById("fichaModalOverlay");
  if (!overlay || typeof trailersysModUI === "undefined") return;
  const UI = trailersysModUI;
  const { esc, numero, dinero } = UI;
  const cuerpo = document.getElementById("fichaCuerpo");
  const titulo = document.getElementById("fichaTitulo");
  const sub = document.getElementById("fichaSub");
  const kicker = document.getElementById("fichaKicker");
  const avatar = document.getElementById("fichaAvatar");

  const ESTADOS = {
    DISPONIBLE: ["Disponible", "success"], EN_RUTA: ["En ruta", "info"], MANTENIMIENTO: ["Mantenimiento", "warning"],
    FUERA_DE_SERVICIO: ["Fuera de servicio", "danger"], DESCANSO: ["En descanso", "warning"], INACTIVO: ["Inactivo", "neutral"],
    EN_CURSO: ["En curso", "info"], PROGRAMADO: ["Programado", "info"], FINALIZADO: ["Finalizado", "success"], CANCELADO: ["Cancelado", "danger"],
    PREVENTIVO: ["Preventivo", "success"], CORRECTIVO: ["Correctivo", "warning"],
  };
  const etiqueta = (e) => (ESTADOS[e] || [String(e || "—").replace(/_/g, " ").toLowerCase(), "neutral"]);
  const badge = (e) => { const [t, c] = etiqueta(e); return `<span class="ficha-badge tone-${c}">${esc(t)}</span>`; };
  const fecha = (v) => (v ? new Date(String(v).length <= 10 ? `${v}T00:00:00` : v).toLocaleDateString("es-EC", { day: "numeric", month: "short", year: "numeric" }) : "—");
  const km = (v) => `${numero(v)} km`;

  function puede(modulo) {
    const session = typeof trailersysGetSession === "function" ? trailersysGetSession() : null;
    const rol = typeof TRAILERSYS_ROLES !== "undefined" ? TRAILERSYS_ROLES[session?.role] : null;
    return Boolean(rol && rol.modules.includes(modulo));
  }

  function abrir() {
    overlay.classList.add("open");
    document.body.style.overflow = "hidden";
  }
  function cerrar() {
    overlay.classList.remove("open");
    document.body.style.overflow = "";
  }

  function cargando(tipo) {
    kicker.textContent = tipo === "vehiculo" ? "Ficha del camión" : "Ficha del conductor";
    titulo.textContent = "Cargando…";
    sub.innerHTML = "";
    avatar.innerHTML = `<i class="bi ${tipo === "vehiculo" ? "bi-truck" : "bi-person"}"></i>`;
    cuerpo.innerHTML = `<div class="ficha-cargando"><span class="spinner"></span> Cargando la ficha…</div>`;
  }

  function filaViaje(v, mostrar) {
    const otro = mostrar === "conductor" ? v.conductor : v.vehiculo;
    return `<tr>
        <td><strong>${esc(v.origen)} → ${esc(v.destino)}</strong><span>#${esc(v.id)} · ${esc(fecha(v.fechaSalida))}</span></td>
        <td>${esc(otro || "—")}<span>${esc(v.cliente || "")}</span></td>
        <td class="num">${v.km != null ? esc(km(v.km)) : "—"}</td>
        <td>${badge(v.estado)}</td>
      </tr>`;
  }

  function tablaViajes(viajes, mostrar) {
    if (!viajes.length) return `<div class="ficha-vacio"><i class="bi bi-signpost-split"></i>Todavía no tiene viajes registrados.</div>`;
    return `<div class="table-wrap"><table class="ficha-tabla">
        <thead><tr><th>Ruta</th><th>${mostrar === "conductor" ? "Conductor" : "Camión"} · cliente</th><th class="num">Distancia</th><th>Estado</th></tr></thead>
        <tbody>${viajes.map((v) => filaViaje(v, mostrar)).join("")}</tbody></table></div>`;
  }

  function graficos(porMes, conGasto) {
    return `<div class="ficha-graficos${conGasto ? "" : " una"}">
        <section class="ficha-panel"><h4><i class="bi bi-bar-chart"></i> Viajes por mes</h4><span class="ficha-panel-sub">Últimos 12 meses · km de los viajes finalizados</span><div class="ficha-chart" id="fichaChartViajes"></div></section>
        ${conGasto ? `<section class="ficha-panel"><h4><i class="bi bi-cash-coin"></i> Gasto de mantenimiento</h4><span class="ficha-panel-sub">Últimos 12 meses</span><div class="ficha-chart" id="fichaChartGasto"></div></section>` : ""}
      </div>`;
  }

  function dibujarGraficos(porMes, conGasto) {
    const puntos = porMes.map((m) => ({ etiqueta: m.etiqueta, viajes: m.viajes, km: m.km, gasto: m.gasto }));
    UI.barras(document.getElementById("fichaChartViajes"), puntos, [{ clave: "viajes", nombre: "Viajes", color: "var(--color-primary)" }],
      { detalle: (p) => `${numero(p.km)} km recorridos`, vacio: '<div class="ficha-vacio"><i class="bi bi-bar-chart"></i>Sin viajes en los últimos 12 meses.</div>' });
    if (conGasto) {
      UI.barras(document.getElementById("fichaChartGasto"), puntos, [{ clave: "gasto", nombre: "Gasto", color: "#e8893a" }],
        { formato: dinero, formatoEje: (v) => `$${UI.corto(v)}`, vacio: '<div class="ficha-vacio"><i class="bi bi-tools"></i>Sin mantenimientos en los últimos 12 meses.</div>' });
    }
  }

  function pintarVehiculo(f) {
    const v = f.vehiculo;
    titulo.textContent = v.placa;
    sub.innerHTML = `${esc(v.marca)} ${esc(v.modelo)} · ${esc(v.tipo)} · ${esc(v.anio)} ${badge(v.estado)}`;
    avatar.innerHTML = '<i class="bi bi-truck"></i>';
    const r = f.resumen;
    const dias = f.diasProximoServicio;
    const proximo = f.proximoServicio
      ? (dias < 0 ? `Vencido hace ${numero(-dias)} días` : dias === 0 ? "Toca hoy" : `En ${numero(dias)} días`)
      : "Sin programar";
    const c = f.conductor;
    cuerpo.innerHTML = `
      <div class="mod-stats ficha-stats" id="fichaStats"></div>
      <div class="ficha-info">
        <div><span>Kilometraje</span><strong>${esc(km(v.kilometraje))}</strong></div>
        <div><span>Capacidad</span><strong>${esc(numero(v.capacidad))} kg</strong></div>
        <div><span>Color</span><strong>${esc(v.color || "—")}</strong></div>
        <div><span>${c?.enViaje ? "Conductor en viaje" : "Conductor asignado"}</span><strong>${c
          ? (puede("conductores") ? `<button type="button" class="ficha-link" data-ficha="conductor" data-id="${esc(c.id)}">${esc(c.nombres)}</button>` : esc(c.nombres))
          : "Sin conductor"}</strong></div>
        <div><span>Próximo servicio</span><strong class="${dias < 0 && f.proximoServicio ? "is-alert" : ""}">${esc(proximo)}</strong><em>${esc(f.proximoServicio ? fecha(f.proximoServicio) : "")}</em></div>
        <div><span>Último viaje</span><strong>${esc(r.ultimoViaje ? fecha(r.ultimoViaje) : "—")}</strong></div>
      </div>
      ${graficos(f.porMes, true)}
      <div class="ficha-graficos">
        <section class="ficha-panel"><h4><i class="bi bi-signpost-split"></i> Últimos viajes</h4>${tablaViajes(f.ultimosViajes, "conductor")}</section>
        <section class="ficha-panel"><h4><i class="bi bi-tools"></i> Últimos mantenimientos</h4>${f.ultimosMantenimientos.length
          ? `<ul class="ficha-mant">${f.ultimosMantenimientos.map((m) => `<li>
              <div><strong>${esc(m.descripcion || etiqueta(m.tipo)[0])}</strong><span>${esc(fecha(m.fecha))}${m.kilometraje != null ? ` · ${esc(km(m.kilometraje))}` : ""}</span></div>
              <div class="ficha-mant-der">${badge(m.tipo)}<strong>${esc(dinero(m.costo))}</strong></div></li>`).join("")}</ul>`
          : `<div class="ficha-vacio"><i class="bi bi-tools"></i>Sin mantenimientos registrados.</div>`}</section>
      </div>`;
    UI.pintarStats(document.getElementById("fichaStats"), [
      { estado: null, icono: "bi-signpost-split", tono: "teal", valor: r.viajes, etiqueta: "Viajes", extra: `${numero(r.finalizados)} finalizados · ${numero(r.cancelados)} cancelados` },
      { estado: null, icono: "bi-speedometer2", tono: "blue", valor: r.km, etiqueta: "Km recorridos", extra: `${numero(r.kmAnio)} km este año` },
      { estado: null, icono: "bi-tools", tono: "amber", valor: f.mantenimientos, etiqueta: "Mantenimientos", extra: `${numero(f.preventivos)} preventivos · ${numero(f.correctivos)} correctivos` },
      { estado: null, icono: "bi-cash-coin", tono: "red", valor: f.gastoTotal, dinero: true, etiqueta: "Gasto total", extra: `${dinero(f.gastoAnio)} este año` },
    ], { animar: true });
    dibujarGraficos(f.porMes, true);
  }

  function pintarConductor(f) {
    const c = f.conductor;
    titulo.textContent = c.nombres;
    sub.innerHTML = `${esc(c.identificacion)}${c.telefono ? ` · ${esc(c.telefono)}` : ""} ${badge(c.estado)}`;
    const ini = String(c.nombres || "?").split(/\s+/).slice(0, 2).map((p) => p[0] || "").join("").toUpperCase();
    avatar.innerHTML = `<span>${esc(ini)}</span>`;
    const r = f.resumen;
    const d = f.diasLicencia;
    const lic = d == null ? "Sin fecha" : d < 0 ? `Vencida hace ${numero(-d)} días` : d === 0 ? "Vence hoy" : `Vence en ${numero(d)} días`;
    const v = f.vehiculo;
    cuerpo.innerHTML = `
      <div class="mod-stats ficha-stats" id="fichaStats"></div>
      <div class="ficha-info">
        <div><span>Licencia</span><strong>${esc(c.licencia_numero || "—")}</strong><em>Tipo ${esc(String(c.licencia_categoria || "—").replace(/^Tipo\s+/i, ""))}</em></div>
        <div><span>Vigencia</span><strong class="${d != null && d <= 30 ? "is-alert" : ""}">${esc(lic)}</strong><em>${esc(fecha(c.licencia_vencimiento))}</em></div>
        <div><span>${v?.enViaje ? "Camión en viaje" : "Camión asignado"}</span><strong>${v
          ? (puede("vehiculos") ? `<button type="button" class="ficha-link" data-ficha="vehiculo" data-id="${esc(v.id)}">${esc(v.placa)}</button>` : esc(v.placa))
          : "Sin camión"}</strong><em>${v ? esc(`${v.marca} ${v.modelo}`) : ""}</em></div>
        <div><span>Correo</span><strong>${esc(c.correo || "—")}</strong></div>
        <div><span>Camiones usados</span><strong>${esc(numero(f.vehiculosUsados))}</strong></div>
        <div><span>Último viaje</span><strong>${esc(r.ultimoViaje ? fecha(r.ultimoViaje) : "—")}</strong></div>
      </div>
      ${graficos(f.porMes, false)}
      <div class="ficha-graficos">
        <section class="ficha-panel"><h4><i class="bi bi-signpost-split"></i> Últimos viajes</h4>${tablaViajes(f.ultimosViajes, "vehiculo")}</section>
        <section class="ficha-panel"><h4><i class="bi bi-people"></i> Clientes con los que más viaja</h4>${f.clientesFrecuentes.length
          ? `<ul class="ficha-mant">${f.clientesFrecuentes.map((x) => `<li><div><strong>${esc(x.nombre)}</strong></div><div class="ficha-mant-der"><strong>${esc(numero(x.viajes))} viaje${x.viajes === 1 ? "" : "s"}</strong></div></li>`).join("")}</ul>`
          : `<div class="ficha-vacio"><i class="bi bi-people"></i>Todavía no tiene clientes.</div>`}</section>
      </div>`;
    UI.pintarStats(document.getElementById("fichaStats"), [
      { estado: null, icono: "bi-signpost-split", tono: "teal", valor: r.viajes, etiqueta: "Viajes", extra: `${numero(r.finalizados)} finalizados · ${numero(r.enCurso)} en curso` },
      { estado: null, icono: "bi-speedometer2", tono: "blue", valor: r.km, etiqueta: "Km recorridos", extra: `${numero(r.kmAnio)} km este año` },
      { estado: null, icono: "bi-x-circle", tono: "red", valor: r.cancelados, etiqueta: "Cancelados" },
      { estado: null, icono: "bi-person-vcard", tono: d != null && d < 0 ? "red" : d != null && d <= 30 ? "amber" : "green", valor: Math.max(0, d ?? 0), etiqueta: "Días de licencia", extra: lic, alerta: d != null && d <= 30 },
    ], { animar: true });
    dibujarGraficos(f.porMes, false);
  }

  async function mostrar(tipo, id) {
    cargando(tipo);
    abrir();
    try {
      const f = await trailersysApiRequest("GET", `/${tipo === "vehiculo" ? "vehiculos" : "conductores"}/${id}/ficha`);
      if (tipo === "vehiculo") pintarVehiculo(f); else pintarConductor(f);
    } catch (error) {
      titulo.textContent = "No se pudo cargar la ficha";
      cuerpo.innerHTML = `<div class="ficha-vacio"><i class="bi bi-wifi-off"></i>${esc(error.message || "Error al conectar con el servidor.")}</div>`;
    }
  }

  document.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-ficha]");
    if (!btn) return;
    e.preventDefault();
    e.stopPropagation();
    mostrar(btn.dataset.ficha, btn.dataset.id);
  }, true);
  document.getElementById("fichaCerrar").addEventListener("click", cerrar);
  overlay.addEventListener("click", (e) => { if (e.target === overlay) cerrar(); });
  document.addEventListener("keydown", (e) => { if (e.key === "Escape" && overlay.classList.contains("open")) cerrar(); });

  window.trailersysAbrirFicha = mostrar;
})();
