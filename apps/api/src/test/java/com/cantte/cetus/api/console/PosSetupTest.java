package com.cantte.cetus.api.console;

import static com.cantte.cetus.api.support.ConsoleFixtures.PIN;
import static com.cantte.cetus.api.support.ConsoleFixtures.SOFTWARE_ID;
import static com.cantte.cetus.api.support.ConsoleFixtures.bootstrap;
import static com.cantte.cetus.api.support.ConsoleFixtures.habilitated;
import static com.cantte.cetus.api.support.ConsoleFixtures.onboard;
import static com.cantte.cetus.api.support.ConsoleFixtures.rangeRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import com.cantte.cetus.api.support.ConsoleUser;
import com.cantte.cetus.api.support.Credits;
import com.cantte.cetus.domain.model.SoftwarePurpose;
import com.cantte.cetus.persistence.entity.SoftwareCredentialEntity;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ValidatableResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The software, test set and range of POS tickets, set up next to the ones that invoice. */
@QuarkusTest
class PosSetupTest {

    private static final String POS_SOFTWARE_ID = "0b6f5c7e-3c1d-4a53-8f0e-7d0a3a6f1c22";

    @Test
    void thePosSoftwareIsSavedNextToTheInvoicingOne() {
        ConsoleUser user = organization();
        String issuerId = onboard(user).issuerId();
        JsonPath before = detail(user, issuerId);
        assertThat(before.getMap("posSoftware")).isNull();
        assertThat(before.getMap("posTestSet")).isNull();
        String testSetId = UUID.randomUUID().toString();

        posSoftware(user, issuerId, testSetId);

        JsonPath detail = detail(user, issuerId);
        assertThat(detail.getMap("software")).isEqualTo(before.getMap("software"));
        assertThat(detail.getString("software.softwareId")).isEqualTo(SOFTWARE_ID);
        assertThat(detail.getMap("posSoftware"))
                .isEqualTo(Map.of("softwareId", POS_SOFTWARE_ID, "testSetId", testSetId));
        assertThat(detail.getString("posTestSet.testSetId")).isEqualTo(testSetId);
        assertThat(detail.getList("posTestSet.documents.documentType"))
                .containsExactly("POS_TICKET", "POS_ADJUSTMENT_NOTE");
        assertThat(detail.getList("testSet.documents.documentType"))
                .containsExactly("INVOICE", "CREDIT_NOTE", "DEBIT_NOTE");
    }

    @Test
    void acceptingThePosTestSetDoesNotFinishTheInvoicingHabilitacion() {
        ConsoleUser user = organization();
        String issuerId = onboard(user).issuerId();
        String testSetId = UUID.randomUUID().toString();
        posSoftware(user, issuerId, testSetId);

        accept(issuerId, testSetId);

        JsonPath detail = detail(user, issuerId);
        assertThat(detail.getString("posTestSet.acceptedAt")).isNotBlank();
        assertThat(detail.getString("testSet.acceptedAt")).isNull();
        assertThat(detail.getBoolean("habilitationComplete")).isFalse();
    }

    @Test
    void anUnknownPurposeIsRefused() {
        ConsoleUser user = organization();
        String issuerId = onboard(user).issuerId();

        user.request()
                .body(Map.of("softwareId", POS_SOFTWARE_ID, "pin", PIN, "purpose", "PAYROLL"))
                .put("/console/issuers/" + issuerId + "/software")
                .then()
                .statusCode(400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"resolutionNumber", "resolutionDate", "validFrom", "validTo"})
    void aPosRangeNeedsItsResolution(String missing) {
        ConsoleUser user = organization();
        String issuerId = onboard(user).issuerId();
        Map<String, Object> range = posRange();
        range.remove(missing);

        addRange(user, issuerId, range).statusCode(422).body("code", equalTo("resolution_required"));

        addRange(user, issuerId, posRange()).statusCode(200).body("documentType", equalTo("POS_TICKET"));
    }

    @Test
    void productionStartsWithThePosSoftwareThatFinishedItsHabilitacion() {
        ConsoleUser user = organization();
        String issuerId = habilitated(user).issuerId();
        String testSetId = UUID.randomUUID().toString();
        posSoftware(user, issuerId, testSetId);
        accept(issuerId, testSetId);

        JsonPath live = detail(user, promote(user, issuerId));

        assertThat(live.getString("software.softwareId")).isEqualTo(SOFTWARE_ID);
        assertThat(live.getString("posSoftware.softwareId")).isEqualTo(POS_SOFTWARE_ID);
        assertThat(live.getString("posSoftware.testSetId")).isNull();
        assertThat(live.getMap("posTestSet")).isNull();
    }

    @Test
    void aPosHabilitacionUnderWayDoesNotHoldBackInvoicing() {
        ConsoleUser user = organization();
        String issuerId = habilitated(user).issuerId();
        posSoftware(user, issuerId, UUID.randomUUID().toString());

        JsonPath live = detail(user, promote(user, issuerId));

        assertThat(live.getString("software.softwareId")).isEqualTo(SOFTWARE_ID);
        assertThat(live.getMap("posSoftware")).isNull();
    }

    private static ConsoleUser organization() {
        ConsoleUser user = ConsoleUser.newOrganization();
        bootstrap(user, "Tienda POS SAS");
        return user;
    }

    private static void posSoftware(ConsoleUser user, String issuerId, String testSetId) {
        user.request()
                .body(Map.of("softwareId", POS_SOFTWARE_ID, "pin", PIN, "testSetId", testSetId, "purpose", "POS"))
                .put("/console/issuers/" + issuerId + "/software")
                .then()
                .statusCode(200);
    }

    private static Map<String, Object> posRange() {
        Map<String, Object> range = rangeRequest("EPOS");
        range.put("documentType", "POS_TICKET");
        range.remove("technicalKey");
        return range;
    }

    private static ValidatableResponse addRange(ConsoleUser user, String issuerId, Map<String, Object> range) {
        return user.request()
                .body(range)
                .post("/console/issuers/" + issuerId + "/numbering-ranges")
                .then();
    }

    /** What the worker records when the DIAN says the set "se encuentra Aceptado". */
    private static void accept(String issuerId, String testSetId) {
        QuarkusTransaction.requiringNew()
                .run(() -> SoftwareCredentialEntity.markTestSetAccepted(
                        UUID.fromString(issuerId), SoftwarePurpose.POS, testSetId));
    }

    private static String promote(ConsoleUser user, String issuerId) {
        Credits.ensurePackage(user);
        return user.request()
                .post("/console/issuers/" + issuerId + "/promote")
                .then()
                .statusCode(200)
                .extract()
                .path("id");
    }

    private static JsonPath detail(ConsoleUser user, String issuerId) {
        return user.request()
                .get("/console/issuers/" + issuerId)
                .then()
                .statusCode(200)
                .extract()
                .jsonPath();
    }
}
