package com.cantte.cetus.worker.delivery;

import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import java.util.Map;
import org.openpdf.text.pdf.BaseFont;

/**
 * Native image only: OpenPDF reaches the optional Apache FOP glyph shaping, which is not on the classpath, and Quarkus
 * links every class at build time. Without FOP, OpenPDF never takes that path on the JVM either: these keep that answer.
 */
@TargetClass(className = "org.openpdf.text.pdf.FopGlyphProcessor")
final class FopGlyphSubstitutions {

    private FopGlyphSubstitutions() {}

    @Substitute
    static boolean isFopSupported() {
        return false;
    }

    @Substitute
    static byte[] convertToBytesWithGlyphs(
            BaseFont font, String text, String fileName, Map<Integer, int[]> longTag, String language) {
        throw new UnsupportedOperationException("Glyph shaping needs org.apache.xmlgraphics:fop");
    }
}
