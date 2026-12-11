package com.cantte.cetus.persistence.entity;

import com.cantte.cetus.domain.model.DocumentStatus;
import com.cantte.cetus.domain.model.DocumentType;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.TenantScoped;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/** Documents of a period exported to files; see V66. */
@TenantScoped
@Entity
@Table(name = "document_exports")
public class DocumentExportEntity extends PanacheEntityBase {

    public enum Status {
        /** Waiting for the worker, or being built. */
        PENDING,
        /** Its files are in S3 until the export expires. */
        READY,
        FAILED
    }

    @Id
    public UUID id;

    @Column(name = "account_id")
    public UUID accountId;

    @Enumerated(EnumType.STRING)
    public Environment environment;

    @Column(name = "issued_from")
    public LocalDate issuedFrom;

    @Column(name = "issued_to")
    public LocalDate issuedTo;

    @Column(name = "issuer_id")
    public UUID issuerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type")
    public DocumentType documentType;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_status")
    public DocumentStatus documentStatus;

    @Column(name = "include_files")
    public boolean includeFiles;

    @Enumerated(EnumType.STRING)
    public Status status = Status.PENDING;

    /** How many documents the files hold; set when READY. */
    public Integer documents;

    @Column(name = "csv_key")
    public String csvKey;

    /** Only when the files were asked for. */
    @Column(name = "zip_key")
    public String zipKey;

    @Column(name = "failure_reason")
    public String failureReason;

    @Column(name = "created_by")
    public String createdBy;

    @Column(name = "created_by_email")
    public String createdByEmail;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    public OffsetDateTime createdAt;

    @Column(name = "completed_at")
    public OffsetDateTime completedAt;

    /** Until when its files can be downloaded; set when READY. */
    @Column(name = "expires_at")
    public OffsetDateTime expiresAt;

    @Column(name = "updated_at")
    public OffsetDateTime updatedAt = OffsetDateTime.now();

    @PreUpdate
    void touch() {
        updatedAt = OffsetDateTime.now();
    }

    /** The criteria of the documents it exports, as {@link DocumentEntity#pageForAccount} takes them. */
    public DocumentEntity.Search search() {
        return new DocumentEntity.Search(
                environment, documentType, documentStatus, issuerId, issuedFrom, issuedTo, null, null);
    }

    public void ready(int count, String csv, String zip, Duration retention) {
        status = Status.READY;
        documents = count;
        csvKey = csv;
        zipKey = zip;
        completedAt = OffsetDateTime.now();
        expiresAt = completedAt.plus(retention);
    }

    public void fail(String reason) {
        status = Status.FAILED;
        failureReason = reason;
        completedAt = OffsetDateTime.now();
    }

    public static Optional<DocumentExportEntity> findForAccount(UUID accountId, UUID id) {
        return find("id = ?1 and accountId = ?2", id, accountId).firstResultOptional();
    }

    /** The export, locked until the transaction ends. */
    public static Optional<DocumentExportEntity> lock(UUID id) {
        return Optional.ofNullable(findById(id, LockModeType.PESSIMISTIC_WRITE));
    }

    /** The account's exports in the environment, newest first; pass the last id of the previous page as before. */
    public static List<DocumentExportEntity> pageForAccount(
            UUID accountId, Environment environment, UUID before, int limit) {
        String query =
                "accountId = ?1 and environment = ?2" + (before == null ? "" : " and id < ?3") + " order by id desc";
        return (before == null ? find(query, accountId, environment) : find(query, accountId, environment, before))
                .page(0, limit)
                .list();
    }

    /** Whether the account has an export in progress, in any environment. */
    public static boolean hasOpen(UUID accountId) {
        return count("accountId = ?1 and status = ?2", accountId, Status.PENDING) > 0;
    }

    /** The person left the account's organization: their exports stop emailing them. */
    public static int forgetRequester(UUID accountId, String userId) {
        return update(
                "createdByEmail = null where accountId = ?1 and createdBy = ?2 and createdByEmail is not null",
                accountId,
                userId);
    }
}
