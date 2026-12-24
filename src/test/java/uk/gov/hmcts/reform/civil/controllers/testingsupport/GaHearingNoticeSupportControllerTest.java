package uk.gov.hmcts.reform.civil.controllers.testingsupport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.handler.event.HearingNoticeSchedulerEventHandler;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingGetResponse;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingSubChannel;
import uk.gov.hmcts.reform.hmc.model.hearing.ListAssistCaseStatus;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class GaHearingNoticeSupportControllerTest {

    private static final String CASE_ID = "1798045062831556";

    @Mock
    private HearingNoticeSchedulerEventHandler handler;

    @InjectMocks
    private GaHearingNoticeSupportController controller;

    private HearingGetResponse captureHearing() {
        ArgumentCaptor<HearingGetResponse> captor = ArgumentCaptor.forClass(HearingGetResponse.class);
        verify(handler).processSuppliedHearing(eq("9999999999"), captor.capture());
        return captor.getValue();
    }

    @Test
    void shouldBuildAListedHearingForTheRequestedCase() {
        controller.triggerGaHearingNotice(CASE_ID, "9999999999", 30, "000000", "2027-02-14T10:30:00");

        HearingGetResponse hearing = captureHearing();
        assertThat(hearing.getCaseDetails().getCaseRef()).isEqualTo(CASE_ID);
        assertThat(hearing.getHearingResponse().getLaCaseStatus()).isEqualTo(ListAssistCaseStatus.LISTED);
        assertThat(hearing.getRequestDetails().getVersionNumber()).isEqualTo(1L);
    }

    @Test
    void shouldHonourTheRequestedStartTimeAndDuration() {
        controller.triggerGaHearingNotice(CASE_ID, "9999999999", 90, "000000", "2027-02-14T10:30:00");

        var day = captureHearing().getHearingResponse().getHearingDaySchedule().get(0);
        assertThat(day.getHearingStartDateTime()).isEqualTo(LocalDateTime.of(2027, 2, 14, 10, 30));
        assertThat(day.getHearingEndDateTime()).isEqualTo(LocalDateTime.of(2027, 2, 14, 12, 0));
    }

    @Test
    void shouldHonourTheRequestedVenueAndListAttendeesAsInPerson() {
        controller.triggerGaHearingNotice(CASE_ID, "9999999999", 30, "123456", "2027-02-14T10:30:00");

        var day = captureHearing().getHearingResponse().getHearingDaySchedule().get(0);
        assertThat(day.getHearingVenueId()).isEqualTo("123456");
        assertThat(day.getAttendees()).hasSize(1);
        assertThat(day.getAttendees().get(0).getHearingSubChannel()).isEqualTo(HearingSubChannel.INTER);
    }

    @Test
    void shouldDefaultToAFutureStartWhenNoneIsGiven() {
        controller.triggerGaHearingNotice(CASE_ID, "9999999999", 30, "000000", null);

        var day = captureHearing().getHearingResponse().getHearingDaySchedule().get(0);
        // The notice rejects a hearing date in the past, so the default must be ahead of now.
        assertThat(day.getHearingStartDateTime()).isAfter(LocalDateTime.now());
        assertThat(day.getHearingStartDateTime().getHour()).isEqualTo(10);
        assertThat(day.getHearingStartDateTime().getMinute()).isEqualTo(30);
    }

    @Test
    void shouldReportTheCaseAndHearingItRanFor() {
        var body = controller.triggerGaHearingNotice(CASE_ID, "4242424242", 30, "000000", "2027-02-14T10:30:00")
            .getBody();

        assertThat(body).contains(CASE_ID).contains("4242424242");
    }
}
