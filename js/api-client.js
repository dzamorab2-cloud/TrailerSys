/**
 * Cliente HTTP para la API del backend (Spring Boot). Centraliza la URL
 * base, el header de autenticacion JWT y el manejo de errores ({@link
 * ApiError} del backend), para que cada modulo solo llame a
 * trailersysApiRequest() en vez de repetir fetch() + manejo de errores.
 */
// En desarrollo local el backend siempre esta en localhost:8080. Pero al
// compartir la app por un Dev Tunnel de VS Code (Terminal > PORTS > reenviar
// puerto), el navegador de quien abre el link NO tiene nada en su propio
// localhost:8080 - hay que apuntar al tunel del BACKEND, no al del frontend.
// Un Dev Tunnel tiene la forma https://<id>-<puerto>.<region>.devtunnels.ms;
// el <id> y la <region> son iguales para los dos puertos reenviados de la
// misma sesion, asi que basta con cambiar "-5500." (frontend) por "-8080."
// (backend) en el propio hostname para armar la URL del backend sin tener
// que configurarla a mano cada vez que se genera un link nuevo.
//
// En PRODUCCION el backend sirve tambien el frontend (mismo dominio), asi
// que la API esta en el mismo origen: https://tu-dominio/api. Si algun dia
// se aloja el frontend en otro dominio, basta con definir
// window.TRAILERSYS_API_BASE_URL antes de cargar este script.
const TRAILERSYS_API_BASE_URL = (() => {
  if (typeof window.TRAILERSYS_API_BASE_URL === "string" && window.TRAILERSYS_API_BASE_URL) {
    return window.TRAILERSYS_API_BASE_URL.replace(/\/+$/, "");
  }
  const { protocol, hostname, port, origin } = window.location;
  if (hostname.endsWith(".devtunnels.ms")) {
    return `${protocol}//${hostname.replace(/-\d+\./, "-8080.")}/api`;
  }
  const esLocal = hostname === "localhost" || hostname === "127.0.0.1";
  // Desarrollo: frontend en :5173 (dev/server.js) y backend en :8080.
  if (esLocal && port !== "8080") {
    return "http://localhost:8080/api";
  }
  // Misma red WiFi (ej. abrir http://192.168.1.20:5173 desde el celular): el
  // backend esta en la misma PC, puerto 8080 - no en "localhost", que en el
  // celular seria el propio telefono.
  const esRedLocal = /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/.test(hostname) || hostname.endsWith(".local");
  if (esRedLocal && port !== "8080") {
    return `${protocol}//${hostname}:8080/api`;
  }
  // Produccion (o backend sirviendo el frontend en local): mismo origen.
  return `${origin}/api`;
})();

// Configuracion publica del servidor (GET /api/auth/config), pedida una
// sola vez por pagina. Si falla, se asume el comportamiento de desarrollo
// (simulacion encendida) para no romper nada.
let trailersysConfigPublicaPromise = null;
function trailersysObtenerConfigPublica() {
  if (!trailersysConfigPublicaPromise) {
    trailersysConfigPublicaPromise = fetch(`${TRAILERSYS_API_BASE_URL}/auth/config`)
      .then((r) => (r.ok ? r.json() : null))
      .catch(() => null)
      .then((data) => ({
        simulacionHabilitada: data?.simulacionHabilitada !== false,
        demoHabilitada: data?.demoHabilitada !== false,
      }));
  }
  return trailersysConfigPublicaPromise;
}

class TrailersysApiError extends Error {
  constructor(message, status) {
    super(message);
    this.name = "TrailersysApiError";
    this.status = status;
  }
}

async function trailersysApiRequest(method, path, body) {
  const session = trailersysGetSession();
  const headers = { "Content-Type": "application/json" };
  if (session?.token) {
    headers.Authorization = `Bearer ${session.token}`;
  }

  let response;
  try {
    response = await fetch(`${TRAILERSYS_API_BASE_URL}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new TrailersysApiError("No se pudo conectar con el servidor. Verifica tu conexión.", 0);
  }

  // Un 401 en /auth/login significa credenciales invalidas, no una sesion
  // expirada: aqui no hay sesion que limpiar ni token que renovar, asi que
  // se deja caer al manejo generico de abajo para mostrar el mensaje real
  // del backend ("Usuario o contraseña incorrectos.") en vez de forzar una
  // redireccion a index.html que interrumpe el propio formulario de login.
  if (response.status === 401 && path !== "/auth/login") {
    trailersysClearSession();
    window.location.href = "index.html";
    throw new TrailersysApiError("Sesión expirada.", 401);
  }

  if (response.status === 204) {
    return null;
  }

  const data = await response.json().catch(() => null);

  if (!response.ok) {
    const message = data?.message || "Ocurrió un error inesperado.";
    throw new TrailersysApiError(message, response.status);
  }

  return data;
}

/**
 * Descarga un PDF de la API (factura o proforma). En el celular, si el
 * navegador puede compartir archivos, abre el menu de compartir (WhatsApp,
 * correo...); si no, lo descarga con su nombre.
 */
async function trailersysDescargarPdf(path, nombreArchivo) {
  const session = trailersysGetSession();
  let response;
  try {
    response = await fetch(`${TRAILERSYS_API_BASE_URL}${path}`, {
      headers: session?.token ? { Authorization: `Bearer ${session.token}` } : {},
    });
  } catch {
    throw new TrailersysApiError("No se pudo conectar con el servidor. Verifica tu conexión.", 0);
  }
  if (!response.ok) {
    const data = await response.json().catch(() => null);
    throw new TrailersysApiError(data?.message || "No se pudo generar el PDF.", response.status);
  }
  const blob = await response.blob();
  const archivo = new File([blob], nombreArchivo, { type: blob.type || "application/pdf" });
  const esTactil = window.matchMedia("(pointer: coarse)").matches;
  if (esTactil && navigator.canShare && navigator.canShare({ files: [archivo] })) {
    try {
      await navigator.share({ files: [archivo], title: nombreArchivo });
      return;
    } catch (error) {
      if (error?.name === "AbortError") return; // el usuario cerro el menu de compartir
    }
  }
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = nombreArchivo;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60000);
}

async function trailersysPagedRequest(resource, page = 0, size = 24, extraParams = {}) {
  const params = new URLSearchParams({ page, size });
  Object.entries(extraParams).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== "") params.set(key, value);
  });
  return trailersysApiRequest("GET", `/paginas/${resource}?${params}`);
}

function trailersysRenderPager(anchor, data, onPage) {
  const anchorEl = typeof anchor === "string" ? document.getElementById(anchor) : anchor;
  if (!anchorEl) return;
  let pager = anchorEl.nextElementSibling;
  if (!data || Math.max(1, data.totalPages) <= 1) {
    // Una sola pagina: no hay a donde moverse, y el total ya lo muestra el
    // contador de resultados (el ancla) - un paginador ahi solo repetia el
    // total con "Pagina 1 de 1".
    // Sin datos (lista vacia, sin resultados de busqueda, o error de carga):
    // si quedo un paginador de un render anterior con resultados, hay que
    // quitarlo - si no, se ve un "X registros - Pagina Y de Z" residual que
    // ya no corresponde a nada visible en pantalla.
    if (pager && pager.classList.contains("pagination")) pager.remove();
    return;
  }
  if (!pager || !pager.classList.contains("pagination")) {
    pager = document.createElement("div"); pager.className = "pagination"; anchorEl.after(pager);
  }
  pager.innerHTML = `<span>Página ${data.number + 1} de ${data.totalPages}</span><div class="pagination-actions"><button class="btn btn-ghost pager-prev" ${data.first ? "disabled" : ""}>Anterior</button><button class="btn btn-ghost pager-next" ${data.last ? "disabled" : ""}>Siguiente</button></div>`;
  pager.querySelector(".pager-prev").onclick = () => onPage(data.number - 1);
  pager.querySelector(".pager-next").onclick = () => onPage(data.number + 1);
}
