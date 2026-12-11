package com.cantte.cetus.domain.text;

import java.io.IOException;
import java.io.Writer;
import java.util.List;

/**
 * CSV that Excel in Spanish opens without its import wizard: UTF-8 with a BOM, cells separated by semicolons, CRLF
 * line ends. A cell that a spreadsheet would read as a formula is written as text (OWASP CSV injection), since
 * references, names and DIAN messages come from outside.
 */
public final class SpreadsheetCsv {

    private SpreadsheetCsv() {}

    /** Starts the file; call it once, before the first line, on a UTF-8 writer. */
    public static void bom(Writer writer) throws IOException {
        writer.write('\uFEFF');
    }

    public static void line(Writer writer, List<String> cells) throws IOException {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                writer.write(';');
            }
            writer.write(cell(cells.get(i)));
        }
        writer.write("\r\n");
    }

    public static String cell(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.contains(";") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
