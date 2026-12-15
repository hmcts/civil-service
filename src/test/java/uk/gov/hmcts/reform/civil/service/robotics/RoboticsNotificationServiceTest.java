package uk.gov.hmcts.reform.civil.service.robotics;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.reform.authorisation.generators.AuthTokenGenerator;
import uk.gov.hmcts.reform.civil.config.PrdAdminUserConfiguration;
import uk.gov.hmcts.reform.civil.config.properties.robotics.RoboticsEmailConfiguration;
import uk.gov.hmcts.reform.civil.enums.DJPaymentTypeSelection;
import uk.gov.hmcts.reform.civil.enums.ResponseIntention;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CCJPaymentDetails;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Address;
import uk.gov.hmcts.reform.civil.model.Party;
import uk.gov.hmcts.reform.civil.model.dq.Respondent1DQ;
import uk.gov.hmcts.reform.civil.model.robotics.Event;
import uk.gov.hmcts.reform.civil.model.robotics.EventHistory;
import uk.gov.hmcts.reform.civil.model.robotics.RoboticsAddress;
import uk.gov.hmcts.reform.civil.model.robotics.RoboticsAddresses;
import uk.gov.hmcts.reform.civil.model.robotics.LitigiousParty;
import uk.gov.hmcts.reform.civil.model.robotics.RoboticsCaseDataSpec;
import uk.gov.hmcts.reform.civil.model.robotics.RoboticsCaseData;
import uk.gov.hmcts.reform.civil.service.robotics.exception.JsonSchemaValidationException;
import uk.gov.hmcts.reform.civil.prd.client.OrganisationApi;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.postcode.PostcodeLookupService;
import uk.gov.hmcts.reform.civil.sendgrid.EmailData;
import uk.gov.hmcts.reform.civil.sendgrid.SendGridClient;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.OrganisationService;
import uk.gov.hmcts.reform.civil.service.Time;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.service.flowstate.FlowState;
import uk.gov.hmcts.reform.civil.service.flowstate.SimpleStateFlowEngine;
import uk.gov.hmcts.reform.civil.service.flowstate.TransitionsTestConfiguration;
import uk.gov.hmcts.reform.civil.service.referencedata.LocationReferenceDataService;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.AddressLinesMapper;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.EventHistoryMapper;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.EventHistorySequencer;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.RoboticsAddressMapper;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.RoboticsDataMapperForUnspec;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.RoboticsDataMapperForSpec;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.RoboticsPostcodeMapper;
import uk.gov.hmcts.reform.civil.stateflow.simplegrammar.SimpleStateFlowBuilder;
import uk.gov.hmcts.reform.civil.utils.LocationRefDataUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static java.lang.String.format;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.enums.CaseCategory.SPEC_CLAIM;
import static uk.gov.hmcts.reform.civil.enums.MultiPartyScenario.isMultiPartyScenario;
import static uk.gov.hmcts.reform.civil.enums.RespondentResponseType.FULL_DEFENCE;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;

@ExtendWith(SpringExtension.class)
@SpringBootTest(
    classes = {
        RoboticsEmailConfiguration.class,
        RoboticsNotificationService.class,
        Jackson2AutoConfiguration.class,
        CaseDetailsConverter.class,
        SimpleStateFlowEngine.class,
        SimpleStateFlowBuilder.class,
        TransitionsTestConfiguration.class,
        EventHistorySequencer.class,
        EventHistoryMapper.class,
        RoboticsDataMapperForUnspec.class,
        RoboticsAddressMapper.class,
        AddressLinesMapper.class,
        RoboticsPostcodeMapper.class,
        OrganisationService.class,
        RoboticsNotificationServiceTest.RoboticsStrategyTestConfiguration.class
    },
    properties = {
        "sendgrid.api-key:some-key",
        "robotics.notification.sender:no-reply@exaple.com",
        "robotics.notification.recipient:multipartyrecipient@example.com",
        "robotics.notification.specRecipient:multipartyrecipient@example.com",
        "robotics.notification.multipartyrecipient:multipartyrecipient@example.com",
        "robotics.notitfication.lipJRecipient:lipJ@example.com"
    }
)
class RoboticsNotificationServiceTest {

    @Configuration
    @ComponentScan(basePackages = {
        "uk.gov.hmcts.reform.civil.service.robotics.strategy",
        "uk.gov.hmcts.reform.civil.service.robotics.support"
    })
    static class RoboticsStrategyTestConfiguration {
        // Test-only configuration to register strategy/support beans for EventHistoryMapper.
    }

    @Autowired
    RoboticsNotificationService service;
    @Autowired
    RoboticsEmailConfiguration emailConfiguration;
    @Autowired
    RoboticsDataMapperForUnspec roboticsDataMapper;
    @MockitoBean
    FeatureToggleService featureToggleService;
    @MockitoBean
    PostcodeLookupService postcodeLookupService;
    @MockitoBean
    JsonSchemaValidationService schemaValidationService;

    @Captor
    private ArgumentCaptor<EmailData> emailDataArgumentCaptor;
    private static final String BEARER_TOKEN = "Bearer Token";
    @MockitoBean
    SendGridClient sendGridClient;
    @MockitoBean
    OrganisationApi organisationApi;
    @MockitoBean
    AuthTokenGenerator authTokenGenerator;
    @MockitoBean
    UserService userService;
    @MockitoBean
    PrdAdminUserConfiguration userConfig;
    @MockitoBean
    RoboticsDataMapperForSpec roboticsDataMapperForSpec;
    @MockitoBean
    private Time time;
    @MockitoBean
    LocationReferenceDataService locationRefDataService;
    @MockitoBean
    LocationRefDataUtil locationRefDataUtil;

    LocalDateTime localDateTime;

    @BeforeEach
    void setup() {
        when(postcodeLookupService.findCountryForPostcode(anyString())).thenReturn(Optional.of("England"));
        localDateTime = LocalDateTime.of(2020, 8, 1, 12, 0, 0);
        when(time.now()).thenReturn(localDateTime);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void invalidFinalPayloadPreventsEmail(boolean specified) {
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        var unspecMapper = mock(RoboticsDataMapperForUnspec.class);
        if (specified) {
            caseData.setCaseAccessCategory(SPEC_CLAIM);
            when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN))
                .thenReturn(new RoboticsCaseDataSpec());
        } else {
            caseData.setCaseAccessCategory(uk.gov.hmcts.reform.civil.enums.CaseCategory.UNSPEC_CLAIM);
            when(unspecMapper.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(new RoboticsCaseData());
        }
        var sender = new RoboticsNotificationService(sendGridClient, emailConfiguration, unspecMapper,
            roboticsDataMapperForSpec, featureToggleService, new RoboticsPostcodeMapper(postcodeLookupService),
            new JsonSchemaValidationService());

        var error = assertThrows(JsonSchemaValidationException.class,
                                 () -> sender.notifyRobotics(caseData, false, BEARER_TOKEN));

        assertThat(error.getMessage()).isEqualTo("Invalid RPA Json payload for " + caseData.getLegacyCaseReference());
        org.mockito.Mockito.verifyNoInteractions(sendGridClient);
    }

    @Test
    @SneakyThrows
    void shouldSendNotificationEmail_whenCaseDataIsProvided() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        if (caseData.getRespondent2OrgRegistered() != null
            && caseData.getRespondent2Represented() == null) {
            caseData.setRespondent2Represented(YES);
        }

        // When
        service.notifyRobotics(caseData, false, BEARER_TOKEN);

        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String fileName = format("CaseData_%s.json", reference);
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("Robotics case data for %s", reference);

        // Then
        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getRecipient());
        assertThat(capturedEmailData.getAttachments()).hasSize(1);
        assertThat(capturedEmailData.getAttachments())
            .extracting("filename", "contentType")
            .containsExactlyInAnyOrder(tuple(fileName, "application/json"));
    }

    @Test
    @SneakyThrows
    void shouldSendNotificationEmailLRSpec_whenCaseDataIsProvided() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent1Represented(YES);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        if (caseData.getRespondent2OrgRegistered() != null
            && caseData.getRespondent2Represented() == null) {
            caseData.setRespondent2Represented(YES);
        }
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                .miscellaneous(eventBuilder()
                    .eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build())
                .build())
            .build();
        var overseasAddress = new RoboticsAddress()
            .setAddressLine1("10 High Street").setAddressLine2("Edinburgh")
            .setAddressLine3("Midlothian").setPostCode("EH1 1AA");
        build.setLitigiousParties(List.of(new LitigiousParty()
            .setAddresses(new RoboticsAddresses()
                .setContactAddress(overseasAddress))));
        when(postcodeLookupService.findCountryForPostcode("EH11AA")).thenReturn(Optional.of("Scotland"));
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        // When
        service.notifyRobotics(caseData, false, BEARER_TOKEN);

        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        try (var input = capturedEmailData.getAttachments().get(0).getData().getInputStream()) {
            var payload = new ObjectMapper().readTree(input);
            assertThat(payload.at("/litigiousParties/0/addresses/contactAddress/postCode").isNull()).isTrue();
            assertThat(payload.at("/litigiousParties/0/addresses/contactAddress/addressLine3").asText())
                .isEqualTo("Midlothian - EH1 1AA");
        }
        String reference = caseData.getLegacyCaseReference();
        String fileName = format("CaseData_%s.json", reference);
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LR v LR Case Data for %s", reference);

        // Then
        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getRecipient());
        assertThat(capturedEmailData.getAttachments()).hasSize(1);
        assertThat(capturedEmailData.getAttachments())
            .extracting("filename", "contentType")
            .containsExactlyInAnyOrder(tuple(fileName, "application/json"));
    }

    @Test
    void shouldThrowNullPointerException_whenCaseDataIsNull() {

        assertThrows(NullPointerException.class, () ->
            service.notifyRobotics(null, true, BEARER_TOKEN));
    }

    @Test
    void shouldReturnNullTriggerReason_whenEventHistoryHasNoDatedEvents() {
        EventHistory eventHistory = new EventHistory()
            .setDirectionsQuestionnaireFiled(List.of(new Event()));

        assertThat(RoboticsNotificationService.findLatestEventTriggerReason(eventHistory)).isNull();
        assertThat(RoboticsNotificationService.findLatestEventTriggerReason(new EventHistory())).isNull();
    }

    @Test
    @SneakyThrows
    void shouldSendNotificationEmailForMultiParty_whenCaseDataIsProvided() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent2(createIndividualRespondent());
        caseData.setAddRespondent2(YES);
        caseData.setRespondent2SameLegalRepresentative(NO);
        if (caseData.getRespondent2OrgRegistered() != null
            && caseData.getRespondent2Represented() == null) {
            caseData.setRespondent2Represented(YES);
        }

        // When
        service.notifyRobotics(caseData, isMultiPartyScenario(caseData), BEARER_TOKEN);

        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String fileName = format("CaseData_%s.json", reference);
        String message = format(
            "Multiparty claim data for %s - %s", reference, caseData.getCcdState()
        );
        String subject = format("Multiparty claim data for %s - %s - %s", reference, caseData.getCcdState(),
            "Claim details notified.");

        // Then
        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getAttachments()).hasSize(1);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getRecipient());
        assertThat(capturedEmailData.getAttachments())
            .extracting("filename", "contentType")
            .containsExactlyInAnyOrder(tuple(fileName, "application/json"));
    }

    @Test
    @SneakyThrows
    void shouldSendNotificationEmailForMultiPartySpec_whenCaseDataIsProvided() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        caseData.setRespondent2(createIndividualRespondent());
        caseData.setAddRespondent2(YES);
        caseData.setRespondent2SameLegalRepresentative(NO);

        String lastEventText = "event text";
        RoboticsCaseDataSpec roboticsCaseData = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder().miscellaneous(
                eventBuilder().eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build()
            ).build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(roboticsCaseData);

        boolean multiPartyScenario = isMultiPartyScenario(caseData);

        // When
        service.notifyRobotics(caseData, multiPartyScenario, BEARER_TOKEN);

        verify(roboticsDataMapperForSpec).toRoboticsCaseData(caseData, BEARER_TOKEN);
        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String message = format("Multiparty claim data for %s - %s", reference, caseData.getCcdState());
        String subject = format("Multiparty LR v LR Case Data for %s - %s - %s", reference, caseData.getCcdState(),
            lastEventText);

        // Then
        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getRecipient());
    }

    @Test
    @SneakyThrows
    void shouldSendNotificationEmailForMultiPartyWithMiscellaneousMsg_whenCaseDataIsProvided() {
        // Given
        CaseData caseData = CaseDataBuilder.builder()
            .multiPartyClaimOneDefendantSolicitor()
            .atState(FlowState.Main.FULL_DEFENCE)
            .respondent2Responds1v2SameSol(FULL_DEFENCE)
            .respondentResponseIsSame(YES)
            .respondent1DQ(new Respondent1DQ())
            .respondent2ClaimResponseIntentionType(ResponseIntention.FULL_DEFENCE)
            .build();
        if (caseData.getRespondent2OrgRegistered() != null
            && caseData.getRespondent2Represented() == null) {
            caseData.setRespondent2Represented(YES);
        }

        // When
        service.notifyRobotics(caseData, isMultiPartyScenario(caseData), BEARER_TOKEN);

        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String fileName = format("CaseData_%s.json", reference);
        String message = format(
            "Multiparty claim data for %s - %s", reference, caseData.getCcdState()
        );
        String subject = format("Multiparty claim data for %s - %s - %s", reference, caseData.getCcdState(),
            "[1 of 2 - 2020-08-01] Defendant: Mr. John Rambo has responded: "
                + "FULL_DEFENCE; preferredCourtCode: ; stayClaim: false");

        // Then
        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getAttachments()).hasSize(1);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getRecipient());
        assertThat(capturedEmailData.getAttachments())
            .extracting("filename", "contentType")
            .containsExactlyInAnyOrder(tuple(fileName, "application/json"));
    }

    @Test
    void shouldSendNotificationEmailForLRvsLiP_whenCaseDataIsProvided() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent1Represented(NO);
        caseData.setCaseAccessCategory(SPEC_CLAIM);

        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                .miscellaneous(eventBuilder()
                    .eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build())
                .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        // When
        service.notifyRobotics(caseData, false, BEARER_TOKEN);

        // Then
        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String fileName = format("CaseData_%s.json", reference);
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LR v LiP Case Data for %s", reference);

        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getRecipient());
        assertThat(capturedEmailData.getAttachments()).hasSize(1);
        assertThat(capturedEmailData.getAttachments())
            .extracting("filename", "contentType")
            .containsExactlyInAnyOrder(tuple(fileName, "application/json"));
    }

    @Test
    void shouldNotifyJudgementLiP_whenLipDefendant() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent1Represented(NO);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                .miscellaneous(eventBuilder()
                    .eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build())
                .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        //When
        service.notifyJudgementLip(caseData, BEARER_TOKEN);

        //Then
        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LR v LiP Case Data for %s", reference);

        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getLipJRecipient());
    }

    @Test
    void shouldNotifyDefaultJudgementLiP_whenLipDefendant() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent1Represented(NO);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        caseData.setPaymentTypeSelection(DJPaymentTypeSelection.SET_DATE);
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                .miscellaneous(eventBuilder()
                    .eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build())
                .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        //When
        service.notifyJudgementLip(caseData, BEARER_TOKEN);

        //Then
        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LR v LiP Default Judgement Case Data for %s", reference);

        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getLipJRecipient());
    }

    @Test
    void shouldNotifyJudgementByAdmissionLiP_whenLipDefendant() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent1Represented(NO);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        caseData.setCcjPaymentDetails(ccjPaymentDetailsBuilder().ccjPaymentPaidSomeOption().build());
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                .miscellaneous(eventBuilder()
                    .eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build())
                .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        //When
        service.notifyJudgementLip(caseData, BEARER_TOKEN);

        //Then
        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LR v LiP Judgement by Admission Case Data for %s", reference);

        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getLipJRecipient());
    }

    @Test
    void shouldNotifyJudgementLiP_whenLipVsLip() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent1Represented(NO);
        caseData.setApplicant1Represented(NO);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                .miscellaneous(eventBuilder()
                    .eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build())
                .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        //When
        service.notifyJudgementLip(caseData, BEARER_TOKEN);

        //Then
        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LiP v LiP Case Data for %s", reference);

        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getLipJRecipient());
    }

    @ParameterizedTest
    @CsvSource({"DEFAULT_JUDGEMENT_SPEC", "DEFAULT_JUDGEMENT_NON_DIVERGENT_SPEC"})
    void shouldNotifyDefaultJudgementLiP_whenLipVsLip(String camundaEvent) {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent1Represented(NO);
        caseData.setApplicant1Represented(NO);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        caseData.setPaymentTypeSelection(DJPaymentTypeSelection.SET_DATE);
        caseData.setBusinessProcess(businessProcessBuilder()
            .camundaEvent(camundaEvent)
            .build());
        when(featureToggleService.isJOLiveFeedActive()).thenReturn(true);
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                .miscellaneous(eventBuilder()
                    .eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build())
                .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        //When
        service.notifyJudgementLip(caseData, BEARER_TOKEN);

        //Then
        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LiP v LiP Default Judgement Case Data for %s", reference);

        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getLipJRecipient());
    }

    @Test
    void shouldNotifyJudgementByAdmissionLiP_whenLipVsLip() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        caseData.setRespondent1Represented(NO);
        caseData.setApplicant1Represented(NO);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        caseData.setCcjPaymentDetails(ccjPaymentDetailsBuilder().ccjPaymentPaidSomeOption().build());
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                .miscellaneous(eventBuilder()
                    .eventDetailsText(lastEventText)
                    .dateReceived(LocalDateTime.now())
                    .build())
                .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        //When
        service.notifyJudgementLip(caseData, BEARER_TOKEN);

        //Then
        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LiP v LiP Judgement by Admission Case Data for %s", reference);

        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getLipJRecipient());
    }

    @Test
    @SneakyThrows
    void shouldSendNotificationEmailWithLipVLrSubjectLine() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();

        caseData.setApplicant1Represented(NO);
        caseData.setRespondent1Represented(YES);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                        .miscellaneous(eventBuilder()
                                           .eventDetailsText(lastEventText)
                                           .dateReceived(LocalDateTime.now())
                                           .build())
                        .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        // When
        service.notifyRobotics(caseData, false, BEARER_TOKEN);

        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String fileName = format("CaseData_%s.json", reference);
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LIP v LR Case Data for %s", reference);

        // Then
        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getRecipient());
        assertThat(capturedEmailData.getAttachments()).hasSize(1);
        assertThat(capturedEmailData.getAttachments())
            .extracting("filename", "contentType")
            .containsExactlyInAnyOrder(tuple(fileName, "application/json"));
    }

    @Test
    @SneakyThrows
    void shouldSendNotificationEmailWithLipVLrDefaultJudgementSubjectLine() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();

        caseData.setApplicant1Represented(NO);
        caseData.setRespondent1Represented(YES);
        caseData.setCaseAccessCategory(SPEC_CLAIM);
        caseData.setPaymentTypeSelection(DJPaymentTypeSelection.IMMEDIATELY);
        String lastEventText = "event text";
        RoboticsCaseDataSpec build = roboticsCaseDataSpecBuilder()
            .events(eventHistoryBuilder()
                        .miscellaneous(eventBuilder()
                                           .eventDetailsText(lastEventText)
                                           .dateReceived(LocalDateTime.now())
                                           .build())
                        .build())
            .build();
        when(roboticsDataMapperForSpec.toRoboticsCaseData(caseData, BEARER_TOKEN)).thenReturn(build);

        // When
        service.notifyRobotics(caseData, false, BEARER_TOKEN);

        verify(sendGridClient).sendEmail(eq(emailConfiguration.getSender()), emailDataArgumentCaptor.capture());

        EmailData capturedEmailData = emailDataArgumentCaptor.getValue();
        String reference = caseData.getLegacyCaseReference();
        String fileName = format("CaseData_%s.json", reference);
        String message = format("Robotics case data JSON is attached for %s", reference);
        String subject = format("LIP v LR Default Judgment Case Data for %s", reference);

        // Then
        assertThat(capturedEmailData.getSubject()).isEqualTo(subject);
        assertThat(capturedEmailData.getMessage()).isEqualTo(message);
        assertThat(capturedEmailData.getTo()).isEqualTo(emailConfiguration.getRecipient());
        assertThat(capturedEmailData.getAttachments()).hasSize(1);
        assertThat(capturedEmailData.getAttachments())
            .extracting("filename", "contentType")
            .containsExactlyInAnyOrder(tuple(fileName, "application/json"));
    }

    private Party createIndividualRespondent() {
        Party party = new Party();
        party.setType(Party.Type.INDIVIDUAL);
        party.setIndividualTitle("Mr.");
        party.setIndividualFirstName("John");
        party.setIndividualLastName("Rambo");
        party.setIndividualDateOfBirth(LocalDate.now().minusYears(30));
        party.setPartyName("Mr. John Rambo");
        Address address = new Address();
        address.setAddressLine1("1 Example Street");
        address.setPostCode("AB1 1AB");
        party.setPrimaryAddress(address);
        party.setPartyPhone("01234 567890");
        party.setPartyEmail("john.rambo@example.com");
        return party;
    }

    private static RoboticsCaseDataSpecBuilder roboticsCaseDataSpecBuilder() {
        return new RoboticsCaseDataSpecBuilder();
    }

    private static EventHistoryBuilder eventHistoryBuilder() {
        return new EventHistoryBuilder();
    }

    private static EventBuilder eventBuilder() {
        return new EventBuilder();
    }

    private static CcjPaymentDetailsBuilder ccjPaymentDetailsBuilder() {
        return new CcjPaymentDetailsBuilder();
    }

    private static BusinessProcessBuilder businessProcessBuilder() {
        return new BusinessProcessBuilder();
    }

    private static final class RoboticsCaseDataSpecBuilder {
        private final RoboticsCaseDataSpec roboticsCaseDataSpec = new RoboticsCaseDataSpec();

        private RoboticsCaseDataSpecBuilder events(EventHistory events) {
            roboticsCaseDataSpec.setEvents(events);
            return this;
        }

        private RoboticsCaseDataSpec build() {
            return roboticsCaseDataSpec;
        }
    }

    private static final class EventHistoryBuilder {
        private final EventHistory eventHistory = new EventHistory();

        private EventHistoryBuilder miscellaneous(Event event) {
            eventHistory.setMiscellaneous(List.of(event));
            return this;
        }

        private EventHistory build() {
            return eventHistory;
        }
    }

    private static final class EventBuilder {
        private final Event event = new Event();

        private EventBuilder eventDetailsText(String value) {
            event.setEventDetailsText(value);
            return this;
        }

        private EventBuilder dateReceived(LocalDateTime value) {
            event.setDateReceived(value);
            return this;
        }

        private Event build() {
            return event;
        }
    }

    private static final class CcjPaymentDetailsBuilder {
        private final CCJPaymentDetails ccjPaymentDetails = new CCJPaymentDetails();

        private CcjPaymentDetailsBuilder ccjPaymentPaidSomeOption() {
            ccjPaymentDetails.setCcjPaymentPaidSomeOption(uk.gov.hmcts.reform.civil.enums.YesOrNo.YES);
            return this;
        }

        private CCJPaymentDetails build() {
            return ccjPaymentDetails;
        }
    }

    private static final class BusinessProcessBuilder {
        private final BusinessProcess businessProcess = new BusinessProcess();

        private BusinessProcessBuilder camundaEvent(String value) {
            businessProcess.setCamundaEvent(value);
            return this;
        }

        private BusinessProcess build() {
            return businessProcess;
        }
    }
}
