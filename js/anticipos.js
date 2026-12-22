/**
 * Proforma y anticipos de un viaje (modal compartido).
 *
 * - Oficina (administrador / coordinador): registra pagos con forma de pago,
 *   banco y comprobante; confirma o rechaza los que reporta el cliente;
 *   marca cheques como cobrados; cambia el valor; aplica saldo a favor y
 *   genera la factura final. Solo el administrador autoriza una salida sin
 *   anticipo (con motivo). Supervision solo consulta.
 * - Cliente: ve cuanto pago, cuanto falta y reporta un pago con su
 *   comprobante (queda "Por verificar" hasta que la oficina lo confirme).
 *
 * Uso: trailersysAnticipos.abrirPorViaje(viajeId) / .abrirProforma(proforma, "cliente").
 * Avisa los cambios con el evento "trailersys:anticipos-cambio" en document.
 */
const trailersysAnticipos = (function () {
  const METODOS = ["Transferencia", "Depósito", "Cheque", "Efectivo", "Tarjeta"];
  const BANCOS = ["Banco Pichincha", "Banco Guayaquil", "Banco del Pacífico", "Produbanco", "Banco Bolivariano",
    "Banco Internacional", "Banco del Austro", "Banco de Machala", "BanEcuador", "Cooperativa JEP", "Diners Club",
    "Banco Solidario", "Banco General Rumiñahui", "Banco de Loja"];
  const ESTADO_PAGO = {
    "Por verificar": "badge-warning",
    "Cheque por cobrar": "badge-info",
    Confirmado: "badge-success",
    Rechazado: "badge-danger",
  };
  const ESTADO_PROFORMA = { Vigente: "badge-info", Facturada: "badge-success", Anulada: "badge-danger" };

  const dinero = (n) => Number(n || 0).toLocaleString("es-EC", { style: "currency", currency: "USD" });
  const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const fecha = (v) => (v ? new Date(`${String(v).slice(0, 10)}T12:00:00`).toLocaleDateString("es-EC", { day: "2-digit", month: "short", year: "numeric" }) : "—");
  const hoyIso = () => {
    const d = new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  };

  let overlay = null;
  let estado = { modo: "oficina", proforma: null, formAbierto: false };

  function rol() {
    return trailersysGetSession()?.role || "";
  }
  function puedeGestionar() {
    return estado.modo === "oficina" && (rol() === "administrador" || rol() === "coordinador");
  }

  function crearModal() {
    if (overlay) return;
    overlay = document.createElement("div");
    overlay.className = "modal-overlay";
    overlay.id = "anticipoOverlay";
    overlay.innerHTML = `
      <div class="modal-dialog modal-dialog-wide anticipo-dialog" role="dialog" aria-modal="true" aria-labelledby="anticipoTitulo">
        <div class="modal-header">
          <h3 id="anticipoTitulo">Proforma y anticipos</h3>
          <button type="button" class="modal-close" id="anticipoCerrar" aria-label="Cerrar"><i class="bi bi-x-lg"></i></button>
        </div>
        <div id="anticipoCuerpo" class="anticipo-cuerpo"></div>
      </div>
      <div class="anticipo-foto" id="anticipoFoto" hidden>
        <button type="button" class="modal-close" id="anticipoFotoCerrar" aria-label="Cerrar foto"><i class="bi bi-x-lg"></i></button>
        <img alt="Comprobante del pago" id="anticipoFotoImg" />
      </div>`;
    document.body.appendChild(overlay);
    const cerrar = () => trailersysCloseModal(overlay);
    overlay.querySelector("#anticipoCerrar").addEventListener("click", cerrar);
    overlay.addEventListener("click", (e) => { if (e.target === overlay) cerrar(); });
    document.addEventListener("keydown", (e) => {
      if (e.key !== "Escape" || !overlay.classList.contains("open")) return;
      const foto = overlay.querySelector("#anticipoFoto");
      if (!foto.hidden) foto.hidden = true;
      else cerrar();
    });
    overlay.querySelector("#anticipoFotoCerrar").addEventListener("click", () => { overlay.querySelector("#anticipoFoto").hidden = true; });
    overlay.querySelector("#anticipoCuerpo").addEventListener("click", onClick);
    overlay.querySelector("#anticipoCuerpo").addEventListener("submit", onSubmit);
    overlay.querySelector("#anticipoCuerpo").addEventListener("change", (e) => {
      if (e.target.id === "anticipoMetodo") ajustarAyudaMetodo();
    });
  }

  // ------------------------------------------------------------------ abrir

  async function abrirPorViaje(viajeId) {
    crearModal();
    estado = { modo: "oficina", proforma: null, formAbierto: false };
    cuerpo().innerHTML = `<div class="dashboard-empty">Cargando proforma…</div>`;
    titulo().textContent = `Proforma del viaje #${viajeId}`;
    trailersysOpenModal(overlay);
    try {
      const p = await trailersysApiRequest("GET", `/proformas/por-viaje/${viajeId}`);
      if (!p) {
        cuerpo().innerHTML = `<div class="anticipo-vacio">
            <i class="bi bi-receipt"></i>
            <strong>Este viaje no tiene proforma</strong>
            <p>Se registró antes de la regla del anticipo o sin valor del servicio, así que no se bloquea su salida.
            ${puedeGestionarOficina() ? "Para cobrar un anticipo, edita el viaje (mientras esté Programado) e ingresa el valor del servicio." : ""}</p>
          </div>`;
        return;
      }
      pintar(p);
    } catch (error) {
      cuerpo().innerHTML = `<div class="dashboard-empty">${esc(error.message)}</div>`;
    }
  }

  function abrirProforma(proforma, modo = "cliente") {
    crearModal();
    estado = { modo, proforma: null, formAbierto: modo === "cliente" && proforma.estado === "Vigente" && Number(proforma.saldoPendiente) > 0 && Number(proforma.disponibleParaRegistrar) > 0 };
    pintar(proforma);
    trailersysOpenModal(overlay);
  }

  function puedeGestionarOficina() {
    return rol() === "administrador" || rol() === "coordinador";
  }

  const cuerpo = () => overlay.querySelector("#anticipoCuerpo");
  const titulo = () => overlay.querySelector("#anticipoTitulo");

  // ------------------------------------------------------------------ pintar

  function pintar(p) {
    estado.proforma = p;
    titulo().textContent = `Proforma ${p.numero} · Viaje #${p.viajeId}`;
    const pctMin = Math.max(0, Math.min(100, Number(p.porcentajeMinimo) || 0));
    const pctPagado = Math.max(0, Math.min(100, Number(p.porcentajePagado) || 0));
    const pctVerif = p.total > 0 ? Math.max(0, Math.min(100 - pctPagado, Math.round((Number(p.enVerificacion) / Number(p.total)) * 100))) : 0;
    const vigente = p.estado === "Vigente";
    const gestion = puedeGestionar() && vigente;
    const programado = p.estadoViaje === "Programado";

    const banner = !vigente
      ? `<div class="anticipo-banner is-neutral" id="anticipoEstadoSalida"><i class="bi bi-info-circle"></i><div><strong>${esc(p.estado === "Facturada" ? `Facturada en ${p.facturaNumero}` : "Proforma anulada")}</strong><span>${esc(p.mensajeHabilitacion)}</span></div></div>`
      : !programado
        ? `<div class="anticipo-banner is-neutral" id="anticipoEstadoSalida"><i class="bi bi-truck"></i><div><strong>El viaje está ${esc(p.estadoViaje)}</strong><span>${p.estadoViaje === "Finalizado" ? "Genera la factura final para descontar los anticipos." : "Los pagos que se registren se descontarán en la factura final."}</span></div></div>`
        : p.habilitadoParaSalir
          ? `<div class="anticipo-banner is-ok" id="anticipoEstadoSalida"><i class="bi bi-check-circle-fill"></i><div><strong>Habilitado para salir</strong><span>${esc(p.mensajeHabilitacion)}</span></div></div>`
          : `<div class="anticipo-banner is-wait" id="anticipoEstadoSalida"><i class="bi bi-hourglass-split"></i><div><strong>Esperando anticipo · faltan ${dinero(p.faltaParaMinimo)}</strong><span>${esc(p.mensajeHabilitacion.replace(/^No puede salir: /, ""))}</span></div></div>`;

    const autorizacion = p.autorizadaSinAnticipo
      ? `<div class="anticipo-nota"><i class="bi bi-shield-check"></i> Salida autorizada sin anticipo por <strong>${esc(p.autorizadoPor)}</strong> el ${esc(new Date(p.fechaAutorizacion).toLocaleString("es-EC"))}: “${esc(p.motivoAutorizacion)}”</div>`
      : "";

    const acciones = [];
    if (gestion) {
      acciones.push(`<button type="button" class="btn btn-primary" data-accion="nuevo" id="anticipoNuevo"${estado.formAbierto ? " hidden" : ""}><i class="bi bi-plus-lg"></i> Registrar pago</button>`);
      acciones.push(`<button type="button" class="btn btn-ghost" data-accion="valor"><i class="bi bi-pencil"></i> Cambiar valor</button>`);
      if (Number(p.saldoAFavorCliente) > 0 && Number(p.disponibleParaRegistrar) > 0) {
        acciones.push(`<button type="button" class="btn btn-ghost" data-accion="saldo"><i class="bi bi-arrow-left-right"></i> Usar saldo a favor (${dinero(p.saldoAFavorCliente)})</button>`);
      }
      if (rol() === "administrador" && programado && !p.habilitadoParaSalir) {
        acciones.push(`<button type="button" class="btn btn-ghost anticipo-btn-alerta" data-accion="autorizar"><i class="bi bi-shield-exclamation"></i> Autorizar salida sin anticipo</button>`);
      }
      if (p.estadoViaje === "Finalizado") {
        acciones.push(`<button type="button" class="btn btn-primary" data-accion="facturar"><i class="bi bi-receipt"></i> Generar factura final</button>`);
      }
    }
    if (estado.modo === "cliente" && vigente && Number(p.disponibleParaRegistrar) > 0) {
      acciones.push(`<button type="button" class="btn btn-primary" data-accion="nuevo" id="anticipoNuevo"${estado.formAbierto ? " hidden" : ""}><i class="bi bi-cloud-upload"></i> Reportar un pago</button>`);
    }
    acciones.push(`<button type="button" class="btn btn-ghost" data-accion="pdf" id="anticipoPdf"><i class="bi bi-file-earmark-pdf"></i> Descargar PDF</button>`);
    if (estado.modo === "oficina" && p.estado === "Facturada" && p.facturaNumero && typeof trailersysIrAModulo === "function") {
      acciones.push(`<button type="button" class="btn btn-ghost" data-accion="ir-factura"><i class="bi bi-box-arrow-up-right"></i> Ver ${esc(p.facturaNumero)} en Facturación</button>`);
    }

    cuerpo().innerHTML = `
      <div class="anticipo-cabecera">
        <div>
          <span class="badge ${ESTADO_PROFORMA[p.estado] || "badge-info"}">${esc(p.estado)}</span>
          <strong>${esc(p.origen)} <i class="bi bi-arrow-right"></i> ${esc(p.destino)}</strong>
          <small>${esc(p.clienteNombre)} · sale ${esc(p.fechaSalida ? new Date(p.fechaSalida).toLocaleString("es-EC", { dateStyle: "medium", timeStyle: "short" }) : "—")}</small>
        </div>
      </div>
      ${banner}
      ${autorizacion}
      <div class="anticipo-cifras">
        <div><span>Subtotal</span><strong>${dinero(p.subtotal)}</strong></div>
        <div><span>IVA ${Number(p.ivaPorcentaje)}%</span><strong>${dinero(p.iva)}</strong></div>
        <div class="is-total"><span>Total</span><strong id="anticipoTotal">${dinero(p.total)}</strong></div>
        <div><span>Anticipo mínimo (${pctMin}%)</span><strong>${dinero(p.minimoRequerido)}</strong></div>
        <div class="is-ok"><span>Pagado y confirmado</span><strong id="anticipoPagado">${dinero(p.pagadoConfirmado)}</strong></div>
        <div class="is-wait"><span>Por verificar / cobrar</span><strong>${dinero(p.enVerificacion)}</strong></div>
        <div><span>Falta por pagar</span><strong id="anticipoFalta">${dinero(p.saldoPendiente)}</strong></div>
      </div>
      <div class="anticipo-barra" title="${pctPagado}% pagado · mínimo ${pctMin}%">
        <span class="is-pagado" style="width:${pctPagado}%"></span>
        <span class="is-verif" style="width:${pctVerif}%"></span>
        ${pctMin > 0 && pctMin < 100 ? `<i class="anticipo-meta" style="left:${pctMin}%"><b>mín. ${pctMin}%</b></i>` : ""}
      </div>
      <div class="anticipo-leyenda"><span class="is-pagado">Confirmado ${pctPagado}%</span><span class="is-verif">Por verificar</span></div>
      ${acciones.length ? `<div class="anticipo-acciones">${acciones.join("")}</div>` : ""}
      <div id="anticipoFormWrap">${estado.formAbierto ? formulario(p) : ""}</div>
      <h4 class="anticipo-subtitulo">Pagos (${p.anticipos.length})</h4>
      ${tabla(p)}`;
    if (estado.formAbierto) ajustarAyudaMetodo();
  }

  function tabla(p) {
    if (!p.anticipos.length) {
      return `<div class="anticipo-vacio-pagos">Todavía no hay pagos registrados${estado.modo === "cliente" ? ". Cuando hagas una transferencia o depósito, repórtalo aquí con tu comprobante." : "."}</div>`;
    }
    const gestion = puedeGestionar();
    const filas = p.anticipos.map((a) => {
      const acciones = [];
      if (a.tieneComprobante) {
        acciones.push(`<button type="button" class="icon-btn" data-accion="foto" data-id="${a.id}" title="Ver foto del comprobante"><i class="bi bi-image"></i></button>`);
      }
      if (gestion && a.estado === "Por verificar") {
        acciones.push(`<button type="button" class="icon-btn success" data-accion="confirmar" data-id="${a.id}" title="${a.metodo === "Cheque" ? "Recibí el cheque (pasa a por cobrar)" : "Confirmar: el dinero ya está en la cuenta"}"><i class="bi bi-check-lg"></i></button>`);
      }
      if (gestion && a.estado === "Cheque por cobrar") {
        acciones.push(`<button type="button" class="icon-btn success" data-accion="confirmar" data-id="${a.id}" title="Marcar cheque como cobrado"><i class="bi bi-cash-coin"></i></button>`);
      }
      if (gestion && (a.estado === "Por verificar" || a.estado === "Cheque por cobrar")) {
        acciones.push(`<button type="button" class="icon-btn danger" data-accion="rechazar" data-id="${a.id}" title="Rechazar"><i class="bi bi-x-lg"></i></button>`);
      }
      if (gestion && rol() === "administrador" && a.estado === "Confirmado" && !a.aplicadoEnFactura && p.estado === "Vigente") {
        acciones.push(`<button type="button" class="icon-btn danger" data-accion="anular" data-id="${a.id}" title="Anular (registrado por error)"><i class="bi bi-arrow-counterclockwise"></i></button>`);
      }
      const detalle = [a.banco, a.referencia ? `Comp. ${a.referencia}` : ""].filter(Boolean).join(" · ");
      const nota = a.estado === "Rechazado" && a.motivoRechazo ? `Rechazado: ${a.motivoRechazo}` : a.observacion || "";
      return `<tr class="anticipo-fila" data-id="${a.id}">
          <td><strong>${esc(a.numero)}</strong><small>${fecha(a.fecha)}</small></td>
          <td>${esc(a.metodo)}<small>${esc(detalle || "—")}</small></td>
          <td class="num">${dinero(a.monto)}</td>
          <td><span class="badge ${ESTADO_PAGO[a.estado] || "badge-info"}">${esc(a.estado)}</span>${a.aplicadoEnFactura ? '<small>Aplicado en la factura</small>' : ""}</td>
          <td><small>${a.reportadoPorCliente ? "Reportado por el cliente" : `Registrado por ${esc(a.registradoPor)}`}${a.verificadoPor ? ` · verificado por ${esc(a.verificadoPor)}` : ""}</small>${nota ? `<small class="anticipo-obs">${esc(nota)}</small>` : ""}</td>
          <td class="acciones">${acciones.join("")}</td>
        </tr>`;
    }).join("");
    return `<div class="anticipo-tabla-wrap"><table class="anticipo-tabla">
        <thead><tr><th>Pago</th><th>Forma</th><th class="num">Monto</th><th>Estado</th><th>Registro</th><th></th></tr></thead>
        <tbody>${filas}</tbody></table></div>`;
  }

  function formulario(p) {
    const cliente = estado.modo === "cliente";
    const sugerido = Number(p.faltaParaMinimo) > 0 ? Number(p.faltaParaMinimo) : Number(p.disponibleParaRegistrar);
    const maximo = Number(p.disponibleParaRegistrar);
    return `
      <form id="anticipoForm" class="form-grid anticipo-form" novalidate>
        <p class="anticipo-form-titulo field-span-2">${cliente ? "Reporta tu pago: la oficina lo revisará y, al confirmarlo, contará para el anticipo." : "Registrar un pago recibido"}</p>
        <div class="field" id="fieldAnticipoMonto">
          <label for="anticipoMonto">Monto *</label>
          <div class="input-wrap"><i class="bi bi-currency-dollar"></i>
            <input type="number" id="anticipoMonto" min="0.01" step="0.01" max="${maximo.toFixed(2)}" value="${Math.min(sugerido, maximo).toFixed(2)}" required /></div>
          <small class="field-help">Máximo ${dinero(maximo)} (lo que falta de la proforma).</small>
          <span class="field-error"></span>
        </div>
        <div class="field" id="fieldAnticipoFecha">
          <label for="anticipoFecha">Fecha del pago *</label>
          <div class="input-wrap"><i class="bi bi-calendar-event"></i><input type="date" id="anticipoFecha" max="${hoyIso()}" value="${hoyIso()}" required /></div>
          <span class="field-error"></span>
        </div>
        <div class="field">
          <label for="anticipoMetodo">Forma de pago *</label>
          <div class="input-wrap"><i class="bi bi-wallet2"></i>
            <select id="anticipoMetodo">${METODOS.filter((m) => !cliente || m !== "Efectivo").map((m) => `<option value="${m}">${m}</option>`).join("")}</select></div>
          <small class="field-help" id="anticipoMetodoAyuda"></small>
        </div>
        <div class="field" id="fieldAnticipoBanco">
          <label for="anticipoBanco">Banco</label>
          <div class="input-wrap"><i class="bi bi-bank"></i><input type="text" id="anticipoBanco" maxlength="80" list="anticipoBancos" placeholder="Ej. Banco Pichincha" /></div>
          <datalist id="anticipoBancos">${BANCOS.map((b) => `<option value="${esc(b)}"></option>`).join("")}</datalist>
          <span class="field-error"></span>
        </div>
        <div class="field" id="fieldAnticipoReferencia">
          <label for="anticipoReferencia">N.º de comprobante / cheque</label>
          <div class="input-wrap"><i class="bi bi-hash"></i><input type="text" id="anticipoReferencia" maxlength="120" placeholder="Ej. 004512873" /></div>
          <span class="field-error"></span>
        </div>
        <div class="field" id="fieldAnticipoComprobante">
          <label for="anticipoComprobante">Foto del comprobante${cliente ? "" : " (opcional)"}</label>
          <input type="file" id="anticipoComprobante" accept="image/jpeg,image/png,image/webp" />
          <small class="field-help">JPG, PNG o WEBP, máximo 4 MB.${cliente ? " Adjunta la foto o escribe el número de comprobante." : ""}</small>
          <span class="field-error"></span>
        </div>
        <div class="field field-span-2">
          <label for="anticipoObservacion">Observación</label>
          <div class="input-wrap"><i class="bi bi-card-text"></i><input type="text" id="anticipoObservacion" maxlength="500" placeholder="Opcional" /></div>
        </div>
        <div class="modal-footer field-span-2">
          <button type="button" class="btn btn-ghost" data-accion="cancelar-form">Cancelar</button>
          <button type="submit" class="btn btn-primary" id="anticipoGuardar"><i class="bi bi-check-lg"></i> ${cliente ? "Enviar pago" : "Guardar pago"}</button>
        </div>
      </form>`;
  }

  function ajustarAyudaMetodo() {
    const metodo = overlay.querySelector("#anticipoMetodo");
    const ayuda = overlay.querySelector("#anticipoMetodoAyuda");
    if (!metodo || !ayuda) return;
    const textos = {
      Cheque: "El cheque cuenta para el anticipo solo cuando se marca como cobrado.",
      Efectivo: "Se confirma al guardarlo.",
      Transferencia: estado.modo === "cliente" ? "Quedará por verificar hasta que la oficina lo confirme." : "Se confirma al guardarlo.",
      Depósito: estado.modo === "cliente" ? "Quedará por verificar hasta que la oficina lo confirme." : "Se confirma al guardarlo.",
      Tarjeta: estado.modo === "cliente" ? "Quedará por verificar hasta que la oficina lo confirme." : "Se confirma al guardarlo.",
    };
    ayuda.textContent = textos[metodo.value] || "";
    const banco = overlay.querySelector("#anticipoBanco");
    if (banco) banco.disabled = metodo.value === "Efectivo";
  }

  // ------------------------------------------------------------------ acciones

  async function onClick(e) {
    const btn = e.target.closest("button[data-accion]");
    if (!btn) return;
    const p = estado.proforma;
    const accion = btn.dataset.accion;
    const id = btn.dataset.id;
    if (accion === "nuevo") {
      estado.formAbierto = true;
      overlay.querySelector("#anticipoFormWrap").innerHTML = formulario(p);
      btn.hidden = true;
      ajustarAyudaMetodo();
      overlay.querySelector("#anticipoMonto").focus();
      return;
    }
    if (accion === "cancelar-form") {
      estado.formAbierto = false;
      overlay.querySelector("#anticipoFormWrap").innerHTML = "";
      const nuevo = overlay.querySelector("#anticipoNuevo");
      if (nuevo) nuevo.hidden = false;
      return;
    }
    if (accion === "foto") return verFoto(id);
    if (accion === "pdf") {
      const boton = btn;
      const ruta = estado.modo === "cliente" ? `/mis-proformas/${p.id}/pdf` : `/proformas/${p.id}/pdf`;
      boton.disabled = true;
      try {
        await trailersysDescargarPdf(ruta, `Proforma-${p.numero}.pdf`);
      } catch (error) {
        trailersysToast(error.message || "No se pudo generar el PDF.", { type: "error" });
      } finally {
        boton.disabled = false;
      }
      return;
    }
    if (accion === "ir-factura") {
      trailersysCloseModal(overlay);
      trailersysIrAModulo("facturacion");
      return;
    }
    try {
      btn.disabled = true;
      if (accion === "confirmar") {
        const pago = p.anticipos.find((a) => String(a.id) === id);
        const ok = await trailersysAsk({
          title: pago?.estado === "Cheque por cobrar" ? "Marcar cheque como cobrado" : "Confirmar pago",
          text: pago?.estado === "Cheque por cobrar"
            ? `¿El cheque ${pago.referencia || ""} por ${dinero(pago.monto)} ya se hizo efectivo?`
            : pago?.metodo === "Cheque"
              ? `Registra que recibiste el cheque por ${dinero(pago?.monto)}. Contará cuando lo marques como cobrado.`
              : `¿El pago de ${dinero(pago?.monto)} ya está acreditado en la cuenta?`,
          acceptLabel: pago?.estado === "Cheque por cobrar" ? "Sí, cobrado" : "Confirmar",
        });
        if (!ok) return;
        return actualizar(await trailersysApiRequest("POST", `/proformas/anticipos/${id}/confirmar`), "Pago actualizado.");
      }
      if (accion === "rechazar") {
        const motivo = await trailersysPrompt({ title: "Rechazar pago", label: "Motivo (mín. 10 caracteres)", required: true, acceptLabel: "Rechazar", variant: "danger",
          text: "El cliente verá el motivo. El monto vuelve a quedar pendiente." });
        if (motivo == null) return;
        if (motivo.trim().length < 10) return trailersysToast("Escribe un motivo de al menos 10 caracteres.", { type: "warning" });
        return actualizar(await trailersysApiRequest("POST", `/proformas/anticipos/${id}/rechazar`, { motivo }), "Pago rechazado.");
      }
      if (accion === "anular") {
        const motivo = await trailersysPrompt({ title: "Anular pago registrado por error", label: "Motivo (mín. 10 caracteres)", required: true,
          acceptLabel: "Anular pago", variant: "danger", text: "El pago deja de contar para el anticipo. Queda registrado quién lo anuló y por qué." });
        if (motivo == null) return;
        if (motivo.trim().length < 10) return trailersysToast("Escribe un motivo de al menos 10 caracteres.", { type: "warning" });
        return actualizar(await trailersysApiRequest("POST", `/proformas/anticipos/${id}/anular`, { motivo }), "Pago anulado.");
      }
      if (accion === "valor") {
        const nuevo = await trailersysPrompt({ title: "Cambiar valor del servicio", label: "Nuevo valor sin IVA (USD)", multiline: false, required: true,
          text: `Valor actual: ${dinero(p.subtotal)} + IVA. No puede quedar por debajo de lo ya pagado.` });
        if (nuevo == null) return;
        const valor = Number(String(nuevo).replace(",", "."));
        if (!(valor > 0)) return trailersysToast("Ingresa un valor mayor a 0.", { type: "warning" });
        return actualizar(await trailersysApiRequest("PUT", `/proformas/${p.id}/valor`, { subtotal: Math.round(valor * 100) / 100 }), "Valor actualizado.");
      }
      if (accion === "saldo") {
        const ok = await trailersysAsk({ title: "Usar saldo a favor", acceptLabel: "Aplicar",
          text: `${p.clienteNombre} tiene ${dinero(p.saldoAFavorCliente)} a favor por viajes cancelados. Se aplicará hasta cubrir lo que falta (${dinero(p.disponibleParaRegistrar)}).` });
        if (!ok) return;
        return actualizar(await trailersysApiRequest("POST", `/proformas/${p.id}/aplicar-saldo-a-favor`), "Saldo a favor aplicado.");
      }
      if (accion === "autorizar") {
        const motivo = await trailersysPrompt({ title: "Autorizar salida sin anticipo", label: "Motivo (queda registrado en auditoría)", required: true,
          acceptLabel: "Autorizar", variant: "danger", text: `Faltan ${dinero(p.faltaParaMinimo)} para el anticipo mínimo. Solo el administrador puede autorizar esta excepción.` });
        if (motivo == null) return;
        if (motivo.trim().length < 10) return trailersysToast("Escribe un motivo de al menos 10 caracteres.", { type: "warning" });
        return actualizar(await trailersysApiRequest("POST", `/proformas/${p.id}/autorizar-salida`, { motivo }), "Salida autorizada.");
      }
      if (accion === "facturar") {
        const ok = await trailersysAsk({ title: "Generar factura final", acceptLabel: "Generar factura",
          text: `Se emitirá la factura por ${dinero(p.total)} y se descontarán ${dinero(p.pagadoConfirmado)} de anticipos confirmados.` });
        if (!ok) return;
        return actualizar(await trailersysApiRequest("POST", `/proformas/${p.id}/facturar`), "Factura generada.");
      }
    } catch (error) {
      trailersysToast(error.message || "No se pudo completar la acción.", { type: "error" });
    } finally {
      btn.disabled = false;
    }
  }

  function setError(fieldId, mensaje) {
    const field = overlay.querySelector(`#${fieldId}`);
    if (!field) return;
    field.classList.toggle("has-error", Boolean(mensaje));
    const span = field.querySelector(".field-error");
    if (span) span.textContent = mensaje || "";
  }

  async function onSubmit(e) {
    if (e.target.id !== "anticipoForm") return;
    e.preventDefault();
    const p = estado.proforma;
    const q = (id) => overlay.querySelector(`#${id}`);
    ["fieldAnticipoMonto", "fieldAnticipoFecha", "fieldAnticipoReferencia", "fieldAnticipoComprobante", "fieldAnticipoBanco"].forEach((f) => setError(f, ""));
    const monto = Number(q("anticipoMonto").value);
    const fechaPago = q("anticipoFecha").value;
    const metodo = q("anticipoMetodo").value;
    const banco = q("anticipoBanco").value.trim();
    const referencia = q("anticipoReferencia").value.trim();
    const file = q("anticipoComprobante").files[0];
    let ok = true;
    if (!(monto > 0)) { setError("fieldAnticipoMonto", "Ingresa un monto mayor a 0."); ok = false; }
    else if (Math.round(monto * 100) / 100 !== monto) { setError("fieldAnticipoMonto", "Usa como máximo 2 decimales."); ok = false; }
    else if (monto > Number(p.disponibleParaRegistrar) + 0.001) { setError("fieldAnticipoMonto", `No puede superar ${dinero(p.disponibleParaRegistrar)}.`); ok = false; }
    if (!fechaPago) { setError("fieldAnticipoFecha", "Ingresa la fecha del pago."); ok = false; }
    else if (fechaPago > hoyIso()) { setError("fieldAnticipoFecha", "La fecha no puede ser futura."); ok = false; }
    if ((metodo === "Transferencia" || metodo === "Depósito" || metodo === "Cheque") && !banco) {
      setError("fieldAnticipoBanco", "Indica el banco."); ok = false;
    }
    if (metodo === "Cheque" && !referencia) { setError("fieldAnticipoReferencia", "Ingresa el número del cheque."); ok = false; }
    if (estado.modo === "cliente" && !referencia && !file) {
      setError("fieldAnticipoReferencia", "Escribe el número de comprobante o adjunta la foto."); ok = false;
    }
    if (file && file.size > 4 * 1024 * 1024) { setError("fieldAnticipoComprobante", "La imagen supera 4 MB."); ok = false; }
    if (file && !/^image\/(png|jpe?g|webp)$/.test(file.type)) { setError("fieldAnticipoComprobante", "Solo JPG, PNG o WEBP."); ok = false; }
    if (!ok) return;

    const comprobante = file ? await new Promise((resolve, reject) => {
      const r = new FileReader();
      r.onload = () => resolve(r.result);
      r.onerror = reject;
      r.readAsDataURL(file);
    }) : null;
    const body = { monto, fecha: fechaPago, metodo, banco: metodo === "Efectivo" ? null : banco || null, referencia: referencia || null,
      observacion: q("anticipoObservacion").value.trim() || null, comprobante };
    const boton = q("anticipoGuardar");
    boton.disabled = true;
    try {
      const url = estado.modo === "cliente" ? `/mis-proformas/${p.id}/pagos` : `/proformas/${p.id}/anticipos`;
      const r = await trailersysApiRequest("POST", url, body);
      estado.formAbierto = false;
      actualizar(r, estado.modo === "cliente" ? "Pago enviado. La oficina lo revisará." : metodo === "Cheque" ? "Cheque registrado: cuenta al marcarlo como cobrado." : "Pago registrado.");
    } catch (error) {
      trailersysToast(error.message || "No se pudo registrar el pago.", { type: "error" });
    } finally {
      boton.disabled = false;
    }
  }

  function actualizar(p, mensaje) {
    pintar(p);
    if (mensaje) trailersysToast(mensaje);
    document.dispatchEvent(new CustomEvent("trailersys:anticipos-cambio", { detail: { viajeId: p.viajeId, proforma: p } }));
  }

  async function verFoto(id) {
    try {
      const url = estado.modo === "cliente" ? `/mis-proformas/anticipos/${id}/comprobante` : `/proformas/anticipos/${id}/comprobante`;
      const r = await trailersysApiRequest("GET", url);
      if (!/^data:image\//.test(r?.imagen || "")) throw new Error("El comprobante no es una imagen válida.");
      overlay.querySelector("#anticipoFotoImg").src = r.imagen;
      overlay.querySelector("#anticipoFoto").hidden = false;
    } catch (error) {
      trailersysToast(error.message || "No se pudo abrir el comprobante.", { type: "error" });
    }
  }

  // ------------------------------------------------------------------ resumen para tarjetas

  async function resumen(viajeIds) {
    const ids = [...new Set((viajeIds || []).filter(Boolean))];
    if (!ids.length) return {};
    const lista = await trailersysApiRequest("GET", `/proformas/resumen?${ids.map((id) => `viajeIds=${encodeURIComponent(id)}`).join("&")}`);
    return Object.fromEntries((lista || []).map((r) => [String(r.viajeId), r]));
  }

  /** Insignia corta para una tarjeta de viaje. */
  function insignia(r, estadoViaje) {
    if (!r) return "";
    if (r.estado === "Facturada") return `<span class="badge badge-success anticipo-insignia"><i class="bi bi-receipt"></i> Facturada</span>`;
    if (r.estado === "Anulada") return `<span class="badge badge-danger anticipo-insignia"><i class="bi bi-receipt"></i> Proforma anulada</span>`;
    const pendientes = r.porVerificar ? ` · ${r.porVerificar} por verificar` : "";
    if (estadoViaje === "Programado" && !r.habilitadoParaSalir) {
      return `<span class="badge badge-warning anticipo-insignia" title="Anticipo mínimo ${r.porcentajeMinimo}%"><i class="bi bi-hourglass-split"></i> Esperando anticipo (${r.porcentajePagado}% de ${r.porcentajeMinimo}%)${pendientes}</span>`;
    }
    if (estadoViaje === "Programado") {
      return `<span class="badge badge-success anticipo-insignia"><i class="bi bi-cash-coin"></i> ${r.autorizadaSinAnticipo ? "Salida autorizada" : `Anticipo ${r.porcentajePagado}%`}${pendientes}</span>`;
    }
    return `<span class="badge badge-info anticipo-insignia"><i class="bi bi-cash-coin"></i> Pagado ${r.porcentajePagado}%${pendientes}</span>`;
  }

  /**
   * Lista de proformas (panel de Facturacion y del cliente). Cada fila abre
   * el modal; en modo cliente hay un boton directo para reportar un pago.
   */
  function pintarLista(contenedor, proformas, modo) {
    if (!proformas.length) {
      contenedor.innerHTML = `<div class="anticipo-vacio-pagos">${modo === "cliente"
        ? "No tienes proformas pendientes. Cuando se programe un viaje tuyo, aquí verás cuánto debes adelantar."
        : "No hay proformas con este filtro."}</div>`;
      return;
    }
    contenedor.innerHTML = `<div class="proforma-lista">${proformas.map((p) => {
      const porVerificar = p.anticipos.filter((a) => a.estado === "Por verificar" || a.estado === "Cheque por cobrar").length;
      const espera = p.estado === "Vigente" && p.estadoViaje === "Programado" && !p.habilitadoParaSalir;
      const etiqueta = p.estado !== "Vigente" ? `<span class="badge ${ESTADO_PROFORMA[p.estado]}">${esc(p.estado)}</span>`
        : espera ? `<span class="badge badge-warning"><i class="bi bi-hourglass-split"></i> Esperando anticipo</span>`
          : p.estadoViaje === "Programado" ? `<span class="badge badge-success"><i class="bi bi-check-circle"></i> Habilitado para salir</span>`
            : `<span class="badge badge-info">${esc(p.estadoViaje)}</span>`;
      const pct = Math.max(0, Math.min(100, Number(p.porcentajePagado) || 0));
      const reportar = modo === "cliente" && p.estado === "Vigente" && Number(p.disponibleParaRegistrar) > 0
        ? `<button type="button" class="btn btn-primary btn-sm" data-reportar="${p.id}"><i class="bi bi-cloud-upload"></i> Reportar pago</button>` : "";
      return `<div class="proforma-item fila-clicable" data-proforma="${p.id}" tabindex="0">
          <div>
            <div class="proforma-titulo">${esc(p.numero)} · ${esc(p.origen)} <i class="bi bi-arrow-right"></i> ${esc(p.destino)} ${etiqueta}
              ${porVerificar ? `<span class="badge badge-warning">${porVerificar} por verificar</span>` : ""}</div>
            <div class="proforma-sub">${modo === "cliente" ? "" : `${esc(p.clienteNombre)} · `}Viaje #${p.viajeId} · sale ${esc(p.fechaSalida ? new Date(p.fechaSalida).toLocaleString("es-EC", { dateStyle: "medium", timeStyle: "short" }) : "—")}
              ${espera ? ` · <strong>faltan ${dinero(p.faltaParaMinimo)}</strong> para el ${p.porcentajeMinimo}%` : ""}</div>
          </div>
          <div class="proforma-montos"><strong>${dinero(p.pagadoConfirmado)} / ${dinero(p.total)}</strong>${reportar || `<span>${pct}% pagado</span>`}</div>
          <div class="mod-progress"><span style="width:${pct}%"></span></div>
        </div>`;
    }).join("")}</div>`;
    contenedor.onclick = (e) => {
      const reportar = e.target.closest("[data-reportar]");
      const fila = e.target.closest("[data-proforma]");
      if (!fila) return;
      const p = proformas.find((x) => String(x.id) === fila.dataset.proforma);
      if (!p) return;
      abrirProforma(p, modo);
      if (reportar && modo === "cliente") {
        setTimeout(() => overlay.querySelector("#anticipoMonto")?.focus(), 60);
      } else if (modo === "cliente") {
        estado.formAbierto = false;
        overlay.querySelector("#anticipoFormWrap").innerHTML = "";
        const nuevo = overlay.querySelector("#anticipoNuevo");
        if (nuevo) nuevo.hidden = false;
      }
    };
  }

  return { abrirPorViaje, abrirProforma, resumen, insignia, dinero, pintarLista };
})();
