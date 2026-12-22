// Control de combustible.
//  - En la ficha del camion: panel "Combustible" con rendimiento (km/gal),
//    costo por km, gasto del mes, la lista de cargas (las de consumo anormal
//    resaltadas) y el formulario para registrar una carga con su recibo.
//  - En Mantenimientos: el gasto de combustible se suma al grafico de gasto por
//    mes y hay un panel de la flota con rendimiento por camion y anomalias.
(function () {
  if (typeof trailersysModUI === "undefined") return;
  const UI = trailersysModUI;
  const { esc, numero, dinero } = UI;
  const $ = (id) => document.getElementById(id);
  const rol = () => trailersysGetSession()?.role;
  const puedeGestionar = () => ["administrador", "coordinador", "mantenimiento"].includes(rol());
  const puedeVer = () => ["administrador", "coordinador", "supervisor", "mantenimiento"].includes(rol());
  const fecha = (v) => (v ? new Date(`${String(v).slice(0, 10)}T00:00:00`).toLocaleDateString("es-EC", { day: "numeric", month: "short", year: "numeric" }) : "—");
  const dec = (v, d = 2) => (v == null ? "—" : Number(v).toLocaleString("es-EC", { minimumFractionDigits: d, maximumFractionDigits: d }));
  const hoyIso = () => { const d = new Date(); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`; };
  const TIPOS_RECIBO = ["application/pdf", "image/jpeg", "image/png", "image/webp"];

  // =================================================================== ficha del camion
  const ficha = (() => {
    let vehiculoId = null;
    let conductorFicha = null;
    let datos = null;
    let conductores = null;

    function html() {
      if (!puedeVer()) return "";
      return `
      <section class="ficha-panel ficha-comb" id="fichaCombustible">
        <h4><i class="bi bi-fuel-pump"></i> Combustible
          ${puedeGestionar() ? `<button type="button" class="btn btn-ghost btn-sm ficha-docs-nuevo" id="fichaCombNuevo"><i class="bi bi-plus-lg"></i> Registrar carga</button>` : ""}</h4>
        <span class="ficha-panel-sub">Rendimiento contra la carga anterior (llenando el tanque). Avisa si una carga rinde muy distinto a lo normal.</span>
        <div id="fichaCombResumen" class="ficha-comb-resumen"></div>
        <div id="fichaCombForm" hidden></div>
        <div id="fichaCombLista"><div class="ficha-cargando"><span class="spinner"></span> Cargando cargas…</div></div>
      </section>`;
    }

    function pintar() {
      const r = datos.resumen;
      $("fichaCombResumen").innerHTML = `
        <div><span>Rendimiento</span><strong>${r.rendimientoPromedio == null ? "—" : `${dec(r.rendimientoPromedio)} km/gal`}</strong></div>
        <div><span>Costo por km</span><strong>${r.costoKmPromedio == null ? "—" : `$${dec(r.costoKmPromedio, 3)}`}</strong></div>
        <div><span>Gasto del mes</span><strong>${esc(dinero(r.gastoMes))}</strong></div>
        <div><span>Gasto del año</span><strong>${esc(dinero(r.gastoAnio))}</strong></div>
        <div><span>Cargas</span><strong>${numero(r.cargas)}${r.anormales ? ` <span class="ficha-badge tone-warning">${numero(r.anormales)} anormal${r.anormales === 1 ? "" : "es"}</span>` : ""}</strong></div>`;
      const cont = $("fichaCombLista");
      if (!datos.cargas.length) {
        cont.innerHTML = `<div class="ficha-vacio"><i class="bi bi-fuel-pump"></i>Sin cargas registradas.${puedeGestionar() ? " Usa «Registrar carga» con el odómetro y los galones del recibo." : ""}</div>`;
        return;
      }
      const gestion = puedeGestionar();
      cont.innerHTML = `<ul class="ficha-mant ficha-comb-lista">${datos.cargas.map((c) => `
        <li class="ficha-comb-fila${c.anormal ? " is-anormal" : ""}" data-carga="${esc(c.id)}">
          <div><strong>${esc(fecha(c.fecha))} · ${esc(numero(c.kilometraje))} km</strong>
            <span>${c.unidadRegistro === "LITROS" ? `${dec(c.litros)} L (${dec(c.galones)} gal)` : `${dec(c.galones)} gal`} a $${dec(c.precioGalon, 3)}/gal${c.estacion ? ` · ${esc(c.estacion)}` : ""}${c.conductorNombre ? ` · ${esc(c.conductorNombre)}` : ""}</span>
            ${c.anormal ? `<span class="ficha-comb-alerta"><i class="bi bi-exclamation-triangle"></i> ${esc(c.motivoAnormal)}</span>` : ""}</div>
          <div class="ficha-mant-der">
            <span class="ficha-comb-rend">${c.rendimiento == null ? "Primera carga" : `${dec(c.rendimiento)} km/gal<small>${numero(c.kmRecorridos)} km · $${dec(c.costoKm, 3)}/km</small>`}</span>
            <strong>${esc(dinero(c.total))}</strong>
            ${c.tieneRecibo ? `<button type="button" class="btn-icon" data-comb-accion="recibo" data-id="${esc(c.id)}" title="Ver recibo" aria-label="Ver recibo"><i class="bi bi-receipt"></i></button>` : ""}
            ${gestion ? `<button type="button" class="btn-icon" data-comb-accion="editar" data-id="${esc(c.id)}" title="Editar" aria-label="Editar carga"><i class="bi bi-pencil"></i></button>
            <button type="button" class="btn-icon btn-danger-text" data-comb-accion="eliminar" data-id="${esc(c.id)}" title="Eliminar" aria-label="Eliminar carga"><i class="bi bi-trash"></i></button>` : ""}
          </div></li>`).join("")}</ul>`;
    }

    async function cargar(id, conductor) {
      vehiculoId = id;
      conductorFicha = conductor || null;
      if (!$("fichaCombLista")) return;
      try {
        datos = await trailersysApiRequest("GET", `/vehiculos/${id}/combustible`);
        pintar();
      } catch (error) {
        $("fichaCombLista").innerHTML = `<div class="ficha-vacio"><i class="bi bi-wifi-off"></i>${esc(error.message || "No se pudieron cargar las cargas.")}</div>`;
      }
    }

    async function listaConductores() {
      if (conductores) return conductores;
      try {
        conductores = (await trailersysExportar.paginas("conductores", {}, 1000)).filas
          .map((c) => ({ id: c.id, nombres: c.nombres })).sort((a, b) => a.nombres.localeCompare(b.nombres, "es"));
      } catch {
        conductores = []; // el rol no puede listar conductores: se ofrece solo el asignado
      }
      return conductores;
    }

    async function abrirForm(carga) {
      const lista = await listaConductores();
      const opciones = [...lista];
      if (conductorFicha && !opciones.some((c) => String(c.id) === String(conductorFicha.id))) opciones.unshift(conductorFicha);
      if (carga?.conductorId && !opciones.some((c) => String(c.id) === String(carga.conductorId))) {
        opciones.unshift({ id: carga.conductorId, nombres: carga.conductorNombre });
      }
      const elegido = carga ? carga.conductorId : conductorFicha?.id;
      const litros = carga?.unidadRegistro === "LITROS";
      const cantidad = carga ? (litros ? carga.litros : carga.galones) : "";
      const precio = carga ? (litros ? (carga.total / carga.litros).toFixed(3) : carga.precioGalon) : "";
      const ultimo = datos?.cargas?.[0]?.kilometraje;
      const form = $("fichaCombForm");
      form.hidden = false;
      form.innerHTML = `<form class="ficha-doc-form" id="fichaCombFormulario" novalidate>
        <div class="ficha-doc-grid">
          <div class="field"><label for="fichaCombFecha">Fecha</label><div class="input-wrapper"><input type="date" id="fichaCombFecha" required max="${hoyIso()}" value="${esc(carga?.fecha || hoyIso())}" /></div></div>
          <div class="field"><label for="fichaCombKm">Odómetro (km)</label><div class="input-wrapper"><input type="number" id="fichaCombKm" required min="0" max="5000000" step="1" inputmode="numeric" placeholder="${ultimo != null && !carga ? `Mayor que ${numero(ultimo)}` : "Ej. 152300"}" value="${esc(carga?.kilometraje ?? "")}" /></div></div>
          <div class="field"><label for="fichaCombCantidad">Cantidad</label><div class="input-wrapper ficha-comb-cantidad">
            <input type="number" id="fichaCombCantidad" required min="0.001" step="0.001" inputmode="decimal" value="${esc(cantidad)}" />
            <select id="fichaCombUnidad" aria-label="Unidad"><option value="GALONES"${litros ? "" : " selected"}>galones</option><option value="LITROS"${litros ? " selected" : ""}>litros</option></select></div></div>
          <div class="field"><label for="fichaCombPrecio" id="fichaCombPrecioLabel">Precio por ${litros ? "litro" : "galón"}</label><div class="input-wrapper"><input type="number" id="fichaCombPrecio" required min="0.001" step="0.001" inputmode="decimal" value="${esc(precio)}" /></div></div>
          <div class="field"><label>Total</label><div class="input-wrapper"><output id="fichaCombTotal" class="ficha-comb-total">—</output></div></div>
          <div class="field"><label for="fichaCombEstacion">Estación (opcional)</label><div class="input-wrapper"><input id="fichaCombEstacion" maxlength="120" placeholder="Ej. Primax Durán" value="${esc(carga?.estacion || "")}" /></div></div>
          <div class="field"><label for="fichaCombConductor">Conductor (opcional)</label><div class="input-wrapper"><select id="fichaCombConductor">
            <option value="">Sin conductor</option>
            ${opciones.map((c) => `<option value="${esc(c.id)}"${String(c.id) === String(elegido) ? " selected" : ""}>${esc(c.nombres)}</option>`).join("")}
          </select></div></div>
          <div class="field"><label for="fichaCombRecibo">${carga?.tieneRecibo ? "Reemplazar recibo" : "Foto del recibo (opcional)"}</label><div class="input-wrapper"><input type="file" id="fichaCombRecibo" accept="image/jpeg,image/png,image/webp,application/pdf" capture="environment" /></div></div>
          <div class="field ficha-doc-obs"><label for="fichaCombObs">Observación (opcional)</label><div class="input-wrapper"><input id="fichaCombObs" maxlength="300" value="${esc(carga?.observacion || "")}" /></div></div>
        </div>
        <p class="field-error" id="fichaCombError" role="alert"></p>
        <div class="ficha-doc-acciones">
          <button type="button" class="btn btn-ghost" id="fichaCombCancelar">Cancelar</button>
          <button type="submit" class="btn btn-primary" id="fichaCombGuardar"><i class="bi bi-check2"></i> ${carga ? "Guardar cambios" : "Registrar carga"}</button>
        </div></form>`;
      const total = () => {
        const c = Number($("fichaCombCantidad").value);
        const p = Number($("fichaCombPrecio").value);
        $("fichaCombTotal").textContent = c > 0 && p > 0 ? dinero(Math.round(c * p * 100) / 100) : "—";
      };
      ["fichaCombCantidad", "fichaCombPrecio"].forEach((id) => {
        $(id).addEventListener("input", total);
        // Sin signos ni notacion cientifica en los numeros.
        $(id).addEventListener("keydown", (e) => { if (["-", "+", "e", "E"].includes(e.key)) e.preventDefault(); });
      });
      $("fichaCombKm").addEventListener("keydown", (e) => { if (["-", "+", "e", "E", ".", ","].includes(e.key)) e.preventDefault(); });
      $("fichaCombUnidad").addEventListener("change", () => {
        $("fichaCombPrecioLabel").textContent = `Precio por ${$("fichaCombUnidad").value === "LITROS" ? "litro" : "galón"}`;
      });
      total();
      $("fichaCombNuevo")?.setAttribute("hidden", "");
      $("fichaCombCancelar").addEventListener("click", cerrarForm);
      $("fichaCombFormulario").addEventListener("submit", (e) => guardar(e, carga));
      form.scrollIntoView({ block: "nearest", behavior: "smooth" });
      $("fichaCombKm").focus();
    }

    function cerrarForm() {
      const form = $("fichaCombForm");
      if (form) { form.hidden = true; form.innerHTML = ""; }
      $("fichaCombNuevo")?.removeAttribute("hidden");
    }

    async function subirRecibo(id, file) {
      const session = trailersysGetSession();
      const fd = new FormData();
      fd.append("archivo", file);
      let response;
      try {
        response = await fetch(`${TRAILERSYS_API_BASE_URL}/vehiculos/${vehiculoId}/combustible/${id}/recibo`, {
          method: "POST", headers: session?.token ? { Authorization: `Bearer ${session.token}` } : {}, body: fd,
        });
      } catch {
        throw new Error("Se guardó la carga, pero no se pudo subir el recibo (sin conexión).");
      }
      if (!response.ok) {
        const data = await response.json().catch(() => null);
        throw new Error(`Se guardó la carga, pero el recibo no: ${data?.message || "error al subirlo"}.`);
      }
    }

    async function guardar(e, carga) {
      e.preventDefault();
      const error = $("fichaCombError");
      error.textContent = "";
      const f = $("fichaCombFecha").value;
      const km = $("fichaCombKm").value.trim();
      const cantidad = Number($("fichaCombCantidad").value);
      const precio = Number($("fichaCombPrecio").value);
      const unidad = $("fichaCombUnidad").value;
      const file = $("fichaCombRecibo").files[0];
      if (!f) { error.textContent = "Ingresa la fecha de la carga."; return; }
      if (f > hoyIso()) { error.textContent = "La fecha no puede ser futura."; return; }
      if (!/^\d{1,7}$/.test(km)) { error.textContent = "El odómetro debe ser un número entero de km, sin signos."; return; }
      if (!(cantidad > 0)) { error.textContent = "La cantidad debe ser mayor que cero."; return; }
      if (!(precio > 0)) { error.textContent = "El precio debe ser mayor que cero."; return; }
      if (file && file.size > 10 * 1024 * 1024) { error.textContent = "El recibo supera 10 MB."; return; }
      if (file && !TIPOS_RECIBO.includes(file.type)) { error.textContent = "El recibo debe ser una foto (JPG, PNG, WEBP) o un PDF."; return; }
      const btn = $("fichaCombGuardar");
      btn.disabled = true;
      const body = {
        fecha: f, kilometraje: Number(km), cantidad, unidad, precioUnitario: precio,
        conductorId: $("fichaCombConductor").value ? Number($("fichaCombConductor").value) : null,
        estacion: $("fichaCombEstacion").value.trim() || null, observacion: $("fichaCombObs").value.trim() || null,
      };
      try {
        const guardada = carga
          ? await trailersysApiRequest("PUT", `/vehiculos/${vehiculoId}/combustible/${carga.id}`, body)
          : await trailersysApiRequest("POST", `/vehiculos/${vehiculoId}/combustible`, body);
        cerrarForm();
        let aviso = null;
        if (file) {
          try { await subirRecibo(guardada.id, file); } catch (err) { aviso = err.message; }
        }
        trailersysToast(aviso || (guardada.anormal ? `Carga guardada. Atención: ${guardada.motivoAnormal}` : (carga ? "Carga actualizada." : "Carga registrada.")),
          aviso || guardada.anormal ? { type: "error" } : undefined);
        await cargar(vehiculoId, conductorFicha);
        window.dispatchEvent(new CustomEvent("trailersys:combustible-cambio"));
      } catch (err) {
        error.textContent = err.message || "No se pudo guardar la carga.";
      } finally {
        if ($("fichaCombGuardar")) $("fichaCombGuardar").disabled = false;
      }
    }

    async function onClick(e) {
      if (e.target.closest("#fichaCombNuevo")) { abrirForm(null); return; }
      const btn = e.target.closest("[data-comb-accion]");
      if (!btn || !datos) return;
      const c = datos.cargas.find((x) => String(x.id) === btn.dataset.id);
      if (!c) return;
      const accion = btn.dataset.combAccion;
      if (accion === "editar") { abrirForm(c); return; }
      if (accion === "recibo") {
        btn.disabled = true;
        try { await trailersysDescargarPdf(`/vehiculos/${vehiculoId}/combustible/${c.id}/recibo`, c.reciboNombre || "recibo"); }
        catch (err) { trailersysToast(err.message || "No se pudo abrir el recibo.", { type: "error" }); }
        finally { btn.disabled = false; }
        return;
      }
      if (accion === "eliminar") {
        const ok = await trailersysAsk({ title: "Eliminar carga de combustible", text: `Se eliminará la carga del ${fecha(c.fecha)} (${numero(c.kilometraje)} km, ${dinero(c.total)}) con su recibo.`, acceptLabel: "Eliminar", variant: "danger" });
        if (!ok) return;
        try {
          await trailersysApiRequest("DELETE", `/vehiculos/${vehiculoId}/combustible/${c.id}`);
          trailersysToast("Carga eliminada.");
          await cargar(vehiculoId, conductorFicha);
          window.dispatchEvent(new CustomEvent("trailersys:combustible-cambio"));
        } catch (err) {
          trailersysToast(err.message || "No se pudo eliminar.", { type: "error" });
        }
      }
    }

    document.getElementById("fichaCuerpo")?.addEventListener("click", onClick);
    return { html, cargar };
  })();
  window.trailersysFichaCombustible = ficha;

  // =================================================================== flota (Mantenimientos)
  const panel = $("combFlota");
  if (!panel || !["administrador", "mantenimiento"].includes(rol())) return;
  panel.hidden = false;

  async function cargarFlota() {
    let r;
    try {
      r = await trailersysApiRequest("GET", "/combustible/resumen");
    } catch (error) {
      $("combFlotaStats").innerHTML = `<div class="dashboard-empty">${esc(error.message)}</div>`;
      return;
    }
    // Tarjetas con texto (km/gal, $/km): pintarStats solo anima enteros y montos.
    const stat = (icono, tono, valor, etiqueta, extra = "", alerta = false) => `<div class="mod-stat tone-${tono}">
        <div class="mod-stat-icon"><i class="bi ${icono}"></i></div>
        <div class="mod-stat-body"><span class="mod-stat-value">${esc(valor)}</span><span class="mod-stat-label">${esc(etiqueta)}</span>
          ${extra ? `<span class="mod-stat-extra${alerta ? " is-alert" : ""}">${esc(extra)}</span>` : ""}</div></div>`;
    const anormales = r.anormalesRecientes.length;
    $("combFlotaStats").innerHTML = [
      stat("bi-fuel-pump", "blue", dinero(r.gastoMes), "Combustible del mes", `${dec(r.galonesMes)} galones`),
      stat("bi-graph-up", "teal", dinero(r.gastoAnio), "Combustible del año"),
      stat("bi-speedometer", "green", r.rendimientoFlota == null ? "—" : `${dec(r.rendimientoFlota)} km/gal`, "Rendimiento de la flota"),
      stat("bi-currency-dollar", "amber", r.costoKmFlota == null ? "—" : `$${dec(r.costoKmFlota, 3)}`, "Costo por km"),
      stat("bi-exclamation-triangle", anormales ? "red" : "gray", numero(anormales), "Consumos anormales", "últimos 30 días", anormales > 0),
    ].join("");
    $("combFlotaVehiculos").innerHTML = r.porVehiculo.length
      ? `<div class="table-wrap"><table class="data-table"><thead><tr><th>Camión</th><th class="num">Cargas</th><th class="num">Gasto 12 meses</th><th class="num">km/gal</th><th class="num">$/km</th></tr></thead><tbody>
        ${r.porVehiculo.slice(0, 12).map((v) => `<tr><td><button type="button" class="ficha-link" data-ficha="vehiculo" data-id="${esc(v.vehiculoId)}">${esc(v.placa)}</button>${v.anormales ? ` <span class="ficha-badge tone-warning">${numero(v.anormales)}</span>` : ""}</td>
          <td class="num">${numero(v.cargas)}</td><td class="num">${esc(dinero(v.gasto12Meses))}</td><td class="num">${dec(v.rendimiento)}</td><td class="num">${v.costoKm == null ? "—" : `$${dec(v.costoKm, 3)}`}</td></tr>`).join("")}
        </tbody></table></div>`
      : '<div class="dashboard-empty"><i class="bi bi-fuel-pump"></i><br>Todavía no hay cargas de combustible. Regístralas desde la ficha de cada camión.</div>';
    $("combFlotaAnormales").innerHTML = r.anormalesRecientes.length
      ? r.anormalesRecientes.slice(0, 8).map((a) => `<button type="button" class="mt-item is-late" data-ficha="vehiculo" data-id="${esc(a.vehiculoId)}">
          <span class="mt-day">${esc(UI.fechaCorta(a.fecha))}</span>
          <span class="mt-veh"><strong>${esc(a.placa)}</strong><small>${esc(a.motivo)}</small></span>
          <span class="mt-date">${dec(a.rendimiento)} km/gal</span></button>`).join("")
      : '<div class="dashboard-empty">Ningún consumo fuera de lo normal en los últimos 30 días.</div>';
    window.dispatchEvent(new CustomEvent("trailersys:combustible-resumen", { detail: r }));
  }

  window.addEventListener("trailersys:module-activated", (e) => { if (e.detail?.module === "mantenimientos") cargarFlota(); });
  window.addEventListener("trailersys:combustible-cambio", cargarFlota);
  cargarFlota();
})();
