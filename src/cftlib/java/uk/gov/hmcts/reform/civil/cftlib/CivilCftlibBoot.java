package uk.gov.hmcts.reform.civil.cftlib;

import uk.gov.hmcts.rse.ccd.lib.api.CFTLibBoot;
import uk.gov.hmcts.rse.ccd.lib.api.CFTLibBootConfigurer;
import uk.gov.hmcts.rse.ccd.lib.api.HearingsService;

/**
 * What cftlib needs before it starts, listed in
 * META-INF/services/uk.gov.hmcts.rse.ccd.lib.api.CFTLibBootConfigurer: civil as a hearings service.
 */
public class CivilCftlibBoot implements CFTLibBootConfigurer {

    @Override
    public void configure(CFTLibBoot boot) {
        // ExUI's hearings tab calls this service for CIVIL cases, and the listener reads HMC's updates for both
        // service ids, unspecified and specified claims, from hmc-to-civil-subscription.
        boot.addHearingsService(HearingsService.of("CIVIL", 4000, "AAA7", "AAA6"));
    }
}
