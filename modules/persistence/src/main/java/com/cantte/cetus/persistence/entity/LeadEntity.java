package com.cantte.cetus.persistence.entity;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** An email left on a public page; see V46. */
@Entity
@Table(name = "leads")
public class LeadEntity extends PanacheEntityBase {

    public enum Kind {
        CALCULATOR,
        PARTNER,
        INTEGRATION
    }

    /** The integrations on the landing's "Próximamente" row. */
    public enum Integration {
        WOOCOMMERCE,
        SHOPIFY,
        AUTOMATIONS,
        PAYMENTS
    }

    /** What the partner form asks besides the email. */
    public record PartnerDetails(String name, String company, String phone, int companies, String message) {}

    public record IntegrationDetails(Integration integration) {}

    @Id
    public UUID id;

    @Enumerated(EnumType.STRING)
    public Kind kind;

    public String email;

    /** {@code InvoicingObligation.Answers}, {@link PartnerDetails} or {@link IntegrationDetails}, by kind. */
    @JdbcTypeCode(SqlTypes.JSON)
    public Map<String, Object> details = new HashMap<>();

    /** The privacy policy version the person authorized. */
    @Column(name = "policy_version")
    public String policyVersion;

    public String ip;

    @Column(name = "created_at", insertable = false, updatable = false)
    public OffsetDateTime createdAt;

    /** When the address was confirmed; null while an "Avísame" is waiting for its link. */
    @Column(name = "confirmed_at")
    public OffsetDateTime confirmedAt;

    /** SHA-256 of the confirmation token, which is never kept; see V64. */
    @Column(name = "confirm_token_hash")
    public String confirmTokenHash;

    @Column(name = "confirm_expires_at")
    public OffsetDateTime confirmExpiresAt;

    public void clearConfirmationToken() {
        confirmTokenHash = null;
        confirmExpiresAt = null;
    }

    /** The lead waiting for the link with this token hash; empty for unknown, expired or used ones. */
    public static Optional<LeadEntity> findPendingByToken(String hash, OffsetDateTime now) {
        return find("confirmTokenHash = ?1 and confirmedAt is null and confirmExpiresAt > ?2", hash, now)
                .firstResultOptional();
    }

    /** The lead waiting for the link with this token hash, locked; empty for unknown, expired or used ones. */
    public static Optional<LeadEntity> findPendingByTokenForUpdate(String hash, OffsetDateTime now) {
        return find("confirmTokenHash = ?1 and confirmedAt is null and confirmExpiresAt > ?2", hash, now)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .firstResultOptional();
    }

    public static long countSince(OffsetDateTime since) {
        return count("createdAt >= ?1", since);
    }

    public static long countByIpSince(String ip, OffsetDateTime since) {
        return ip == null
                ? count("ip is null and createdAt >= ?1", since)
                : count("ip = ?1 and createdAt >= ?2", ip, since);
    }

    public static long countByEmailSince(Kind kind, String email, OffsetDateTime since) {
        return count("kind = ?1 and lower(email) = lower(?2) and createdAt >= ?3", kind, email, since);
    }
}
