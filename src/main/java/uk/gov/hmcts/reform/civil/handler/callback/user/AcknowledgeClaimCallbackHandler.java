package uk.gov.hmcts.reform.civil.handler.callback.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.Callback;
import uk.gov.hmcts.reform.civil.callback.CallbackHandler;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.enums.CaseRole;
import uk.gov.hmcts.reform.civil.enums.MultiPartyScenario;
import uk.gov.hmcts.reform.civil.enums.ResponseIntention;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.SolicitorReferences;
import uk.gov.hmcts.reform.civil.service.CoreCaseUserService;
import uk.gov.hmcts.reform.civil.service.DeadlinesCalculator;
import uk.gov.hmcts.reform.civil.service.ExitSurveyContentService;
import uk.gov.hmcts.reform.civil.service.Time;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.service.flowstate.IStateFlowEngine;
import uk.gov.hmcts.reform.civil.validation.DateOfBirthValidator;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static java.lang.String.format;
import static java.util.Optional.ofNullable;
import static uk.gov.hmcts.reform.civil.callback.CallbackParams.Params.BEARER_TOKEN;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_START;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.MID;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.ACKNOWLEDGE_CLAIM;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORONE;
import static uk.gov.hmcts.reform.civil.enums.CaseRole.RESPONDENTSOLICITORTWO;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.ONE_V_ONE;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.ONE_V_TWO_ONE_LEGAL_REP;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.ONE_V_TWO_TWO_LEGAL_REP;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.TWO_V_ONE;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.getMultiPartyScenario;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.helpers.DateFormatHelper.DATE_TIME_AT;
import static uk.gov.hmcts.reform.civil.helpers.DateFormatHelper.formatLocalDateTime;
import static uk.gov.hmcts.reform.civil.service.flowstate.FlowFlag.TWO_RESPONDENT_REPRESENTATIVES;
import static uk.gov.hmcts.reform.civil.utils.CaseListSolicitorReferenceUtils.getAllDefendantSolicitorReferences;

@Service
@RequiredArgsConstructor
public class AcknowledgeClaimCallbackHandler extends CallbackHandler {

    private static final List<CaseEvent> EVENTS = Collections.singletonList(ACKNOWLEDGE_CLAIM);
    private static final String RESPONDENT2_DOCUMENT_GENERATION_USER = "userRespondent2";

    public static final String CONFIRMATION_SUMMARY = "<br />You need to respond to the claim before %s."
        + "%n%n[Download the Acknowledgement of Claim form](%s)";
    public static final String ERROR_DEFENDANT_RESPONSE_SUBMITTED =
        "Defendant acknowledgement has already been recorded";
    public static final String ERROR_RESPONSE_INTENTION_MISSING =
        "Select how %s intends to respond to the claim%s";

    private final ExitSurveyContentService exitSurveyContentService;
    private final DateOfBirthValidator dateOfBirthValidator;
    private final DeadlinesCalculator deadlinesCalculator;
    private final IStateFlowEngine stateFlowEngine;
    private final CoreCaseUserService coreCaseUserService;
    private final ObjectMapper objectMapper;
    private final Time time;
    private final UserService userService;

    @Override
    protected Map<String, Callback> callbacks() {
        return Map.of(
            callbackKey(ABOUT_TO_START), this::populateRespondentCopyObjects,
            callbackKey(MID, "confirm-details"), this::validateDateOfBirth,
            callbackKey(MID, "solicitor-reference"), this::populateSolicitorReferenceCopy,
            callbackKey(ABOUT_TO_SUBMIT), this::setNewResponseDeadline,
            callbackKey(SUBMITTED), this::buildConfirmation
        );
    }

    @Override
    public List<CaseEvent> handledEvents() {
        return EVENTS;
    }

    private CallbackResponse populateRespondentCopyObjects(CallbackParams callbackParams) {
        var caseData = callbackParams.getCaseData();
        caseData.setRespondent1Copy(caseData.getRespondent1());
        ofNullable(caseData.getRespondent2()).ifPresent(caseData::setRespondent2Copy);

        // Show an error message if the defendant tries to submit a response again ONE_V_TWO_TWO_LEGAL_REP
        if ((solicitorRepresentsOneOrBothRespondents(callbackParams, RESPONDENTSOLICITORONE)
            && caseData.getRespondent1AcknowledgeNotificationDate() != null)
            || (solicitorRepresentsRespondent2Only(callbackParams)
            && caseData.getRespondent2AcknowledgeNotificationDate() != null)) {
            return AboutToStartOrSubmitCallbackResponse.builder()
                .errors(List.of(ERROR_DEFENDANT_RESPONSE_SUBMITTED))
                .build();
        }

        MultiPartyScenario multiPartyScenario = getMultiPartyScenario(caseData);
        if ((List.of(ONE_V_ONE, TWO_V_ONE, ONE_V_TWO_ONE_LEGAL_REP).contains(multiPartyScenario))
            && caseData.getRespondent1AcknowledgeNotificationDate() != null) {
            return AboutToStartOrSubmitCallbackResponse.builder()
                .errors(List.of(ERROR_DEFENDANT_RESPONSE_SUBMITTED))
                .build();
        }

        var isRespondent1 = solicitorRepresentsRespondent2Only(callbackParams) ? NO : YES;
        caseData.setSolicitorReferencesCopy(caseData.getSolicitorReferences());
        caseData.setIsRespondent1(isRespondent1);
        return AboutToStartOrSubmitCallbackResponse.builder()
            .data(caseData.toMap(objectMapper))
            .build();
    }

    private CallbackResponse validateDateOfBirth(CallbackParams callbackParams) {
        List<String> errors = new ArrayList<>();
        ofNullable(callbackParams.getCaseData().getRespondent1())
            .ifPresent(party -> errors.addAll(dateOfBirthValidator.validate(party)));
        ofNullable(callbackParams.getCaseData().getRespondent2())
            .ifPresent(party -> errors.addAll(dateOfBirthValidator.validate(party)));
        return AboutToStartOrSubmitCallbackResponse.builder()
            .errors(errors)
            .build();
    }

    private CallbackResponse populateSolicitorReferenceCopy(CallbackParams callbackParams) {
        var caseData = callbackParams.getCaseData();
        caseData.setSolicitorReferencesCopy(caseData.getSolicitorReferences());
        return AboutToStartOrSubmitCallbackResponse.builder()
            .data(caseData.toMap(objectMapper))
            .build();
    }

    private CallbackResponse setNewResponseDeadline(CallbackParams callbackParams) {
        CaseData caseData = callbackParams.getCaseData();
        MultiPartyScenario multiPartyScenario = getMultiPartyScenario(caseData);
        boolean isRespondent2Solicitor = solicitorRepresentsRespondent2Only(callbackParams);

        List<String> errors = validateResponseIntentions(caseData, multiPartyScenario, isRespondent2Solicitor);
        if (!errors.isEmpty()) {
            return AboutToStartOrSubmitCallbackResponse.builder()
                .errors(errors)
                .build();
        }

        UserInfo userInfo = getAuthenticatedUserInfo(callbackParams);

        applyCopiedRespondentAddresses(caseData);
        setRespondent2DocumentGenerationUser(caseData, userInfo);

        LocalDateTime respondent1NewDeadline = ofNullable(caseData.getRespondent1ResponseDeadline())
            .map(deadlinesCalculator::plus14DaysDeadline)
            .orElse(null);
        LocalDateTime respondent2NewDeadline = ofNullable(caseData.getRespondent2ResponseDeadline())
            .map(deadlinesCalculator::plus14DaysDeadline)
            .orElse(null);

        // Each scenario owns a different acknowledgement/deadline update path.
        // Keep this switch aligned with getMultiPartyScenario(...) values to avoid partial updates.
        switch (multiPartyScenario) {
            case ONE_V_ONE, TWO_V_ONE -> applyOneVsOneOrTwoVsOneDeadlines(caseData, respondent1NewDeadline);
            case ONE_V_TWO_ONE_LEGAL_REP -> applyOneVsTwoSameRepDeadlines(caseData, respondent1NewDeadline);
            case ONE_V_TWO_TWO_LEGAL_REP -> applyOneVsTwoDifferentRepDeadlines(
                caseData, respondent1NewDeadline, respondent2NewDeadline, isRespondent2Solicitor
            );
            default -> throw new IllegalStateException("Unexpected value: " + multiPartyScenario);
        }

        applyCommonAcknowledgementFields(caseData);

        return AboutToStartOrSubmitCallbackResponse.builder()
            .data(caseData.toMap(objectMapper))
            .build();
    }

    /**
     * The ResponseIntention page is the only place the intention is mandatory, so an event restarted on a
     * later page can reach submit without it. Require the intentions that page would have asked for,
     * matching its field show conditions, so the acknowledgement document, email and robotics steps have them.
     */
    private List<String> validateResponseIntentions(CaseData caseData,
                                                    MultiPartyScenario multiPartyScenario,
                                                    boolean isRespondent2Solicitor) {
        List<String> errors = new ArrayList<>();
        switch (multiPartyScenario) {
            case ONE_V_TWO_ONE_LEGAL_REP -> {
                requireIntention(caseData.getRespondent1ClaimResponseIntentionType(), "Defendant 1", "", errors);
                requireIntention(caseData.getRespondent2ClaimResponseIntentionType(), "Defendant 2", "", errors);
            }
            case ONE_V_TWO_TWO_LEGAL_REP -> requireIntention(
                isRespondent2Solicitor
                    ? caseData.getRespondent2ClaimResponseIntentionType()
                    : caseData.getRespondent1ClaimResponseIntentionType(),
                "the defendant", "", errors
            );
            case TWO_V_ONE -> {
                requireIntention(caseData.getRespondent1ClaimResponseIntentionType(),
                                 "the defendant", " against Claimant 1", errors);
                requireIntention(caseData.getRespondent1ClaimResponseIntentionTypeApplicant2(),
                                 "the defendant", " against Claimant 2", errors);
            }
            default -> requireIntention(caseData.getRespondent1ClaimResponseIntentionType(),
                                        "the defendant", "", errors);
        }
        return errors;
    }

    private void requireIntention(ResponseIntention intention, String party, String against, List<String> errors) {
        if (intention == null) {
            errors.add(format(ERROR_RESPONSE_INTENTION_MISSING, party, against));
        }
    }

    private SubmittedCallbackResponse buildConfirmation(CallbackParams callbackParams) {
        CaseData caseData = callbackParams.getCaseData();

        boolean isRespondent1Solicitor = !RESPONDENT2_DOCUMENT_GENERATION_USER.equals(caseData.getRespondent2DocumentGeneration());
        LocalDateTime responseDeadline = isRespondent1Solicitor
            ? caseData.getRespondent1ResponseDeadline() : caseData.getRespondent2ResponseDeadline();

        String body = format(
            CONFIRMATION_SUMMARY,
            ofNullable(responseDeadline).map(rd -> formatLocalDateTime(rd, DATE_TIME_AT)).orElse("N/A"),
            format("/cases/case-details/%s#CaseDocuments", caseData.getCcdCaseReference()))
            + exitSurveyContentService.respondentSurvey();

        return SubmittedCallbackResponse.builder()
            .confirmationHeader(format(
                "# You have acknowledged the claim%n## Claim number: %s",
                caseData.getLegacyCaseReference()
            ))
            .confirmationBody(body)
            .build();
    }

    private void applyCopiedRespondentAddresses(CaseData caseData) {
        if (caseData.getRespondent1Copy() != null) {
            caseData.getRespondent1().setPrimaryAddress(caseData.getRespondent1Copy().getPrimaryAddress());
        }
        if (caseData.getRespondent2() != null && caseData.getRespondent2Copy() != null) {
            caseData.getRespondent2().setPrimaryAddress(caseData.getRespondent2Copy().getPrimaryAddress());
        }
    }

    private void setRespondent2DocumentGenerationUser(CaseData caseData, UserInfo userInfo) {
        caseData.setRespondent2DocumentGeneration(null);
        if (solicitorHasCaseRole(caseData, userInfo, RESPONDENTSOLICITORTWO)
            && !solicitorHasCaseRole(caseData, userInfo, RESPONDENTSOLICITORONE)) {
            caseData.setRespondent2DocumentGeneration(RESPONDENT2_DOCUMENT_GENERATION_USER);
        }
    }

    private void applyOneVsOneOrTwoVsOneDeadlines(CaseData caseData, LocalDateTime newDeadline) {
        caseData.setRespondent1AcknowledgeNotificationDate(time.now());
        caseData.setRespondent1ResponseDeadline(newDeadline);
        caseData.setRespondent1(caseData.getRespondent1());
        caseData.setRespondent1Copy(null);
    }

    private void applyOneVsTwoSameRepDeadlines(CaseData caseData, LocalDateTime newDeadline) {
        caseData.setRespondent1AcknowledgeNotificationDate(time.now());
        caseData.setRespondent2AcknowledgeNotificationDate(time.now());
        caseData.setRespondent1ResponseDeadline(newDeadline);
        caseData.setRespondent2ResponseDeadline(newDeadline);
        caseData.setRespondent1(caseData.getRespondent1());
        caseData.setRespondent2(caseData.getRespondent2());
        caseData.setRespondent1Copy(null);
        caseData.setRespondent2Copy(null);
    }

    private void applyOneVsTwoDifferentRepDeadlines(CaseData caseData,
                                                    LocalDateTime respondent1NewDeadline,
                                                    LocalDateTime respondent2NewDeadline,
                                                    boolean isRespondent2Solicitor) {
        // In 1v2 with different reps, only the submitting solicitor's side is acknowledged here.
        if (!isRespondent2Solicitor) {
            caseData.setRespondent1AcknowledgeNotificationDate(time.now());
            caseData.setRespondent1ResponseDeadline(respondent1NewDeadline);
            caseData.setRespondent1(caseData.getRespondent1());
            caseData.setRespondent2(caseData.getRespondent2Copy());
        } else {
            caseData.setRespondent2AcknowledgeNotificationDate(time.now());
            caseData.setRespondent2ResponseDeadline(respondent2NewDeadline);
            caseData.setRespondent2(caseData.getRespondent2());
        }
        caseData.setSolicitorReferences(caseData.getSolicitorReferencesCopy());
        caseData.setRespondent1Copy(null);
        caseData.setRespondent2Copy(null);
        caseData.setIsRespondent1(null);
    }

    private void applyCommonAcknowledgementFields(CaseData caseData) {
        caseData.setBusinessProcess(BusinessProcess.ready(ACKNOWLEDGE_CLAIM));
        caseData.setSolicitorReferencesCopy(null);

        LocalDateTime respondent1Deadline = caseData.getRespondent1ResponseDeadline();
        LocalDateTime respondent2Deadline = caseData.getRespondent2ResponseDeadline();

        // 1v2 different reps can produce two active response deadlines; use the earlier one as the nextDeadline.
        if (getMultiPartyScenario(caseData) == MultiPartyScenario.ONE_V_TWO_TWO_LEGAL_REP) {
            List<LocalDateTime> deadlines = Stream.of(respondent1Deadline, respondent2Deadline)
                .filter(Objects::nonNull)
                .toList();
            if (!deadlines.isEmpty()) {
                caseData.setNextDeadline(deadlinesCalculator.nextDeadline(deadlines).toLocalDate());
            }
            caseData.setCaseListDisplayDefendantSolicitorReferences(getAllDefendantSolicitorReferences(
                ofNullable(caseData.getSolicitorReferences()).map(SolicitorReferences::getRespondentSolicitor1Reference).orElse(null),
                caseData.getRespondentSolicitor2Reference()));
        } else {
            // Other scenarios have one effective respondent deadline at this stage.
            LocalDateTime effectiveDeadline = ofNullable(respondent1Deadline).orElse(respondent2Deadline);
            if (effectiveDeadline != null) {
                caseData.setNextDeadline(effectiveDeadline.toLocalDate());
            }
            caseData.setCaseListDisplayDefendantSolicitorReferences(getAllDefendantSolicitorReferences(caseData));
        }
    }

    private boolean solicitorRepresentsOneOrBothRespondents(CallbackParams callbackParams, CaseRole caseRole) {
        CaseData caseData = callbackParams.getCaseData();
        UserInfo userInfo = getAuthenticatedUserInfo(callbackParams);
        return stateFlowEngine.evaluate(caseData).isFlagSet(TWO_RESPONDENT_REPRESENTATIVES)
            && solicitorHasCaseRole(caseData, userInfo, caseRole);
    }

    private boolean solicitorRepresentsRespondent2Only(CallbackParams callbackParams) {
        CaseData caseData = callbackParams.getCaseData();
        if (getMultiPartyScenario(caseData) != ONE_V_TWO_TWO_LEGAL_REP) {
            return false;
        }

        UserInfo userInfo = getAuthenticatedUserInfo(callbackParams);
        if (userInfo == null) {
            return false;
        }

        return solicitorHasCaseRole(caseData, userInfo, RESPONDENTSOLICITORTWO)
            && !solicitorHasCaseRole(caseData, userInfo, RESPONDENTSOLICITORONE);
    }

    private boolean solicitorHasCaseRole(CaseData caseData, UserInfo userInfo, CaseRole caseRole) {
        return coreCaseUserService.userHasCaseRole(
            caseData.getCcdCaseReference().toString(),
            userInfo.getUid(),
            caseRole
        );
    }

    private UserInfo getAuthenticatedUserInfo(CallbackParams callbackParams) {
        return userService.getUserInfo(callbackParams.getParams().get(BEARER_TOKEN).toString());
    }

}
