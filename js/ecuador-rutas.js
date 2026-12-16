/**
 * Mapa del Ecuador con ciudades, rutas por carretera real y camiones que
 * las recorren. Lo usan el login (de fondo, sin interaccion) y el
 * Dashboard (en un panel, con zoom).
 *
 *   const vista = trailersysMapaRutasEcuador(elemento, { interactivo: true });
 *   vista.mapa      -> instancia de Leaflet
 *   vista.limites   -> L.LatLngBounds del Ecuador continental
 *   vista.encuadrar(opcionesFitBounds)
 *
 * Usa Leaflet + tiles de OpenStreetMap (los mismos que Viajes y
 * Seguimiento). Si no hay internet, se siguen viendo puntos y rutas.
 */
const trailersysMapaRutasEcuador = (function () {
  // tipo: "hub" = centro logistico principal (punto grande y etiqueta).
  const CIUDADES = {
    quito:        { nombre: "Quito",         pos: [-0.1807, -78.4678], tipo: "hub" },
    guayaquil:    { nombre: "Guayaquil",     pos: [-2.1709, -79.9224], tipo: "hub" },
    cuenca:       { nombre: "Cuenca",        pos: [-2.9001, -79.0059], tipo: "hub" },
    quevedo:      { nombre: "Quevedo",       pos: [-1.0286, -79.4635], tipo: "ciudad" },
    santoDomingo: { nombre: "Santo Domingo", pos: [-0.2530, -79.1754], tipo: "ciudad" },
    manta:        { nombre: "Manta",         pos: [-0.9677, -80.7089], tipo: "ciudad" },
    portoviejo:   { nombre: "Portoviejo",    pos: [-1.0546, -80.4545], tipo: "punto" },
    esmeraldas:   { nombre: "Esmeraldas",    pos: [0.9682, -79.6517],  tipo: "ciudad" },
    ibarra:       { nombre: "Ibarra",        pos: [0.3517, -78.1223],  tipo: "ciudad" },
    tulcan:       { nombre: "Tulcán",        pos: [0.8117, -77.7173],  tipo: "punto" },
    latacunga:    { nombre: "Latacunga",     pos: [-0.9352, -78.6155], tipo: "punto" },
    ambato:       { nombre: "Ambato",        pos: [-1.2491, -78.6168], tipo: "ciudad" },
    riobamba:     { nombre: "Riobamba",      pos: [-1.6636, -78.6546], tipo: "punto" },
    babahoyo:     { nombre: "Babahoyo",      pos: [-1.8022, -79.5344], tipo: "punto" },
    salinas:      { nombre: "Salinas",       pos: [-2.2145, -80.9580], tipo: "punto" },
    machala:      { nombre: "Machala",       pos: [-3.2581, -79.9554], tipo: "ciudad" },
    loja:         { nombre: "Loja",          pos: [-3.9931, -79.2042], tipo: "ciudad" },
    tena:         { nombre: "Tena",          pos: [-0.9938, -77.8129], tipo: "ciudad" },
    puyo:         { nombre: "Puyo",          pos: [-1.4924, -78.0024], tipo: "punto" },
    nuevaLoja:    { nombre: "Nueva Loja",    pos: [0.0847, -76.8828],  tipo: "ciudad", etiquetaIzquierda: true },
  };

  // Rutas por carretera real. El trazado se obtuvo una sola vez del
  // servicio de rutas OSRM (el mismo que usa el modulo de Viajes) y se
  // guarda aqui simplificado, para que el login no dependa de el.
  // Formato: lat,lng iniciales en milesimas de grado y luego las
  // diferencias de cada punto con el anterior.
  const RUTAS = [
    { nombre: "Quito - Santo Domingo - Quevedo - Babahoyo - Guayaquil", color: "#16a34a", duracion: 16,
      trazado: "-181,-78468,-1,-7,29,10,11,22,45,-18,74,24,5,-15,17,-1,19,-19,-25,-43,20,-47,-9,-27,26,-31,-7,-34,9,-2,7,-19,-8,-6,28,1,18,-12,-31,-3,-7,-22,-24,-17,-8,4,-4,-14,-32,-7,13,-46,43,-63,-4,-35,-10,-18,-15,-5,-1,7,-29,-44,-55,-43,-30,-12,-21,13,-32,-10,-11,-18,14,-24,5,-37,-20,-9,-18,9,-13,-30,-21,-10,0,-11,-15,-2,17,-21,-6,-16,-15,2,-32,-38,-53,-25,-76,-80,-42,-5,-71,-49,-56,0,-58,-70,-87,-30,-36,7,-31,-15,-22,9,-24,-18,-65,-7,-76,28,-59,4,-2,-15,-35,-23,-11,6,-46,-7,-23,-17,-29,9,-2,10,-58,-12,-22,13,-39,-4,-34,11,-20,19,-28,0,-26,16,-5,-9,-17,4,-47,-48,-13,2,-14,-16,-58,-8,-63,-29,-56,7,-38,23,-55,-8,-18,16,-6,-19,-14,-9,-19,5,-48,-16,-8,8,-55,-36,-110,-49,-31,-26,-9,-47,-84,-100,32,-55,-4,-13,-15,0,0,-42" },
    { nombre: "Quito - Latacunga - Ambato - Riobamba - Cuenca - Loja", color: "#f97316", duracion: 14,
      trazado: "-181,-78468,-14,-27,-27,-14,-20,-4,-16,10,-30,-17,-64,-3,-7,-12,-25,3,-76,-33,-104,-26,-18,-15,-96,24,-66,-34,-32,7,-37,-16,-38,5,-49,-9,-37,14,-32,-2,-146,28,-103,-4,-10,-27,-26,4,-10,-12,-82,-20,-63,-1,-134,-85,-46,24,-4,14,-21,1,-25,32,-27,6,-13,16,-64,-6,-25,-12,-32,15,-9,-7,-23,28,-18,-9,-21,5,-10,-16,0,-31,-22,-23,-79,-29,-76,-19,-24,9,-13,-13,-33,-5,-15,-23,1,-22,-41,-23,0,-12,-11,4,3,-7,-16,-13,11,-1,-5,-7,-29,-21,11,-7,-10,-5,6,-7,-29,-19,5,-13,-8,-17,9,-3,-16,-8,-2,10,-43,11,-1,15,3,-6,-22,1,-5,-11,-16,4,-13,-13,7,-20,-47,-3,8,-17,-19,-21,-4,8,-20,-9,0,15,-32,-18,-12,14,-8,-6,8,45,-22,11,-3,23,-28,5,0,-12,-29,-11,-9,11,8,4,-13,14,-4,-7,-66,6,-6,-9,-18,10,-2,19,-32,6,-4,-9,-28,21,-9,-10,-47,16,-26,-15,-21,9,-17,-46,-38,-38,15,-19,-9,-25,-31,-2,-8,-35,-35,-8,-51,11,-31,-6,-52,38,-37,-7,-14,-13,-14,4,-9,-11,-19,12,-15,-15,-20,-1,-29,-31,-21,-9,-38,-43,8,-30,-60,-43,-14,1,-11,16,-6,-8,2,23,-28,-21,10,36,-34,-10,-3,-11,-25,10,-9,-13,-16,8,5,-13,-10,-3,-14,9,-51,-9,-3,-9,-18,-1,0,-14,-20,12,-6,-34,-12,-4,-1,-12,-17,0,-17,-39,-12,13,-33,-6,4,6,-42,0,-42,18,-25,-4,-31,42,-73,-17,-77,24" },
    { nombre: "Guayaquil - Cuenca", color: "#2563eb", duracion: 9,
      trazado: "-2171,-79922,0,43,15,0,3,15,-44,80,-39,145,-174,15,-45,-4,-27,11,-54,66,-25,0,-26,62,-38,25,-5,21,-28,4,-32,25,-14,-4,-20,11,-1,-8,-7,6,-17,-7,-7,15,-21,2,3,13,-22,14,10,9,-13,7,-11,37,16,43,18,10,5,15,-20,48,15,31,-45,25,-19,22,-40,58,-20,61" },
    { nombre: "Guayaquil - Machala", color: "#db2777", duracion: 9,
      trazado: "-2171,-79922,0,43,15,0,3,15,-44,80,-39,145,-174,15,-45,-4,-28,12,-64,70,-66,-78,-56,9,-45,-55,-39,-8,-58,-35,-34,11,-83,-6,-118,-34,-74,-33,-80,-6,-16,-29,-16,-11,-35,-68,-20,-11,29,-55" },
    { nombre: "Manta - Portoviejo - Quevedo - Santo Domingo", color: "#7c3aed", duracion: 11,
      trazado: "-968,-80709,11,9,-15,62,-23,47,4,8,-27,13,-7,50,-21,31,-9,36,19,27,1,26,24,23,-36,67,-17,67,4,33,-10,11,-7,42,26,66,30,20,-3,56,-33,2,2,17,-10,1,-6,16,33,61,-14,59,12,6,4,18,-16,21,-1,17,2,34,26,47,-2,19,-14,6,7,28,-8,26,-36,39,-9,47,8,49,50,39,56,-6,61,-31,21,0,14,12,37,0,23,18,22,-9,22,13,44,-5,50,11,61,38,8,23,27,28,56,0,71,49,42,5,38,48,38,32,53,25,32,37" },
    { nombre: "Quito - Ibarra - Tulcan", color: "#0891b2", duracion: 8,
      trazado: "-181,-78468,-1,-7,29,10,11,22,33,-14,4,34,14,13,-12,-1,18,12,-5,9,22,18,7,-7,-5,16,17,21,44,23,-2,11,20,20,-6,6,19,4,4,23,13,16,3,38,60,15,43,-1,10,-14,15,2,-3,-6,22,-20,15,-34,12,-7,110,53,12,40,-6,20,24,41,36,6,0,-19,14,4,-13,-11,95,18,-16,24,-8,75,-21,9,-12,16,4,43,18,-1,-7,6,8,4,21,-10,-1,7,12,-3,-3,10,17,2,9,11,0,56,59,38,26,-4,8,24,-6,23,24,54,69,24,39,-24,15,14,32,-25,33,24" },
    { nombre: "Guayaquil - Salinas", color: "#ca8a04", duracion: 7,
      trazado: "-2171,-79922,8,-9,-25,-19,6,-44,-11,-58,-73,-102,-8,-31,-19,-24,-2,-21,-17,-12,-4,-16,-39,-26,-29,-73,-38,-31,1,-12,28,-32,4,-22,68,-93,7,-34,-11,-35,16,-74,20,-22,43,-95,-15,-46,10,-44,-10,-15,46,-46" },
    { nombre: "Quito - Tena - Puyo", color: "#dc2626", duracion: 12,
      trazado: "-181,-78468,-10,-11,-1,24,-4,-12,-4,10,-16,0,5,9,-14,39,16,44,-52,71,-7,37,-28,11,-21,23,-26,4,10,22,-20,-9,-8,13,-21,-1,5,26,-10,30,9,0,11,53,-40,43,-21,43,3,26,-39,46,3,62,-56,-17,-56,9,-33,38,-17,-5,3,25,-19,5,-15,27,-39,-33,-37,31,-35,-8,-17,3,-1,10,-48,7,-94,-47,-65,5,-66,26,-49,-3,-15,-28,-72,-57,-52,0,-11,-12,-24,-2,-27,8,-24,-10,-10,-28,-15,-5,-13,-27,-47,-49,-52,8,-2,-12,-13,-5,-10,8" },
    { nombre: "Quito - Nueva Loja", color: "#059669", duracion: 10,
      trazado: "-181,-78468,-10,-11,-1,24,-4,-12,-4,10,-16,0,5,9,-14,39,16,44,-52,71,-7,37,-28,11,-21,23,-26,4,10,22,-20,-9,-8,13,-21,-1,5,26,-10,30,9,0,11,53,-40,43,-21,43,3,26,-25,23,-16,40,32,55,37,31,54,8,19,25,33,12,-9,3,60,46,21,-7,26,20,-11,27,13,-1,20,15,46,73,31,10,5,10,9,-7,35,47,-2,19,33,25,3,35,-18,22,18,13,14,39,47,66,2,26,32,22,-12,43,15,67,-9,236,7,47" },
    { nombre: "Santo Domingo - Esmeraldas", color: "#9333ea", duracion: 9,
      trazado: "-253,-79175,32,8,24,-31,65,-44,47,-75,94,-82,85,-15,95,23,65,-44,59,-24,17,-19,34,3,12,-25,35,-26,13,4,30,-16,26,2,92,-32,62,25,68,3,14,-10,2,-20,43,-23,19,-5,9,13,21,-6,15,-30,33,0,45,-23,54,14,6,-14,20,-10,-15,2" },
  ];

  function decodificarTrazado(texto) {
    const numeros = texto.split(",").map(Number);
    const puntos = [];
    let lat = 0;
    let lng = 0;
    for (let i = 0; i < numeros.length; i += 2) {
      lat += numeros[i];
      lng += numeros[i + 1];
      puntos.push([lat / 1000, lng / 1000]);
    }
    return puntos;
  }

  function posicionEn(recorrido, avance) {
    // Ida y vuelta: 0 -> 1 -> 0
    const t = avance < 0.5 ? avance * 2 : (1 - avance) * 2;
    let distancia = t * recorrido.total;
    for (let i = 0; i < recorrido.tramos.length; i++) {
      if (distancia <= recorrido.tramos[i] || i === recorrido.tramos.length - 1) {
        const f = recorrido.tramos[i] ? Math.min(distancia / recorrido.tramos[i], 1) : 0;
        const a = recorrido.puntos[i];
        const b = recorrido.puntos[i + 1];
        return [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f];
      }
      distancia -= recorrido.tramos[i];
    }
    return recorrido.puntos[0];
  }

  return function trailersysMapaRutasEcuador(contenedor, { interactivo = false } = {}) {
    if (!contenedor || typeof L === "undefined") return null;

    const reducirMovimiento = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    // Ecuador continental, recortando la Amazonia del extremo oriental
    // (casi sin ciudades) para que el pais se vea mas grande.
    const LIMITES_ECUADOR = L.latLngBounds([-4.4, -81.0], [1.15, -76.6]);

    const mapa = L.map(contenedor, {
      zoomControl: interactivo,
      dragging: interactivo,
      scrollWheelZoom: false,
      doubleClickZoom: interactivo,
      boxZoom: false,
      keyboard: false,
      touchZoom: interactivo,
      tap: false,
      zoomSnap: 0.1,
      attributionControl: true,
    });
    mapa.attributionControl.setPrefix(false);
    mapa.attributionControl.setPosition(interactivo ? "bottomright" : "topright");

    L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
      attribution: "&copy; colaboradores de OpenStreetMap",
      maxZoom: 14,
      className: "mapa-rutas-tiles",
    }).addTo(mapa);

    function encuadrar(opciones) {
      mapa.invalidateSize(false);
      mapa.fitBounds(LIMITES_ECUADOR, Object.assign({ padding: [16, 16], animate: false }, opciones || {}));
    }
    encuadrar();

    // ---------- Rutas ----------
    const recorridos = RUTAS.map(function (ruta, indice) {
      const puntos = decodificarTrazado(ruta.trazado);

      // Borde blanco para que la ruta resalte sobre el mapa.
      L.polyline(puntos, { color: "#ffffff", weight: 6, opacity: 0.85, interactive: false, className: "mapa-ruta-borde" }).addTo(mapa);
      L.polyline(puntos, {
        color: ruta.color,
        weight: 3.5,
        opacity: 0.95,
        lineJoin: "round",
        interactive: false,
        dashArray: "10 8",
        className: "mapa-ruta",
      }).addTo(mapa);

      // Longitudes acumuladas para mover el camion a velocidad constante.
      const tramos = [];
      let total = 0;
      for (let i = 1; i < puntos.length; i++) {
        const largo = Math.hypot(puntos[i][0] - puntos[i - 1][0], puntos[i][1] - puntos[i - 1][1]);
        tramos.push(largo);
        total += largo;
      }

      const camion = L.marker(puntos[0], {
        interactive: false,
        keyboard: false,
        icon: L.divIcon({
          className: "mapa-camion",
          html: '<span style="--c:' + ruta.color + '"><i class="bi bi-truck-front-fill"></i></span>',
          iconSize: [26, 26],
          iconAnchor: [13, 13],
        }),
      }).addTo(mapa);

      return { puntos: puntos, tramos: tramos, total: total, camion: camion, duracion: ruta.duracion, desfase: indice * 0.37 };
    });

    // ---------- Ciudades ----------
    Object.keys(CIUDADES).forEach(function (clave, indice) {
      const ciudad = CIUDADES[clave];
      const tamano = ciudad.tipo === "hub" ? 18 : ciudad.tipo === "ciudad" ? 13 : 10;
      const etiqueta = ciudad.tipo === "punto" ? "" : '<em>' + ciudad.nombre + "</em>";
      L.marker(ciudad.pos, {
        interactive: interactivo,
        keyboard: false,
        title: interactivo ? ciudad.nombre : "",
        icon: L.divIcon({
          className: "mapa-ciudad mapa-ciudad-tipo-" + ciudad.tipo + (ciudad.etiquetaIzquierda ? " mapa-ciudad-izq" : ""),
          html: '<span class="mapa-ciudad-pulso" style="animation-delay:' + (indice % 7) * 0.35 + 's"></span>' +
                '<span class="mapa-ciudad-punto"></span>' + etiqueta,
          iconSize: [tamano, tamano],
          iconAnchor: [tamano / 2, tamano / 2],
        }),
        zIndexOffset: ciudad.tipo === "hub" ? 1000 : 500,
      }).addTo(mapa);
    });

    // ---------- Animacion de los camiones ----------
    function posicionEn(recorrido, avance) {
      // Ida y vuelta: 0 -> 1 -> 0
      const t = avance < 0.5 ? avance * 2 : (1 - avance) * 2;
      let distancia = t * recorrido.total;
      for (let i = 0; i < recorrido.tramos.length; i++) {
        if (distancia <= recorrido.tramos[i] || i === recorrido.tramos.length - 1) {
          const f = recorrido.tramos[i] ? Math.min(distancia / recorrido.tramos[i], 1) : 0;
          const a = recorrido.puntos[i];
          const b = recorrido.puntos[i + 1];
          return [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f];
        }
        distancia -= recorrido.tramos[i];
      }
      return recorrido.puntos[0];
    }


    if (reducirMovimiento) {
      recorridos.forEach(function (r) { r.camion.setLatLng(posicionEn(r, 0.25)); });
    } else {
      const inicio = performance.now();
      const animar = function (ahora) {
        // Si el mapa no esta a la vista (otro modulo abierto o pestana en
        // segundo plano) no se mueve nada, para no gastar CPU.
        if (contenedor.offsetParent !== null && !document.hidden) {
          const segundos = (ahora - inicio) / 1000;
          recorridos.forEach(function (r) {
            const avance = ((segundos / (r.duracion * 2)) + r.desfase) % 1;
            r.camion.setLatLng(posicionEn(r, avance));
          });
        }
        requestAnimationFrame(animar);
      };
      requestAnimationFrame(animar);
    }

    const vista = { mapa: mapa, limites: LIMITES_ECUADOR, encuadrar: encuadrar };
    contenedor.trailersysVistaRutas = vista;
    return vista;
  };
})();
