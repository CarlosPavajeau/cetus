package com.cantte.cetus.persistence.entity;

import com.cantte.cetus.persistence.TenantScoped;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * The invoice ranges the DIAN authorized for a production issuer's software (GetNumberingRange), asked from the
 * setup so the range is chosen instead of typed. One per issuer; asking again replaces it. No technical keys:
 * saving the range brings its own from the DIAN.
 */
@TenantScoped(via = "issuer")
@Entity
@Table(name = "dian_range_lookups")
public class DianRangeLookupEntity extends PanacheEntityBase {

    public enum LookupStatus {
        PENDING,
        ANSWERED,
        ERROR
    }

    /** A range as the DIAN has it; any field the DIAN left empty or unreadable is null. */
    public record Range(
            String resolutionNumber,
            LocalDate resolutionDate,
            String prefix,
            Long from,
            Long to,
            LocalDate validFrom,
            LocalDate validTo) {}

    @Id
    @Column(name = "issuer_id")
    public UUID issuerId;

    @Enumerated(EnumType.STRING)
    public LookupStatus status;

    @Column(name = "requested_at")
    public OffsetDateTime requestedAt;

    @Column(name = "answered_at")
    public OffsetDateTime answeredAt;

    public String error;

    @JdbcTypeCode(SqlTypes.JSON)
    public List<Range> ranges = new ArrayList<>();

    /** The issuer's lookup, if it was ever asked; the issuer must be checked against the account first. */
    public static DianRangeLookupEntity findByIssuer(UUID issuerId) {
        return find("issuerId", issuerId).firstResult();
    }

    /** Forgets the issuer's lookup, e.g. when its DIAN software changes and the ranges with it. */
    public static void deleteByIssuer(UUID issuerId) {
        delete("issuerId", issuerId);
    }

    /** Same, locked until the transaction ends, to answer or replace the request. */
    public static DianRangeLookupEntity lockByIssuer(UUID issuerId) {
        return find("issuerId", issuerId)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .firstResult();
    }
}
