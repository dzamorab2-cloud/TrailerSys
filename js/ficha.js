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
      ${panelDocsHtml(DOCS.vehiculo)}
      ${window.trailersysFichaCombustible ? window.trailersysFichaCombustible.html() : ""}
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
    documentos.cargar(v.id);
    window.trailersysFichaCombustible?.cargar(v.id, c ? { id: c.id, nombres: c.nombres } : null);
  }

  // ---------------------------------------------------------------- documentos (camion y conductor)
  // Mismo panel para los dos: cambian la URL, los ids (P) y quien gestiona.
  const DOCS = {
    vehiculo: { P: "fichaDoc", seccion: "fichaDocumentos", base: "vehiculos", roles: ["administrador", "coordinador", "mantenimiento"],
      de: "este camión", titulo: "Documentos del camión", sub: "SOAT, matrícula, revisión técnica y otros. Avisa en la campana cuando vencen o faltan 30 días.",
      vacio: "el SOAT, la matrícula o la revisión técnica", ejemplo: "Ej. Permiso de carga peligrosa",
      tipos: { SOAT: "SOAT", MATRICULA: "Matrícula", REVISION_TECNICA: "Revisión técnica vehicular", OTRO: "Otro documento" } },
    conductor: { P: "fichaCondDoc", seccion: "fichaCondDocumentos", base: "conductores", roles: ["administrador", "coordinador"],
      de: "este conductor", titulo: "Documentos del conductor", sub: "Certificado médico, examen psicosensométrico, récord policial y otros. Si alguno está vencido, el viaje no se programa sin autorización del administrador.",
      vacio: "el certificado médico o el examen psicosensométrico", ejemplo: "Ej. Carnet de vacunación",
      tipos: { CERTIFICADO_MEDICO: "Certificado médico", EXAMEN_PSICOSENSOMETRICO: "Examen psicosensométrico", OTRO: "Otro documento" } },
  };

  function panelDocsHtml(cfg) {
    const session = typeof trailersysGetSession === "function" ? trailersysGetSession() : null;
    const gestion = cfg.roles.includes(session?.role);
    return `<section class="ficha-panel ficha-docs" id="${cfg.seccion}">
        <h4><i class="bi ${cfg.base === "vehiculos" ? "bi-file-earmark-text" : "bi-person-vcard"}"></i> ${cfg.titulo}
          ${gestion ? `<button type="button" class="btn btn-ghost btn-sm ficha-docs-nuevo" id="${cfg.P}Nuevo"><i class="bi bi-plus-lg"></i> Agregar</button>` : ""}</h4>
        <span class="ficha-panel-sub">${cfg.sub}</span>
        <div id="${cfg.P}Form" hidden></div>
        <div id="${cfg.P}Lista"><div class="ficha-cargando"><span class="spinner"></span> Cargando documentos…</div></div>
      </section>`;
  }

  function panelDocumentos(cfg) {
    const P = cfg.P;
    const puedeGestionarDocs = () => {
      const session = typeof trailersysGetSession === "function" ? trailersysGetSession() : null;
      return cfg.roles.includes(session?.role);
    };
    let vehiculoId = null;
    let lista = [];
    let tipos = null;
    const $ = (id) => document.getElementById(id);
    const tamano = (b) => (b == null ? "" : b < 1024 * 1024 ? `${Math.max(1, Math.round(b / 1024))} KB` : `${(b / 1024 / 1024).toFixed(1)} MB`);

    function estadoDoc(d) {
      if (d.estado === "VENCIDO") return [`Vencido hace ${numero(-d.diasParaVencer)} día${d.diasParaVencer === -1 ? "" : "s"}`, "danger"];
      if (d.estado === "POR_VENCER") return [d.diasParaVencer === 0 ? "Vence hoy" : `Vence en ${numero(d.diasParaVencer)} día${d.diasParaVencer === 1 ? "" : "s"}`, "warning"];
      return ["Vigente", "success"];
    }

    function pintar() {
      const cont = $(P + "Lista");
      if (!cont) return;
      if (!lista.length) {
        cont.innerHTML = `<div class="ficha-vacio"><i class="bi bi-file-earmark-plus"></i>Sin documentos registrados.${puedeGestionarDocs() ? " Usa «Agregar» para cargar ${cfg.vacio}." : ""}</div>`;
        return;
      }
      const gestion = puedeGestionarDocs();
      cont.innerHTML = `<ul class="ficha-mant ficha-docs-lista">${lista.map((d) => {
        const [txt, tono] = estadoDoc(d);
        return `<li class="ficha-doc" data-doc="${esc(d.id)}">
          <div><strong>${esc(d.tipoEtiqueta)}</strong><span>${d.numero ? `N.º ${esc(d.numero)} · ` : ""}vence ${esc(fecha(d.fechaVencimiento))}${d.tieneArchivo ? ` · <i class="bi bi-paperclip"></i> ${esc(tamano(d.archivoTamano))}` : ""}</span></div>
          <div class="ficha-mant-der"><span class="ficha-badge tone-${tono}">${esc(txt)}</span>
            ${d.tieneArchivo ? `<button type="button" class="btn-icon" data-doc-accion="ver" data-id="${esc(d.id)}" title="Ver archivo" aria-label="Ver archivo de ${esc(d.tipoEtiqueta)}"><i class="bi bi-eye"></i></button>` : ""}
            ${gestion ? `<button type="button" class="btn-icon" data-doc-accion="editar" data-id="${esc(d.id)}" title="Editar o renovar" aria-label="Editar ${esc(d.tipoEtiqueta)}"><i class="bi bi-pencil"></i></button>
            <button type="button" class="btn-icon btn-danger-text" data-doc-accion="eliminar" data-id="${esc(d.id)}" title="Eliminar" aria-label="Eliminar ${esc(d.tipoEtiqueta)}"><i class="bi bi-trash"></i></button>` : ""}
          </div></li>`;
      }).join("")}</ul>`;
    }

    async function cargar(id) {
      vehiculoId = id;
      try {
        lista = await trailersysApiRequest("GET", `/${cfg.base}/${id}/documentos`);
        pintar();
      } catch (error) {
        const cont = $(P + "Lista");
        if (cont) cont.innerHTML = `<div class="ficha-vacio"><i class="bi bi-wifi-off"></i>${esc(error.message || "No se pudieron cargar los documentos.")}</div>`;
      }
    }

    async function abrirForm(doc) {
      if (!tipos) {
        try { tipos = (await trailersysApiRequest("GET", `/${cfg.base}-documentos/tipos`)).tipos; } catch { tipos = cfg.tipos; }
      }
      const usados = new Set(lista.filter((d) => d.tipo !== "OTRO" && (!doc || d.id !== doc.id)).map((d) => d.tipo));
      const hoy = new Date().toISOString().slice(0, 10);
      const form = $(P + "Form");
      form.hidden = false;
      form.innerHTML = `<form class="ficha-doc-form" id="${P}Formulario" novalidate>
        <div class="ficha-doc-grid">
          <div class="field"><label for="${P}Tipo">Documento</label><div class="input-wrapper"><select id="${P}Tipo" required>
            ${Object.entries(tipos).map(([k, t]) => `<option value="${esc(k)}"${doc?.tipo === k ? " selected" : ""}${usados.has(k) ? " disabled" : ""}>${esc(t)}${usados.has(k) ? " (ya registrado)" : ""}</option>`).join("")}
          </select></div></div>
          <div class="field" id="${P}NombreCampo"><label for="${P}Nombre">Nombre del documento</label><div class="input-wrapper"><input id="${P}Nombre" maxlength="80" placeholder="${esc(cfg.ejemplo)}" value="${esc(doc?.nombre || "")}" /></div></div>
          <div class="field"><label for="${P}Numero">Número (opcional)</label><div class="input-wrapper"><input id="${P}Numero" maxlength="60" value="${esc(doc?.numero || "")}" /></div></div>
          <div class="field"><label for="${P}Emision">Emisión (opcional)</label><div class="input-wrapper"><input type="date" id="${P}Emision" max="${hoy}" value="${esc(doc?.fechaEmision || "")}" /></div></div>
          <div class="field"><label for="${P}Vence">Vence</label><div class="input-wrapper"><input type="date" id="${P}Vence" required value="${esc(doc?.fechaVencimiento || "")}" /></div></div>
          <div class="field"><label for="${P}Archivo">${doc?.tieneArchivo ? "Reemplazar archivo" : "Archivo (PDF o foto)"}</label><div class="input-wrapper"><input type="file" id="${P}Archivo" accept="application/pdf,image/jpeg,image/png,image/webp" /></div></div>
          <div class="field ficha-doc-obs"><label for="${P}Obs">Observación (opcional)</label><div class="input-wrapper"><input id="${P}Obs" maxlength="300" value="${esc(doc?.observacion || "")}" /></div></div>
        </div>
        <p class="field-error" id="${P}Error" role="alert"></p>
        <div class="ficha-doc-acciones">
          <button type="button" class="btn btn-ghost" id="${P}Cancelar">Cancelar</button>
          <button type="submit" class="btn btn-primary" id="${P}Guardar"><i class="bi bi-check2"></i> ${doc ? "Guardar cambios" : "Agregar documento"}</button>
        </div></form>`;
      const tipo = $(P + "Tipo");
      if (!doc) {
        const libre = [...tipo.options].find((o) => !o.disabled);
        if (libre) tipo.value = libre.value;
      }
      const nombreCampo = $(P + "NombreCampo");
      const syncNombre = () => { nombreCampo.hidden = tipo.value !== "OTRO"; };
      tipo.addEventListener("change", syncNombre);
      syncNombre();
      $(P + "Nuevo")?.setAttribute("hidden", "");
      $(P + "Cancelar").addEventListener("click", cerrarForm);
      $(P + "Formulario").addEventListener("submit", (e) => guardar(e, doc));
      form.scrollIntoView({ block: "nearest", behavior: "smooth" });
    }

    function cerrarForm() {
      const form = $(P + "Form");
      if (form) { form.hidden = true; form.innerHTML = ""; }
      $(P + "Nuevo")?.removeAttribute("hidden");
    }

    async function subir(id, file) {
      const session = trailersysGetSession();
      const fd = new FormData();
      fd.append("archivo", file);
      let response;
      try {
        response = await fetch(`${TRAILERSYS_API_BASE_URL}/${cfg.base}/${vehiculoId}/documentos/${id}/archivo`, {
          method: "POST", headers: session?.token ? { Authorization: `Bearer ${session.token}` } : {}, body: fd,
        });
      } catch {
        throw new Error("No se pudo conectar con el servidor para subir el archivo.");
      }
      if (!response.ok) {
        const data = await response.json().catch(() => null);
        throw new Error(data?.message || "No se pudo subir el archivo.");
      }
    }

    async function guardar(e, doc) {
      e.preventDefault();
      const error = $(P + "Error");
      error.textContent = "";
      const tipo = $(P + "Tipo").value;
      const vence = $(P + "Vence").value;
      const emision = $(P + "Emision").value;
      const nombre = $(P + "Nombre").value.trim();
      const file = $(P + "Archivo").files[0];
      if (tipo === "OTRO" && !nombre) { error.textContent = "Escribe el nombre del documento."; return; }
      if (!vence) { error.textContent = "Ingresa la fecha de vencimiento."; return; }
      if (emision && emision > new Date().toISOString().slice(0, 10)) { error.textContent = "La fecha de emisión no puede ser futura."; return; }
      if (emision && vence <= emision) { error.textContent = "El vencimiento debe ser posterior a la emisión."; return; }
      if (file && file.size > 10 * 1024 * 1024) { error.textContent = "El archivo supera 10 MB."; return; }
      if (file && !["application/pdf", "image/jpeg", "image/png", "image/webp"].includes(file.type)) { error.textContent = "Solo se permiten PDF, JPG, PNG o WEBP."; return; }
      const btn = $(P + "Guardar");
      btn.disabled = true;
      try {
        const body = { tipo, nombre: nombre || null, numero: $(P + "Numero").value.trim() || null,
          fechaEmision: emision || null, fechaVencimiento: vence, observacion: $(P + "Obs").value.trim() || null };
        const guardado = doc
          ? await trailersysApiRequest("PUT", `/${cfg.base}/${vehiculoId}/documentos/${doc.id}`, body)
          : await trailersysApiRequest("POST", `/${cfg.base}/${vehiculoId}/documentos`, body);
        if (file) await subir(guardado.id, file);
        trailersysToast(doc ? "Documento actualizado." : "Documento agregado.");
        cerrarForm();
        await cargar(vehiculoId);
        window.dispatchEvent(new CustomEvent("trailersys:documentos-cambio"));
      } catch (err) {
        error.textContent = err.message || "No se pudo guardar el documento.";
      } finally {
        if ($(P + "Guardar")) $(P + "Guardar").disabled = false;
      }
    }

    async function onClick(e) {
      if (!e.target.closest("#" + cfg.seccion)) return;
      if (e.target.closest("#" + P + "Nuevo")) { abrirForm(null); return; }
      const btn = e.target.closest("[data-doc-accion]");
      if (!btn) return;
      const d = lista.find((x) => String(x.id) === btn.dataset.id);
      if (!d) return;
      if (btn.dataset.docAccion === "editar") { abrirForm(d); return; }
      if (btn.dataset.docAccion === "ver") {
        btn.disabled = true;
        try { await trailersysDescargarPdf(`/${cfg.base}/${vehiculoId}/documentos/${d.id}/archivo`, d.archivoNombre || "documento"); }
        catch (err) { trailersysToast(err.message || "No se pudo abrir el archivo.", { type: "error" }); }
        finally { btn.disabled = false; }
        return;
      }
      if (btn.dataset.docAccion === "eliminar") {
        const ok = await trailersysAsk({ title: "Eliminar documento", text: `Se eliminará «${d.tipoEtiqueta}» de ${cfg.de}, con su archivo.`, acceptLabel: "Eliminar", variant: "danger" });
        if (!ok) return;
        try {
          await trailersysApiRequest("DELETE", `/${cfg.base}/${vehiculoId}/documentos/${d.id}`);
          trailersysToast("Documento eliminado.");
          await cargar(vehiculoId);
          window.dispatchEvent(new CustomEvent("trailersys:documentos-cambio"));
        } catch (err) {
          trailersysToast(err.message || "No se pudo eliminar.", { type: "error" });
        }
      }
    }

    cuerpo.addEventListener("click", onClick);
    return { cargar };
  }

  const documentos = panelDocumentos(DOCS.vehiculo);
  const documentosConductor = panelDocumentos(DOCS.conductor);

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
      ${puede("conductores") ? panelDocsHtml(DOCS.conductor) : ""}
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
    if (document.getElementById(DOCS.conductor.seccion)) documentosConductor.cargar(c.id);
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
