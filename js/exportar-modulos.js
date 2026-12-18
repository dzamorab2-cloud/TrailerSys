/*
 * Botones "Excel" y "PDF" de Viajes y Vehiculos. Exportan lo que muestran
 * los filtros de la pantalla (busqueda, estado y, en Vehiculos, tipo y
 * marca), hasta MAX_FILAS filas, leyendo /paginas/{recurso} de a 100.
 */
(function () {
  const MAX_FILAS = 2000;
  const $ = (id) => document.getElementById(id);

  function fechaHora(valor) {
    if (!valor) return "";
    const d = new Date(valor);
    return d.toLocaleString("es-EC", { day: "2-digit", month: "2-digit", year: "numeric", hour: "2-digit", minute: "2-digit" });
  }

  function fecha(iso) {
    if (!iso) return "";
    const [a, m, d] = String(iso).slice(0, 10).split("-");
    return `${d}/${m}/${a}`;
  }

  function avisar(texto, tipo) {
    if (typeof trailersysToast === "function") trailersysToast(texto, tipo ? { type: tipo } : undefined);
  }

  function nota(filas, total) {
    return total > filas
      ? `Se incluyen los primeros ${filas.toLocaleString("es-EC")} de ${total.toLocaleString("es-EC")} registros. Usa los filtros o el módulo Reportes para acotar.`
      : "";
  }

  async function exportar(boton, formato, obtener) {
    const textoOriginal = boton.innerHTML;
    boton.disabled = true;
    boton.innerHTML = '<i class="bi bi-hourglass-split"></i> Preparando…';
    try {
      const datos = await obtener();
      if (!datos.rows.length) {
        avisar("No hay registros con esos filtros para exportar.", "error");
        return;
      }
      const notaTexto = nota(datos.rows.length, datos.total);
      if (formato === "excel") {
        trailersysExportar.excel(datos);
        avisar(`Excel descargado: ${datos.rows.length.toLocaleString("es-EC")} filas.${notaTexto ? " " + notaTexto : ""}`);
      } else {
        trailersysExportar.pdf({ ...datos, nota: notaTexto });
      }
    } catch (error) {
      avisar(error.message || "No se pudo exportar.", "error");
    } finally {
      boton.disabled = false;
      boton.innerHTML = textoOriginal;
    }
  }

  // --- Viajes ---
  async function datosViajes() {
    const estado = $("viajeFiltroEstado").value;
    const busqueda = $("viajeBuscar").value.trim();
    const { filas, total } = await trailersysExportar.paginas("viajes", { search: busqueda, estado }, MAX_FILAS);
    return {
      nombre: "viajes",
      hoja: "Viajes",
      titulo: `Viajes${estado ? ` · ${estado}` : ""}`,
      subtitulo: [estado && `Estado: ${estado}`, busqueda && `Búsqueda: "${busqueda}"`].filter(Boolean).join(" · "),
      total,
      headers: ["N°", "Salida", "Estado", "Origen", "Destino", "Vehículo", "Conductor", "Cliente", "Carga", "Peso (kg)", "Distancia (km)"],
      rows: filas.map((v) => [
        v.id, fechaHora(v.fechaSalida), v.estado, v.origen, v.destino, v.vehiculoPlaca || "", v.conductorNombres || "",
        v.clienteNombre || "", v.cargaDescripcion || "", v.cargaPeso != null ? Number(v.cargaPeso) : "",
        v.ruta?.distanciaKm != null ? Number(v.ruta.distanciaKm) : "",
      ]),
    };
  }

  // --- Vehiculos ---
  async function datosVehiculos() {
    const estado = $("vehiculoFiltroEstado").value;
    const busqueda = $("vehiculoBuscar").value.trim();
    const tipo = $("vehiculoFiltroTipo").value;
    const marca = $("vehiculoFiltroMarca").value;
    const { filas, total } = await trailersysExportar.paginas("vehiculos", { search: busqueda, estado }, MAX_FILAS);
    const lista = filas.filter((v) => (!tipo || v.tipo === tipo) && (!marca || v.marca === marca));

    // Proximo servicio de cada vehiculo: /vehiculos/mantenimiento acepta 60 ids.
    const servicios = new Map();
    const grupos = [];
    for (let i = 0; i < lista.length; i += 60) grupos.push(lista.slice(i, i + 60));
    for (let i = 0; i < grupos.length; i += 6) {
      const respuestas = await Promise.all(grupos.slice(i, i + 6).map((g) =>
        trailersysApiRequest("GET", `/vehiculos/mantenimiento?ids=${g.map((v) => v.id).join(",")}`).catch(() => [])));
      respuestas.flat().forEach((s) => servicios.set(s.vehiculoId, s));
    }

    return {
      nombre: "vehiculos",
      hoja: "Vehículos",
      titulo: `Flota de vehículos${estado ? ` · ${estado}` : ""}`,
      subtitulo: [estado && `Estado: ${estado}`, tipo && `Tipo: ${tipo}`, marca && `Marca: ${marca}`, busqueda && `Búsqueda: "${busqueda}"`].filter(Boolean).join(" · "),
      total: tipo || marca ? lista.length : total,
      headers: ["Placa", "Marca", "Modelo", "Tipo", "Año", "Color", "Estado", "Kilometraje", "Capacidad (kg)", "Último mantenimiento", "Próximo servicio"],
      rows: lista.map((v) => {
        const s = servicios.get(v.id);
        return [v.placa, v.marca, v.modelo, v.tipo, Number(v.anio) || "", v.color, v.estado, Number(v.kilometraje) || 0,
          Number(v.capacidad) || 0, fecha(s?.ultimoMantenimiento), fecha(s?.proximoServicio) || "Sin programar"];
      }),
    };
  }

  [["viaje", datosViajes], ["vehiculo", datosVehiculos]].forEach(([pref, obtener]) => {
    const excel = $(`${pref}ExportarExcel`);
    const pdf = $(`${pref}ExportarPdf`);
    if (!excel || !pdf) return;
    excel.addEventListener("click", () => exportar(excel, "excel", obtener));
    pdf.addEventListener("click", () => exportar(pdf, "pdf", obtener));
  });
})();
