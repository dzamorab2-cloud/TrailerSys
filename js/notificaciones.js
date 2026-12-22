// Campana de notificaciones de la barra superior.
//
// Pide GET /api/notificaciones (avisos calculados segun el rol) al entrar,
// cada 2 minutos y cuando otra pantalla avisa que cambiaron datos. Un aviso
// queda "leido" guardando su cantidad en localStorage (por usuario): si
// despues la cantidad sube, vuelve a contar como nuevo. Al tocar un aviso se
// abre su pantalla y, si aplica, el filtro de estado que corresponde.
(function () {
  const boton = document.getElementById("notifBtn");
  const panel = document.getElementById("notifPanel");
  const lista = document.getElementById("notifLista");
  const contador = document.getElementById("notifContador");
  const marcarTodo = document.getElementById("notifMarcarTodo");
  if (!boton || !panel || typeof trailersysApiRequest !== "function") return;

  const session = typeof trailersysGetSession === "function" ? trailersysGetSession() : null;
  const CLAVE_LEIDAS = `trailersys_notif_leidas_${session?.username || "anon"}`;
  const INTERVALO_MS = 120000;
  let avisos = [];

  const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

  function leidas() {
    try { return JSON.parse(localStorage.getItem(CLAVE_LEIDAS) || "{}"); } catch { return {}; }
  }
  function guardarLeidas(mapa) {
    try { localStorage.setItem(CLAVE_LEIDAS, JSON.stringify(mapa)); } catch { /* sin espacio: se ignora */ }
  }
  const esNuevo = (n, mapa) => n.cantidad > (mapa[n.clave] || 0);

  function pintar() {
    const mapa = leidas();
    const nuevos = avisos.filter((n) => esNuevo(n, mapa)).length;
    contador.hidden = nuevos === 0;
    contador.textContent = nuevos > 9 ? "9+" : String(nuevos);
    boton.classList.toggle("has-new", nuevos > 0);
    boton.setAttribute("aria-label", nuevos ? `Notificaciones: ${nuevos} nuevas` : "Notificaciones");
    marcarTodo.hidden = nuevos === 0;

    if (!avisos.length) {
      lista.innerHTML = `<div class="notif-vacio"><i class="bi bi-check2-circle"></i><strong>Todo en orden</strong><span>No hay avisos pendientes.</span></div>`;
      return;
    }
    lista.innerHTML = avisos.map((n, i) => `
      <button type="button" class="notif-item is-${esc(n.nivel)}${esNuevo(n, mapa) ? " is-new" : ""}" data-i="${i}">
        <span class="notif-icono"><i class="bi ${esc(n.icono)}"></i></span>
        <span class="notif-texto">
          <strong>${esc(n.titulo)}</strong>
          <span>${esc(n.detalle)}</span>
        </span>
        <span class="notif-cantidad">${Number(n.cantidad).toLocaleString("es-EC")}</span>
      </button>`).join("");
  }

  async function cargar() {
    try {
      const r = await trailersysApiRequest("GET", "/notificaciones");
      avisos = Array.isArray(r?.items) ? r.items : [];
      pintar();
    } catch {
      /* sin conexion: se deja lo ultimo que habia */
    }
  }

  function abrir(abierto) {
    panel.hidden = !abierto;
    boton.setAttribute("aria-expanded", String(abierto));
  }

  // "proforma:ID": el aviso es de un pago puntual, se abre su proforma.
  async function abrirProforma(modulo, id) {
    if (typeof trailersysAnticipos === "undefined") return;
    try {
      if (modulo === "mis-facturas") {
        const p = (await trailersysApiRequest("GET", "/mis-proformas")).find((x) => String(x.id) === String(id));
        if (p) trailersysAnticipos.abrirProforma(p, "cliente");
      } else {
        trailersysAnticipos.abrirProforma(await trailersysApiRequest("GET", `/proformas/${id}`), "oficina");
      }
    } catch {
      /* si ya no existe, queda abierta la pantalla del modulo */
    }
  }

  function aplicarFiltro(modulo, filtro) {
    if (!filtro) return;
    if (filtro.startsWith("proforma:")) { abrirProforma(modulo, filtro.slice(9)); return; }
    const seccion = document.getElementById(`module-${modulo}`);
    if (!seccion) return;
    const chip = [...seccion.querySelectorAll("[data-estado]")].find((c) => c.dataset.estado === filtro && c.offsetParent);
    if (chip) { chip.click(); return; }
    for (const select of seccion.querySelectorAll("select")) {
      const opcion = [...select.options].find((o) => o.value === filtro || o.textContent.trim() === filtro);
      if (opcion) {
        select.value = opcion.value;
        select.dispatchEvent(new Event("change", { bubbles: true }));
        select.scrollIntoView({ block: "center", behavior: "smooth" });
        return;
      }
    }
  }

  function ir(n) {
    const mapa = leidas();
    mapa[n.clave] = n.cantidad;
    guardarLeidas(mapa);
    abrir(false);
    pintar();
    const link = document.querySelector(`.nav-link[data-module="${n.modulo}"]`);
    if (link && !link.hidden) {
      link.click();
      setTimeout(() => aplicarFiltro(n.modulo, n.filtro), 400);
    }
  }

  boton.addEventListener("click", (e) => {
    e.stopPropagation();
    const abrirAhora = panel.hidden;
    abrir(abrirAhora);
    if (abrirAhora) cargar();
  });
  lista.addEventListener("click", (e) => {
    const item = e.target.closest(".notif-item");
    if (item) ir(avisos[Number(item.dataset.i)]);
  });
  marcarTodo.addEventListener("click", (e) => {
    e.stopPropagation();
    const mapa = leidas();
    avisos.forEach((n) => { mapa[n.clave] = n.cantidad; });
    guardarLeidas(mapa);
    pintar();
  });
  document.addEventListener("click", (e) => {
    if (!panel.hidden && !panel.contains(e.target) && e.target !== boton) abrir(false);
  });
  document.addEventListener("keydown", (e) => { if (e.key === "Escape" && !panel.hidden) abrir(false); });
  window.addEventListener("trailersys:data-changed", () => cargar());
  setInterval(() => { if (!document.hidden) cargar(); }, INTERVALO_MS);

  cargar();
})();
