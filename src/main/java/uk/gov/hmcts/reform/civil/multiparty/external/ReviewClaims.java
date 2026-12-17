package uk.gov.hmcts.reform.civil.multiparty.external;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.ccd.sdk.api.CCDConfig;
import uk.gov.hmcts.ccd.sdk.api.DecentralisedConfigBuilder;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalEventId;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalStartRequest;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalStartResponse;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalSubmitRequest;
import uk.gov.hmcts.ccd.sdk.api.external.ExternalSubmitResponse;
import uk.gov.hmcts.reform.civil.config.CivilJsonCcdConfig.PlaceholderRole;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessDeniedOnCaseException;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUserResolver;
import uk.gov.hmcts.reform.civil.multiparty.service.MultipartyCaseService;
import uk.gov.hmcts.reform.civil.multiparty.view.CourtOverview;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;

/**
 * The event that opens the court's own screen: every claim and party on the case and how they relate. Manage Cases
 * lists it for judges and court staff and sends them to the screen, which starts the event to read the case.
 *
 * <p>The screen only reads for now, so there is nothing to submit and a submission is refused. Steps for the court to
 * take from the screen would be submitted here.
 */
@Component
@Profile("!contract-test")
@ConditionalOnProperty(name = {"civil.decentralised.enabled", "multiparty.enabled"}, havingValue = "true")
@RequiredArgsConstructor
public class ReviewClaims implements CCDConfig<Map<String, Object>, CaseState, PlaceholderRole> {

    /** Nothing: the screen does not submit yet. */
    public record Request() {
    }

    public static final ExternalEventId<CourtOverview, Request> REVIEW_CLAIMS =
        ExternalEventId.of("ext:reviewClaims", CourtOverview.class, Request.class);

    private final MultipartyCaseService service;
    private final CaseUserResolver users;

    @Override
    public Set<String> caseTypeIds() {
        return Set.of(CASE_TYPE);
    }

    @Override
    public void configureDecentralised(DecentralisedConfigBuilder<Map<String, Object>, CaseState, PlaceholderRole> builder) {
        builder.externalEvent(REVIEW_CLAIMS, this::submit)
            .forAllStates()
            .name("Claims and parties")
            .onStart(this::start);
    }

    private ExternalStartResponse<CourtOverview> start(ExternalStartRequest start) {
        try {
            return ExternalStartResponse.started(service.overview(
                start.caseReference(), users.resolve(start.user().bearerToken()), LocalDateTime.now()));
        } catch (AccessDeniedOnCaseException e) {
            return ExternalStartResponse.rejected("Only a judge or court staff can open the court's view of this case");
        }
    }

    private ExternalSubmitResponse<CaseState> submit(ExternalSubmitRequest<Request> submit) {
        return ExternalSubmitResponse.rejected("There is nothing to save from this page");
    }
}
