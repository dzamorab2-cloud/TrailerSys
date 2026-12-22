(function () {
  const session = trailersysGetSession();
  if (!session) {
    window.location.href = "index.html";
    return;
  }

  // Un rol que no existe en TRAILERSYS_ROLES (sesion corrupta o
  // desincronizada con el backend) no debe caer en administrador: se
  // trata como sesion invalida y se cierra, en vez de otorgar acceso total.
  const roleInfo = TRAILERSYS_ROLES[session.role];
  if (!roleInfo) {
    trailersysClearSession();
    window.location.href = "index.html";
    return;
  }
  const navLinks = Array.from(document.querySelectorAll(".nav-link"));
  const modules = Array.from(document.querySelectorAll(".module"));
  const topbarTitle = document.getElementById("topbarTitle");

  // --- Info de usuario en el topbar ---
  document.getElementById("userName").textContent = session.username;
  document.getElementById("userRole").textContent = roleInfo.label;
  document.getElementById("userAvatar").textContent = session.username
    .trim()
    .slice(0, 2)
    .toUpperCase();

  // --- Control de acceso por rol: ocultar modulos no permitidos ---
  navLinks.forEach((link) => {
    const moduleName = link.dataset.module;
    if (!roleInfo.modules.includes(moduleName)) {
      link.hidden = true;
      // El <li> tambien: si no, deja su hueco en el menu.
      if (link.parentElement?.tagName === "LI") link.parentElement.hidden = true;
    }
  });

  // Ocultar tambien el titulo de una seccion si quedo sin items visibles.
  document.querySelectorAll(".nav-section-title").forEach((title) => {
    const list = title.nextElementSibling;
    if (!list) return;
    const hasVisibleLink = Array.from(list.querySelectorAll(".nav-link")).some((link) => !link.hidden);
    title.hidden = !hasVisibleLink;
    list.hidden = !hasVisibleLink;
  });

  // --- Navegacion modular: solo el modulo seleccionado esta visible ---
  function activateModule(moduleName) {
    if (!roleInfo.modules.includes(moduleName)) {
      moduleName = roleInfo.modules[0];
    }

    modules.forEach((section) => {
      section.hidden = section.dataset.module !== moduleName;
    });

    navLinks.forEach((link) => {
      link.classList.toggle("active", link.dataset.module === moduleName);
    });

    const activeLink = navLinks.find((link) => link.dataset.module === moduleName);
    if (activeLink) {
      topbarTitle.textContent = activeLink.querySelector(".nav-label").textContent;
    }

    window.dispatchEvent(new CustomEvent("trailersys:module-activated", {
      detail: { module: moduleName },
    }));
  }

  // En movil el menu es un panel que tapa la pantalla: al elegir un modulo
  // se cierra solo (en escritorio "sidebar-toggled" significa colapsado y
  // se respeta lo que el usuario eligio).
  const esMovil = () => window.matchMedia("(max-width: 860px)").matches;
  navLinks.forEach((link) => {
    link.addEventListener("click", () => {
      activateModule(link.dataset.module);
      if (esMovil()) document.getElementById("appShell").classList.remove("sidebar-toggled");
    });
  });

  activateModule("dashboard");

  // --- Colapsar/expandir sidebar (en escritorio) o abrir/cerrar (en movil) ---
  const appShell = document.getElementById("appShell");
  document.getElementById("sidebarToggle").addEventListener("click", () => {
    appShell.classList.toggle("sidebar-toggled");
  });
  document.getElementById("sidebarBackdrop").addEventListener("click", () => {
    appShell.classList.remove("sidebar-toggled");
  });

  // --- Cerrar sesion ---
  document.getElementById("logoutBtn").addEventListener("click", () => {
    trailersysClearSession();
    window.location.href = "index.html";
  });
})();
