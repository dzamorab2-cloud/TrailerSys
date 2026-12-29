/**
 * Facturacion y cobros (cuentas por cobrar internas, NO comprobante del
 * SRI). Administrador y Coordinador emiten facturas a partir de viajes
 * finalizados y registran abonos; Supervisor consulta; el Cliente ve sus
 * propias facturas en "Mis facturas". API: /api/facturas y /api/mis-facturas.
 */
(function () {
  const session = trailersysGetSession();
  const rol = session?.role;
  const puedeVer = TRAILERSYS_ROLES[rol]?.modules.includes("facturacion");
  const esCliente = TRAILERSYS_ROLES[rol]?.modules.includes("mis-facturas");
  if (!puedeVer && !esCliente) return;

  const puedeGestionar = trailersysCanManage(session, "facturacion");
  const puedeAnular = rol === "administrador";

  // Solo consulta (Supervisor): los textos no deben invitar a facturar ni a
  // registrar abonos, porque no tiene esos botones.
  if (puedeVer && !puedeGestionar) {
    const subtitulo = document.querySelector("#module-facturacion .dash-hero-text p > span:first-child");
    if (subtitulo) subtitulo.textContent = "Consulta lo facturado, lo cobrado y la cartera pendiente.";
    const vacio = document.querySelector("#facturasEmpty p");
    if (vacio) vacio.textContent = "Cuando el equipo de operaciones emita facturas, aparecerán aquí.";
  }

  const $ = (id) => document.getElementById(id);
  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const dinero = (n) => Number(n || 0).toLocaleString("es-EC", { style: "currency", currency: "USD" });
  const fecha = (iso) => {
    if (!iso) return "—";
    const [y, m, d] = String(iso).slice(0, 10).split("-").map(Number);
    return new Date(y, m - 1, d).toLocaleDateString("es-EC", { day: "2-digit", month: "short", year: "numeric" });
  };
  const BADGE = { Pendiente: "badge-info", Parcial: "badge-warning", Pagada: "badge-success", Vencida: "badge-danger", Anulada: "badge-anulada" };
  const badge = (estado) => `<span class="badge ${BADGE[estado] || "badge-neutral"}">${esc(estado)}</span>`;
  const statCard = (icon, valor, label, tone = "") =>
    `<div class="stat-card stat-card-action ${tone}"><div class="stat-card-icon"><i class="bi ${icon}"></i></div><div><div class="stat-card-value">${valor}</div><div class="stat-card-label">${esc(label)}</div></div></div>`;

  let facturasCache = [];
  let configuracion = { ivaPorcentaje: 15, diasCredito: 30 };

  // ======================================================================
  // Detalle (compartido entre el modulo interno y "Mis facturas")
  // ======================================================================
  const detalleOverlay = $("facturaDetalleOverlay");
  const detalleContenido = $("facturaDetalleContenido");
  let facturaAbierta = null;

  function cerrarDetalle() {
    trailersysCloseModal(detalleOverlay);
    facturaAbierta = null;
  }
  $("facturaDetalleClose").addEventListener("click", cerrarDetalle);
  detalleOverlay.addEventListener("click", (e) => { if (e.target === detalleOverlay) cerrarDetalle(); });

  function renderDetalle(f, { soloLectura }) {
    facturaAbierta = f;
    $("facturaDetalleTitulo").textContent = `Factura ${f.numero}`;
    const anulada = f.estado === "Anulada";
    const abierta = f.estado !== "Pagada" && !anulada;
    const progreso = Number(f.total) > 0 ? Math.min(100, (Number(f.pagado) / Number(f.total)) * 100) : 0;
    const vencimientoTxt = f.estado === "Vencida"
      ? `<span class="factura-vencida">Vencida hace ${f.diasVencida} día${f.diasVencida === 1 ? "" : "s"}</span>`
      : fecha(f.fechaVencimiento);

    detalleContenido.innerHTML = `
      <div class="factura-cabecera">
        <div>
          <div class="table-secondary">Cliente</div>
          <div class="factura-cliente">${esc(f.clienteNombre)}</div>
          <div class="table-secondary">RUC/CI ${esc(f.clienteIdentificacion || "—")}</div>
        </div>
        <div class="factura-cabecera-estado">${badge(f.estado)}</div>
      </div>
      <div class="route-summary-grid factura-datos">
        <div class="route-stat"><div class="route-stat-label">Emisión</div><div class="route-stat-value">${fecha(f.fechaEmision)}</div></div>
        <div class="route-stat"><div class="route-stat-label">Vencimiento</div><div class="route-stat-value">${vencimientoTxt}</div></div>
        <div class="route-stat"><div class="route-stat-label">Total</div><div class="route-stat-value">${dinero(f.total)}</div></div>
        <div class="route-stat"><div class="route-stat-label">Saldo</div><div class="route-stat-value ${Number(f.saldo) > 0 && !anulada ? "factura-saldo" : ""}">${anulada ? "—" : dinero(f.saldo)}</div></div>
      </div>
      ${anulada ? "" : `
      <div class="factura-progreso" title="Pagado ${dinero(f.pagado)} de ${dinero(f.total)}">
        <div class="factura-progreso-barra" style="width:${progreso.toFixed(1)}%"></div>
      </div>
      <div class="table-secondary factura-progreso-texto">Pagado ${dinero(f.pagado)} de ${dinero(f.total)}</div>`}

      <h4 class="factura-subtitulo">Detalle</h4>
      <table class="report-table factura-lineas">
        <thead><tr><th>Descripción</th><th class="num">Valor</th></tr></thead>
        <tbody>${f.detalles.map((d) => `<tr><td>${esc(d.descripcion)}</td><td class="num">${dinero(d.monto)}</td></tr>`).join("")}</tbody>
        <tfoot>
          <tr><td>Subtotal</td><td class="num">${dinero(f.subtotal)}</td></tr>
          <tr><td>IVA ${Number(f.ivaPorcentaje).toLocaleString("es-EC")}%</td><td class="num">${dinero(f.iva)}</td></tr>
          <tr class="factura-total-fila"><td>Total</td><td class="num">${dinero(f.total)}</td></tr>
        </tfoot>
      </table>

      <h4 class="factura-subtitulo">Pagos</h4>
      ${f.pagos.length ? `
        <table class="report-table factura-lineas">
          <thead><tr><th>Fecha</th><th>Método</th><th>Referencia</th><th class="num">Monto</th></tr></thead>
          <tbody>${f.pagos.map((p) => `<tr><td>${fecha(p.fecha)}</td><td>${esc(p.metodo)}</td><td>${esc(p.referencia || "—")}</td><td class="num">${dinero(p.monto)}</td></tr>`).join("")}</tbody>
        </table>` : `<p class="table-secondary">Todavía no se registran pagos.</p>`}

      ${f.estado === "Anulada" ? `<div class="factura-anulada"><i class="bi bi-slash-circle"></i> Anulada el ${trailersysFormatDateTime(f.fechaAnulacion)}: ${esc(f.motivoAnulacion)}</div>` : ""}
      ${f.observaciones ? `<p class="table-secondary factura-obs"><strong>Observaciones:</strong> ${esc(f.observaciones)}</p>` : ""}

      ${!soloLectura && puedeGestionar && abierta ? `
        <form id="pagoForm" class="factura-pago-form card" novalidate>
          <h4 class="factura-subtitulo"><i class="bi bi-cash-coin"></i> Registrar pago</h4>
          <div class="form-grid">
            <div class="field"><label for="pagoMonto">Monto *</label><div class="input-wrap"><i class="bi bi-currency-dollar"></i><input type="number" id="pagoMonto" min="0.01" step="0.01" max="${Number(f.saldo)}" value="${Number(f.saldo).toFixed(2)}" /></div><span class="field-error"></span></div>
            <div class="field"><label for="pagoFecha">Fecha</label><div class="input-wrap"><i class="bi bi-calendar"></i><input type="date" id="pagoFecha" max="${new Date().toLocaleDateString("en-CA")}" value="${new Date().toLocaleDateString("en-CA")}" /></div></div>
            <div class="field"><label for="pagoMetodo">Método *</label><div class="input-wrap"><i class="bi bi-wallet2"></i><select id="pagoMetodo"><option>Transferencia</option><option>Depósito</option><option>Cheque</option><option>Efectivo</option><option>Tarjeta</option></select></div></div>
            <div class="field"><label for="pagoReferencia">Referencia</label><div class="input-wrap"><i class="bi bi-hash"></i><input type="text" id="pagoReferencia" maxlength="120" placeholder="N.º de transferencia o cheque" /></div></div>
          </div>
          <div class="modal-footer"><button type="submit" class="btn btn-primary" id="pagoGuardar"><i class="bi bi-check-lg"></i>Registrar pago</button></div>
        </form>` : ""}

      <div class="modal-footer factura-acciones">
        ${!soloLectura && puedeAnular && f.estado !== "Anulada" && !f.pagos.length ? `<button type="button" class="btn btn-ghost btn-danger-text" id="facturaAnular"><i class="bi bi-slash-circle"></i>Anular</button>` : ""}
        <button type="button" class="btn btn-ghost" id="facturaImprimir"><i class="bi bi-printer"></i>Imprimir</button>
        <button type="button" class="btn btn-primary" id="facturaPdf"><i class="bi bi-file-earmark-pdf"></i>Descargar PDF</button>
      </div>`;

    $("facturaImprimir").addEventListener("click", () => imprimirFactura(f));
    $("facturaPdf").addEventListener("click", async (e) => {
      const btn = e.currentTarget;
      btn.disabled = true;
      try {
        // El cliente solo puede bajar las suyas (/mis-facturas); la oficina, cualquiera.
        const ruta = esCliente && !puedeVer ? `/mis-facturas/${f.id}/pdf` : `/facturas/${f.id}/pdf`;
        await trailersysDescargarPdf(ruta, `Factura-${f.numero}.pdf`);
      } catch (error) {
        trailersysToast(error.message || "No se pudo generar el PDF.", { type: "error" });
      } finally {
        btn.disabled = false;
      }
    });
    $("facturaAnular")?.addEventListener("click", () => anularFactura(f));
    $("pagoForm")?.addEventListener("submit", (e) => registrarPago(e, f));
    trailersysOpenModal(detalleOverlay);
  }

  async function abrirDetalle(id, { soloLectura = false } = {}) {
    try {
      const f = soloLectura
        ? facturasCache.find((x) => String(x.id) === String(id))
        : await trailersysApiRequest("GET", `/facturas/${id}`);
      if (f) renderDetalle(f, { soloLectura });
    } catch (error) {
      trailersysToast(error.message || "No se pudo abrir la factura.", { type: "error" });
    }
  }

  async function registrarPago(event, f) {
    event.preventDefault();
    const input = $("pagoMonto");
    const monto = Number(input.value);
    const errorEl = input.closest(".field").querySelector(".field-error");
    errorEl.textContent = "";
    if (!(monto > 0)) { errorEl.textContent = "Ingresa un monto mayor a 0."; return; }
    if (monto > Number(f.saldo) + 0.001) { errorEl.textContent = `No puede superar el saldo (${dinero(f.saldo)}).`; return; }
    const btn = $("pagoGuardar");
    btn.disabled = true;
    try {
      const actualizada = await trailersysApiRequest("POST", `/facturas/${f.id}/pagos`, {
        monto: Number(monto.toFixed(2)),
        fecha: $("pagoFecha").value || null,
        metodo: $("pagoMetodo").value,
        referencia: $("pagoReferencia").value.trim() || null,
      });
      trailersysToast(actualizada.estado === "Pagada" ? `Factura ${actualizada.numero} pagada por completo.` : `Pago de ${dinero(monto)} registrado.`);
      renderDetalle(actualizada, { soloLectura: false });
      await cargarModulo();
    } catch (error) {
      trailersysToast(error.message || "No se pudo registrar el pago.", { type: "error" });
    } finally {
      if ($("pagoGuardar")) $("pagoGuardar").disabled = false;
    }
  }

  async function anularFactura(f) {
    const motivo = await trailersysPrompt({
      title: `Anular factura ${f.numero}`,
      text: "La factura dejará de contar en la cartera y sus viajes podrán volver a facturarse. Esta acción no se puede deshacer.",
      label: "Motivo de la anulación",
      placeholder: "Ej. Valor mal digitado",
      required: true,
      acceptLabel: "Anular factura",
      variant: "danger",
    });
    if (motivo === null) return;
    try {
      const actualizada = await trailersysApiRequest("POST", `/facturas/${f.id}/anular`, { motivo });
      trailersysToast(`Factura ${actualizada.numero} anulada.`);
      renderDetalle(actualizada, { soloLectura: false });
      await cargarModulo();
    } catch (error) {
      trailersysToast(error.message || "No se pudo anular la factura.", { type: "error" });
    }
  }

  function imprimirFactura(f) {
    const ventana = window.open("", "_blank", "width=860,height=1000");
    if (!ventana) {
      trailersysToast("El navegador bloqueó la ventana de impresión. Permite las ventanas emergentes para este sitio.", { type: "warning" });
      return;
    }
    const filas = f.detalles.map((d) => `<tr><td>${esc(d.descripcion)}</td><td class="num">${dinero(d.monto)}</td></tr>`).join("");
    const pagos = f.pagos.map((p) => `<tr><td>${fecha(p.fecha)}</td><td>${esc(p.metodo)}</td><td>${esc(p.referencia || "—")}</td><td class="num">${dinero(p.monto)}</td></tr>`).join("");
    ventana.document.write(`<!DOCTYPE html><html lang="es"><head><meta charset="utf-8"><title>${esc(f.numero)}</title>
      <style>
        body{font-family:Inter,"Segoe UI",system-ui,sans-serif;color:#2b2a28;margin:40px;font-size:13px}
        .top{display:flex;justify-content:space-between;align-items:flex-start;border-bottom:3px solid #4f8f52;padding-bottom:16px;margin-bottom:20px}
        .logo{display:flex;align-items:center;gap:10px;font-weight:700;font-size:20px;color:#1f7a6c}
        .logo span{background:#1f7a6c;color:#fff;border-radius:8px;padding:6px 8px;font-size:14px}
        h1{font-size:22px;margin:0 0 4px;text-align:right} .muted{color:#7a776f}
        .grid{display:grid;grid-template-columns:1fr 1fr;gap:16px;margin-bottom:20px}
        .box{background:#f4f7f8;border-radius:10px;padding:12px 14px}
        table{width:100%;border-collapse:collapse;margin-bottom:18px}
        th{text-align:left;font-size:11px;text-transform:uppercase;letter-spacing:.04em;color:#7a776f;border-bottom:1px solid #d7e0e4;padding:8px}
        td{padding:8px;border-bottom:1px solid #edf1f3} .num{text-align:right;white-space:nowrap}
        tfoot td{border:none} .total td{font-weight:700;font-size:15px;border-top:2px solid #2b2a28}
        .estado{display:inline-block;padding:3px 10px;border-radius:999px;background:#edf4e9;color:#2f5732;font-weight:600}
        .nota{margin-top:30px;font-size:11px;color:#7a776f;border-top:1px solid #d7e0e4;padding-top:10px}
        @media print{body{margin:16mm}}
      </style></head><body>
      <div class="top">
        <div class="logo"><span>TS</span>TrailerSys</div>
        <div><h1>Factura ${esc(f.numero)}</h1><div class="muted" style="text-align:right">Estado: <span class="estado">${esc(f.estado)}</span></div></div>
      </div>
      <div class="grid">
        <div class="box"><div class="muted">Cliente</div><strong>${esc(f.clienteNombre)}</strong><br>RUC/CI: ${esc(f.clienteIdentificacion || "—")}<br>${esc(f.clienteDireccion || "")}${f.clienteCorreo ? `<br>${esc(f.clienteCorreo)}` : ""}</div>
        <div class="box"><div class="muted">Fechas</div>Emisión: <strong>${fecha(f.fechaEmision)}</strong><br>Vencimiento: <strong>${fecha(f.fechaVencimiento)}</strong><br>Saldo pendiente: <strong>${dinero(f.saldo)}</strong></div>
      </div>
      <table><thead><tr><th>Descripción</th><th class="num">Valor</th></tr></thead><tbody>${filas}</tbody>
        <tfoot><tr><td class="num">Subtotal</td><td class="num">${dinero(f.subtotal)}</td></tr>
        <tr><td class="num">IVA ${Number(f.ivaPorcentaje).toLocaleString("es-EC")}%</td><td class="num">${dinero(f.iva)}</td></tr>
        <tr class="total"><td class="num">Total</td><td class="num">${dinero(f.total)}</td></tr></tfoot></table>
      ${pagos ? `<h3 style="font-size:14px">Pagos registrados</h3><table><thead><tr><th>Fecha</th><th>Método</th><th>Referencia</th><th class="num">Monto</th></tr></thead><tbody>${pagos}</tbody></table>` : ""}
      ${f.observaciones ? `<p><strong>Observaciones:</strong> ${esc(f.observaciones)}</p>` : ""}
      <div class="nota">Documento interno de control de cobros. No reemplaza al comprobante electrónico autorizado por el SRI.</div>
      </body></html>`);
    ventana.document.close();
    // La politica de seguridad (CSP) bloquea scripts escritos dentro de la
    // ventana; por eso la impresion se pide desde aqui.
    if (ventana.document.readyState === "complete") ventana.print();
    else ventana.addEventListener("load", () => ventana.print());
  }

  // ======================================================================
  // Modulo interno: Facturacion
  // ======================================================================
  const body = $("facturasBody");
  const vacio = $("facturasEmpty");
  const buscar = $("facturasBuscar");
  const filtroEstado = $("facturasEstado");

  async function cargarResumen() {
    const UI = trailersysModUI;
    try {
      const r = await trailersysApiRequest("GET", "/facturas/resumen");
      const plural = (n) => `${UI.numero(n)} factura${n === 1 ? "" : "s"}`;
      UI.pintarStats($("facturacionStats"), [
        { icono: "bi-wallet2", tono: "blue", valor: Number(r.porCobrar), dinero: true, etiqueta: "Por cobrar", extra: plural(r.facturasAbiertas) + " abiertas" },
        { icono: "bi-exclamation-octagon", tono: Number(r.vencido) > 0 ? "red" : "gray", valor: Number(r.vencido), dinero: true, etiqueta: "Vencido",
          extra: plural(r.facturasVencidas), alerta: r.facturasVencidas > 0 },
        { icono: "bi-receipt", tono: "teal", valor: Number(r.facturadoMes), dinero: true, etiqueta: "Facturado este mes" },
        { icono: "bi-cash-coin", tono: "green", valor: Number(r.cobradoMes), dinero: true, etiqueta: "Cobrado este mes",
          extra: Number(r.facturadoMes) > 0 ? `${Math.round((Number(r.cobradoMes) / Number(r.facturadoMes)) * 100)}% de lo facturado` : "" },
      ], { animar: true });
      const live = $("facHeroLive");
      live.lastElementChild.textContent = Number(r.porCobrar) > 0 ? `${UI.dinero(r.porCobrar)} por cobrar` : "Cartera al día";
      live.hidden = false;
    } catch (error) {
      $("facturacionStats").innerHTML = `<div class="dashboard-empty">${esc(error.message)}</div>`;
    }
  }

  // Estado de cobros: antiguedad de la cartera, principales deudores,
  // facturado vs. cobrado y viajes finalizados sin facturar.
  let ultimosCobros = null;
  let ultimosPorFacturar = null;
  function dibujarCobros() {
    const UI = trailersysModUI;
    const d = ultimosCobros;
    if (!d) return;
    const total = d.antiguedad.reduce((s, r) => s + r.saldo, 0);
    const COLOR = { porVencer: "#16a34a", d30: "#eab308", d60: "#f97316", d90: "#ef4444", mas90: "#991b1b" };
    $("facAntiguedad").innerHTML = total > 0
      ? `<div class="fc-aging-bar">${d.antiguedad.filter((r) => r.saldo > 0).map((r) =>
          `<span style="width:${((r.saldo / total) * 100).toFixed(2)}%;--c:${COLOR[r.clave]}" title="${esc(r.etiqueta)}: ${esc(UI.dinero(r.saldo))}"></span>`).join("")}</div>
        <div class="fc-aging-list">${d.antiguedad.map((r) => `
          <div class="fc-aging-item"><i class="dash-dot" style="--c:${COLOR[r.clave]}"></i><span>${esc(r.etiqueta)}</span>
            <strong>${esc(UI.dinero(r.saldo))}</strong><small>${UI.numero(r.facturas)} fact.</small></div>`).join("")}</div>`
      : `<div class="dash-empty-cta"><i class="bi bi-check2-circle"></i><strong>No hay saldo pendiente</strong><span>Cuando emitas facturas, aquí verás cuánto está por vencer y cuánto lleva días de atraso.</span></div>`;
    $("facDeudores").innerHTML = d.principalesDeudores.length
      ? d.principalesDeudores.map((x, i) => `
          <div class="dash-hbar" style="--i:${i}">
            <div class="dash-hbar-top"><span class="dash-hbar-rank">${i + 1}</span><span class="dash-hbar-label">${esc(x.nombre)}</span><strong>${esc(UI.dinero(x.saldo))}</strong></div>
            <div class="dash-hbar-track"><span style="width:${Math.max(2, (x.saldo / d.principalesDeudores[0].saldo) * 100).toFixed(1)}%"></span></div>
            <small>${UI.numero(x.facturas)} factura${x.facturas === 1 ? "" : "s"}${x.vencido > 0 ? ` · ${esc(UI.dinero(x.vencido))} vencido` : ""}</small>
          </div>`).join("")
      : `<div class="dashboard-empty">Ningún cliente tiene saldo pendiente.</div>`;
    UI.barras($("facMesChart"), d.porMes, [
      { clave: "facturado", nombre: "Facturado", color: "#1f7a6c" },
      { clave: "cobrado", nombre: "Cobrado", color: "#7cc4b0" },
    ], { agrupar: true, formato: UI.dinero, formatoEje: (v) => `$${UI.corto(v)}`,
      vacio: `<div class="dash-empty-cta"><i class="bi bi-receipt"></i><strong>Aún no hay facturas emitidas</strong><span>Cuando factures viajes finalizados, verás aquí lo facturado y lo cobrado por mes.</span></div>` });
    const porFacturar = ultimosPorFacturar || [];
    $("facSinFacturar").innerHTML = d.viajesSinFacturar > 0
      ? `<div class="fc-pending"><i class="bi bi-truck"></i><div><strong>${UI.numero(d.viajesSinFacturar)} viajes finalizados sin facturar</strong><span>${puedeGestionar && porFacturar.length ? "Toca un cliente para facturar todos sus viajes de una vez." : puedeGestionar ? 'Puedes facturarlos con "Nueva factura", eligiendo el cliente.' : "Los factura el equipo de operaciones."}</span></div></div>
        ${puedeGestionar && porFacturar.length ? `<div class="fc-facturar" id="facPorFacturar">${porFacturar.map((c) => `
          <button type="button" class="fc-facturar-item" data-cliente="${c.clienteId}" data-nombre="${esc(c.nombre)}" data-identificacion="${esc(c.identificacion || "")}">
            <span class="fc-facturar-nombre">${esc(c.nombre)}</span>
            <span class="fc-facturar-meta">${UI.numero(c.viajes)} viaje${c.viajes === 1 ? "" : "s"}${c.km > 0 ? ` · ${UI.numero(c.km)} km` : ""}</span>
            <span class="fc-facturar-cta"><i class="bi bi-receipt"></i>Facturar</span>
          </button>`).join("")}</div>` : ""}`
      : "";
  }

  async function cargarCobros() {
    try {
      const [cobros, porFacturar] = await Promise.all([
        trailersysApiRequest("GET", "/facturas/cobros"),
        puedeGestionar ? trailersysApiRequest("GET", "/facturas/clientes-por-facturar").catch(() => []) : Promise.resolve([]),
      ]);
      ultimosCobros = cobros;
      ultimosPorFacturar = porFacturar;
      dibujarCobros();
    } catch (error) {
      $("facAntiguedad").innerHTML = `<div class="dashboard-empty">${esc(error.message)}</div>`;
    }
  }
  let redibujo;
  window.addEventListener("resize", () => { clearTimeout(redibujo); redibujo = setTimeout(() => { if ($("facMesChart")?.offsetParent) dibujarCobros(); }, 150); });

  async function cargarFacturas() {
    body.innerHTML = '<tr class="loading-row"><td colspan="8">Cargando facturas…</td></tr>';
    const params = new URLSearchParams();
    if (filtroEstado.value) params.set("estado", filtroEstado.value);
    if (buscar.value.trim()) params.set("search", buscar.value.trim());
    try {
      facturasCache = await trailersysApiRequest("GET", `/facturas?${params}`);
      const sinFiltros = !filtroEstado.value && !buscar.value.trim();
      vacio.hidden = !(facturasCache.length === 0 && sinFiltros);
      body.closest(".table-wrap").hidden = !vacio.hidden;
      body.innerHTML = facturasCache.length ? facturasCache.map((f) => `
        <tr class="fila-clicable" data-id="${f.id}">
          <td><div class="table-primary">${esc(f.numero)}</div><div class="table-secondary">${f.detalles.length} viaje${f.detalles.length === 1 ? "" : "s"}</div></td>
          <td><div class="table-primary">${esc(f.clienteNombre)}</div><div class="table-secondary">${esc(f.clienteIdentificacion || "")}</div></td>
          <td>${fecha(f.fechaEmision)}</td>
          <td>${fecha(f.fechaVencimiento)}${f.estado === "Vencida" ? `<div class="table-secondary factura-vencida">hace ${f.diasVencida} d</div>` : ""}</td>
          <td class="num">${dinero(f.total)}</td>
          <td class="num ${Number(f.saldo) > 0 && f.estado !== "Anulada" ? "factura-saldo" : ""}">${f.estado === "Anulada" ? '<span class="table-secondary">—</span>' : dinero(f.saldo)}</td>
          <td>${badge(f.estado)}</td>
          <td class="num"><button type="button" class="btn btn-ghost btn-sm" data-id="${f.id}"><i class="bi bi-eye"></i>Ver</button></td>
        </tr>`).join("") : '<tr class="loading-row"><td colspan="8">No hay facturas con esos filtros.</td></tr>';
    } catch (error) {
      body.innerHTML = `<tr class="loading-row"><td colspan="8">${esc(error.message)}</td></tr>`;
    }
  }

  async function cargarProformas() {
    const cont = $("proformasLista");
    const filtro = $("proformasFiltro").value;
    try {
      const estadoParam = filtro === "pendientes" ? "Vigente" : filtro;
      let lista = await trailersysApiRequest("GET", `/proformas?estado=${encodeURIComponent(estadoParam)}`);
      if (filtro === "pendientes") {
        lista = lista.filter((p) => p.anticipos.some((a) => a.estado === "Por verificar" || a.estado === "Cheque por cobrar")
          || (p.estadoViaje === "Programado" && !p.habilitadoParaSalir) || p.estadoViaje === "Finalizado");
      }
      trailersysAnticipos.pintarLista(cont, lista.slice(0, 60), "oficina");
    } catch (error) {
      cont.innerHTML = `<div class="dashboard-empty">${esc(error.message)}</div>`;
    }
  }

  async function cargarModulo() {
    if (!puedeVer) return cargarMisFacturas();
    await Promise.all([cargarResumen(), cargarCobros(), cargarFacturas(), cargarProformas()]);
  }

  if (puedeVer) {
    $("btnNuevaFactura").hidden = !puedeGestionar;
    $("btnRegistrarAbono").hidden = !puedeGestionar;
    $("facSinFacturar").addEventListener("click", (e) => {
      const b = e.target.closest("[data-cliente]");
      if (!b) return;
      abrirNuevaFactura();
      marcarTodosAlCargar = true;
      clienteAuto.seleccionar({ id: Number(b.dataset.cliente), nombre: b.dataset.nombre, identificacion: b.dataset.identificacion });
    });
    body.addEventListener("click", (e) => {
      const fila = e.target.closest("[data-id]");
      if (fila) abrirDetalle(fila.dataset.id);
    });
    let timer = null;
    buscar.addEventListener("input", () => { clearTimeout(timer); timer = setTimeout(cargarFacturas, 300); });
    filtroEstado.addEventListener("change", cargarFacturas);
    $("proformasFiltro").addEventListener("change", cargarProformas);
    document.addEventListener("trailersys:anticipos-cambio", () => {
      if ($("proformasLista")?.offsetParent) { cargarProformas(); cargarFacturas(); cargarResumen(); }
    });
    trailersysApiRequest("GET", "/facturas/configuracion").then((c) => { configuracion = c; }).catch(() => {});
  }

  // --- Nueva factura ---
  const modal = $("facturaModalOverlay");
  const form = $("facturaForm");
  const lista = $("facturaViajesLista");
  const inputCliente = $("facturaCliente");
  const inputDias = $("facturaDiasCredito");
  const inputIva = $("facturaIva");
  let viajesFacturables = [];

  const clienteAuto = trailersysAutocomplete({
    input: $("facturaClienteBuscar"),
    hidden: inputCliente,
    resultados: $("facturaClienteResultados"),
    recurso: "clientes",
    etiqueta: (c) => c.nombre,
    detalle: (c) => c.identificacion,
    onSeleccionar: (c) => cargarViajesFacturables(c.id),
  });

  function abrirNuevaFactura() {
    form.reset();
    clienteAuto.limpiar();
    inputDias.value = configuracion.diasCredito;
    inputIva.value = configuracion.ivaPorcentaje;
    viajesFacturables = [];
    lista.innerHTML = "";
    $("facturaRapida").hidden = true;
    try {
      const t = JSON.parse(localStorage.getItem(CLAVE_TARIFA) || "{}");
      $("facturaTarifaKm").value = t.tarifa > 0 ? t.tarifa : "";
      $("facturaValorFijo").value = t.fijo > 0 ? t.fijo : "";
    } catch { /* nada */ }
    $("facturaViajesInfo").textContent = "Elige un cliente para ver sus viajes finalizados.";
    form.querySelectorAll(".field-error").forEach((el) => { el.textContent = ""; });
    form.querySelectorAll(".has-error").forEach((el) => el.classList.remove("has-error"));
    actualizarTotales();
    trailersysOpenModal(modal);
    setTimeout(() => $("facturaClienteBuscar").focus(), 50);
  }

  function cerrarNuevaFactura() { trailersysCloseModal(modal); }

  let marcarTodosAlCargar = false;
  const CLAVE_TARIFA = "trailersys_factura_tarifa";

  async function cargarViajesFacturables(clienteId) {
    $("facturaRapida").hidden = true;
    $("facturaMarcarTodos").checked = false;
    lista.innerHTML = '<div class="table-secondary factura-cargando">Buscando viajes finalizados…</div>';
    try {
      viajesFacturables = await trailersysApiRequest("GET", `/facturas/viajes-facturables?clienteId=${clienteId}`);
      $("facturaViajesInfo").textContent = viajesFacturables.length
        ? `${viajesFacturables.length} viaje${viajesFacturables.length === 1 ? "" : "s"} finalizado${viajesFacturables.length === 1 ? "" : "s"} sin facturar`
        : "";
      lista.innerHTML = viajesFacturables.length ? viajesFacturables.map((v) => `
        <label class="factura-viaje" data-id="${v.id}" data-km="${v.distanciaKm || 0}">
          <input type="checkbox" class="factura-viaje-check" value="${v.id}" />
          <div class="factura-viaje-info">
            <div class="table-primary">${esc(v.origen)} → ${esc(v.destino)}</div>
            <div class="table-secondary">Viaje #${v.id} · ${trailersysFormatDateTime(v.fechaSalida)} · ${esc(v.vehiculoPlaca)}${v.distanciaKm ? ` · ${Math.round(v.distanciaKm).toLocaleString("es-EC")} km` : ""}${v.cargaDescripcion ? ` · ${esc(v.cargaDescripcion)}` : ""}</div>
          </div>
          <div class="factura-viaje-monto input-wrap"><i class="bi bi-currency-dollar"></i><input type="number" min="0.01" step="0.01" placeholder="0,00" disabled aria-label="Valor del viaje ${v.id}" /></div>
        </label>`).join("")
        : '<div class="factura-sin-viajes"><i class="bi bi-inbox"></i> Este cliente no tiene viajes finalizados pendientes de facturar.</div>';
      $("facturaRapida").hidden = viajesFacturables.length === 0;
      if (marcarTodosAlCargar && viajesFacturables.length) marcarTodos(true);
    } catch (error) {
      lista.innerHTML = `<div class="field-error">${esc(error.message)}</div>`;
    }
    marcarTodosAlCargar = false;
    actualizarTotales();
  }

  function marcarTodos(marcar) {
    $("facturaMarcarTodos").checked = marcar;
    lista.querySelectorAll(".factura-viaje").forEach((fila) => {
      const check = fila.querySelector(".factura-viaje-check");
      const monto = fila.querySelector('input[type="number"]');
      check.checked = marcar;
      monto.disabled = !marcar;
      if (!marcar) monto.value = "";
      fila.classList.toggle("seleccionado", marcar);
    });
    $("facturaViajesError").textContent = "";
    actualizarTotales();
  }

  // Pone el valor a todos los viajes marcados: km x tarifa (si el viaje
  // tiene distancia) o el valor fijo. Recuerda la tarifa para la proxima.
  function aplicarTarifa() {
    const tarifa = Number($("facturaTarifaKm").value) || 0;
    const fijo = Number($("facturaValorFijo").value) || 0;
    if (!(tarifa > 0) && !(fijo > 0)) {
      $("facturaViajesError").textContent = "Escribe una tarifa por km o un valor por viaje.";
      return;
    }
    let aplicados = 0;
    let sinKm = 0;
    itemsSeleccionados().forEach(({ el }) => {
      const km = Number(el.dataset.km) || 0;
      const valor = tarifa > 0 && km > 0 ? km * tarifa : fijo;
      if (valor > 0) {
        el.querySelector('input[type="number"]').value = (Math.round(valor * 100) / 100).toFixed(2);
        aplicados++;
      } else {
        sinKm++;
      }
    });
    try { localStorage.setItem(CLAVE_TARIFA, JSON.stringify({ tarifa, fijo })); } catch { /* sin espacio */ }
    $("facturaViajesError").textContent = !aplicados
      ? "Marca al menos un viaje."
      : sinKm ? `${sinKm} viaje${sinKm === 1 ? " no tiene" : "s no tienen"} distancia: escribe también un valor por viaje.` : "";
    actualizarTotales();
  }

  $("facturaMarcarTodos").addEventListener("change", (e) => marcarTodos(e.target.checked));
  $("facturaAplicarTarifa").addEventListener("click", aplicarTarifa);

  function itemsSeleccionados() {
    return [...lista.querySelectorAll(".factura-viaje")]
      .filter((el) => el.querySelector(".factura-viaje-check").checked)
      .map((el) => ({ viajeId: Number(el.dataset.id), monto: Number(el.querySelector('input[type="number"]').value), el }));
  }

  function actualizarTotales() {
    const items = itemsSeleccionados();
    const subtotal = items.reduce((acc, i) => acc + (i.monto > 0 ? Math.round(i.monto * 100) / 100 : 0), 0);
    const pct = Number(inputIva.value) || 0;
    const iva = Math.round(subtotal * pct) / 100;
    $("facturaSubtotal").textContent = dinero(subtotal);
    $("facturaIvaEtiqueta").textContent = `IVA ${pct.toLocaleString("es-EC")}%`;
    $("facturaIvaValor").textContent = dinero(iva);
    $("facturaTotal").textContent = dinero(subtotal + iva);
    const dias = Math.max(0, Number(inputDias.value) || 0);
    const vence = new Date();
    vence.setDate(vence.getDate() + dias);
    $("facturaVenceTexto").textContent = `Vence el ${vence.toLocaleDateString("es-EC", { day: "2-digit", month: "long", year: "numeric" })}`;
  }

  lista.addEventListener("change", (e) => {
    if (e.target.classList.contains("factura-viaje-check")) {
      const fila = e.target.closest(".factura-viaje");
      const monto = fila.querySelector('input[type="number"]');
      monto.disabled = !e.target.checked;
      fila.classList.toggle("seleccionado", e.target.checked);
      const checks = [...lista.querySelectorAll(".factura-viaje-check")];
      $("facturaMarcarTodos").checked = checks.length > 0 && checks.every((c) => c.checked);
      if (e.target.checked) setTimeout(() => monto.focus(), 0);
      else monto.value = "";
      $("facturaViajesError").textContent = "";
    }
    actualizarTotales();
  });
  lista.addEventListener("input", actualizarTotales);
  inputIva.addEventListener("input", actualizarTotales);
  inputDias.addEventListener("input", actualizarTotales);

  form.addEventListener("submit", async (e) => {
    e.preventDefault();
    const campoCliente = $("fieldFacturaCliente");
    campoCliente.classList.remove("has-error");
    campoCliente.querySelector(".field-error").textContent = "";
    $("facturaViajesError").textContent = "";
    const items = itemsSeleccionados();
    let valido = true;
    if (!inputCliente.value) {
      campoCliente.classList.add("has-error");
      campoCliente.querySelector(".field-error").textContent = "Elige un cliente de la lista.";
      valido = false;
    } else if (!items.length) {
      $("facturaViajesError").textContent = "Marca al menos un viaje para facturar.";
      valido = false;
    } else if (items.some((i) => !(i.monto > 0))) {
      $("facturaViajesError").textContent = "Ingresa el valor de cada viaje marcado (mayor a 0).";
      valido = false;
    } else if (items.some((i) => i.monto > 9999999999)) {
      $("facturaViajesError").textContent = "El valor de un viaje es demasiado alto.";
      valido = false;
    }
    const errorCampo = (input, mensaje) => {
      const campo = input.closest(".field");
      campo.classList.toggle("has-error", Boolean(mensaje));
      campo.querySelector(".field-error").textContent = mensaje || "";
      if (mensaje) valido = false;
    };
    const dias = inputDias.value === "" ? 0 : Number(inputDias.value);
    errorCampo(inputDias, !Number.isInteger(dias) || dias < 0 || dias > 365 ? "Usa un número entero entre 0 y 365." : "");
    const ivaPct = inputIva.value === "" ? 0 : Number(inputIva.value);
    errorCampo(inputIva, Number.isNaN(ivaPct) || ivaPct < 0 || ivaPct > 100 ? "El IVA debe estar entre 0 y 100." : "");
    if (!valido) return;

    const btn = $("facturaGuardar");
    btn.disabled = true;
    try {
      const factura = await trailersysApiRequest("POST", "/facturas", {
        clienteId: Number(inputCliente.value),
        diasCredito: Number(inputDias.value) || 0,
        ivaPorcentaje: Number(inputIva.value) || 0,
        observaciones: $("facturaObservaciones").value.trim() || null,
        items: items.map((i) => ({ viajeId: i.viajeId, monto: Number(i.monto.toFixed(2)) })),
      });
      cerrarNuevaFactura();
      trailersysToast(`Factura ${factura.numero} emitida por ${dinero(factura.total)}.`);
      await cargarModulo();
      renderDetalle(factura, { soloLectura: false });
    } catch (error) {
      trailersysToast(error.message || "No se pudo emitir la factura.", { type: "error" });
    } finally {
      btn.disabled = false;
    }
  });

  // --- Abono de un cliente repartido entre sus facturas abiertas ---
  const abonoModal = $("abonoModalOverlay");
  const abonoCliente = $("abonoCliente");
  const abonoMonto = $("abonoMonto");
  let abonoFacturas = [];

  const abonoAuto = trailersysAutocomplete({
    input: $("abonoClienteBuscar"),
    hidden: abonoCliente,
    resultados: $("abonoClienteResultados"),
    recurso: "clientes",
    etiqueta: (c) => c.nombre,
    detalle: (c) => c.identificacion,
    onSeleccionar: (c) => cargarFacturasAbiertas(c.id),
  });

  function abrirAbono(cliente) {
    $("abonoForm").reset();
    abonoAuto.limpiar();
    abonoFacturas = [];
    $("abonoFacturas").innerHTML = '<div class="table-secondary">Elige un cliente para ver sus facturas con saldo.</div>';
    $("abonoFecha").value = new Date().toLocaleDateString("en-CA");
    $("abonoFecha").max = $("abonoFecha").value;
    $("abonoGuardar").disabled = true;
    $("abonoForm").querySelectorAll(".field-error").forEach((el) => { el.textContent = ""; });
    trailersysOpenModal(abonoModal);
    if (cliente) abonoAuto.seleccionar(cliente);
    else setTimeout(() => $("abonoClienteBuscar").focus(), 50);
  }
  function cerrarAbono() { trailersysCloseModal(abonoModal); }

  async function cargarFacturasAbiertas(clienteId) {
    $("abonoFacturas").innerHTML = '<div class="table-secondary">Buscando facturas con saldo…</div>';
    try {
      const todas = await trailersysApiRequest("GET", `/facturas?clienteId=${clienteId}`);
      abonoFacturas = todas
        .filter((f) => ["Pendiente", "Parcial", "Vencida"].includes(f.estado) && Number(f.saldo) > 0)
        .sort((a, b) => String(a.fechaVencimiento).localeCompare(String(b.fechaVencimiento)) || a.id - b.id);
      const saldo = abonoFacturas.reduce((acc, f) => acc + Number(f.saldo), 0);
      abonoMonto.value = saldo > 0 ? saldo.toFixed(2) : "";
      abonoMonto.max = saldo.toFixed(2);
      $("abonoGuardar").disabled = saldo <= 0;
      pintarReparto();
    } catch (error) {
      $("abonoFacturas").innerHTML = `<div class="field-error">${esc(error.message)}</div>`;
    }
  }

  // Vista previa de cuanto se aplica a cada factura con el monto escrito.
  function pintarReparto() {
    if (!abonoFacturas.length) {
      $("abonoFacturas").innerHTML = abonoCliente.value
        ? '<div class="factura-sin-viajes"><i class="bi bi-check2-circle"></i> Este cliente no tiene facturas con saldo pendiente.</div>'
        : '<div class="table-secondary">Elige un cliente para ver sus facturas con saldo.</div>';
      return;
    }
    let restante = Math.max(0, Number(abonoMonto.value) || 0);
    const saldoTotal = abonoFacturas.reduce((acc, f) => acc + Number(f.saldo), 0);
    const filas = abonoFacturas.map((f) => {
      const parte = Math.min(restante, Number(f.saldo));
      restante = Math.round((restante - parte) * 100) / 100;
      const queda = Number(f.saldo) - parte;
      return `<tr class="${parte > 0 ? "abono-aplica" : ""}">
          <td><div class="table-primary">${esc(f.numero)}</div><div class="table-secondary">Vence ${fecha(f.fechaVencimiento)}${f.estado === "Vencida" ? ' · <span class="factura-vencida">vencida</span>' : ""}</div></td>
          <td class="num">${dinero(f.saldo)}</td>
          <td class="num"><strong>${parte > 0 ? dinero(parte) : "—"}</strong></td>
          <td class="num">${parte > 0 ? (queda <= 0.004 ? '<span class="abono-pagada">Pagada</span>' : dinero(queda)) : dinero(f.saldo)}</td>
        </tr>`;
    }).join("");
    $("abonoFacturas").innerHTML = `
      <table class="report-table factura-lineas abono-tabla">
        <thead><tr><th>Factura</th><th class="num">Saldo</th><th class="num">Se aplica</th><th class="num">Queda</th></tr></thead>
        <tbody>${filas}</tbody>
        <tfoot><tr><td>Saldo del cliente</td><td class="num">${dinero(saldoTotal)}</td><td class="num">${dinero(Math.min(saldoTotal, Number(abonoMonto.value) || 0))}</td><td class="num">${dinero(Math.max(0, saldoTotal - (Number(abonoMonto.value) || 0)))}</td></tr></tfoot>
      </table>`;
  }

  abonoMonto.addEventListener("input", pintarReparto);
  $("abonoForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const campoCliente = $("fieldAbonoCliente");
    campoCliente.querySelector(".field-error").textContent = "";
    const errorMonto = abonoMonto.closest(".field").querySelector(".field-error");
    errorMonto.textContent = "";
    const monto = Number(abonoMonto.value);
    const saldo = abonoFacturas.reduce((acc, f) => acc + Number(f.saldo), 0);
    if (!abonoCliente.value) { campoCliente.querySelector(".field-error").textContent = "Elige un cliente de la lista."; return; }
    if (!(monto > 0)) { errorMonto.textContent = "Ingresa un monto mayor a 0."; return; }
    if (monto > saldo + 0.001) { errorMonto.textContent = `No puede superar el saldo del cliente (${dinero(saldo)}).`; return; }
    const btn = $("abonoGuardar");
    btn.disabled = true;
    try {
      const r = await trailersysApiRequest("POST", "/facturas/pagos-cliente", {
        clienteId: Number(abonoCliente.value),
        monto: Number(monto.toFixed(2)),
        fecha: $("abonoFecha").value || null,
        metodo: $("abonoMetodo").value,
        referencia: $("abonoReferencia").value.trim() || null,
      });
      cerrarAbono();
      const pagadas = r.facturas.filter((f) => f.estado === "Pagada").length;
      trailersysToast(`Abono de ${dinero(r.aplicado)} aplicado a ${r.facturas.length} factura${r.facturas.length === 1 ? "" : "s"}`
        + `${pagadas ? ` (${pagadas} pagada${pagadas === 1 ? "" : "s"})` : ""}. Saldo del cliente: ${dinero(r.saldoCliente)}.`);
      window.dispatchEvent(new CustomEvent("trailersys:data-changed", { detail: { modulo: "facturacion" } }));
      await cargarModulo();
    } catch (error) {
      trailersysToast(error.message || "No se pudo registrar el abono.", { type: "error" });
    } finally {
      btn.disabled = false;
    }
  });
  $("btnRegistrarAbono").addEventListener("click", () => abrirAbono());
  $("abonoCerrar").addEventListener("click", cerrarAbono);
  $("abonoCancelar").addEventListener("click", cerrarAbono);
  abonoModal.addEventListener("click", (e) => { if (e.target === abonoModal) cerrarAbono(); });

  $("btnNuevaFactura").addEventListener("click", abrirNuevaFactura);
  $("facturaModalClose").addEventListener("click", cerrarNuevaFactura);
  $("facturaCancelar").addEventListener("click", cerrarNuevaFactura);
  modal.addEventListener("click", (e) => { if (e.target === modal) cerrarNuevaFactura(); });

  // ======================================================================
  // Autoservicio del Cliente: Mis facturas
  // ======================================================================
  async function cargarMisProformas() {
    const cont = $("misProformasLista");
    try {
      const lista = await trailersysApiRequest("GET", "/mis-proformas");
      // Primero lo que hay que pagar; las facturadas/anuladas viejas no hacen falta aqui.
      const vigentes = lista.filter((p) => p.estado === "Vigente");
      $("misProformasPanel").hidden = lista.length === 0;
      trailersysAnticipos.pintarLista(cont, vigentes.length ? vigentes : lista.slice(0, 5), "cliente");
    } catch (error) {
      cont.innerHTML = `<div class="dashboard-empty">${esc(error.message)}</div>`;
    }
  }

  async function cargarMisFacturas() {
    cargarMisProformas();
    const misBody = $("misFacturasBody");
    misBody.innerHTML = '<tr class="loading-row"><td colspan="7">Cargando facturas…</td></tr>';
    try {
      facturasCache = await trailersysApiRequest("GET", "/mis-facturas");
      const abiertas = facturasCache.filter((f) => f.estado !== "Pagada");
      const saldo = abiertas.reduce((a, f) => a + Number(f.saldo), 0);
      const vencidas = facturasCache.filter((f) => f.estado === "Vencida");
      const vencido = vencidas.reduce((a, f) => a + Number(f.saldo), 0);
      $("misFacturasStats").innerHTML = [
        statCard("bi-wallet2", dinero(saldo), `Saldo pendiente · ${abiertas.length} factura${abiertas.length === 1 ? "" : "s"}`, "info"),
        statCard("bi-exclamation-octagon", dinero(vencido), `Vencido · ${vencidas.length}`, vencido > 0 ? "danger" : ""),
        statCard("bi-check2-circle", String(facturasCache.length - abiertas.length), "Facturas pagadas", "success"),
      ].join("");
      $("misFacturasEmpty").hidden = facturasCache.length > 0;
      misBody.closest(".table-wrap").hidden = facturasCache.length === 0;
      misBody.innerHTML = facturasCache.map((f) => `
        <tr class="fila-clicable" data-id="${f.id}">
          <td><div class="table-primary">${esc(f.numero)}</div><div class="table-secondary">${f.detalles.length} viaje${f.detalles.length === 1 ? "" : "s"}</div></td>
          <td>${fecha(f.fechaEmision)}</td>
          <td>${fecha(f.fechaVencimiento)}</td>
          <td class="num">${dinero(f.total)}</td>
          <td class="num ${Number(f.saldo) > 0 ? "factura-saldo" : ""}">${dinero(f.saldo)}</td>
          <td>${badge(f.estado)}</td>
          <td class="num"><button type="button" class="btn btn-ghost btn-sm" data-id="${f.id}"><i class="bi bi-eye"></i>Ver</button></td>
        </tr>`).join("");
    } catch (error) {
      misBody.innerHTML = `<tr class="loading-row"><td colspan="7">${esc(error.message)}</td></tr>`;
    }
  }

  if (esCliente) {
    document.addEventListener("trailersys:anticipos-cambio", () => {
      if ($("misProformasLista")?.offsetParent) cargarMisProformas();
    });
    $("misFacturasBody").addEventListener("click", (e) => {
      const fila = e.target.closest("[data-id]");
      if (fila) abrirDetalle(fila.dataset.id, { soloLectura: true });
    });
  }

  window.addEventListener("trailersys:module-activated", (e) => {
    if (e.detail.module === "facturacion" && puedeVer) cargarModulo();
    if (e.detail.module === "mis-facturas" && esCliente) cargarMisFacturas();
  });
})();
