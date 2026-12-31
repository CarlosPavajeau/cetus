package com.cantte.cetus.persistence.entity;

import com.cantte.cetus.domain.model.SoftwarePurpose;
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
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * Software ID, PIN (sealed) and test set id registered in the DIAN portal. An issuer has at most one active per
 * {@link SoftwarePurpose}, and each purpose has its own test set.
 */
@TenantScoped(via = "issuer")
@Entity
@Table(name = "issuer_software_credentials")
public class SoftwareCredentialEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "issuer_id")
    public UUID issuerId;

    @Column(name = "software_id")
    public String softwareId;

    @Column(name = "pin_sealed")
    public byte[] pinSealed;

    @Column(name = "test_set_id")
    public String testSetId;

    @Enumerated(EnumType.STRING)
    public SoftwarePurpose purpose = SoftwarePurpose.INVOICING;

    public boolean active = true;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    public OffsetDateTime createdAt;
    /** When the DIAN reported the test set as accepted: habilitación is done and the set takes no more documents. */
    @Column(name = "test_set_accepted_at")
    public OffsetDateTime testSetAcceptedAt;

    public static Optional<SoftwareCredentialEntity> findActive(UUID issuerId, SoftwarePurpose purpose) {
        return find("issuerId = ?1 and purpose = ?2 and active = true", issuerId, purpose)
                .firstResultOptional();
    }

    /**
     * When the issuer first registered this test set: saving the software again with the same
     * TestSetId keeps counting from there, and a different one starts over.
     */
    public static OffsetDateTime testSetStart(UUID issuerId, SoftwarePurpose purpose, String testSetId) {
        return getEntityManager()
                .createQuery("""
                        select min(c.createdAt) from SoftwareCredentialEntity c
                        where c.issuerId = :issuerId and c.purpose = :purpose
                          and c.testSetId = :testSetId""", OffsetDateTime.class)
                .setParameter("issuerId", issuerId)
                .setParameter("purpose", purpose)
                .setParameter("testSetId", testSetId)
                .getSingleResult();
    }

    /** When the DIAN reported this test set as accepted, whichever of the issuer's credentials recorded it; null if not yet. */
    public static OffsetDateTime testSetAcceptedAt(UUID issuerId, SoftwarePurpose purpose, String testSetId) {
        return getEntityManager()
                .createQuery("""
                        select min(c.testSetAcceptedAt) from SoftwareCredentialEntity c
                        where c.issuerId = :issuerId and c.purpose = :purpose
                          and c.testSetId = :testSetId""", OffsetDateTime.class)
                .setParameter("issuerId", issuerId)
                .setParameter("purpose", purpose)
                .setParameter("testSetId", testSetId)
                .getSingleResult();
    }

    /** Records the first time the DIAN reported this test set as accepted, on every credential that uses it. */
    public static void markTestSetAccepted(UUID issuerId, SoftwarePurpose purpose, String testSetId) {
        update(
                "testSetAcceptedAt = ?1 where issuerId = ?2 and purpose = ?3 and testSetId = ?4"
                        + " and testSetAcceptedAt is null",
                OffsetDateTime.now(),
                issuerId,
                purpose,
                testSetId);
    }

    public static void deactivateAll(UUID issuerId, SoftwarePurpose purpose) {
        update("active = false where issuerId = ?1 and purpose = ?2 and active = true", issuerId, purpose);
    }
}
