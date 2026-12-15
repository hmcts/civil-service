package uk.gov.hmcts.reform.civil.cftlib;

import uk.gov.hmcts.rse.ccd.lib.api.CFTLibBoot;
import uk.gov.hmcts.rse.ccd.lib.api.CFTLibBootConfigurer;
import uk.gov.hmcts.rse.ccd.lib.api.HearingsService;

/**
 * What cftlib needs before it starts, listed in
 * META-INF/services/uk.gov.hmcts.rse.ccd.lib.api.CFTLibBootConfigurer: civil as a hearings service.
 */
public class CivilCftlibBoot implements CFTLibBootConfigurer {

    /**
     * The port this service runs on, as application.yaml sets it.
     */
    static final int PORT = 4000;

    /**
     * The HMCTS service ids of unspecified and specified claims.
     */
    static final String UNSPECIFIED_SERVICE_ID = "AAA7";
    static final String SPECIFIED_SERVICE_ID = "AAA6";

    @Override
    public void configure(CFTLibBoot boot) {
        // ExUI's hearings tab calls this service for CIVIL cases, and the listener reads HMC's updates for both
        // service ids from the subscription build.gradle gives it, which cftlib's Service Bus emulator then creates.
        boot.addHearingsService(HearingsService.of("CIVIL", PORT, UNSPECIFIED_SERVICE_ID, SPECIFIED_SERVICE_ID)
            .withSubscription(CivilCftlibConfig.requiredEnv("HMC_HEARINGS_TOPIC_SUBSCRIPTION_NAME")));
    }
}
