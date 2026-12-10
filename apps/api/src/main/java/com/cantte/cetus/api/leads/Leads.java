package com.cantte.cetus.api.leads;

import com.cantte.cetus.api.audit.RequestOriginResolver;
import com.cantte.cetus.api.error.ProblemDetail;
import com.cantte.cetus.domain.Ids;
import com.cantte.cetus.jobs.JobQueue;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.LeadEntity;
import com.cantte.cetus.persistence.entity.LeadEntity.Kind;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.WebApplicationException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Map;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Emails left on the public pages, with no account behind them. Anyone can send one, so each IP and each address
 * has a quota, and the whole service has one per hour; the worker then tells the Cetus team and, depending on the
 * form, answers the person. An "Avísame" is stored unconfirmed: the worker emails it a link, and only confirming it
 * (see {@link LeadConfirmationResource}) subscribes the address and tells the team.
 *
 * <p>Reaching the service-wide cap is counted in {@code cetus.leads.rejections} (outcome {@code global_cap}) and
 * logged as a warning, which is what the Grafana alert watches.
 */
@ApplicationScoped
public class Leads {

    static final Duration IP_WINDOW = Duration.ofHours(1);
    static final int PER_IP = 10;
    static final Duration EMAIL_WINDOW = Duration.ofDays(1);
    static final int PER_EMAIL = 3;

    private static final Logger LOG = Logger.getLogger(Leads.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    @Inject
    JobQueue jobs;

    @Inject
    RequestOriginResolver origin;

    @Inject
    ObjectMapper mapper;

    @Inject
    MeterRegistry meters;

    /** Leads per hour across the whole service, whoever sends them. */
    @ConfigProperty(name = "cetus.leads.max-per-hour", defaultValue = "200")
    volatile int maxPerHour;

    @Transactional(Transactional.TxType.MANDATORY)
    public LeadEntity create(Kind kind, String email, String policyVersion, Object details) {
        OffsetDateTime now = OffsetDateTime.now();
        String ip = origin.resolve().ipAddress();
        String address = email.strip();
        // The service-wide lock first, then IP, then address, in every request, so none waits on another's locks.
        lockQuota("leads:global");
        if (LeadEntity.countSince(now.minus(IP_WINDOW)) >= maxPerHour) {
            meters.counter("cetus.leads.rejections", "outcome", "global_cap").increment();
            LOG.warnf("The service-wide cap of %d leads an hour is reached; new leads are refused", maxPerHour);
            throw new TooMany();
        }
        lockQuota("leads:ip:" + ip);
        checkNotTooMany(LeadEntity.countByIpSince(ip, now.minus(IP_WINDOW)), PER_IP);
        lockQuota("leads:email:" + address.toLowerCase(Locale.ROOT));
        checkNotTooMany(LeadEntity.countByEmailSince(kind, address, now.minus(EMAIL_WINDOW)), perEmail(kind));

        LeadEntity lead = new LeadEntity();
        lead.id = Ids.newId();
        lead.kind = kind;
        lead.email = address;
        lead.details = mapper.convertValue(details, MAP);
        lead.policyVersion = policyVersion;
        lead.ip = ip;
        // Only "Avísame" waits for a link; the calculator and the partner form act on the address at once.
        lead.confirmedAt = kind == Kind.INTEGRATION ? null : now;
        lead.persist();
        jobs.enqueue(JobTypes.SEND_LEAD, lead.id);
        return lead;
    }

    /** For tests: the cap in force until the next call. */
    void overrideMaxPerHour(int limit) {
        maxPerHour = limit;
    }

    int currentMaxPerHour() {
        return maxPerHour;
    }

    /** "Avísame" is one form per integration, so an address may ask about each of them in a day. */
    static int perEmail(Kind kind) {
        return kind == Kind.INTEGRATION ? Math.max(PER_EMAIL, LeadEntity.Integration.values().length) : PER_EMAIL;
    }

    private static void lockQuota(String key) {
        LeadEntity.getEntityManager()
                .createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .setParameter("key", key)
                .getSingleResult();
    }

    private static void checkNotTooMany(long count, int limit) {
        if (count >= limit) {
            throw new TooMany();
        }
    }

    public static class TooMany extends WebApplicationException {

        TooMany() {
            super(ProblemDetail.builder(429, "leads_too_many", "Too many requests from this address or IP")
                    .header("Retry-After", Duration.ofMinutes(30).toSeconds())
                    .build());
        }
    }
}
