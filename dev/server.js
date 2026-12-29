const http = require("http");
const fs = require("fs");
const path = require("path");

const root = path.resolve(process.argv[2] || path.join(__dirname, ".."));
const port = Number(process.argv[3] || 5173);

// Opcional: otra API para este frontend. Lo usa e2e/correr-e2e-aislado.ps1
// para que las pruebas E2E hablen con el backend de pruebas (:8081, base
// trailersys_e2e) y no con el de desarrollo (:8080, base trailersys).
const apiBase = process.env.TRAILERSYS_API_BASE_URL || "";
const scriptApi = apiBase
  ? `<script>window.TRAILERSYS_API_BASE_URL = ${JSON.stringify(apiBase)};</script>`
  : "";

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".jpg": "image/jpeg",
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
      res.writeHead(200, { "Content-Type": MIME[ext] || "application/octet-stream" });
      res.end(data);
    });
  })
  .listen(port, () => console.log(`Dev server listening on http://localhost:${port}` + (apiBase ? ` (API: ${apiBase})` : "")));
