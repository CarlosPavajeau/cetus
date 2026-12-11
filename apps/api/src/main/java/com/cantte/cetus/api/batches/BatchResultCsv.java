package com.cantte.cetus.api.batches;

import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.text.SpreadsheetCsv;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** The result of a batch as a {@link SpreadsheetCsv}. */
public final class BatchResultCsv {

    static final List<String> HEADER =
            List.of("Referencia", "Posición", "Número", "CUFE", "Estado", "Motivo", "Creada");

    private BatchResultCsv() {}

    /** One item of the batch and, if it got one, its document. */
    public record Row(
            String reference, int position, String number, String cufe, DocumentStatus status, String reason) {}

    public static void write(List<Row> rows, OutputStream out) throws IOException {
        Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        SpreadsheetCsv.bom(writer);
        SpreadsheetCsv.line(writer, HEADER);
        for (Row row : rows) {
            boolean created = row.status() != null;
            SpreadsheetCsv.line(
                    writer,
                    List.of(
                            row.reference(),
                            Integer.toString(row.position() + 1),
                            created ? row.number() : "",
                            row.cufe() == null ? "" : row.cufe(),
                            status(row.status()),
                            row.reason() == null ? "" : row.reason(),
                            created ? "Sí" : "No"));
        }
        writer.flush();
    }

    private static String status(DocumentStatus status) {
        return switch (status) {
            case null -> "No creada";
            case ACCEPTED -> "Aceptada";
            case REJECTED -> "Rechazada";
            case FAILED -> "Fallida";
            case RECEIVED, PROCESSING, SUBMITTED -> "En proceso";
        };
    }
}
