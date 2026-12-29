const http = require("http");
const fs = require("fs");
const path = require("path");

const root = path.resolve(process.argv[2] || path.join(__dirname, ".."));
const port = Number(process.argv[3] || 5173);

// Opcional: otra API para este frontend. Lo usa e2e/correr-e2e-aislado.ps1
// para que las pruebas E2E hablen con el backend de pruebas (:8081, base
// trailersys_e2e) y no con el de desarrollo (:8080, base trailersys).
const apiBase = process.env.TRAILERSYS_API_BASE_URL || "";
// Va como archivo aparte (/__api-config.js) y no como <script> en linea,
// porque la CSP solo permite scripts propios en archivo.
const scriptApi = apiBase ? `<script src="/__api-config.js"></script>` : "";
const configApi = `window.TRAILERSYS_API_BASE_URL = ${JSON.stringify(apiBase)};`;

// Misma Content-Security-Policy que pone el backend en produccion
// (trailersys.seguridad.csp), mas el backend de desarrollo en connect-src:
// asi un script o un servicio externo nuevo que la rompa se nota ya aqui.
const origenApi = apiBase ? new URL(apiBase).origin : "";
const CSP = [
  "default-src 'self'",
  "script-src 'self'",
  "style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net",
  "font-src 'self' https://cdn.jsdelivr.net",
  "img-src 'self' data: blob: https://*.tile.openstreetmap.org",
  `connect-src 'self' http://localhost:8080 http://*:8080 https://*.devtunnels.ms ${origenApi} https://nominatim.openstreetmap.org https://router.project-osrm.org`,
  "object-src 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "frame-ancestors 'none'",
].join("; ");

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".woff2": "font/woff2",
};

http
  .createServer((req, res) => {
    let urlPath;
    try {
      urlPath = decodeURIComponent(req.url.split("?")[0]);
    } catch {
      res.writeHead(400, { "Content-Type": "text/plain" });
      res.end("URL invalida");
      return;
    }
    if (urlPath === "/") urlPath = "/index.html";
    if (urlPath === "/__api-config.js" && apiBase) {
      res.writeHead(200, { "Content-Type": "text/javascript; charset=utf-8" });
      res.end(configApi);
      return;
    }
    const filePath = path.resolve(root, "." + urlPath);

    // Solo se sirven archivos de la carpeta del proyecto: sin esto, una
    // ruta con "../" podia leer cualquier archivo de la PC.
    if (filePath !== root && !filePath.startsWith(root + path.sep)) {
      res.writeHead(403, { "Content-Type": "text/plain" });
      res.end("Prohibido");
      return;
    }

    fs.readFile(filePath, (err, data) => {
      if (err) {
        res.writeHead(404, { "Content-Type": "text/plain" });
        res.end("Not found: " + urlPath);
        return;
      }
      const ext = path.extname(filePath);
      if (ext === ".html" && scriptApi) {
        data = Buffer.from(data.toString("utf8").replace("<head>", "<head>" + scriptApi), "utf8");
      }
      const cabeceras = { "Content-Type": MIME[ext] || "application/octet-stream" };
      if (ext === ".html") cabeceras["Content-Security-Policy"] = CSP;
      res.writeHead(200, cabeceras);
      res.end(data);
    });
  })
  .listen(port, () => console.log(`Dev server listening on http://localhost:${port}` + (apiBase ? ` (API: ${apiBase})` : "")));
