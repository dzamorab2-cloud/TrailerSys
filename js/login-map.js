/**
 * Mapa del Ecuador de fondo en el login (sin interaccion). El mapa, las
 * ciudades y las rutas vienen de js/ecuador-rutas.js; aqui solo se decide
 * donde encuadrar el pais: en el hueco libre entre el texto (izquierda),
 * la tarjeta del login (derecha) y la carretera (abajo).
 */
(function () {
  const contenedor = document.getElementById("loginMap");
  const vista = trailersysMapaRutasEcuador(contenedor, { interactivo: false });
  if (!vista) return;

  function encuadrar() {
    const caja = contenedor.getBoundingClientRect();
    const texto = document.querySelector(".login-showcase-body");
    const tarjeta = document.querySelector(".login-card");
    const escena = document.querySelector(".showcase-scene");

    const rTexto = texto ? texto.getBoundingClientRect() : null;
    const rTarjeta = tarjeta ? tarjeta.getBoundingClientRect() : null;
    const altoEscena = escena ? escena.getBoundingClientRect().height : 0;

    const hayTexto = rTexto && rTexto.width > 0;
    const izquierda = hayTexto ? Math.max(0, rTexto.right - caja.left + 10) : 10;
    const derecha = hayTexto && rTarjeta ? Math.max(0, caja.right - rTarjeta.left + 10) : 10;
    const libre = caja.width - izquierda - derecha;

    // Si no queda espacio suficiente (pantallas angostas), el mapa va
    // centrado detras de todo.
    const usarHueco = libre > 260;
    vista.encuadrar({
      padding: null,
      paddingTopLeft: usarHueco ? [izquierda, 20] : [10, 10],
      paddingBottomRight: usarHueco ? [derecha, altoEscena + 10] : [10, altoEscena * 0.5],
    });
  }
  encuadrar();
  // Se vuelve a encuadrar cuando terminan de cargar fuentes y animaciones
  // de entrada, porque cambian el tamano del texto y de la tarjeta.
  window.addEventListener("load", function () { setTimeout(encuadrar, 900); });
  let temporizador;
  window.addEventListener("resize", function () {
    clearTimeout(temporizador);
    temporizador = setTimeout(encuadrar, 150);
  });
})();
