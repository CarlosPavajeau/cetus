package com.cantte.cetus.worker.handlers;

import com.cantte.cetus.dian.DianFaultException;
import com.cantte.cetus.dian.NumberingRangeResponse;
import com.cantte.cetus.domain.model.Environment;
import com.cantte.cetus.domain.model.SoftwarePurpose;
import com.cantte.cetus.jobs.JobTypes;
import com.cantte.cetus.persistence.entity.DianRangeLookupEntity;
import com.cantte.cetus.persistence.entity.DianRangeLookupEntity.LookupStatus;
import com.cantte.cetus.persistence.entity.IssuerEntity;
import com.cantte.cetus.persistence.entity.JobEntity;
import com.cantte.cetus.persistence.entity.SigningCertificateEntity;
import com.cantte.cetus.persistence.entity.SoftwareCredentialEntity;
import com.cantte.cetus.signing.KeyMaterial;
import com.cantte.cetus.worker.runner.GiveUp;
import com.cantte.cetus.worker.runner.JobContext;
import com.cantte.cetus.worker.runner.JobHandler;
import com.cantte.cetus.worker.support.DianClients;
import com.cantte.cetus.worker.support.KeyMaterialCache;
import com.cantte.cetus.worker.support.ProcessingContext;
import com.cantte.cetus.worker.support.ProviderSettings;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.jboss.logging.Logger;

/**
 * Asks the DIAN which invoice ranges a production issuer's software has (GetNumberingRange), so the setup offers
 * them instead of having them typed. Only the request still waiting is answered: asking again from the console
 * replaces it. The technical keys are left out; saving the range brings its own (VerifyNumberingRangeHandler).
 */
@ApplicationScoped
public class LookupDianRangesHandler implements JobHandler {

    private static final Logger LOG = Logger.getLogger(LookupDianRangesHandler.class);

    @Inject
    DianClients dian;

    @Inject
    KeyMaterialCache keyMaterial;

    @Inject
    ProviderSettings provider;

    @Inject
    JobContext jobContext;

    @Override
    public String type() {
        return JobTypes.LOOKUP_DIAN_RANGES;
    }

    @Override
    public void handle(JobEntity job) {
        Target target = QuarkusTransaction.requiringNew().call(() -> load(job.referenceId));
        KeyMaterial keys = keyMaterial.get(target.certificate());
        NumberingRangeResponse response;
        jobContext.ensureOwned();
        try {
            response = dian.forEnvironment(target.environment())
                    .getNumberingRange(target.nit(), provider.providerNit(target.nit()), target.softwareId(), keys);
        } catch (DianFaultException e) {
            if (!e.retryable()) {
                throw new GiveUp("La DIAN rechazó la consulta: " + e.getMessage(), e);
            }
            throw e;
        }
        if (!response.succeeded()) {
            LOG.warnf(
                    "GetNumberingRange for issuer %s answered %s: %s",
                    job.referenceId, response.operationCode(), response.operationDescription());
            answer(
                    job.referenceId,
                    target.requestedAt(),
                    LookupStatus.ERROR,
                    "La DIAN respondió %s: %s".formatted(response.operationCode(), response.operationDescription()),
                    List.of());
            return;
        }
        List<DianRangeLookupEntity.Range> ranges = response.ranges().stream()
                .map(r -> new DianRangeLookupEntity.Range(
                        blankToNull(r.resolutionNumber()),
                        date(r.resolutionDate()),
                        r.prefix() == null ? "" : r.prefix().trim(),
                        r.fromNumber(),
                        r.toNumber(),
                        date(r.validDateFrom()),
                        date(r.validDateTo())))
                .toList();
        LOG.infof("The DIAN has %d ranges for issuer %s", ranges.size(), job.referenceId);
        answer(job.referenceId, target.requestedAt(), LookupStatus.ANSWERED, null, ranges);
    }

    @Override
    public void onDead(JobEntity job, String reason) {
        QuarkusTransaction.requiringNew().run(() -> {
            DianRangeLookupEntity lookup = DianRangeLookupEntity.lockByIssuer(job.referenceId);
            if (lookup == null || lookup.status != LookupStatus.PENDING) {
                return;
            }
            // A newer request has its own job on the way, which answers it.
            long newer = JobEntity.count(
                    "jobType = ?1 and referenceId = ?2 and id <> ?3 and createdAt > ?4"
                            + " and status in ('PENDING', 'RUNNING')",
                    JobTypes.LOOKUP_DIAN_RANGES,
                    job.referenceId,
                    job.id,
                    job.createdAt);
            if (newer == 0) {
                lookup.status = LookupStatus.ERROR;
                lookup.error = "No se pudo consultar a la DIAN: " + reason;
            }
        });
    }

    private static Target load(UUID issuerId) {
        DianRangeLookupEntity lookup = DianRangeLookupEntity.findByIssuer(issuerId);
        IssuerEntity issuer = IssuerEntity.findById(issuerId);
        if (lookup == null || issuer == null) {
            throw new GiveUp("No DIAN range lookup for issuer " + issuerId);
        }
        SoftwareCredentialEntity software = SoftwareCredentialEntity.findActive(issuer.id, SoftwarePurpose.INVOICING)
                .orElseThrow(() -> new GiveUp("El emisor no tiene software DIAN registrado"));
        SigningCertificateEntity certificate = SigningCertificateEntity.findActive(issuer.id)
                .orElseThrow(() -> new GiveUp("El emisor no tiene certificado de firma"));
        return new Target(
                issuer.environment,
                issuer.nit,
                software.softwareId,
                new ProcessingContext.CertificateRef(certificate.id, certificate.s3Key, certificate.passwordSealed),
                lookup.requestedAt);
    }

    /** Answers the request the job read; one replaced since by a newer request is left to that one's job. */
    private void answer(
            UUID issuerId,
            OffsetDateTime requestedAt,
            LookupStatus status,
            String error,
            List<DianRangeLookupEntity.Range> ranges) {
        jobContext.ensureOwned();
        QuarkusTransaction.requiringNew().run(() -> {
            DianRangeLookupEntity lookup = DianRangeLookupEntity.lockByIssuer(issuerId);
            if (lookup == null || !lookup.requestedAt.isEqual(requestedAt)) {
                LOG.warnf("The DIAN range lookup of issuer %s was asked again; this answer is not recorded", issuerId);
                return;
            }
            lookup.status = status;
            lookup.error = error;
            lookup.ranges = ranges;
            lookup.answeredAt = OffsetDateTime.now();
        });
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private record Target(
            Environment environment,
            String nit,
            String softwareId,
            ProcessingContext.CertificateRef certificate,
            OffsetDateTime requestedAt) {}
}
