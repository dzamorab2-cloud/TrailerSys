/*
 * Piezas comunes de las pantallas rediseñadas (Conductores, Clientes,
 * Mantenimientos, Facturación): fila de indicadores clicables con conteo
 * animado y chips de estado sincronizados con un <select> oculto (el que
 * ya usaba cada módulo y que las pruebas E2E siguen pudiendo leer).
 */
const trailersysModUI = (function () {
  function esc(v) {
    return String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  function numero(v, decimales = 0) {
    return Number(v || 0).toLocaleString("es-EC", { minimumFractionDigits: decimales, maximumFractionDigits: decimales });
  }

  function dinero(v) {
    return `$${numero(v, 2)}`;
  }

  function contarHasta(el, destino, formato) {
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches || !(destino > 0)) {
      el.textContent = formato(destino);
      return;
    }
    const inicio = performance.now();
    const paso = (ahora) => {
      const t = Math.min(1, (ahora - inicio) / 900);
      el.textContent = formato(destino * (1 - Math.pow(1 - t, 3)));
      if (t < 1) requestAnimationFrame(paso);
    };
    requestAnimationFrame(paso);
  }

  // Montos grandes abreviados ($31,8 M) para que quepan en la tarjeta.
  function formatoStat(k) {
    if (!k.dinero) return (v) => numero(Math.round(v));
    return Math.abs(Number(k.valor) || 0) >= 1e6 ? (v) => `$${corto(v)}` : dinero;
  }

  /**
   * items: [{ estado (string = filtro; null = solo informativo), icono, tono,
   *           valor, etiqueta, extra, alerta, dinero }]
   */
  function pintarStats(contenedor, items, { activo = "", animar = false } = {}) {
    contenedor.innerHTML = items.map((k, i) => {
      const clic = k.estado !== null && k.estado !== undefined;
      const abre = clic ? `button type="button" data-estado="${esc(k.estado)}"` : "div";
      const cierra = clic ? "button" : "div";
      const fmt = formatoStat(k);
      return `<${abre} class="mod-stat tone-${k.tono}${clic && activo === k.estado ? " active" : ""}" style="--i:${i}">
          <div class="mod-stat-icon"><i class="bi ${k.icono}"></i></div>
          <div class="mod-stat-body">
            <span class="mod-stat-value" data-i="${i}">${animar ? fmt(0) : fmt(k.valor)}</span>
            <span class="mod-stat-label">${esc(k.etiqueta)}</span>
            ${k.extra ? `<span class="mod-stat-extra${k.alerta ? " is-alert" : ""}">${esc(k.extra)}</span>` : ""}
          </div>
        </${cierra}>`;
    }).join("");
    if (animar) {
      contenedor.querySelectorAll(".mod-stat-value").forEach((el) => {
        const k = items[Number(el.dataset.i)];
        contarHasta(el, Number(k.valor) || 0, formatoStat(k));
      });
    }
  }

  /** Conecta indicadores + chips + select oculto; onCambio(estado) al elegir. */
  function conectarFiltro({ stats, chips, select, onCambio }) {
    function aplicar(estado) {
      select.value = estado;
      chips?.querySelectorAll(".mod-chip").forEach((c) => c.classList.toggle("active", c.dataset.estado === estado));
      stats?.querySelectorAll(".mod-stat[data-estado]").forEach((s) => s.classList.toggle("active", s.dataset.estado === estado));
      onCambio(estado);
    }
    stats?.addEventListener("click", (e) => {
      const b = e.target.closest(".mod-stat[data-estado]");
      if (b) aplicar(b.dataset.estado);
    });
    chips?.addEventListener("click", (e) => {
      const b = e.target.closest(".mod-chip[data-estado]");
      if (b) aplicar(b.dataset.estado);
    });
    select.addEventListener("change", () => aplicar(select.value));
    return aplicar;
  }

  function fechaCorta(valor) {
    if (!valor) return "—";
    const s = String(valor);
    const d = s.length === 10 ? new Date(`${s}T00:00:00`) : new Date(s);
    return d.toLocaleDateString("es-EC", { day: "numeric", month: "short", year: "numeric" }).replace(".", "");
  }

  function diasHasta(isoFecha) {
    const d = new Date(`${String(isoFecha).slice(0, 10)}T00:00:00`);
    const hoy = new Date();
    hoy.setHours(0, 0, 0, 0);
    return Math.round((d - hoy) / 86400000);
  }

  function hace(valor) {
    if (!valor) return "";
    const dias = -diasHasta(valor);
    if (dias <= 0) return "hoy";
    if (dias === 1) return "ayer";
    if (dias < 30) return `hace ${dias} días`;
    const meses = Math.round(dias / 30);
    if (meses < 12) return `hace ${meses} ${meses === 1 ? "mes" : "meses"}`;
    const anios = Math.round(dias / 365);
    return `hace ${anios} ${anios === 1 ? "año" : "años"}`;
  }

  function corto(v) {
    const n = Number(v || 0);
    if (Math.abs(n) >= 1e6) return `${(n / 1e6).toLocaleString("es-EC", { maximumFractionDigits: 1 })} M`;
    if (Math.abs(n) >= 1e4) return `${(n / 1e3).toLocaleString("es-EC", { maximumFractionDigits: 1 })} mil`;
    return n.toLocaleString("es-EC", { maximumFractionDigits: 0 });
  }

  function escalaBonita(max) {
    if (max <= 4) return 4;
    const exp = Math.pow(10, Math.floor(Math.log10(max)));
    const f = max / exp;
    const paso = [1, 1.2, 1.6, 2, 2.4, 3, 4, 5, 6, 8, 10].find((c) => f <= c);
    return Math.round(paso * exp);
  }

  // Barras SVG (apiladas o agrupadas), copia de la del Dashboard para que
  // la usen pantallas que tambien ven roles sin Dashboard (Mantenimiento).
  function dibujarBarras(cont, puntos, series, { formato = numero, formatoEje = corto, detalle, agrupar = false, vacio } = {}) {
    const totales = puntos.map((p) => agrupar
      ? Math.max(0, ...series.map((se) => p[se.clave] || 0))
      : series.reduce((s, se) => s + (p[se.clave] || 0), 0));
    if (!totales.some((t) => t > 0)) {
      cont.innerHTML = vacio || '<div class="dashboard-empty"><i class="bi bi-bar-chart"></i><br>Sin datos en los últimos 12 meses.</div>';
      return;
    }
    const ancho = Math.max(cont.clientWidth, 280);
    const alto = 220;
    const m = { top: 14, right: 8, bottom: 28, left: 52 };
    const w = ancho - m.left - m.right;
    const h = alto - m.top - m.bottom;
    const maxY = escalaBonita(Math.max(...totales));
    const banda = w / puntos.length;
    const barra = Math.max(6, Math.min(34, banda * 0.62));
    const y = (v) => m.top + h - (v / maxY) * h;
    const ticks = [0, 0.25, 0.5, 0.75, 1].map((f) => maxY * f);
    const salto = banda < 44 ? 2 : 1;

    const barras = puntos.map((p, i) => {
      const x = m.left + i * banda + (banda - barra) / 2;
      let base = 0;
      const rects = agrupar ? series.map((se, k) => {
        const v = p[se.clave] || 0;
        if (v <= 0) return "";
        const ancho1 = barra / series.length;
        return `<rect x="${(x + k * ancho1).toFixed(1)}" y="${y(v).toFixed(1)}" width="${Math.max(2, ancho1 - 2).toFixed(1)}" height="${Math.max(0, y(0) - y(v)).toFixed(1)}" fill="${se.color}" rx="3"/>`;
      }).join("") : series.map((se, k) => {
        const v = p[se.clave] || 0;
        if (v <= 0) return "";
        const y1 = y(base + v), y0 = y(base);
        base += v;
        const arriba = k === series.length - 1 || series.slice(k + 1).every((s2) => !(p[s2.clave] > 0));
        return `<rect x="${x.toFixed(1)}" y="${y1.toFixed(1)}" width="${barra.toFixed(1)}" height="${Math.max(0, y0 - y1).toFixed(1)}" fill="${se.color}" rx="${arriba ? 4 : 0}"/>`;
      }).join("");
      return `<g class="dash-bar" data-i="${i}" style="--i:${i}">
          <rect class="dash-bar-hit" x="${(m.left + i * banda).toFixed(1)}" y="${m.top}" width="${banda.toFixed(1)}" height="${h}"/>
          ${rects}
        </g>`;
    }).join("");

    cont.innerHTML = `
      <svg class="dash-chart-svg" width="${ancho}" height="${alto}" viewBox="0 0 ${ancho} ${alto}">
        ${ticks.map((t) => `<g class="dash-chart-grid"><line x1="${m.left}" x2="${ancho - m.right}" y1="${y(t)}" y2="${y(t)}"/><text x="${m.left - 8}" y="${y(t) + 4}" text-anchor="end">${esc(formatoEje(t))}</text></g>`).join("")}
        ${barras}
        ${puntos.map((p, i) => (puntos.length - 1 - i) % salto === 0
          ? `<text class="dash-chart-xlabel" x="${m.left + i * banda + banda / 2}" y="${alto - 8}" text-anchor="middle">${esc(p.etiqueta)}</text>` : "").join("")}
      </svg>
      <div class="dash-chart-tip" hidden></div>`;

    const tip = cont.querySelector(".dash-chart-tip");
    cont.querySelectorAll(".dash-bar").forEach((g) => {
      g.addEventListener("mouseenter", () => {
        const i = Number(g.dataset.i);
        const p = puntos[i];
        const filas = series.length > 1
          ? series.map((se) => `<span><i class="dash-dot" style="--c:${se.color}"></i> ${esc(se.nombre)}: ${esc(formato(p[se.clave] || 0))}</span>`).join("")
          : "";
        tip.innerHTML = `${agrupar ? "" : `<strong>${esc(formato(totales[i]))}</strong>`}${filas}${detalle ? `<span>${esc(detalle(p))}</span>` : ""}<span>${esc(p.etiqueta)}</span>`;
        tip.hidden = false;
        tip.style.left = `${Math.min(Math.max(m.left + i * banda + banda / 2, 70), ancho - 70)}px`;
        tip.style.top = `${y(totales[i]) - 10}px`;
        g.classList.add("active");
      });
      g.addEventListener("mouseleave", () => { tip.hidden = true; g.classList.remove("active"); });
    });
  }

  return { esc, numero, dinero, corto, pintarStats, conectarFiltro, fechaCorta, diasHasta, hace, barras: dibujarBarras };
})();
