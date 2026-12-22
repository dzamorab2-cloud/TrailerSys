// Reporte de cobros (Facturación): lo cobrado en un período por forma de pago y
// banco, más la foto de hoy de cheques por cobrar, pagos por verificar, saldo a
// favor y cartera. Se exporta a Excel (una hoja por sección) y a PDF (generado
// en el servidor con el mismo estilo que facturas y proformas).
(function () {
  const session = trailersysGetSession();
  if (!TRAILERSYS_ROLES[session?.role]?.modules.includes("facturacion")) return;

  const boton = document.getElementById("btnReporteCobros");
  if (!boton) return;
  boton.hidden = false;

  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const dinero = (n) => Number(n || 0).toLocaleString("es-EC", { style: "currency", currency: "USD" });
  const fecha = (iso) => {
    if (!iso) return "—";
    const [y, m, d] = String(iso).slice(0, 10).split("-").map(Number);
    return new Date(y, m - 1, d).toLocaleDateString("es-EC", { day: "2-digit", month: "short", year: "numeric" });
  };
  const MESES = ["ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic"];
  const mes = (clave) => { const [y, m] = clave.split("-"); return `${MESES[Number(m) - 1]} ${y}`; };
  const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  const num = (n) => Math.round(Number(n || 0) * 100) / 100;

  let overlay = null;
  let reporte = null;
  let clientesCargados = false;

  function crearModal() {
    if (overlay) return;
    const hoy = new Date();
    overlay = document.createElement("div");
    overlay.className = "modal-overlay";
    overlay.id = "reporteCobrosOverlay";
    overlay.innerHTML = `
      <div class="modal-dialog modal-dialog-wide rc-dialog" role="dialog" aria-modal="true" aria-labelledby="repCobrosTitulo">
        <div class="modal-header">
          <h3 id="repCobrosTitulo"><i class="bi bi-cash-stack"></i> Reporte de cobros</h3>
          <button type="button" class="modal-close" id="repCobrosCerrar" aria-label="Cerrar"><i class="bi bi-x-lg"></i></button>
        </div>
        <div class="rc-filtros">
          <label>Desde<input type="date" id="repCobrosDesde" class="select-pill" value="${iso(new Date(hoy.getFullYear(), hoy.getMonth(), 1))}" /></label>
          <label>Hasta<input type="date" id="repCobrosHasta" class="select-pill" value="${iso(hoy)}" /></label>
          <label>Cliente<select id="repCobrosCliente" class="select-pill"><option value="">Todos los clientes</option></select></label>
          <div class="rc-rapidos">
            <button type="button" class="btn btn-ghost" data-rango="mes">Este mes</button>
            <button type="button" class="btn btn-ghost" data-rango="anio">Este año</button>
            <button type="button" class="btn btn-ghost" data-rango="todo">Todo</button>
          </div>
          <div class="rc-exportar">
            <button type="button" class="btn btn-ghost" id="repCobrosExcel" disabled><i class="bi bi-file-earmark-excel"></i> Excel</button>
            <button type="button" class="btn btn-primary" id="repCobrosPdf" disabled><i class="bi bi-file-earmark-pdf"></i> PDF</button>
          </div>
        </div>
        <p class="form-error" id="repCobrosError" hidden></p>
        <div id="repCobrosCuerpo" class="rc-cuerpo"><div class="dashboard-empty">Cargando…</div></div>
      </div>`;
    document.body.appendChild(overlay);
    const cerrar = () => trailersysCloseModal(overlay);
    overlay.querySelector("#repCobrosCerrar").addEventListener("click", cerrar);
    overlay.addEventListener("click", (e) => { if (e.target === overlay) cerrar(); });
    document.addEventListener("keydown", (e) => { if (e.key === "Escape" && overlay.classList.contains("open")) cerrar(); });
    ["repCobrosDesde", "repCobrosHasta", "repCobrosCliente"].forEach((id) => overlay.querySelector(`#${id}`).addEventListener("change", cargar));
    overlay.querySelector(".rc-rapidos").addEventListener("click", (e) => {
      const b = e.target.closest("[data-rango]");
      if (!b) return;
      const h = new Date();
      const desde = { mes: new Date(h.getFullYear(), h.getMonth(), 1), anio: new Date(h.getFullYear(), 0, 1), todo: null }[b.dataset.rango];
      overlay.querySelector("#repCobrosDesde").value = desde ? iso(desde) : "";
      overlay.querySelector("#repCobrosHasta").value = desde ? iso(h) : "";
      cargar();
    });
    overlay.querySelector("#repCobrosExcel").addEventListener("click", exportarExcel);
    overlay.querySelector("#repCobrosPdf").addEventListener("click", () =>
      trailersysDescargarPdf(`/reportes/cobros/pdf?${parametros()}`, `Reporte-cobros-${iso(new Date())}.pdf`)
        .catch((err) => mostrarError(err.message)));
  }

  async function cargarClientes() {
    if (clientesCargados) return;
    try {
      const { filas: clientes } = await trailersysExportar.paginas("clientes", {}, 2000);
      const select = overlay.querySelector("#repCobrosCliente");
      clientes
        .slice().sort((a, b) => a.nombre.localeCompare(b.nombre, "es"))
        .forEach((c) => select.insertAdjacentHTML("beforeend", `<option value="${c.id}">${esc(c.nombre)}</option>`));
      clientesCargados = true;
    } catch {
      /* sin lista de clientes el reporte sigue funcionando para todos */
    }
  }

  function parametros() {
    const p = new URLSearchParams();
    const desde = overlay.querySelector("#repCobrosDesde").value;
    const hasta = overlay.querySelector("#repCobrosHasta").value;
    const cliente = overlay.querySelector("#repCobrosCliente").value;
    if (desde) p.set("desde", desde);
    if (hasta) p.set("hasta", hasta);
    if (cliente) p.set("clienteId", cliente);
    return p.toString();
  }

  function mostrarError(mensaje) {
    const el = overlay.querySelector("#repCobrosError");
    el.textContent = mensaje || "";
    el.hidden = !mensaje;
  }

  async function cargar() {
    mostrarError("");
    const cuerpo = overlay.querySelector("#repCobrosCuerpo");
    cuerpo.innerHTML = `<div class="dashboard-empty">Cargando…</div>`;
    try {
      reporte = await trailersysApiRequest("GET", `/reportes/cobros?${parametros()}`);
      pintar(cuerpo);
    } catch (err) {
      reporte = null;
      cuerpo.innerHTML = "";
      mostrarError(err.message);
    }
    overlay.querySelector("#repCobrosExcel").disabled = !reporte;
    overlay.querySelector("#repCobrosPdf").disabled = !reporte;
  }

  const tarjeta = (icono, valor, etiqueta, tono = "") =>
    `<div class="stat-card ${tono}"><div class="stat-card-icon"><i class="bi ${icono}"></i></div><div><div class="stat-card-value">${valor}</div><div class="stat-card-label">${esc(etiqueta)}</div></div></div>`;

  function tabla(headers, filas, vacio, alinear = []) {
    if (!filas.length) return `<div class="dashboard-empty rc-vacio">${esc(vacio)}</div>`;
    const td = (v, i) => `<td${alinear.includes(i) ? ' class="num"' : ""}>${v}</td>`;
    return `<div class="table-wrap"><table class="data-table rc-tabla"><thead><tr>${headers.map((h, i) => `<th${alinear.includes(i) ? ' class="num"' : ""}>${esc(h)}</th>`).join("")}</tr></thead>
      <tbody>${filas.map((f) => `<tr>${f.map(td).join("")}</tr>`).join("")}</tbody></table></div>`;
  }

  function barras(grupos) {
    if (!grupos.length) return `<div class="dashboard-empty rc-vacio">Sin cobros en el período.</div>`;
    const max = Math.max(...grupos.map((g) => Number(g.monto)), 1);
    return `<ul class="rc-barras">${grupos.map((g) => `
      <li><span class="rc-barra-nombre">${esc(g.nombre)} <small>(${g.cantidad})</small></span>
        <span class="rc-barra"><i style="width:${Math.max(3, (Number(g.monto) / max) * 100)}%"></i></span>
        <strong>${dinero(g.monto)}</strong></li>`).join("")}</ul>`;
  }

  const filasAnticipo = (lista) => lista.map((a) => [
    esc(a.numero), esc(a.proforma), esc(a.cliente), fecha(a.fecha),
    esc([a.metodo, a.banco, a.referencia].filter(Boolean).join(" · ")) + (a.reportadoPorCliente ? ' <span class="badge badge-info">Cliente</span>' : ""),
    dinero(a.monto),
  ]);

  function pintar(cuerpo) {
    const r = reporte;
    const s = r.resumen;
    cuerpo.innerHTML = `
      <div class="stats-row rc-stats">
        ${tarjeta("bi-cash-coin", dinero(s.totalCobrado), "Cobrado en el período", "tone-success")}
        ${tarjeta("bi-piggy-bank", dinero(s.anticiposConfirmados), `Por adelantado (${s.cantidadAnticipos} anticipos)`)}
        ${tarjeta("bi-receipt", dinero(s.pagosFacturas), `Pagos en facturas (${s.cantidadPagos})`)}
        ${tarjeta("bi-bank", dinero(s.chequesPorCobrar), "Cheques por cobrar", s.chequesPorCobrar > 0 ? "tone-warning" : "")}
        ${tarjeta("bi-hourglass-split", dinero(s.porVerificar), "Pagos por verificar", s.porVerificar > 0 ? "tone-warning" : "")}
        ${tarjeta("bi-arrow-counterclockwise", dinero(s.saldoAFavor), "Saldo a favor de clientes")}
        ${tarjeta("bi-wallet2", dinero(s.carteraPendiente), `Cartera (vencido ${dinero(s.carteraVencida)})`, s.carteraVencida > 0 ? "tone-danger" : "")}
      </div>
      <p class="rc-nota">Lo cobrado depende del período. Cheques, pagos por verificar, saldo a favor y cartera muestran la situación de hoy${r.clienteNombre ? ` de <strong>${esc(r.clienteNombre)}</strong>` : ""}.</p>
      <div class="rc-grid">
        <section><h4>Por forma de pago</h4>${barras(r.porForma)}</section>
        <section><h4>Por banco</h4>${barras(r.porBanco)}</section>
      </div>
      <section><h4>Por mes</h4>${tabla(["Mes", "Anticipos", "Pagos en facturas", "Total"],
        r.porMes.map((m) => [mes(m.mes), dinero(m.anticipos), dinero(m.pagosFacturas), `<strong>${dinero(Number(m.anticipos) + Number(m.pagosFacturas))}</strong>`]),
        "Sin cobros en el período.", [1, 2, 3])}</section>
      <section><h4>Cheques por cobrar</h4>${tabla(["N.º", "Proforma", "Cliente", "Fecha", "Banco / comprobante", "Monto"],
        filasAnticipo(r.chequesPorCobrar), "No hay cheques pendientes de cobro.", [5])}</section>
      <section><h4>Pagos por verificar</h4>${tabla(["N.º", "Proforma", "Cliente", "Fecha", "Forma / comprobante", "Monto"],
        filasAnticipo(r.porVerificar), "No hay pagos esperando verificación.", [5])}</section>
      <div class="rc-grid">
        <section><h4>Saldo a favor por cliente</h4>${tabla(["Cliente", "Anticipos", "Saldo"],
          r.saldoAFavor.map((c) => [esc(c.cliente), c.anticipos, dinero(c.monto)]), "Ningún cliente tiene saldo a favor.", [1, 2])}</section>
        <section><h4>Cartera pendiente</h4>${tabla(["Cliente", "Facturas", "Vence desde", "Vencido", "Saldo"],
          r.cartera.map((c) => [esc(c.cliente), c.facturas, fecha(c.vencimientoMasAntiguo),
            Number(c.vencido) > 0 ? `<span class="rc-vencido">${dinero(c.vencido)}</span>` : dinero(0), dinero(c.saldo)]),
          "No hay facturas con saldo pendiente.", [1, 3, 4])}</section>
      </div>`;
  }

  function exportarExcel() {
    if (!reporte) return;
    const r = reporte;
    const s = r.resumen;
    const periodo = r.desde || r.hasta ? `Del ${r.desde || "inicio"} al ${r.hasta || "hoy"}` : "Todo el historial";
    const sub = `${periodo} · ${r.clienteNombre || "Todos los clientes"}`;
    const anticipos = (lista) => lista.map((a) => [a.numero, a.proforma, a.cliente, a.fecha, a.metodo, a.banco || "", a.referencia || "", num(a.monto), a.reportadoPorCliente ? "Cliente" : "Oficina"]);
    const colsAnt = ["N.º", "Proforma", "Cliente", "Fecha", "Forma", "Banco", "Referencia", "Monto", "Registrado por"];
    trailersysExportar.excel({
      nombre: "reporte-cobros",
      hojas: [
        { hoja: "Resumen", titulo: `Reporte de cobros · ${sub}`, headers: ["Concepto", "Cantidad", "Monto"], rows: [
          ["Anticipos confirmados (por adelantado)", s.cantidadAnticipos, num(s.anticiposConfirmados)],
          ["Pagos registrados en facturas", s.cantidadPagos, num(s.pagosFacturas)],
          ["Total cobrado en el período", s.cantidadAnticipos + s.cantidadPagos, num(s.totalCobrado)],
          ["Cheques por cobrar (hoy)", r.chequesPorCobrar.length, num(s.chequesPorCobrar)],
          ["Pagos por verificar (hoy)", r.porVerificar.length, num(s.porVerificar)],
          ["Saldo a favor de clientes (hoy)", r.saldoAFavor.length, num(s.saldoAFavor)],
          ["Cartera pendiente (hoy)", r.cartera.length, num(s.carteraPendiente)],
          ["Cartera vencida (hoy)", "", num(s.carteraVencida)],
        ] },
        { hoja: "Por mes", titulo: sub, headers: ["Mes", "Anticipos", "Pagos en facturas", "Total"],
          rows: r.porMes.map((m) => [m.mes, num(m.anticipos), num(m.pagosFacturas), num(Number(m.anticipos) + Number(m.pagosFacturas))]) },
        { hoja: "Por forma", titulo: sub, headers: ["Forma de pago", "Cantidad", "Monto"], rows: r.porForma.map((g) => [g.nombre, g.cantidad, num(g.monto)]) },
        { hoja: "Por banco", titulo: sub, headers: ["Banco", "Cantidad", "Monto"], rows: r.porBanco.map((g) => [g.nombre, g.cantidad, num(g.monto)]) },
        { hoja: "Cheques por cobrar", headers: colsAnt, rows: anticipos(r.chequesPorCobrar) },
        { hoja: "Por verificar", headers: colsAnt, rows: anticipos(r.porVerificar) },
        { hoja: "Saldo a favor", headers: ["Cliente", "Anticipos", "Saldo a favor"], rows: r.saldoAFavor.map((c) => [c.cliente, c.anticipos, num(c.monto)]) },
        { hoja: "Cartera", headers: ["Cliente", "Facturas", "Vence desde", "Vencido", "Saldo"],
          rows: r.cartera.map((c) => [c.cliente, c.facturas, c.vencimientoMasAntiguo || "", num(c.vencido), num(c.saldo)]) },
      ],
    });
  }

  boton.addEventListener("click", () => {
    crearModal();
    trailersysOpenModal(overlay);
    cargarClientes();
    cargar();
  });
})();
