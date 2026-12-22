package com.trailersys.backend.facturacion;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.trailersys.backend.anticipo.EstadoAnticipo;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.AnticipoResponse;
import com.trailersys.backend.anticipo.dto.AnticipoDtos.ProformaResponse;
import com.trailersys.backend.cliente.Cliente;
import com.trailersys.backend.cliente.ClienteRepository;
import com.trailersys.backend.facturacion.dto.FacturaResponse;

/**
 * PDF de la factura y de la proforma (logo TS, datos de la empresa y del
 * cliente, detalle, IVA, anticipos/pagos y saldo), para descargarlo o
 * compartirlo desde el celular. Lo generan la oficina y el cliente duenio.
 */
@Service
public class DocumentoPdfService {

    private static final Color VERDE = new Color(0x1f, 0x7a, 0x6c);
    private static final Color VERDE_CLARO = new Color(0xed, 0xf4, 0xf2);
    private static final Color GRIS = new Color(0x6b, 0x72, 0x80);
    private static final Color LINEA = new Color(0xe5, 0xe7, 0xeb);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final ClienteRepository clienteRepository;
    private final String empresaNombre;
    private final String empresaDescripcion;
    private final String empresaRuc;
    private final String empresaDireccion;
    private final String empresaTelefono;
    private final String empresaCorreo;

    public DocumentoPdfService(ClienteRepository clienteRepository,
                               @Value("${trailersys.empresa.nombre:TrailerSys}") String empresaNombre,
                               @Value("${trailersys.empresa.descripcion:}") String empresaDescripcion,
                               @Value("${trailersys.empresa.ruc:}") String empresaRuc,
                               @Value("${trailersys.empresa.direccion:}") String empresaDireccion,
                               @Value("${trailersys.empresa.telefono:}") String empresaTelefono,
                               @Value("${trailersys.empresa.correo:}") String empresaCorreo) {
        this.clienteRepository = clienteRepository;
        this.empresaNombre = empresaNombre;
        this.empresaDescripcion = empresaDescripcion;
        this.empresaRuc = empresaRuc;
        this.empresaDireccion = empresaDireccion;
        this.empresaTelefono = empresaTelefono;
        this.empresaCorreo = empresaCorreo;
    }

    /** Respuesta HTTP del PDF, con nombre de archivo para descargar o compartir. */
    public static ResponseEntity<byte[]> respuesta(byte[] pdf, String nombreArchivo) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(nombreArchivo).build().toString())
                .body(pdf);
    }

    // ------------------------------------------------------------------ factura

    public byte[] factura(FacturaResponse f) {
        return generar(doc -> {
            encabezado(doc, "FACTURA", f.numero(), "Estado: " + f.estado().getEtiqueta());
            List<String> fechas = new ArrayList<>();
            fechas.add("Emisión: " + fecha(f.fechaEmision()));
            fechas.add("Vencimiento: " + fecha(f.fechaVencimiento()));
            if (f.diasVencida() > 0) fechas.add("Vencida hace " + f.diasVencida() + " día(s)");
            datosCliente(doc, f.clienteNombre(), f.clienteIdentificacion(), f.clienteDireccion(), f.clienteCorreo(), null,
                    "Fechas", fechas);

            PdfPTable detalle = tabla(new float[] { 5f, 1.6f }, "Descripción", "Valor");
            for (FacturaResponse.Detalle d : f.detalles()) {
                fila(detalle, d.descripcion(), dinero(d.monto()));
            }
            doc.add(detalle);
            totales(doc, f.subtotal(), f.ivaPorcentaje(), f.iva(), f.total());

            if (!f.pagos().isEmpty()) {
                doc.add(titulo("Pagos y anticipos aplicados"));
                PdfPTable pagos = tabla(new float[] { 1.3f, 1.3f, 3.6f, 1.4f }, "Fecha", "Forma", "Detalle", "Monto");
                for (FacturaResponse.PagoItem p : f.pagos()) {
                    fila(pagos, fecha(p.fecha()), p.metodo().getEtiqueta(), texto(p.referencia()), dinero(p.monto()));
                }
                doc.add(pagos);
            }
            resumenFinal(doc, new String[][] {
                    { "Total", dinero(f.total()) },
                    { "Pagado", dinero(f.pagado()) },
                    { "Saldo pendiente", dinero(f.saldo()) } });
            if (f.motivoAnulacion() != null) {
                doc.add(nota("Factura anulada: " + f.motivoAnulacion()));
            }
            if (f.observaciones() != null && !f.observaciones().isBlank()) {
                doc.add(nota("Observaciones: " + f.observaciones()));
            }
            doc.add(nota("Documento de control de cobros generado por TrailerSys. "
                    + "No reemplaza al comprobante electrónico autorizado por el SRI."));
        });
    }

    // ------------------------------------------------------------------ proforma

    public byte[] proforma(ProformaResponse p) {
        Cliente cliente = p.clienteId() == null ? null : clienteRepository.findById(p.clienteId()).orElse(null);
        return generar(doc -> {
            encabezado(doc, "PROFORMA", p.numero(), "Estado: " + p.estado().getEtiqueta());
            List<String> viaje = new ArrayList<>();
            viaje.add("Viaje #" + p.viajeId() + ": " + texto(p.origen()) + " – " + texto(p.destino()));
            if (p.fechaSalida() != null) viaje.add("Salida: " + fechaHora(p.fechaSalida()));
            if (p.estadoViaje() != null) viaje.add("Estado del viaje: " + p.estadoViaje().getEtiqueta());
            viaje.add("Emitida: " + fechaHora(p.fechaCreacion()));
            datosCliente(doc, p.clienteNombre(),
                    cliente == null ? null : cliente.getIdentificacion(),
                    cliente == null ? null : cliente.getDireccion(),
                    cliente == null ? null : cliente.getCorreo(),
                    cliente == null ? null : cliente.getTelefono(),
                    "Viaje", viaje);

            PdfPTable detalle = tabla(new float[] { 5f, 1.6f }, "Descripción", "Valor");
            fila(detalle, "Servicio de transporte de carga " + texto(p.origen()) + " – " + texto(p.destino()),
                    dinero(p.subtotal()));
            doc.add(detalle);
            totales(doc, p.subtotal(), p.ivaPorcentaje(), p.iva(), p.total());

            List<AnticipoResponse> anticipos = p.anticipos().stream()
                    .filter(a -> a.estado() != EstadoAnticipo.RECHAZADO).toList();
            doc.add(titulo("Anticipos"));
            if (anticipos.isEmpty()) {
                doc.add(nota("Todavía no hay anticipos registrados."));
            } else {
                PdfPTable tabla = tabla(new float[] { 1.2f, 1.2f, 1.3f, 2.4f, 1.4f, 1.3f },
                        "N.º", "Fecha", "Forma", "Banco / comprobante", "Estado", "Monto");
                for (AnticipoResponse a : anticipos) {
                    String banco = String.join(" · ", List.of(texto(a.banco()), texto(a.referencia())).stream()
                            .filter(s -> !s.equals("—")).toList());
                    fila(tabla, texto(a.numero()), fecha(a.fecha()), a.metodo().getEtiqueta(),
                            banco.isEmpty() ? "—" : banco, a.estado().getEtiqueta(), dinero(a.monto()));
                }
                doc.add(tabla);
            }
            resumenFinal(doc, new String[][] {
                    { "Total de la proforma", dinero(p.total()) },
                    { "Anticipo mínimo (" + p.porcentajeMinimo() + "%)", dinero(p.minimoRequerido()) },
                    { "Pagado y confirmado", dinero(p.pagadoConfirmado()) },
                    { "Saldo pendiente", dinero(p.saldoPendiente()) } });
            if (p.enVerificacion() != null && p.enVerificacion().signum() > 0) {
                doc.add(nota("En verificación: " + dinero(p.enVerificacion())
                        + " (cuenta cuando la oficina confirma el pago o se cobra el cheque)."));
            }
            doc.add(nota(p.habilitadoParaSalir()
                    ? "El viaje está habilitado para salir."
                    : texto(p.mensajeHabilitacion())));
            if (p.facturaNumero() != null) {
                doc.add(nota("Facturada en la factura " + p.facturaNumero() + "."));
            }
            if (p.motivoAnulacion() != null) {
                doc.add(nota("Proforma anulada: " + p.motivoAnulacion()));
            }
            doc.add(nota("Proforma: no es una factura. Al finalizar el viaje se emite la factura final "
                    + "y se descuentan los anticipos confirmados."));
        });
    }

    // ------------------------------------------------------------------ piezas

    // ------------------------------------------------------------------ reporte de cobros

    public byte[] reporteCobros(com.trailersys.backend.facturacion.reporte.ReporteCobros r) {
        return generar(doc -> {
            String periodo = r.desde() == null && r.hasta() == null ? "Todo el historial"
                    : "Del " + (r.desde() == null ? "inicio" : fecha(r.desde())) + " al "
                            + (r.hasta() == null ? "hoy" : fecha(r.hasta()));
            encabezado(doc, "REPORTE", "Cobros", periodo);
            var s = r.resumen();
            doc.add(nota((r.clienteNombre() == null ? "Todos los clientes" : "Cliente: " + r.clienteNombre())
                    + " · Generado el " + fechaHora(LocalDateTime.now())));

            doc.add(titulo("Cobrado en el período"));
            PdfPTable res = tabla(new float[] { 3f, 1f, 1.4f }, "Concepto", "Cantidad", "Monto");
            fila(res, "Anticipos confirmados (cobrado por adelantado)", String.valueOf(s.cantidadAnticipos()), dinero(s.anticiposConfirmados()));
            fila(res, "Pagos registrados en facturas", String.valueOf(s.cantidadPagos()), dinero(s.pagosFacturas()));
            doc.add(res);
            resumen(doc, new String[][] { { "Total cobrado", dinero(s.totalCobrado()) } }, 2);

            if (!r.porMes().isEmpty()) {
                doc.add(titulo("Por mes"));
                PdfPTable t = tabla(new float[] { 1.4f, 1.4f, 1.4f, 1.4f }, "Mes", "Anticipos", "Pagos en facturas", "Total");
                for (var m : r.porMes()) fila(t, m.mes(), dinero(m.anticipos()), dinero(m.pagosFacturas()), dinero(m.anticipos().add(m.pagosFacturas())));
                doc.add(t);
            }
            if (!r.porForma().isEmpty()) {
                doc.add(titulo("Por forma de pago"));
                PdfPTable t = tabla(new float[] { 3f, 1f, 1.4f }, "Forma", "Cantidad", "Monto");
                for (var g : r.porForma()) fila(t, g.nombre(), String.valueOf(g.cantidad()), dinero(g.monto()));
                doc.add(t);
                doc.add(titulo("Por banco"));
                PdfPTable b = tabla(new float[] { 3f, 1f, 1.4f }, "Banco", "Cantidad", "Monto");
                for (var g : r.porBanco()) fila(b, g.nombre(), String.valueOf(g.cantidad()), dinero(g.monto()));
                doc.add(b);
            }

            doc.add(titulo("Cheques por cobrar (" + dinero(s.chequesPorCobrar()) + ")"));
            anticiposPdf(doc, r.chequesPorCobrar(), "No hay cheques pendientes de cobro.");
            doc.add(titulo("Pagos por verificar (" + dinero(s.porVerificar()) + ")"));
            anticiposPdf(doc, r.porVerificar(), "No hay pagos esperando verificación.");

            doc.add(titulo("Saldo a favor por cliente (" + dinero(s.saldoAFavor()) + ")"));
            if (r.saldoAFavor().isEmpty()) {
                doc.add(nota("Ningún cliente tiene saldo a favor."));
            } else {
                PdfPTable t = tabla(new float[] { 3.4f, 1f, 1.4f }, "Cliente", "Anticipos", "Saldo a favor");
                for (var c : r.saldoAFavor()) fila(t, c.cliente(), String.valueOf(c.anticipos()), dinero(c.monto()));
                doc.add(t);
            }

            doc.add(titulo("Cartera pendiente (" + dinero(s.carteraPendiente()) + ", vencido " + dinero(s.carteraVencida()) + ")"));
            if (r.cartera().isEmpty()) {
                doc.add(nota("No hay facturas con saldo pendiente."));
            } else {
                PdfPTable t = tabla(new float[] { 3f, 0.9f, 1.3f, 1.3f, 1.3f }, "Cliente", "Facturas", "Vence desde", "Vencido", "Saldo");
                for (var c : r.cartera()) fila(t, c.cliente(), String.valueOf(c.facturas()), fecha(c.vencimientoMasAntiguo()), dinero(c.vencido()), dinero(c.saldo()));
                doc.add(t);
            }
            doc.add(nota("Lo cobrado depende del período elegido. Cheques, pagos por verificar, saldo a favor y cartera muestran la situación de hoy."));
        });
    }

    private void anticiposPdf(Document doc, List<com.trailersys.backend.facturacion.reporte.ReporteCobros.AnticipoFila> filas,
                              String vacio) throws Exception {
        if (filas.isEmpty()) {
            doc.add(nota(vacio));
            return;
        }
        PdfPTable t = tabla(new float[] { 1.1f, 1.1f, 2.4f, 1f, 2f, 1.1f }, "N.º", "Proforma", "Cliente", "Fecha", "Banco / comprobante", "Monto");
        for (var a : filas) {
            String banco = String.join(" · ", java.util.stream.Stream.of(a.banco(), a.referencia())
                    .filter(v -> v != null && !v.isBlank()).toList());
            fila(t, a.numero(), a.proforma(), a.cliente(), fecha(a.fecha()), banco.isBlank() ? a.metodo() : a.metodo() + " · " + banco, dinero(a.monto()));
        }
        doc.add(t);
    }

    private interface Contenido {
        void escribir(Document doc) throws Exception;
    }

    private byte[] generar(Contenido contenido) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 40, 40, 36, 40);
        try {
            PdfWriter.getInstance(doc, out);
            doc.addCreator("TrailerSys");
            doc.open();
            contenido.escribir(doc);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo generar el PDF.", e);
        } finally {
            if (doc.isOpen()) doc.close();
        }
        return out.toByteArray();
    }

    private void encabezado(Document doc, String tipo, String numero, String estado) throws Exception {
        PdfPTable t = new PdfPTable(new float[] { 0.75f, 4.2f, 3f });
        t.setWidthPercentage(100);

        PdfPCell logo = new PdfPCell(new Phrase("TS", fuente(16, Font.BOLD, Color.WHITE)));
        logo.setBackgroundColor(VERDE);
        logo.setHorizontalAlignment(Element.ALIGN_CENTER);
        logo.setVerticalAlignment(Element.ALIGN_MIDDLE);
        logo.setFixedHeight(38);
        logo.setBorder(Rectangle.NO_BORDER);
        t.addCell(logo);

        Paragraph empresa = new Paragraph();
        empresa.setLeading(0, 1.3f);
        empresa.add(new Chunk(empresaNombre + "\n", fuente(15, Font.BOLD, VERDE)));
        List<String> lineas = new ArrayList<>();
        if (!empresaDescripcion.isBlank()) lineas.add(empresaDescripcion);
        if (!empresaRuc.isBlank()) lineas.add("RUC " + empresaRuc);
        if (!empresaDireccion.isBlank()) lineas.add(empresaDireccion);
        List<String> contacto = new ArrayList<>();
        if (!empresaTelefono.isBlank()) contacto.add("Tel. " + empresaTelefono);
        if (!empresaCorreo.isBlank()) contacto.add(empresaCorreo);
        if (!contacto.isEmpty()) lineas.add(String.join(" · ", contacto));
        empresa.add(new Chunk(String.join("\n", lineas), fuente(8.5f, Font.NORMAL, GRIS)));
        PdfPCell celdaEmpresa = new PdfPCell(empresa);
        celdaEmpresa.setBorder(Rectangle.NO_BORDER);
        celdaEmpresa.setLeading(0, 1.3f);
        celdaEmpresa.setPaddingLeft(8);
        t.addCell(celdaEmpresa);

        Paragraph doc2 = new Paragraph();
        doc2.setLeading(0, 1.3f);
        doc2.setAlignment(Element.ALIGN_RIGHT);
        doc2.add(new Chunk(tipo + "\n", fuente(9, Font.BOLD, GRIS)));
        doc2.add(new Chunk(texto(numero) + "\n", fuente(16, Font.BOLD, Color.BLACK)));
        doc2.add(new Chunk(estado, fuente(9, Font.BOLD, VERDE)));
        PdfPCell celdaDoc = new PdfPCell(doc2);
        celdaDoc.setBorder(Rectangle.NO_BORDER);
        celdaDoc.setLeading(0, 1.25f);
        celdaDoc.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(celdaDoc);
        doc.add(t);

        PdfPTable linea = new PdfPTable(1);
        linea.setWidthPercentage(100);
        linea.setSpacingBefore(8);
        linea.setSpacingAfter(12);
        PdfPCell l = new PdfPCell();
        l.setFixedHeight(3);
        l.setBackgroundColor(VERDE);
        l.setBorder(Rectangle.NO_BORDER);
        linea.addCell(l);
        doc.add(linea);
    }

    private void datosCliente(Document doc, String nombre, String identificacion, String direccion, String correo,
                              String telefono, String tituloDerecha, List<String> derecha) throws Exception {
        PdfPTable t = new PdfPTable(2);
        t.setWidthPercentage(100);
        t.setSpacingAfter(12);
        Paragraph cli = new Paragraph();
        cli.setLeading(0, 1.35f);
        cli.add(new Chunk("Cliente\n", fuente(8.5f, Font.NORMAL, GRIS)));
        cli.add(new Chunk(texto(nombre) + "\n", fuente(11, Font.BOLD, Color.BLACK)));
        List<String> lineas = new ArrayList<>();
        lineas.add("RUC/CI: " + texto(identificacion));
        if (direccion != null && !direccion.isBlank()) lineas.add(direccion);
        if (telefono != null && !telefono.isBlank()) lineas.add("Tel. " + telefono);
        if (correo != null && !correo.isBlank()) lineas.add(correo);
        cli.add(new Chunk(String.join("\n", lineas), fuente(9, Font.NORMAL, Color.DARK_GRAY)));
        t.addCell(caja(cli));

        Paragraph der = new Paragraph();
        der.setLeading(0, 1.35f);
        der.add(new Chunk(tituloDerecha + "\n", fuente(8.5f, Font.NORMAL, GRIS)));
        der.add(new Chunk(String.join("\n", derecha), fuente(9, Font.NORMAL, Color.DARK_GRAY)));
        t.addCell(caja(der));
        doc.add(t);
    }

    private PdfPCell caja(Paragraph contenido) {
        PdfPCell c = new PdfPCell(contenido);
        c.setBackgroundColor(VERDE_CLARO);
        c.setBorderColor(Color.WHITE);
        c.setBorderWidth(3);
        c.setPadding(9);
        c.setLeading(0, 1.35f);
        return c;
    }

    private PdfPTable tabla(float[] anchos, String... columnas) {
        PdfPTable t = new PdfPTable(anchos);
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        t.setSpacingAfter(4);
        for (int i = 0; i < columnas.length; i++) {
            PdfPCell c = new PdfPCell(new Phrase(columnas[i], fuente(8.5f, Font.BOLD, Color.WHITE)));
            c.setBackgroundColor(VERDE);
            c.setPadding(6);
            c.setBorder(Rectangle.NO_BORDER);
            if (i == columnas.length - 1) c.setHorizontalAlignment(Element.ALIGN_RIGHT);
            t.addCell(c);
        }
        return t;
    }

    private void fila(PdfPTable t, String... valores) {
        for (int i = 0; i < valores.length; i++) {
            // La fuente base (CP1252) no tiene la flecha que usan las descripciones.
            String valor = valores[i] == null ? "—" : valores[i].replace("→", "–");
            PdfPCell c = new PdfPCell(new Phrase(valor, fuente(9, Font.NORMAL, Color.BLACK)));
            c.setPadding(6);
            c.setBorder(Rectangle.BOTTOM);
            c.setBorderColor(LINEA);
            if (i == valores.length - 1) c.setHorizontalAlignment(Element.ALIGN_RIGHT);
            t.addCell(c);
        }
    }

    private void totales(Document doc, BigDecimal subtotal, BigDecimal ivaPorcentaje, BigDecimal iva,
                         BigDecimal total) throws Exception {
        String pct = ivaPorcentaje == null ? "" : ivaPorcentaje.stripTrailingZeros().toPlainString() + "%";
        resumen(doc, new String[][] {
                { "Subtotal", dinero(subtotal) },
                { "IVA " + pct, dinero(iva) },
                { "Total", dinero(total) } }, 2);
    }

    private void resumenFinal(Document doc, String[][] filas) throws Exception {
        resumen(doc, filas, 14);
    }

    /** Bloque de montos alineado a la derecha; la ultima fila va resaltada. */
    private void resumen(Document doc, String[][] filas, float espacioAntes) throws Exception {
        PdfPTable t = new PdfPTable(new float[] { 2.6f, 1.4f });
        t.setWidthPercentage(52);
        t.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.setSpacingBefore(espacioAntes);
        t.setSpacingAfter(6);
        for (int i = 0; i < filas.length; i++) {
            boolean ultima = i == filas.length - 1;
            Font f = ultima ? fuente(11, Font.BOLD, Color.BLACK) : fuente(9, Font.NORMAL, Color.DARK_GRAY);
            PdfPCell etiqueta = new PdfPCell(new Phrase(filas[i][0], f));
            PdfPCell valor = new PdfPCell(new Phrase(filas[i][1], f));
            for (PdfPCell c : List.of(etiqueta, valor)) {
                c.setBorder(ultima ? Rectangle.TOP : Rectangle.NO_BORDER);
                c.setBorderWidthTop(ultima ? 1.5f : 0);
                c.setPadding(4);
                c.setHorizontalAlignment(Element.ALIGN_RIGHT);
                if (ultima) c.setBackgroundColor(VERDE_CLARO);
                t.addCell(c);
            }
        }
        doc.add(t);
    }

    private Paragraph titulo(String texto) {
        Paragraph p = new Paragraph(texto, fuente(11, Font.BOLD, VERDE));
        p.setSpacingBefore(10);
        p.setSpacingAfter(6);
        return p;
    }

    private Paragraph nota(String texto) {
        Paragraph p = new Paragraph(texto, fuente(8.5f, Font.NORMAL, GRIS));
        p.setSpacingBefore(6);
        return p;
    }

    private static Font fuente(float tamanio, int estilo, Color color) {
        // CP1252: tildes, enie y el simbolo del dolar sin incrustar fuentes.
        return FontFactory.getFont(FontFactory.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED, tamanio, estilo, color);
    }

    static String dinero(BigDecimal valor) {
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("es-EC"));
        nf.setMinimumFractionDigits(2);
        nf.setMaximumFractionDigits(2);
        return "$" + nf.format(valor == null ? BigDecimal.ZERO : valor);
    }

    private static String fecha(LocalDate fecha) {
        return fecha == null ? "—" : fecha.format(FECHA);
    }

    private static String fechaHora(LocalDateTime fecha) {
        return fecha == null ? "—" : fecha.format(FECHA_HORA);
    }

    private static String texto(String valor) {
        return valor == null || valor.isBlank() ? "—" : valor;
    }
}
