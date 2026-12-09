package com.cantte.cetus.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.domain.dian.DianFixHints;
import com.cantte.cetus.domain.dian.FixHint;
import com.cantte.cetus.domain.dian.FixHint.FixIn;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class DianFixHintsTest {

    @Test
    void coversTheRulesSeenInProduction() {
        assertThat(DianFixHints.of("RUT01")).isPresent();
        assertThat(DianFixHints.of("CAK55")).isPresent();
        assertThat(DianFixHints.of("DAJ39")).isPresent();
        assertThat(DianFixHints.of("90")).isPresent();
    }

    @Test
    void coversTheRulesSeenInHabilitacion() {
        assertThat(DianFixHints.rules())
                .contains(
                        "FAV05", "FBB05", "FAN03", "FAX14", "FAS14", "CDG01", "FAK09", "FAK29", "FAD15a", "FAW01",
                        "FAX05");
        assertThat(DianFixHints.of("FAV05").orElseThrow().field()).isEqualTo("lines[].unitCode");
        assertThat(DianFixHints.of("FAK09").orElseThrow().fixIn()).isEqualTo(FixIn.CUSTOMER);
    }

    @Test
    void namesTheRequestFieldAndWhereToFixIt() {
        FixHint hint = DianFixHints.of("CAK55").orElseThrow();

        assertThat(hint.cause()).isEqualTo("El cliente no tiene correo electrónico.");
        assertThat(hint.action()).startsWith("La DIAN acepta el documento");
        assertThat(hint.field()).isEqualTo("customer.email");
        assertThat(hint.fixIn()).isEqualTo(FixIn.CUSTOMER);
        assertThat(hint.docsUrl()).isEqualTo("https://cetus-docs.cantte.com/errores#cak55");
    }

    @Test
    void leavesOutWhatTheRuleDoesNotPointAt() {
        FixHint hint = DianFixHints.of("RUT01").orElseThrow();

        assertThat(hint.field()).isNull();
        assertThat(hint.fixIn()).isNull();
        assertThat(hint.docsUrl()).isEqualTo("https://cetus-docs.cantte.com/errores#rut01");
    }

    @Test
    void everyHintedRuleHasAnEntryInTheDocsCatalog() throws IOException {
        String catalog = Files.readString(Path.of("../../apps/docs/content/docs/errores.mdx"));
        Set<String> entries = Pattern.compile("^### (\\S+)$", Pattern.MULTILINE)
                .matcher(catalog)
                .results()
                .map(match -> match.group(1))
                .collect(Collectors.toSet());

        assertThat(entries).containsAll(DianFixHints.rules());
    }

    @Test
    void anUnknownRuleHasNoHint() {
        assertThat(DianFixHints.of("ZZZ99")).isEmpty();
    }
}
