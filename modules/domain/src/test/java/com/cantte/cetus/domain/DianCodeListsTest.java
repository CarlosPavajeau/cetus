package com.cantte.cetus.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.domain.dian.DianCodeLists;
import org.junit.jupiter.api.Test;

class DianCodeListsTest {

    @Test
    void unitsKeepTheLeadingZerosTheSpreadsheetDrops() {
        assertThat(DianCodeLists.isUnit("94")).isTrue();
        assertThat(DianCodeLists.isUnit("05")).isTrue();
        assertThat(DianCodeLists.isUnit("5")).isFalse();
        assertThat(DianCodeLists.isUnit("ZZZ")).isFalse();
    }

    @Test
    void unitsTheSpreadsheetTranslatedAreBackToTheirRec20Codes() {
        assertThat(DianCodeLists.isUnit("AS")).isTrue();
        assertThat(DianCodeLists.isUnit("MON")).isTrue();
        assertThat(DianCodeLists.isUnit("NMI")).isTrue();
        assertThat(DianCodeLists.isUnit("4O")).isTrue();
        assertThat(DianCodeLists.isUnit("COMO")).isFalse();
        assertThat(DianCodeLists.isUnit("LUN")).isFalse();
    }

    @Test
    void paymentMeansAreTheAnnexCodes() {
        assertThat(DianCodeLists.isPaymentMeans("10")).isTrue();
        assertThat(DianCodeLists.isPaymentMeans("ZZZ")).isTrue();
        assertThat(DianCodeLists.isPaymentMeans("1")).isTrue();
        assertThat(DianCodeLists.isPaymentMeans("ZZ")).isFalse();
    }

    @Test
    void aMunicipalityBelongsToTheDepartmentOfItsFirstTwoDigits() {
        assertThat(DianCodeLists.isMunicipality("11001", "11")).isTrue();
        assertThat(DianCodeLists.isMunicipality("05001", "05")).isTrue();
        assertThat(DianCodeLists.isMunicipality("05001", "11")).isFalse();
        assertThat(DianCodeLists.isMunicipality("99999", "99")).isFalse();
    }

    @Test
    void aMunicipalityIsInTheListWhateverTheDepartmentSent() {
        assertThat(DianCodeLists.isMunicipality("05001")).isTrue();
        assertThat(DianCodeLists.isMunicipality("99999")).isFalse();
        assertThat(DianCodeLists.isMunicipality(null)).isFalse();
    }
}
