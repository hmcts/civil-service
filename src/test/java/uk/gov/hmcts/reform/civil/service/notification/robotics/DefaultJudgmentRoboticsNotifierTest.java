package uk.gov.hmcts.reform.civil.service.notification.robotics;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.enums.CaseCategory;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.breathing.BreathingSpaceInfo;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.robotics.RoboticsNotificationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class DefaultJudgmentRoboticsNotifierTest {

    @Mock
    private RoboticsNotificationService roboticsNotificationService;

    @InjectMocks
    DefaultJudgmentRoboticsNotifier defaultJudgmentRoboticsNotifier;

    @Test
    void shouldNotifyDefaultJudgementLip_whenCaseSpec() {
        CaseData data = CaseDataBuilder.builder()
            .caseAccessCategory(CaseCategory.SPEC_CLAIM)
            .respondent1Represented(YesOrNo.NO)
            .build();

        defaultJudgmentRoboticsNotifier.sendNotifications(data, false, "auth");

        verify(roboticsNotificationService).notifyJudgementLip(any(), any());
    }

    @Test
    void shouldNotNotifyDefaultJudgementLip_whenCaseNotSpec() {
        CaseData data = CaseDataBuilder.builder()
            .caseAccessCategory(CaseCategory.UNSPEC_CLAIM)
            .respondent1Represented(YesOrNo.YES)
            .build();

        defaultJudgmentRoboticsNotifier.sendNotifications(data, false, "auth");

        verify(roboticsNotificationService).notifyRobotics(any(), anyBoolean(), any());
    }

    @Test
    void shouldOmitBreathingSpace_whenNotifyRobotics() {
        CaseData data = CaseDataBuilder.builder()
            .caseAccessCategory(CaseCategory.UNSPEC_CLAIM)
            .respondent1Represented(YesOrNo.YES)
            .build()
            .toBuilder()
            .breathing(new BreathingSpaceInfo())
            .build();

        defaultJudgmentRoboticsNotifier.notifyRobotics(data, "auth");

        verify(roboticsNotificationService).notifyRobotics(
            argThat(caseData -> caseData.getBreathing() == null),
            eq(false),
            eq("auth")
        );
        assertThat(data.getBreathing()).isNotNull();
    }

}
