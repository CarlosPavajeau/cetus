package com.cantte.cetus.worker.support;

import com.cantte.cetus.domain.dian.DianFileNames;
import com.cantte.cetus.domain.dian.SoftwareSecurityCode;
import com.cantte.cetus.domain.model.Party;
import com.cantte.cetus.domain.model.SoftwareInfo;
import com.cantte.cetus.domain.model.SoftwareMaker;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Who appears as software provider. With "software propio" it is the issuer itself; once Cetus
 * is an authorized technology provider, configure its NIT and DIAN file code.
 */
@ApplicationScoped
public class ProviderSettings {

    @ConfigProperty(name = "cetus.provider.nit")
    Optional<String> nit;

    @ConfigProperty(name = "cetus.provider.check-digit")
    Optional<String> checkDigit;

    @ConfigProperty(name = "cetus.provider.file-code")
    Optional<String> fileCode;

    @ConfigProperty(name = "cetus.provider.name")
    Optional<String> name;

    @ConfigProperty(name = "cetus.provider.software-name", defaultValue = "Cetus")
    String softwareName;

    @ConfigProperty(name = "cetus.provider.maker-name")
    Optional<String> makerName;

    public String providerNit(Party supplier) {
        return providerNit(supplier.identificationNumber());
    }

    public String providerNit(String issuerNit) {
        return nit.orElse(issuerNit);
    }

    public String providerCheckDigit(Party supplier) {
        return checkDigit.orElse(supplier.checkDigit());
    }

    /** Name printed on the graphic representation as the software provider. */
    public String providerName(Party supplier) {
        return name.orElse(supplier.legalName());
    }

    public String softwareName() {
        return softwareName;
    }

    /** Who made the software, as a POS ticket has to say; the person defaults to the company that provides it. */
    public SoftwareMaker maker(Party supplier) {
        String legalName = providerName(supplier);
        return new SoftwareMaker(makerName.orElse(legalName), legalName, softwareName);
    }

    public String fileCode() {
        return fileCode.orElse(DianFileNames.OWN_SOFTWARE_CODE);
    }

    /** Software data of the DIAN extensions for one document. */
    public SoftwareInfo software(ProcessingContext ctx, String pin) {
        return new SoftwareInfo(
                providerNit(ctx.supplier()),
                providerCheckDigit(ctx.supplier()),
                ctx.softwareId(),
                SoftwareSecurityCode.compute(ctx.softwareId(), pin, ctx.fullNumber()));
    }
}
