package com.cantte.cetus.persistence.entity;

import com.cantte.cetus.domain.dian.DianRule;
import com.cantte.cetus.persistence.TenantScoped;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One call to the DIAN for a document, successful or not. */
@TenantScoped(via = "document")
@Entity
@Table(name = "dian_submissions")
public class DianSubmissionEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "document_id")
    public UUID documentId;

    public String operation;

    @Column(name = "track_id")
    public String trackId;

    @Column(name = "timed_out")
    public boolean timedOut;

    @Column(name = "is_valid")
    public Boolean valid;

    @Column(name = "status_code")
    public String statusCode;

    @Column(name = "status_message")
    public String statusMessage;

    @JdbcTypeCode(SqlTypes.JSON)
    public List<String> errors = new ArrayList<>();

    @Column(name = "duration_ms")
    public Integer durationMs;

    /** Why the call got no answer; null when the DIAN answered. */
    @Enumerated(EnumType.STRING)
    @Column(name = "error_kind")
    public ErrorKind errorKind;

    public enum ErrorKind {
        TIMEOUT,
        TRANSPORT,
        /** A server fault, worth retrying; a client fault is the document's problem, not the DIAN's. */
        FAULT
    }

    /** How the DIAN answered the last send of a document. */
    public enum LastSend {
        NONE,
        ANSWERED,
        /** A timeout, an I/O error, an HTTP error or a SOAP fault: the DIAN may have registered the document. */
        UNANSWERED,
        /** Refused as processed before (rule 90): the DIAN holds an earlier send, whose verdict GetStatus gives. */
        PROCESSED_BEFORE
    }

    public static LastSend lastSend(UUID documentId) {
        Optional<DianSubmissionEntity> last = find(
                        "documentId = ?1 and operation in ('SendBillSync', 'SendTestSetAsync') "
                                + "order by createdAt desc",
                        documentId)
                .firstResultOptional();
        return last.map(s -> {
                    if (s.valid == null && s.trackId == null) {
                        return LastSend.UNANSWERED;
                    }
                    return processedBefore(s.errors) ? LastSend.PROCESSED_BEFORE : LastSend.ANSWERED;
                })
                .orElse(LastSend.NONE);
    }

    private static boolean processedBefore(List<String> errors) {
        return errors.stream()
                .flatMap(error -> DianRule.parse(error).stream())
                .anyMatch(rule -> rule.code().equals("90"));
    }

    @Column(name = "created_at", insertable = false, updatable = false)
    public java.time.OffsetDateTime createdAt;
}
