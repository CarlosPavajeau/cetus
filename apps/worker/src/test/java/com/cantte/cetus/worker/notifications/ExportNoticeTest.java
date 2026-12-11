package com.cantte.cetus.worker.notifications;

import static org.assertj.core.api.Assertions.assertThat;

import com.cantte.cetus.notifications.NotificationKind;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExportNoticeTest {

    @Test
    void aReadyExportSaysWhatItHoldsAndUntilWhenItCanBeDownloaded() {
        NotificationEmail email = NotificationEmail.of(
                NotificationKind.EXPORT_FINISHED,
                "Acme SAS",
                Map.of(
                        "exportId", "0193b6c2-0000-7000-8000-000000000001",
                        "environment", "LIVE",
                        "status", "READY",
                        "from", "2026-11-01",
                        "to", "2026-11-30",
                        "files", "true",
                        "documents", "1250",
                        "availableUntil", "2026-12-18"),
                "https://consola.cetus.test",
                null);

        assertThat(email.subject()).isEqualTo("[Cetus] Tu exportación de documentos está lista");
        assertThat(email.text())
                .contains("Está lista la exportación de 1.250 documentos del 01/11/2026 al 30/11/2026 en producción:"
                        + " el CSV con sus datos y el ZIP con el XML y el PDF de cada uno.")
                .contains("Descárgala desde la consola antes del 18/12/2026; después se borra.")
                .contains("Descargar la exportación: https://consola.cetus.test/documents/exports")
                .contains("Recibes este correo porque pediste esta exportación de documentos de Acme SAS en Cetus.");
    }

    @Test
    void aFailedExportAsksToRequestItAgain() {
        NotificationEmail email = NotificationEmail.of(
                NotificationKind.EXPORT_FINISHED,
                "Acme SAS",
                Map.of(
                        "exportId", "0193b6c2-0000-7000-8000-000000000001",
                        "environment", "TEST",
                        "status", "FAILED",
                        "from", "2026-11-01",
                        "to", "2026-11-30",
                        "files", "false"),
                "https://consola.cetus.test",
                null);

        assertThat(email.subject()).isEqualTo("[Cetus] No pudimos generar tu exportación de documentos");
        assertThat(email.text())
                .contains(
                        "No pudimos generar la exportación de los documentos del 01/11/2026 al 30/11/2026 en pruebas.")
                .contains("Vuelve a pedirla desde la consola");
    }
}
