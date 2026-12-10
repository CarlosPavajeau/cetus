package com.cantte.cetus.worker.support;

import com.cantte.cetus.domain.dian.Hashing;
import com.cantte.cetus.domain.dian.InvoicingObligation;
import com.cantte.cetus.persistence.entity.LeadEntity;
import com.cantte.cetus.persistence.entity.LeadEntity.IntegrationDetails;
import com.cantte.cetus.persistence.entity.LeadEntity.PartnerDetails;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/** Reads a lead in a short transaction, typed by its form, to email it outside of one. */
@ApplicationScoped
public class LeadRecorder {

    /** How long the link of an "Avísame" confirmation works. */
    public static final Duration CONFIRMATION_LIFETIME = Duration.ofDays(7);

    private static final SecureRandom RANDOM = new SecureRandom();

    @Inject
    ObjectMapper mapper;

    public sealed interface Lead {
        UUID id();

        String email();
    }

    public record CalculatorLead(UUID id, String email, InvoicingObligation.Answers answers) implements Lead {}

    public record PartnerLead(UUID id, String email, PartnerDetails details) implements Lead {}

    /** @param confirmed whether the person already followed the link of the confirmation email */
    public record IntegrationLead(UUID id, String email, IntegrationDetails details, boolean confirmed)
            implements Lead {}

    /** The token is in the email only: the lead keeps its hash. */
    public record ConfirmationLink(String token, String tokenHash) {}

    /**
     * A new confirmation link for a lead still waiting for it, replacing any earlier one (it stops working); empty
     * when it was confirmed meanwhile or no longer exists. The token is made now and never stored, only its hash.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public Optional<ConfirmationLink> confirmationLink(UUID id) {
        LeadEntity lead = LeadEntity.<LeadEntity>findById(id, LockModeType.PESSIMISTIC_WRITE);
        if (lead == null || lead.confirmedAt != null) {
            return Optional.empty();
        }
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        lead.confirmTokenHash = Hashing.sha256Hex(token.getBytes(StandardCharsets.UTF_8));
        lead.confirmExpiresAt = OffsetDateTime.now().plus(CONFIRMATION_LIFETIME);
        return Optional.of(new ConfirmationLink(token, lead.confirmTokenHash));
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public Optional<Lead> lead(UUID id) {
        return LeadEntity.<LeadEntity>findByIdOptional(id).map(this::typed);
    }

    private Lead typed(LeadEntity lead) {
        return switch (lead.kind) {
            case CALCULATOR ->
                new CalculatorLead(
                        lead.id, lead.email, mapper.convertValue(lead.details, InvoicingObligation.Answers.class));
            case PARTNER ->
                new PartnerLead(lead.id, lead.email, mapper.convertValue(lead.details, PartnerDetails.class));
            case INTEGRATION ->
                new IntegrationLead(
                        lead.id,
                        lead.email,
                        mapper.convertValue(lead.details, IntegrationDetails.class),
                        lead.confirmedAt != null);
        };
    }
}
