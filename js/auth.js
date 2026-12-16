(function () {
  // Si ya hay una sesion activa, no tiene sentido mostrar el login de nuevo.
  if (trailersysGetSession()) {
    window.location.href = "app.html";
    return;
  }

  // El backend devuelve el rol en mayusculas (enum Rol); TRAILERSYS_ROLES
  // usa las claves en minusculas, asi que se traduce aqui una sola vez.
  const ROL_BACKEND_A_FRONTEND = {
    ADMINISTRADOR: "administrador",
    COORDINADOR: "coordinador",
    MANTENIMIENTO: "mantenimiento",
    CONDUCTOR: "conductor",
    SUPERVISOR: "supervisor",
    CLIENTE: "cliente",
  };

  // Pausa breve tras un login correcto para que se vea la confirmacion
  // (boton en verde) antes de pasar a app.html.
  const PAUSA_EXITO_MS = 450;

  const form = document.getElementById("loginForm");
  const usuarioInput = document.getElementById("usuario");
  const contrasenaInput = document.getElementById("contrasena");
  const alertBox = document.getElementById("loginAlert");
  const alertText = document.getElementById("loginAlertText");
  const submitBtn = form.querySelector('button[type="submit"]');
  const submitText = submitBtn.querySelector(".btn-login-text");
  const formWrap = document.querySelector(".login-form-wrap");
  const card = document.querySelector(".login-card");
  const togglePasswordBtn = document.getElementById("togglePassword");
  const capsHint = document.getElementById("capsHint");

  function setFieldError(fieldWrapId, message) {
    const wrap = document.getElementById(fieldWrapId);
    wrap.classList.toggle("has-error", Boolean(message));
    wrap.querySelector(".field-error").textContent = message || "";
  }

  function showAlert(message) {
    alertText.textContent = message;
    alertBox.hidden = false;
    shake();
  }

  function hideAlert() {
    alertBox.hidden = true;
  }

  // Sacude la tarjeta para que el error se note. Se reinicia la animacion
  // quitando la clase y forzando un reflow, por si el usuario falla dos veces.
  function shake() {
    formWrap.classList.remove("is-shaking");
    void formWrap.offsetWidth;
    formWrap.classList.add("is-shaking");
  }

  formWrap.addEventListener("animationend", function (event) {
    if (event.animationName === "shake") formWrap.classList.remove("is-shaking");
  });

  function setLoading(loading) {
    submitBtn.disabled = loading;
    submitBtn.classList.toggle("is-loading", loading);
    submitBtn.setAttribute("aria-busy", String(loading));
  }

  // Mostrar / ocultar contrasena.
  togglePasswordBtn.addEventListener("click", function () {
    const mostrar = contrasenaInput.type === "password";
    contrasenaInput.type = mostrar ? "text" : "password";
    togglePasswordBtn.setAttribute("aria-pressed", String(mostrar));
    togglePasswordBtn.setAttribute("aria-label", mostrar ? "Ocultar contraseña" : "Mostrar contraseña");
    togglePasswordBtn.querySelector("i").className = mostrar ? "bi bi-eye-slash" : "bi bi-eye";
    contrasenaInput.focus();
  });

  // Aviso de Bloq Mayus mientras se escribe la contrasena.
  function actualizarCapsHint(event) {
    if (typeof event.getModifierState !== "function") return;
    capsHint.hidden = !event.getModifierState("CapsLock");
  }
  contrasenaInput.addEventListener("keydown", actualizarCapsHint);
  contrasenaInput.addEventListener("keyup", actualizarCapsHint);
  contrasenaInput.addEventListener("blur", function () {
    capsHint.hidden = true;
  });

  // Al corregir un campo, se limpia su error sin esperar al siguiente envio.
  usuarioInput.addEventListener("input", function () {
    if (usuarioInput.value.trim()) setFieldError("fieldUsuario", "");
  });
  contrasenaInput.addEventListener("input", function () {
    if (contrasenaInput.value) setFieldError("fieldContrasena", "");
  });

  form.addEventListener("submit", async function (event) {
    event.preventDefault();
    hideAlert();

    const usuario = usuarioInput.value.trim();
    const contrasena = contrasenaInput.value;
    let hasError = false;

    if (!usuario) {
      setFieldError("fieldUsuario", "El usuario es obligatorio.");
      hasError = true;
    } else {
      setFieldError("fieldUsuario", "");
    }

    if (!contrasena) {
      setFieldError("fieldContrasena", "La contraseña es obligatoria.");
      hasError = true;
    } else {
      setFieldError("fieldContrasena", "");
    }

    if (hasError) {
      showAlert("Usuario y contraseña son obligatorios.");
      (usuario ? contrasenaInput : usuarioInput).focus();
      return;
    }

    setLoading(true);
    try {
      const data = await trailersysApiRequest("POST", "/auth/login", {
        username: usuario,
        password: contrasena,
      });

      const role = ROL_BACKEND_A_FRONTEND[data.rol];
      trailersysSetSession({
        token: data.token,
        id: data.id,
        username: data.username,
        nombre: data.nombre,
        role,
        loginAt: new Date().toISOString(),
      });

      // Confirmacion visual antes de entrar.
      submitBtn.classList.remove("is-loading");
      submitBtn.classList.add("is-success");
      submitBtn.querySelector(".bi").className = "bi bi-check-circle";
      submitText.textContent = "¡Bienvenido!";
      card.classList.add("is-success");

      setTimeout(function () {
        window.location.href = "app.html";
      }, PAUSA_EXITO_MS);
    } catch (error) {
      setLoading(false);
      showAlert(error.message || "Usuario o contraseña incorrectos.");
      contrasenaInput.select();
    }
  });
})();
