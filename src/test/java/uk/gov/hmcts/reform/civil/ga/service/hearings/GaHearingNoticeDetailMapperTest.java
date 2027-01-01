package uk.gov.hmcts.reform.civil.ga.service.hearings;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.enums.dq.GAHearingDuration;
import uk.gov.hmcts.reform.civil.ga.enums.GAJudicialHearingType;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAHearingNoticeApplication;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GeneralApplicationPbaDetails;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAHearingNoticeDetail;
import uk.gov.hmcts.reform.civil.referencedata.model.LocationRefData;
import uk.gov.hmcts.reform.civil.service.referencedata.LocationReferenceDataService;
import uk.gov.hmcts.reform.hmc.model.hearing.Attendees;
import uk.gov.hmcts.reform.hmc.model.hearing.CaseDetailsHearing;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingDaySchedule;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingDetails;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingGetResponse;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingResponse;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingSubChannel;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GaHearingNoticeDetailMapperTest {

    private static final String TOKEN = "bearer-token";
    private static final String SERVICE_ID = "AAA7";

    @Mock
    private LocationReferenceDataService locationRefDataService;

    @InjectMocks
    private GaHearingNoticeDetailMapper mapper;

    private HearingGetResponse hearing(LocalDateTime start, Integer duration, List<Attendees> attendees) {
        HearingDaySchedule day = new HearingDaySchedule();
        day.setHearingStartDateTime(start);
        day.setHearingEndDateTime(start == null ? null : start.plusMinutes(duration == null ? 0 : duration));
        day.setHearingVenueId("123456");
        day.setAttendees(attendees);

        HearingResponse response = new HearingResponse();
        response.setHearingDaySchedule(List.of(day));

        HearingDetails details = new HearingDetails();
        details.setDuration(duration);

        HearingGetResponse get = new HearingGetResponse();
        get.setHearingResponse(response);
        get.setHearingDetails(details);
        get.setCaseDetails(new CaseDetailsHearing());
        return get;
    }

    private Attendees attendee(HearingSubChannel channel) {
        Attendees a = new Attendees();
        a.setHearingSubChannel(channel);
        return a;
    }

    private void stubLocation() {
        LocationRefData location = new LocationRefData()
            .setSiteName("Birmingham Civil Justice Centre")
            .setCourtAddress("Priory Courts, 33 Bull Street")
            .setPostcode("B4 6DS");
        when(locationRefDataService.getCourtLocationsByEpimmsId(anyString(), anyString(), anyString()))
            .thenReturn(List.of(location));
    }

    @Test
    void shouldMapTheListedDateTimeAndLocation() {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 10, 30), 30, List.of(attendee(HearingSubChannel.INTER))),
            TOKEN, SERVICE_ID);

        assertThat(detail.getHearingDate()).isEqualTo(LocalDate.of(2027, 2, 14));
        assertThat(detail.getHearingTimeHourMinute()).isEqualTo("1030");
        assertThat(detail.getHearingLocation().getValue().getCode()).isEqualTo("123456");
        assertThat(detail.getHearingLocation().getValue().getLabel())
            .contains("Birmingham Civil Justice Centre").contains("B4 6DS");
    }

    @ParameterizedTest
    @CsvSource({"5,MINUTES_05", "10,MINUTES_10", "15,MINUTES_15", "20,MINUTES_20", "25,MINUTES_25",
        "30,MINUTES_30", "35,MINUTES_35", "40,MINUTES_40", "45,MINUTES_45", "50,MINUTES_50",
        "55,MINUTES_55", "60,HOUR_1", "120,HOURS_2"})
    void shouldMapAPresetDurationOntoTheFixedList(int minutes, GAHearingDuration expected) {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), minutes, List.of(attendee(HearingSubChannel.INTER))),
            TOKEN, SERVICE_ID);

        assertThat(detail.getHearingDuration()).isEqualTo(expected);
        assertThat(detail.getHearingDurationOther()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"90,1 hour 30 minutes", "75,1 hour 15 minutes", "180,3 hours", "200,3 hours 20 minutes", "7,7 minutes"})
    void shouldFallBackToOtherWhenTheDurationIsNotAPreset(int minutes, String expectedText) {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), minutes, List.of(attendee(HearingSubChannel.INTER))),
            TOKEN, SERVICE_ID);

        assertThat(detail.getHearingDuration()).isEqualTo(GAHearingDuration.OTHER);
        assertThat(detail.getHearingDurationOther()).isEqualTo(expectedText);
    }

    @Test
    void shouldReportOtherWhenTheScheduleHasNoEndTime() {
        stubLocation();
        HearingGetResponse response = hearing(LocalDateTime.of(2027, 2, 14, 9, 0), 30,
                                              List.of(attendee(HearingSubChannel.INTER)));
        response.getHearingResponse().getHearingDaySchedule().get(0).setHearingEndDateTime(null);

        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(response, TOKEN, SERVICE_ID);

        assertThat(detail.getHearingDuration()).isEqualTo(GAHearingDuration.OTHER);
        assertThat(detail.getHearingDurationOther()).isEqualTo("Not specified");
    }

    @Test
    void shouldReportOtherWhenHmcGivesNoDuration() {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), null, List.of(attendee(HearingSubChannel.INTER))),
            TOKEN, SERVICE_ID);

        assertThat(detail.getHearingDuration()).isEqualTo(GAHearingDuration.OTHER);
        assertThat(detail.getHearingDurationOther()).isEqualTo("Not specified");
    }

    @Test
    void shouldReportInPersonWhenAnyAttendeeIsInPerson() {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), 30,
                    List.of(attendee(HearingSubChannel.VIDTEAMS), attendee(HearingSubChannel.INTER))),
            TOKEN, SERVICE_ID);

        assertThat(detail.getChannel()).isEqualTo(GAJudicialHearingType.IN_PERSON);
    }

    @Test
    void shouldReportVideoWhenEveryAttendeeIsRemote() {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), 30,
                    List.of(attendee(HearingSubChannel.VIDCVP), attendee(HearingSubChannel.VIDTEAMS))),
            TOKEN, SERVICE_ID);

        assertThat(detail.getChannel()).isEqualTo(GAJudicialHearingType.VIDEO);
    }

    @Test
    void shouldReportTelephoneWhenAnAttendeeIsOnTheTelephoneAndNobodyIsInPerson() {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), 30,
                    List.of(attendee(HearingSubChannel.TELCVP), attendee(HearingSubChannel.VID))),
            TOKEN, SERVICE_ID);

        assertThat(detail.getChannel()).isEqualTo(GAJudicialHearingType.TELEPHONE);
    }

    @Test
    void shouldDefaultToInPersonWhenThereAreNoAttendees() {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), 30, null),
            TOKEN, SERVICE_ID);

        assertThat(detail.getChannel()).isEqualTo(GAJudicialHearingType.IN_PERSON);
    }

    @Test
    void shouldFailWhenReferenceDataHasNoMatchForTheVenue() {
        when(locationRefDataService.getCourtLocationsByEpimmsId(anyString(), anyString(), anyString()))
            .thenReturn(List.of());

        // The notice tells the parties where to attend. Leaving the location unset crashes
        // GaHearingFormGenerator, which dereferences it, so no notice is better than a broken run.
        assertThatThrownBy(() -> mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), 30, List.of(attendee(HearingSubChannel.INTER))),
            TOKEN, SERVICE_ID))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("No location reference data for HMC venue");
    }

    @Test
    void shouldFailWhenHmcSendsNoVenue() {
        HearingGetResponse response = hearing(LocalDateTime.of(2027, 2, 14, 9, 0), 30,
                                              List.of(attendee(HearingSubChannel.INTER)));
        response.getHearingResponse().getHearingDaySchedule().get(0).setHearingVenueId(null);

        assertThatThrownBy(() -> mapper.mapToHearingNoticeDetail(response, TOKEN, SERVICE_ID))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("no venue");
    }

    @Test
    void shouldTreatAnAttendeeWithNoSubChannelAsInPerson() {
        stubLocation();
        GAHearingNoticeDetail detail = mapper.mapToHearingNoticeDetail(
            hearing(LocalDateTime.of(2027, 2, 14, 9, 0), 30, List.of(attendee(null))),
            TOKEN, SERVICE_ID);

        assertThat(detail.getChannel()).isEqualTo(GAJudicialHearingType.IN_PERSON);
    }

    @Test
    void shouldFailWhenTheHearingHasNoListedStartDay() {
        assertThatThrownBy(() -> mapper.mapToHearingNoticeDetail(
            hearing(null, 30, List.of(attendee(HearingSubChannel.INTER))), TOKEN, SERVICE_ID))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("no listed start day");
    }

    @Test
    void shouldDateTheNoticeFromThePaymentDate_whenThereIsOne() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData();
        caseData.setGeneralAppPBADetails(new GeneralApplicationPbaDetails()
                                             .setPaymentSuccessfulDate(LocalDateTime.of(2026, 11, 3, 14, 0)));
        caseData.setGeneralAppSubmittedDateGAspec(LocalDateTime.of(2026, 10, 1, 9, 0));

        GAHearingNoticeApplication application = mapper.mapToHearingNoticeApplication(caseData);

        // Same precedence GeneralApplicationDraftGenerator uses, so the notice and the draft agree.
        assertThat(application.getHearingNoticeApplicationDate()).isEqualTo(LocalDate.of(2026, 11, 3));
    }

    @Test
    void shouldFallBackToTheSubmittedDate_whenThereIsNoPaymentDate() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData();
        caseData.setGeneralAppSubmittedDateGAspec(LocalDateTime.of(2026, 10, 1, 9, 0));

        GAHearingNoticeApplication application = mapper.mapToHearingNoticeApplication(caseData);

        assertThat(application.getHearingNoticeApplicationDate()).isEqualTo(LocalDate.of(2026, 10, 1));
    }

    @Test
    void shouldFallBackToTheSubmittedDate_whenThePbaDetailsHaveNoPaymentDate() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData();
        caseData.setGeneralAppPBADetails(new GeneralApplicationPbaDetails());
        caseData.setGeneralAppSubmittedDateGAspec(LocalDateTime.of(2026, 10, 1, 9, 0));

        GAHearingNoticeApplication application = mapper.mapToHearingNoticeApplication(caseData);

        assertThat(application.getHearingNoticeApplicationDate()).isEqualTo(LocalDate.of(2026, 10, 1));
    }

    @Test
    void shouldFailWhenTheApplicationHasNeitherDate() {
        GeneralApplicationCaseData caseData = new GeneralApplicationCaseData();

        // The notice renders this date, so a notice without it would reach the parties blank.
        assertThatThrownBy(() -> mapper.mapToHearingNoticeApplication(caseData))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("cannot date the hearing notice");
    }
}
