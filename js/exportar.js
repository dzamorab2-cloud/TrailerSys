/*
 * Exportar tablas a Excel (.xlsx) y a PDF, sin librerias externas.
 *
 *  - Excel: arma un .xlsx real (Office Open XML) dentro de un ZIP sin
 *    compresion. Encabezado en negrita, fila fija, filtro automatico y
 *    anchos de columna segun el contenido. Los numeros quedan como numeros.
 *  - PDF: arma una pagina con encabezado de TrailerSys y la tabla, y abre
 *    el dialogo de impresion del navegador, donde se elige "Guardar como PDF".
 *
 * Uso: trailersysExportar.excel({ nombre, hoja, titulo, headers, rows })
 *      trailersysExportar.pdf({ titulo, subtitulo, headers, rows })
 *      trailersysExportar.paginas(recurso, filtros, maximo) -> todas las filas
 */
const trailersysExportar = (function () {
  // ---------- ZIP (metodo "stored") ----------
  const TABLA_CRC = (() => {
    const t = new Uint32Array(256);
    for (let n = 0; n < 256; n++) {
      let c = n;
      for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
      t[n] = c >>> 0;
    }
    return t;
  })();

  function crc32(bytes) {
    let c = 0xffffffff;
    for (let i = 0; i < bytes.length; i++) c = TABLA_CRC[(c ^ bytes[i]) & 0xff] ^ (c >>> 8);
    return (c ^ 0xffffffff) >>> 0;
  }

  function zip(archivos) {
    const enc = new TextEncoder();
    const partes = [];
    const central = [];
    let offset = 0;
    archivos.forEach(({ nombre, contenido }) => {
      const nombreBytes = enc.encode(nombre);
      const datos = enc.encode(contenido);
      const crc = crc32(datos);
      const local = new DataView(new ArrayBuffer(30));
      local.setUint32(0, 0x04034b50, true);
      local.setUint16(4, 20, true);
      local.setUint16(6, 0x0800, true); // nombres en UTF-8
      local.setUint16(8, 0, true); // sin compresion
      local.setUint32(14, crc, true);
      local.setUint32(18, datos.length, true);
      local.setUint32(22, datos.length, true);
      local.setUint16(26, nombreBytes.length, true);
      partes.push(new Uint8Array(local.buffer), nombreBytes, datos);

      const cen = new DataView(new ArrayBuffer(46));
      cen.setUint32(0, 0x02014b50, true);
      cen.setUint16(4, 20, true);
      cen.setUint16(6, 20, true);
      cen.setUint16(8, 0x0800, true);
      cen.setUint32(16, crc, true);
      cen.setUint32(20, datos.length, true);
      cen.setUint32(24, datos.length, true);
      cen.setUint16(28, nombreBytes.length, true);
      cen.setUint32(42, offset, true);
      central.push(new Uint8Array(cen.buffer), nombreBytes);
      offset += 30 + nombreBytes.length + datos.length;
    });
    const tamCentral = central.reduce((s, p) => s + p.length, 0);
    const fin = new DataView(new ArrayBuffer(22));
    fin.setUint32(0, 0x06054b50, true);
    fin.setUint16(8, archivos.length, true);
    fin.setUint16(10, archivos.length, true);
    fin.setUint32(12, tamCentral, true);
    fin.setUint32(16, offset, true);
    return new Blob([...partes, ...central, new Uint8Array(fin.buffer)],
      { type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" });
  }

  // ---------- XLSX ----------
  const xml = (v) => String(v ?? "")
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, "")
    .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

  function columna(i) {
    let s = "";
    for (let n = i + 1; n > 0; n = Math.floor((n - 1) / 26)) s = String.fromCharCode(65 + ((n - 1) % 26)) + s;
    return s;
  }

  function celda(valor, ref, estilo) {
    const s = estilo ? ` s="${estilo}"` : "";
    if (typeof valor === "number" && Number.isFinite(valor)) return `<c r="${ref}"${s}><v>${valor}</v></c>`;
    const texto = String(valor ?? "").replace(/<[^>]*>/g, "");
    if (texto === "") return "";
    return `<c r="${ref}" t="inlineStr"${s}><is><t xml:space="preserve">${xml(texto)}</t></is></c>`;
  }

  // Una hoja: { nombre, hoja, titulo, headers, rows }. Varias: { nombre, hojas: [{ hoja, titulo, headers, rows }] }.
  function excel({ nombre, hoja = "Datos", titulo, headers, rows, hojas }) {
    const lista = (hojas && hojas.length ? hojas : [{ hoja, titulo, headers, rows }])
      .filter((h) => h.headers && h.headers.length);
    const nombres = new Set();
    const nombreHoja = (n) => {
      let base = String(n || "Datos").replace(/[\\/?*[\]:]/g, " ").slice(0, 28) || "Datos";
      let candidato = base;
      for (let k = 2; nombres.has(candidato.toLowerCase()); k += 1) candidato = `${base} ${k}`;
      nombres.add(candidato.toLowerCase());
      return candidato;
    };
    const hojasXml = lista.map((h) => {
      const filaInicio = h.titulo ? 3 : 1;
      const datos = h.rows || [];
      const anchos = h.headers.map((c, i) => Math.min(60, Math.max(10,
        String(c).length + 2, ...datos.slice(0, 500).map((r) => String(r[i] ?? "").length + 2))));
      const filas = [];
      if (h.titulo) filas.push(`<row r="1"><c r="A1" t="inlineStr" s="3"><is><t>${xml(h.titulo)}</t></is></c></row>`);
      filas.push(`<row r="${filaInicio}">${h.headers.map((c, i) => celda(c, `${columna(i)}${filaInicio}`, 1)).join("")}</row>`);
      datos.forEach((r, k) => {
        const n = filaInicio + 1 + k;
        filas.push(`<row r="${n}">${r.map((v, i) => celda(v, `${columna(i)}${n}`, typeof v === "number" && !Number.isInteger(v) ? 2 : 0)).join("")}</row>`);
      });
      const ultimaFila = filaInicio + Math.max(datos.length, 1);
      const ultima = `${columna(h.headers.length - 1)}${ultimaFila}`;
      return {
        nombre: xml(nombreHoja(h.hoja)),
        filtro: `$A$${filaInicio}:$${columna(h.headers.length - 1)}$${ultimaFila}`,
        xml: `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetViews><sheetView workbookViewId="0"><pane ySplit="${filaInicio}" topLeftCell="A${filaInicio + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>
<cols>${anchos.map((w, i) => `<col min="${i + 1}" max="${i + 1}" width="${w}" customWidth="1"/>`).join("")}</cols>
<sheetData>${filas.join("")}</sheetData>
<autoFilter ref="A${filaInicio}:${ultima}"/>
</worksheet>`,
      };
    });
    const styles = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts>
<fonts count="3"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font><font><b/><sz val="14"/><color rgb="FF1F5C53"/><name val="Calibri"/></font></fonts>
<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF1F7A6C"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="4"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/><xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>`;
    const blob = zip([
      { nombre: "[Content_Types].xml", contenido: `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>${hojasXml.map((_, i) => `<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>`).join("")}<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>` },
      { nombre: "_rels/.rels", contenido: `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>` },
      { nombre: "xl/workbook.xml", contenido: `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>${hojasXml.map((h, i) => `<sheet name="${h.nombre}" sheetId="${i + 1}" r:id="rId${i + 1}"/>`).join("")}</sheets><definedNames>${hojasXml.map((h, i) => `<definedName name="_xlnm._FilterDatabase" localSheetId="${i}" hidden="1">'${h.nombre}'!${h.filtro}</definedName>`).join("")}</definedNames></workbook>` },
      { nombre: "xl/_rels/workbook.xml.rels", contenido: `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">${hojasXml.map((_, i) => `<Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${i + 1}.xml"/>`).join("")}<Relationship Id="rId${hojasXml.length + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>` },
      ...hojasXml.map((h, i) => ({ nombre: `xl/worksheets/sheet${i + 1}.xml`, contenido: h.xml })),
      { nombre: "xl/styles.xml", contenido: styles },
    ]);
    descargar(blob, `${nombre}-${hoyIso()}.xlsx`);
  }

  // ---------- PDF (dialogo de impresion) ----------
  function pdf({ titulo, subtitulo = "", headers, rows, nota = "" }) {
    const esc = (v) => String(v ?? "").replace(/<[^>]*>/g, "").replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
    const generado = new Date().toLocaleString("es-EC", { dateStyle: "long", timeStyle: "short" });
    const html = `<!DOCTYPE html><html lang="es"><head><meta charset="utf-8"><title>${esc(titulo)}</title>
<style>
  @page { size: A4 landscape; margin: 14mm 12mm; }
  * { box-sizing: border-box; }
  body { font-family: "Segoe UI", Arial, sans-serif; color: #1f2937; margin: 0; font-size: 10px; }
  header { display: flex; align-items: center; gap: 12px; border-bottom: 3px solid #1f7a6c; padding-bottom: 10px; margin-bottom: 12px; }
  .marca { width: 34px; height: 34px; border-radius: 8px; background: #1f7a6c; color: #fff; font-weight: 800; display: flex; align-items: center; justify-content: center; font-size: 13px; }
  h1 { font-size: 17px; margin: 0; color: #134e4a; }
  .meta { font-size: 10px; color: #6b7280; margin-top: 2px; }
  table { width: 100%; border-collapse: collapse; }
  thead { display: table-header-group; }
  th { background: #1f7a6c; color: #fff; text-align: left; padding: 6px 7px; font-size: 9.5px; -webkit-print-color-adjust: exact; print-color-adjust: exact; }
  td { padding: 5px 7px; border-bottom: 1px solid #e5e7eb; vertical-align: top; }
  tr:nth-child(even) td { background: #f3f7f6; -webkit-print-color-adjust: exact; print-color-adjust: exact; }
  td.num { text-align: right; white-space: nowrap; }
  tr { page-break-inside: avoid; }
  footer { margin-top: 10px; font-size: 9px; color: #6b7280; }
</style></head><body>
<header><div class="marca">TS</div><div><h1>${esc(titulo)}</h1><div class="meta">TrailerSys · Generado el ${esc(generado)}${subtitulo ? ` · ${esc(subtitulo)}` : ""} · ${rows.length.toLocaleString("es-EC")} registros</div></div></header>
<table><thead><tr>${headers.map((h) => `<th>${esc(h)}</th>`).join("")}</tr></thead>
<tbody>${rows.map((r) => `<tr>${r.map((v) => typeof v === "number"
      ? `<td class="num">${esc(v.toLocaleString("es-EC", { maximumFractionDigits: 2 }))}</td>`
      : `<td>${esc(v)}</td>`).join("")}</tr>`).join("")}</tbody></table>
${nota ? `<footer>${esc(nota)}</footer>` : ""}
</body></html>`;
    const marco = document.createElement("iframe");
    marco.setAttribute("aria-hidden", "true");
    marco.style.cssText = "position:fixed;right:0;bottom:0;width:0;height:0;border:0;visibility:hidden";
    document.body.appendChild(marco);
    const doc = marco.contentWindow.document;
    doc.open();
    doc.write(html);
    doc.close();
    setTimeout(() => {
      marco.contentWindow.focus();
      marco.contentWindow.print();
      setTimeout(() => marco.remove(), 60000);
    }, 250);
  }

  // ---------- Utilidades ----------
  function hoyIso() {
    const d = new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  }

  function descargar(blob, nombreArchivo) {
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = nombreArchivo;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  /** Trae varias paginas de /paginas/{recurso} (100 por pagina) hasta "maximo". */
  async function paginas(recurso, filtros, maximo = 2000) {
    const filas = [];
    let total = 0;
    for (let page = 0; filas.length < maximo; page++) {
      const data = await trailersysPagedRequest(recurso, page, 100, filtros);
      total = data.totalElements;
      filas.push(...data.content);
      if (data.last || !data.content.length || filas.length >= total) break;
    }
    return { filas: filas.slice(0, maximo), total };
  }

  return { excel, pdf, paginas, hoyIso };
})();
