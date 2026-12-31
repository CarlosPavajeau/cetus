package com.cantte.cetus.worker.delivery;

import com.cantte.cetus.domain.calc.CalculatedLine;
import com.cantte.cetus.domain.calc.MonetaryTotals;
import com.cantte.cetus.domain.calc.TaxAmount;
import com.cantte.cetus.domain.calc.TaxTotal;
import com.cantte.cetus.domain.dian.DianTime;
import com.cantte.cetus.domain.dian.QrCode;
import com.cantte.cetus.domain.model.Address;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.IdentificationType;
import com.cantte.cetus.domain.model.NumberingAuthorization;
import com.cantte.cetus.domain.model.Party;
import com.cantte.cetus.domain.model.PaymentInfo;
import com.cantte.cetus.domain.model.PosRegister;
import com.cantte.cetus.domain.model.PosSale;
import com.cantte.cetus.worker.support.DeliverySnapshot;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.openpdf.text.Chunk;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.Image;
import org.openpdf.text.ImgTemplate;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfGState;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfTemplate;
import org.openpdf.text.pdf.PdfWriter;

/**
 * Graphic representation of a validated invoice or credit note: a single plain template with the minimum
 * content the DIAN asks for (parties, number, dates, resolution, lines, taxes, totals, CUFE/CUDE, QR and
 * the software legend). Customization per issuer (logo, colors) comes later.
 *
 * <p>OpenPDF copies the QR's image through its class's constructor, by reflection: registered for the native image.
 */
@RegisterForReflection(targets = ImgTemplate.class)
public final class PdfRenderer {

    private static final Locale COLOMBIA = Locale.of("es", "CO");
    private static final Color MUTED = new Color(0x5f, 0x63, 0x68);
    private static final Color RULE = new Color(0xd0, 0xd4, 0xd9);
    private static final Color HEADER_FILL = new Color(0xf1, 0xf3, 0xf5);
    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 13);
    private static final Font BOLD = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f);
    private static final Font NORMAL = FontFactory.getFont(FontFactory.HELVETICA, 8.5f);
    private static final Font SMALL = FontFactory.getFont(FontFactory.HELVETICA, 7, Font.NORMAL, MUTED);
    private static final Font SMALL_BOLD = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 7, Font.NORMAL, MUTED);
    private static final Map<String, String> PAYMENT_MEANS = Map.of(
            "10",
            "Efectivo",
            "20",
            "Cheque",
            "42",
            "Consignación bancaria",
            "47",
            "Transferencia débito bancaria",
            "48",
            "Tarjeta crédito",
            "49",
            "Tarjeta débito",
            "ZZZ",
            "Otro");

    /**
     * @param softwareName name of the software that generated the document
     * @param providerName technology provider (the issuer itself with "software propio")
     * @param makerName    who made the software, printed on POS tickets
     */
    public record Legend(String softwareName, String providerName, String providerNit, String makerName) {

        /** With the maker named after the provider. */
        public Legend(String softwareName, String providerName, String providerNit) {
            this(softwareName, providerName, providerNit, providerName);
        }
    }

    /** @param uniqueCode the CUFE (invoice) or CUDE (notes and POS tickets) the DIAN validated */
    public byte[] render(DeliverySnapshot ctx, String uniqueCode, Legend legend) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document pdf = new Document(PageSize.LETTER, 36, 36, 36, 36);
        PdfWriter writer = PdfWriter.getInstance(pdf, out);
        watermark(ctx.environment()).ifPresent(text -> writer.setPageEvent(new Watermark(text)));
        pdf.addTitle(title(ctx.documentType()) + " " + ctx.fullNumber());
        pdf.addAuthor(ctx.supplier().legalName());
        pdf.addCreator(legend.softwareName());
        pdf.open();

        pdf.add(header(ctx));
        pdf.add(customer(ctx));
        if (ctx.reference() != null) {
            pdf.add(reference(ctx));
        }
        if (ctx.pos() != null) {
            pdf.add(pointOfSale(ctx.pos(), legend));
        }
        pdf.add(lines(ctx));
        pdf.add(totals(ctx));
        if (!ctx.notes().isEmpty()) {
            pdf.add(notes(ctx.notes()));
        }
        // Invoices and POS tickets are numbered under a resolution; notes are not.
        if (isSale(ctx.documentType()) && ctx.authorization() != null) {
            pdf.add(resolution(ctx.documentType(), ctx.authorization()));
        }
        pdf.add(validation(ctx, uniqueCode, legend, writer.getDirectContent()));
        pdf.close();
        return out.toByteArray();
    }

    /** Documents without fiscal value say so across every page, so nobody takes them for real ones. */
    static Optional<String> watermark(Environment environment) {
        return switch (environment) {
            case LIVE -> Optional.empty();
            case TEST -> Optional.of("Documento de pruebas, sin validez fiscal");
            case SANDBOX -> Optional.of("Documento simulado, sin validez fiscal");
        };
    }

    /** Light diagonal text over the page, drawn once the page's content is laid out. */
    private static final class Watermark extends PdfPageEventHelper {

        private static final Font FONT =
                FontFactory.getFont(FontFactory.HELVETICA_BOLD, 34, Font.NORMAL, new Color(0xc6, 0x28, 0x28));

        private final String text;

        Watermark(String text) {
            this.text = text;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte canvas = writer.getDirectContent();
            canvas.saveState();
            PdfGState translucent = new PdfGState();
            translucent.setFillOpacity(0.15f);
            canvas.setGState(translucent);
            Rectangle page = document.getPageSize();
            ColumnText.showTextAligned(
                    canvas,
                    Element.ALIGN_CENTER,
                    new Phrase(text, FONT),
                    page.getWidth() / 2,
                    page.getHeight() / 2,
                    45);
            canvas.restoreState();
        }
    }

    private static PdfPTable header(DeliverySnapshot ctx) {
        Party supplier = ctx.supplier();
        PdfPTable table = table(new float[] {3, 2});

        PdfPCell issuer = cell();
        issuer.addElement(new Paragraph(supplier.legalName(), TITLE));
        if (supplier.tradeName() != null && !supplier.tradeName().equals(supplier.legalName())) {
            issuer.addElement(line(supplier.tradeName(), NORMAL));
        }
        issuer.addElement(line(identification(supplier), NORMAL));
        address(supplier.address()).forEach(text -> issuer.addElement(line(text, NORMAL)));
        contact(supplier).forEach(text -> issuer.addElement(line(text, NORMAL)));
        if (!supplier.taxLevelCodes().isEmpty()) {
            issuer.addElement(
                    line("Responsabilidades fiscales: " + String.join(", ", supplier.taxLevelCodes()), SMALL));
        }
        table.addCell(issuer);

        PdfPCell document = boxed();
        document.addElement(line(title(ctx.documentType()).toUpperCase(COLOMBIA), BOLD));
        document.addElement(new Paragraph("No. " + ctx.fullNumber(), TITLE));
        document.addElement(
                labelled("Fecha de emisión", DianTime.date(ctx.issueDate()) + " " + DianTime.time(ctx.issueTime())));
        if (ctx.dueDate() != null) {
            document.addElement(labelled("Fecha de vencimiento", DianTime.date(ctx.dueDate())));
        }
        PaymentInfo payment = ctx.payment();
        if (payment != null) {
            document.addElement(labelled("Forma de pago", "2".equals(payment.methodId()) ? "Crédito" : "Contado"));
            document.addElement(
                    labelled("Medio de pago", PAYMENT_MEANS.getOrDefault(payment.meansCode(), payment.meansCode())));
        }
        document.addElement(labelled("Moneda", ctx.currency()));
        table.addCell(document);
        table.setSpacingAfter(10);
        return table;
    }

    private static PdfPTable customer(DeliverySnapshot ctx) {
        Party customer = ctx.customer();
        PdfPTable table = table(new float[] {1});
        PdfPCell cell = boxed();
        cell.addElement(line("ADQUIRIENTE", SMALL_BOLD));
        cell.addElement(line(customer.legalName(), BOLD));
        cell.addElement(line(identification(customer), NORMAL));
        address(customer.address()).forEach(text -> cell.addElement(line(text, NORMAL)));
        contact(customer).forEach(text -> cell.addElement(line(text, NORMAL)));
        table.addCell(cell);
        table.setSpacingAfter(10);
        return table;
    }

    private static PdfPTable reference(DeliverySnapshot ctx) {
        PdfPTable table = table(new float[] {1});
        PdfPCell cell = boxed();
        boolean ticket = ctx.documentType() == DocumentType.POS_ADJUSTMENT_NOTE;
        cell.addElement(line((ticket ? "TIQUETE" : "FACTURA") + " QUE SE CORRIGE", SMALL_BOLD));
        cell.addElement(labelled(
                "Número",
                ctx.reference().number() + "   Fecha: "
                        + DianTime.date(ctx.reference().issueDate())));
        cell.addElement(labelled(ticket ? "CUDE" : "CUFE", ctx.reference().cufe()));
        if (ctx.correctionConcept() != null) {
            cell.addElement(labelled(
                    "Concepto",
                    ctx.correctionConcept().dianCode() + " - "
                            + ctx.correctionConcept().dianName()));
        }
        if (ctx.correctionDescription() != null && !ctx.correctionDescription().isBlank()) {
            cell.addElement(labelled("Motivo", ctx.correctionDescription()));
        }
        table.addCell(cell);
        table.setSpacingAfter(10);
        return table;
    }

    /** What Res. 000227 de 2025 asks a POS ticket to say about the register and the maker of its software. */
    private static PdfPTable pointOfSale(PosSale pos, Legend legend) {
        PosRegister register = pos.register();
        PdfPTable table = table(new float[] {1, 1});
        PdfPCell sale = boxed();
        sale.addElement(line("PUNTO DE VENTA", SMALL_BOLD));
        sale.addElement(labelled("Placa de la caja", register.plate()));
        sale.addElement(labelled("Tipo de caja", register.type()));
        sale.addElement(labelled("Ubicación", register.location()));
        sale.addElement(labelled("Cajero", register.cashier()));
        sale.addElement(labelled("Código de venta", register.saleCode()));
        sale.addElement(labelled("Puntos del comprador", Long.toString(pos.buyerPoints())));
        table.addCell(sale);
        PdfPCell maker = boxed();
        maker.addElement(line("FABRICANTE DEL SOFTWARE", SMALL_BOLD));
        maker.addElement(labelled("Nombre", legend.makerName()));
        maker.addElement(labelled("Razón social", legend.providerName()));
        maker.addElement(labelled("NIT", legend.providerNit()));
        maker.addElement(labelled("Software", legend.softwareName()));
        table.addCell(maker);
        table.setSpacingAfter(10);
        return table;
    }

    private static PdfPTable lines(DeliverySnapshot ctx) {
        PdfPTable table = table(new float[] {0.4f, 1.1f, 3.6f, 0.8f, 0.6f, 1.3f, 0.7f, 1.4f});
        table.setHeaderRows(1);
        for (String heading :
                List.of("#", "Código", "Descripción", "Cant.", "Und.", "Valor unitario", "IVA %", "Total")) {
            PdfPCell cell = new PdfPCell(new Phrase(heading, BOLD));
            cell.setBackgroundColor(HEADER_FILL);
            cell.setBorderColor(RULE);
            cell.setPadding(4);
            table.addCell(cell);
        }
        for (CalculatedLine line : ctx.calculation().lines()) {
            table.addCell(bodyCell(String.valueOf(line.number()), Element.ALIGN_LEFT));
            table.addCell(bodyCell(line.itemCode() == null ? "" : line.itemCode(), Element.ALIGN_LEFT));
            table.addCell(bodyCell(line.description(), Element.ALIGN_LEFT));
            table.addCell(bodyCell(plain(line.quantity()), Element.ALIGN_RIGHT));
            table.addCell(bodyCell(line.unitCode() == null ? "" : line.unitCode(), Element.ALIGN_LEFT));
            table.addCell(bodyCell(money(line.unitPrice()), Element.ALIGN_RIGHT));
            table.addCell(bodyCell(lineTaxes(line), Element.ALIGN_RIGHT));
            table.addCell(bodyCell(money(line.lineExtensionAmount()), Element.ALIGN_RIGHT));
        }
        table.setSpacingAfter(8);
        return table;
    }

    private static PdfPTable totals(DeliverySnapshot ctx) {
        MonetaryTotals totals = ctx.calculation().totals();
        PdfPTable table = table(new float[] {4, 1.6f, 1.4f});
        addTotal(table, "Subtotal", totals.lineExtensionAmount(), false);
        for (TaxTotal tax : ctx.calculation().taxTotals()) {
            for (TaxAmount subtotal : tax.subtotals()) {
                addTotal(
                        table,
                        tax.type().dianName() + " " + plain(subtotal.percent()) + " % sobre "
                                + money(subtotal.taxableAmount()),
                        subtotal.amount(),
                        false);
            }
        }
        addTotal(table, "Total impuestos", totals.taxInclusiveAmount().subtract(totals.taxExclusiveAmount()), false);
        addTotal(table, isSale(ctx.documentType()) ? "Total a pagar" : "Total nota", totals.payableAmount(), true);
        table.setSpacingAfter(10);
        return table;
    }

    private static Paragraph notes(List<String> notes) {
        Paragraph paragraph = new Paragraph();
        paragraph.add(new Chunk("Observaciones: ", SMALL_BOLD));
        paragraph.add(new Chunk(String.join(" · ", notes), SMALL));
        paragraph.setSpacingAfter(8);
        return paragraph;
    }

    private static Paragraph resolution(DocumentType type, NumberingAuthorization authorization) {
        String numbering = type == DocumentType.INVOICE ? "de facturación " : "";
        String text = "Autorización de numeración " + numbering + "DIAN No. " + authorization.resolutionNumber()
                + " vigente del " + authorization.startDate() + " al " + authorization.endDate()
                + ", prefijo " + authorization.prefix() + " del " + authorization.from() + " al " + authorization.to()
                + ".";
        Paragraph paragraph = new Paragraph(text, SMALL);
        paragraph.setSpacingAfter(8);
        return paragraph;
    }

    private static PdfPTable validation(DeliverySnapshot ctx, String uniqueCode, Legend legend, PdfContentByte canvas) {
        String qrContent = ctx.documentType() == DocumentType.INVOICE
                ? QrCode.invoice(
                        ctx.fullNumber(),
                        ctx.issueDate(),
                        ctx.issueTime(),
                        ctx.supplier().identificationNumber(),
                        ctx.customer().identificationNumber(),
                        ctx.calculation(),
                        uniqueCode,
                        ctx.environment())
                : QrCode.note(
                        ctx.fullNumber(),
                        ctx.issueDate(),
                        ctx.issueTime(),
                        ctx.supplier().identificationNumber(),
                        ctx.customer().identificationNumber(),
                        ctx.calculation(),
                        uniqueCode,
                        ctx.environment());

        PdfPTable table = table(new float[] {1, 4});
        PdfPCell qr = new PdfPCell(qr(canvas, qrContent, 96), false);
        qr.setBorder(Rectangle.NO_BORDER);
        qr.setPadding(2);
        table.addCell(qr);

        PdfPCell details = cell();
        String codeName = ctx.documentType() == DocumentType.INVOICE ? "CUFE" : "CUDE";
        // Only the first letter goes down: "P.O.S." stays as it is.
        String name = title(ctx.documentType());
        details.addElement(line(codeName + ":", SMALL_BOLD));
        details.addElement(line(uniqueCode, SMALL));
        boolean sandbox = ctx.environment() == Environment.SANDBOX;
        OffsetDateTime validated = ctx.validatedAt();
        if (validated != null) {
            OffsetDateTime colombia = validated.atZoneSameInstant(DianTime.ZONE).toOffsetDateTime();
            String by = sandbox ? "Validación simulada por Cetus el " : "Validada por la DIAN el ";
            details.addElement(line(
                    by + DianTime.date(colombia.toLocalDate()) + " " + DianTime.time(colombia.toLocalTime()), SMALL));
        }
        details.addElement(line(
                sandbox
                        ? "Documento simulado: no fue enviado a la DIAN y no aparece en su catálogo."
                        : "Escanee el código QR para consultar el documento en el catálogo de la DIAN.",
                SMALL));
        details.addElement(line(
                "Representación gráfica de " + name.substring(0, 1).toLowerCase(COLOMBIA) + name.substring(1)
                        + (name.endsWith(".") ? "" : ".") + " Software: " + legend.softwareName()
                        + " · Proveedor tecnológico: " + legend.providerName()
                        + " NIT " + legend.providerNit(),
                SMALL));
        table.addCell(details);
        return table;
    }

    /** The QR as vector squares, so it stays sharp at any zoom and needs no image codec. */
    private static Image qr(PdfContentByte canvas, String content, float size) {
        try {
            BitMatrix matrix = new QRCodeWriter()
                    .encode(
                            content,
                            BarcodeFormat.QR_CODE,
                            0,
                            0,
                            Map.of(
                                    EncodeHintType.ERROR_CORRECTION,
                                    ErrorCorrectionLevel.M,
                                    EncodeHintType.MARGIN,
                                    0,
                                    EncodeHintType.CHARACTER_SET,
                                    "UTF-8"));
            float module = size / matrix.getWidth();
            PdfTemplate template = canvas.createTemplate(size, size);
            template.setColorFill(Color.BLACK);
            for (int y = 0; y < matrix.getHeight(); y++) {
                for (int x = 0; x < matrix.getWidth(); x++) {
                    if (matrix.get(x, y)) {
                        template.rectangle(x * module, size - (y + 1) * module, module, module);
                    }
                }
            }
            template.fill();
            return Image.getInstance(template);
        } catch (Exception e) {
            throw new IllegalStateException("Could not draw the QR code: " + e.getMessage(), e);
        }
    }

    /** Invoices and POS tickets record a sale, under a numbering resolution; notes correct one. */
    private static boolean isSale(DocumentType type) {
        return type == DocumentType.INVOICE || type == DocumentType.POS_TICKET;
    }

    private static String title(DocumentType type) {
        return switch (type) {
            case INVOICE -> "Factura electrónica de venta";
            case CREDIT_NOTE -> "Nota crédito electrónica";
            case DEBIT_NOTE -> "Nota débito electrónica";
            case POS_TICKET -> "Documento equivalente electrónico tiquete de máquina registradora con sistema P.O.S.";
            case POS_ADJUSTMENT_NOTE -> "Nota de ajuste al documento equivalente electrónico";
        };
    }

    private static String identification(Party party) {
        String number = party.identificationNumber();
        if (party.identificationType() == IdentificationType.NIT) {
            return "NIT " + number + (party.checkDigit() == null ? "" : "-" + party.checkDigit());
        }
        return idName(party.identificationType()) + " " + number;
    }

    private static String idName(IdentificationType type) {
        return switch (type) {
            case CITIZEN_ID -> "C.C.";
            case FOREIGNER_ID -> "C.E.";
            case PASSPORT -> "Pasaporte";
            case IDENTITY_CARD -> "T.I.";
            case CIVIL_REGISTRY -> "Registro civil";
            case FOREIGNER_CARD -> "Tarjeta de extranjería";
            case FOREIGN_DOCUMENT -> "Documento extranjero";
            case PEP -> "PEP";
            case FOREIGN_NIT -> "NIT de otro país";
            case NUIP -> "NUIP";
            case NIT -> "NIT";
        };
    }

    private static List<String> address(Address address) {
        if (address == null) {
            return List.of();
        }
        String city = address.cityName() + (address.departmentName() == null ? "" : ", " + address.departmentName());
        return List.of(address.line() == null ? "" : address.line(), city);
    }

    private static List<String> contact(Party party) {
        StringBuilder contact = new StringBuilder();
        if (party.email() != null) {
            contact.append(party.email());
        }
        if (party.phone() != null) {
            contact.append(contact.isEmpty() ? "" : " · ").append("Tel. ").append(party.phone());
        }
        return contact.isEmpty() ? List.of() : List.of(contact.toString());
    }

    private static String lineTaxes(CalculatedLine line) {
        return String.join(
                " ", line.taxes().stream().map(tax -> plain(tax.percent())).toList());
    }

    private static void addTotal(PdfPTable table, String label, BigDecimal amount, boolean strong) {
        PdfPCell spacer = new PdfPCell(new Phrase(""));
        spacer.setBorder(Rectangle.NO_BORDER);
        table.addCell(spacer);
        PdfPCell name = new PdfPCell(new Phrase(label, strong ? BOLD : NORMAL));
        PdfPCell value = new PdfPCell(new Phrase(money(amount), strong ? BOLD : NORMAL));
        for (PdfPCell cell : List.of(name, value)) {
            cell.setBorder(strong ? Rectangle.TOP : Rectangle.NO_BORDER);
            cell.setBorderColor(RULE);
            cell.setPadding(3);
        }
        value.setHorizontalAlignment(Element.ALIGN_RIGHT);
        table.addCell(name);
        table.addCell(value);
    }

    private static PdfPTable table(float[] widths) {
        PdfPTable table = new PdfPTable(widths);
        table.setWidthPercentage(100);
        return table;
    }

    private static PdfPCell cell() {
        PdfPCell cell = new PdfPCell();
        cell.setBorder(Rectangle.NO_BORDER);
        cell.setPadding(2);
        return cell;
    }

    private static PdfPCell boxed() {
        PdfPCell cell = new PdfPCell();
        cell.setBorderColor(RULE);
        cell.setPadding(6);
        return cell;
    }

    private static PdfPCell bodyCell(String text, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, NORMAL));
        cell.setHorizontalAlignment(alignment);
        cell.setBorderColor(RULE);
        cell.setPadding(4);
        return cell;
    }

    private static Paragraph line(String text, Font font) {
        Paragraph paragraph = new Paragraph(text, font);
        paragraph.setLeading(font.getSize() * 1.35f);
        return paragraph;
    }

    private static Paragraph labelled(String label, String value) {
        Paragraph paragraph = new Paragraph();
        paragraph.setLeading(NORMAL.getSize() * 1.35f);
        paragraph.add(new Chunk(label + ": ", BOLD));
        paragraph.add(new Chunk(value, NORMAL));
        return paragraph;
    }

    private static String money(BigDecimal amount) {
        DecimalFormat format = new DecimalFormat("$ #,##0.00", DecimalFormatSymbols.getInstance(COLOMBIA));
        return format.format(amount);
    }

    /** Quantities and percentages without trailing zeros: 2, 19, 0.5. */
    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
