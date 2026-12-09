package com.cantte.cetus.persistence.entity;

import com.cantte.cetus.domain.dian.InvoicingObligation;
import com.cantte.cetus.domain.model.Address;
import com.cantte.cetus.domain.model.LineInput;
import com.cantte.cetus.domain.model.Party;
import com.cantte.cetus.domain.model.PaymentInfo;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The domain records Hibernate stores as JSON columns. Jackson reads them by reflection, which the native binary
 * only allows for registered classes; the domain module cannot carry the annotation itself. Here, so the API and
 * the worker both register them.
 */
@RegisterForReflection(
        targets = {
            Party.class,
            Address.class,
            PaymentInfo.class,
            LineInput.class,
            LineInput.LineTax.class,
            DocumentBatchItemEntity.Payload.class,
            InvoicingObligation.Answers.class,
            LeadEntity.PartnerDetails.class,
            LeadEntity.IntegrationDetails.class,
            DianRangeLookupEntity.Range.class
        })
final class JsonColumnTypes {

    private JsonColumnTypes() {}
}
