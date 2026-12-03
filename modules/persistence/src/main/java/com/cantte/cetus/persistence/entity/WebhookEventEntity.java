package com.cantte.cetus.persistence.entity;

import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.persistence.TenantScoped;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Something that happened to a document, published once to the account's webhook endpoints. */
@TenantScoped
@Entity
@Table(name = "webhook_events")
public class WebhookEventEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "account_id")
    public UUID accountId;

    @Enumerated(EnumType.STRING)
    public Environment environment;
    /** Wire name, e.g. {@code invoice.accepted}. */
    public String type;

    /** The document the event is about; null for a batch's event. */
    @Column(name = "document_id")
    public UUID documentId;

    /** The batch the event is about; null for a document's event. */
    @Column(name = "batch_id")
    public UUID batchId;
    /** The exact JSON body every endpoint receives. */
    @JdbcTypeCode(SqlTypes.JSON)
    public String payload;

    @Column(name = "created_at", insertable = false, updatable = false)
    public OffsetDateTime createdAt;

    public static Optional<WebhookEventEntity> findForAccount(UUID accountId, UUID id) {
        return find("id = ?1 and accountId = ?2", id, accountId).firstResultOptional();
    }
}
