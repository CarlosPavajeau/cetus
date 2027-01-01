package com.cantte.cetus.persistence.entity;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "jobs")
public class JobEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "job_type")
    public String jobType;

    @Column(name = "reference_id")
    public UUID referenceId;

    /** The account the job works for, for the types the claim shares fairly among accounts; null otherwise. */
    @Column(name = "account_id")
    public UUID accountId;

    @JdbcTypeCode(SqlTypes.JSON)
    public String payload = "{}";

    public String status = "PENDING";
    public int attempts;

    @Column(name = "max_attempts")
    public int maxAttempts = 10;

    /**
     * When the job is due. Null on insert is now by the database's clock, the one the claim compares it with: by the
     * application's, a job could seem not due yet when its NOTIFY arrives, and would wait for the next poll.
     * clock_timestamp() keeps the jobs of one transaction in order, which now() would not.
     */
    @Column(name = "run_at")
    @ColumnTransformer(write = "coalesce(cast(? as timestamptz), clock_timestamp())")
    public OffsetDateTime runAt;

    @Column(name = "locked_until")
    public OffsetDateTime lockedUntil;

    @Column(name = "locked_by")
    public String lockedBy;

    /** Set by each claim; only the run holding it may write the job's outcome. */
    @Column(name = "claim_id")
    public UUID claimId;

    @Column(name = "last_error")
    public String lastError;

    /** W3C traceparent of the span that enqueued the job; null when none was recorded. */
    @Column(name = "trace_context")
    public String traceContext;

    @Column(name = "created_at", insertable = false, updatable = false)
    public OffsetDateTime createdAt;

    @Column(name = "updated_at")
    public OffsetDateTime updatedAt;
}
