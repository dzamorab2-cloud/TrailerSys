/**
 * Catalogo de roles y permisos de modulo (seccion 6 del documento de proyecto).
 * Mientras no exista backend, esto es la unica fuente de verdad para el
 * control de acceso; al integrar PostgreSQL, el rol vendra del usuario
 * autenticado en vez de elegirse en el login.
 */
const TRAILERSYS_STORAGE_KEY = "trailersys_session";

const TRAILERSYS_ROLES = {
  administrador: {
    label: "Administrador",
    modules: [
      "dashboard", "vehiculos", "conductores", "clientes", "cargas",
      "viajes", "seguimiento", "mantenimientos", "facturacion", "reportes", "guias", "reclamos", "auditoria", "configuracion",
    ],
    manage: [
      "vehiculos", "conductores", "clientes", "cargas",
      "viajes", "seguimiento", "mantenimientos", "facturacion", "reclamos", "configuracion",
    ],
  },
  coordinador: {
    label: "Coordinador / Operador",
    // "configuracion" solo le muestra su propia tarjeta de cuenta (nombre,
    // rol, correo, foto de perfil) - el panel "Usuarios y acceso" de esa
    // misma pantalla ya esta acotado aparte a administrador en admin.js, no
    // por este arreglo. Antes Coordinador era el unico rol interno sin
    // ningun lugar para subir su propia foto de perfil (Mantenimiento y
    // Supervisor la suben desde su Dashboard; Administrador, desde aqui).
    modules: ["dashboard", "vehiculos", "conductores", "cargas", "viajes", "seguimiento", "facturacion", "guias", "reclamos", "configuracion"],
    manage: ["vehiculos", "conductores", "cargas", "viajes", "seguimiento", "facturacion", "reclamos"],
  },
  mantenimiento: {
    label: "Responsable de Mantenimiento",
    // "configuracion": su cuenta y foto de perfil (antes la subia desde una
    // tarjeta del Dashboard, que ahora es la agenda del taller).
    modules: ["dashboard", "vehiculos", "mantenimientos", "configuracion"],
    manage: ["mantenimientos"],
  },
  // Autoservicio: el conductor tiene su propio Dashboard (su perfil, su
  // vehiculo asignado, sus graficas) y "Mis viajes" (su propio historial,
  // con mapa/guia/confirmar llegada) en vez del Dashboard generico de la
  // operacion y los modulos internos "Viajes"/"Seguimiento", que exponian
  // el resto de la flota y una bitacora manual que no le corresponden.
  conductor: {
    label: "Conductor",
    modules: ["dashboard", "mis-viajes"],
    manage: [],
  },
  supervisor: {
    label: "Supervisor / Consulta",
    // "seguimiento" en modules (no en manage): el supervisor consulta el
    // detalle de cada viaje ahi mismo para poder validar una entrega ya
    // confirmada por el conductor, aunque no gestiona eventos manuales.
    // Usa el Dashboard general (mapa en vivo, tendencia, analisis) con su
    // panel "Pendientes de hoy": entregas por validar y viajes atrasados. Su
    // cuenta y foto de perfil pasan a "configuracion".
    modules: ["dashboard", "vehiculos", "viajes", "seguimiento", "facturacion", "reportes", "configuracion"],
    manage: [],
  },
  // Autoservicio: el cliente tiene su propio Dashboard (resumen de sus
  // pedidos + mapa en vivo de los que estan en ruta) y "Mis pedidos"
  // (crear pedidos = Cargas Pendientes a su propio nombre, y confirmar la
  // recepcion de las que ya se entregaron). Nunca el resto de la
  // operacion interna.
  cliente: {
    label: "Cliente",
    modules: ["dashboard", "pedidos", "mis-facturas", "configuracion"],
    manage: ["pedidos"],
  },
};

function trailersysCanManage(session, moduleName) {
  const roleInfo = TRAILERSYS_ROLES[session?.role];
  return Boolean(roleInfo && roleInfo.manage.includes(moduleName));
}

function trailersysGetSession() {
  const raw = sessionStorage.getItem(TRAILERSYS_STORAGE_KEY);
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch {
    return null;
  }
}

function trailersysSetSession(session) {
  sessionStorage.setItem(TRAILERSYS_STORAGE_KEY, JSON.stringify(session));
}

function trailersysClearSession() {
  sessionStorage.removeItem(TRAILERSYS_STORAGE_KEY);
}
