package uk.gov.hmcts.reform.civil.ga.service.hearings;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.enums.dq.GAHearingDuration;
import uk.gov.hmcts.reform.civil.ga.enums.GAJudicialHearingType;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.model.common.DynamicList;
import uk.gov.hmcts.reform.civil.model.common.DynamicListElement;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAHearingNoticeApplication;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GeneralApplicationPbaDetails;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAHearingNoticeDetail;
import uk.gov.hmcts.reform.civil.service.referencedata.LocationReferenceDataService;
import uk.gov.hmcts.reform.civil.referencedata.model.LocationRefData;
import uk.gov.hmcts.reform.civil.utils.HmcDataUtils;
import uk.gov.hmcts.reform.hmc.model.hearing.Attendees;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingDaySchedule;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingSubChannel;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingGetResponse;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Build the general application hearing notice detail from an HMC hearing response.
 *
 * <p>On the existing manual route a Listing Officer types these values into ExUI before raising
 * HEARING_SCHEDULED_GA. When the hearing is listed in List Assist instead, the same values have to
 * come off the HMC response, because the notice template reads them from
 * <code>gaHearingNoticeDetail</code> and renders blanks without them. See DTSCCI-7333.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GaHearingNoticeDetailMapper {

    private static final DateTimeFormatter HOUR_MINUTE = DateTimeFormatter.ofPattern("HHmm");

    /** The fixed durations the general application hearing notice offers, by total minutes. */
    private static final Map<Integer, GAHearingDuration> DURATION_PRESETS = Map.ofEntries(
        Map.entry(5, GAHearingDuration.MINUTES_05),
        Map.entry(10, GAHearingDuration.MINUTES_10),
        Map.entry(15, GAHearingDuration.MINUTES_15),
        Map.entry(20, GAHearingDuration.MINUTES_20),
        Map.entry(25, GAHearingDuration.MINUTES_25),
        Map.entry(30, GAHearingDuration.MINUTES_30),
        Map.entry(35, GAHearingDuration.MINUTES_35),
        Map.entry(40, GAHearingDuration.MINUTES_40),
        Map.entry(45, GAHearingDuration.MINUTES_45),
        Map.entry(50, GAHearingDuration.MINUTES_50),
        Map.entry(55, GAHearingDuration.MINUTES_55),
        Map.entry(60, GAHearingDuration.HOUR_1),
        Map.entry(120, GAHearingDuration.HOURS_2));

    private final LocationReferenceDataService locationRefDataService;

    public GAHearingNoticeDetail mapToHearingNoticeDetail(HearingGetResponse hearing,
                                                         String bearerToken,
                                                         String serviceId) {
        HearingDaySchedule startDay = HmcDataUtils.getHearingStartDay(hearing);
        if (startDay == null || startDay.getHearingStartDateTime() == null) {
            throw new IllegalStateException("HMC hearing response has no listed start day");
        }

        LocalDateTime start = startDay.getHearingStartDateTime();
        GAHearingNoticeDetail detail = new GAHearingNoticeDetail();
        detail.setHearingDate(start.toLocalDate());
        detail.setHearingTimeHourMinute(start.format(HOUR_MINUTE));
        detail.setHearingLocation(resolveLocation(startDay.getHearingVenueId(), bearerToken, serviceId));
        detail.setChannel(resolveChannel(startDay));
        applyDuration(detail, totalDurationMinutes(hearing));
        return detail;
    }

    /**
     * Build the application part of the hearing notice from the general application itself.
     *
     * <p>On the manual route a Listing Officer types this into the Schedule hearing form. When
     * List Assist lists the hearing nobody opens that form, so the object is null and document
     * generation fails on it. Only <code>hearingNoticeApplicationDate</code> actually reaches the
     * document, rendered as the application date; the type and detail fields are captured by the
     * form but read by nothing.</p>
     *
     * <p>The date follows the same precedence {@code GeneralApplicationDraftGenerator} already uses
     * for the application date on the draft document, so the hearing notice and the draft agree:
     * the payment date if there is one, otherwise the date the application was submitted.</p>
     */
    public GAHearingNoticeApplication mapToHearingNoticeApplication(GeneralApplicationCaseData caseData) {
        GAHearingNoticeApplication application = new GAHearingNoticeApplication();
        application.setHearingNoticeApplicationDate(applicationDate(caseData));
        return application;
    }

    private LocalDate applicationDate(GeneralApplicationCaseData caseData) {
        GeneralApplicationPbaDetails pbaDetails = caseData.getGeneralAppPBADetails();
        if (pbaDetails != null && pbaDetails.getPaymentSuccessfulDate() != null) {
            return pbaDetails.getPaymentSuccessfulDate().toLocalDate();
        }
        if (caseData.getGeneralAppSubmittedDateGAspec() != null) {
            return caseData.getGeneralAppSubmittedDateGAspec().toLocalDate();
        }
        // The notice renders this date, so producing one without it would give a blank field on a
        // document sent to the parties.
        throw new IllegalStateException(
            "General application has neither a payment date nor a submitted date, "
                + "cannot date the hearing notice");
    }

    /**
     * HmcDataUtils.getTotalHearingDurationInMinutes throws when a scheduled day carries no end time,
     * which List Assist does send. The duration is not worth failing a notice over, so an
     * unreadable one is reported as not specified instead.
     */
    private Integer totalDurationMinutes(HearingGetResponse hearing) {
        try {
            return HmcDataUtils.getTotalHearingDurationInMinutes(hearing);
        } catch (RuntimeException e) {
            log.warn("Could not read the hearing duration from the HMC response: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Map the HMC duration onto the fixed list the notice offers, falling back to OTHER with the
     * free text set, which is what the template renders when the duration is not one of the presets.
     */
    private void applyDuration(GAHearingNoticeDetail detail, Integer minutes) {
        // A hearing whose schedule carries no end time totals zero, which must not reach the
        // notice as "0 minutes".
        if (minutes == null || minutes <= 0) {
            detail.setHearingDuration(GAHearingDuration.OTHER);
            detail.setHearingDurationOther("Not specified");
            return;
        }
        GAHearingDuration preset = presetFor(minutes);
        if (preset != null) {
            detail.setHearingDuration(preset);
            return;
        }
        detail.setHearingDuration(GAHearingDuration.OTHER);
        detail.setHearingDurationOther(describeMinutes(minutes));
    }

    private GAHearingDuration presetFor(int minutes) {
        return DURATION_PRESETS.get(minutes);
    }

    private String describeMinutes(int minutes) {
        if (minutes < 60) {
            return minutes + " minutes";
        }
        int hours = minutes / 60;
        int remainder = minutes % 60;
        String hoursText = hours + (hours == 1 ? " hour" : " hours");
        return remainder == 0 ? hoursText : hoursText + " " + remainder + " minutes";
    }

    /**
     * Derive the notice channel from how List Assist actually listed the attendees. The GA notice
     * offers one channel for the hearing, so a mixed listing is reported as in person, which is
     * where the parties physically attend.
     */
    private GAJudicialHearingType resolveChannel(HearingDaySchedule startDay) {
        List<Attendees> attendees = startDay.getAttendees();
        if (attendees == null || attendees.isEmpty()) {
            return GAJudicialHearingType.IN_PERSON;
        }
        boolean anyInPerson = attendees.stream()
            .anyMatch(a -> HearingSubChannel.INTER.equals(a.getHearingSubChannel()));
        if (anyInPerson) {
            return GAJudicialHearingType.IN_PERSON;
        }
        boolean anyTelephone = attendees.stream()
            .anyMatch(a -> HearingSubChannel.TELCVP.equals(a.getHearingSubChannel()));
        if (anyTelephone) {
            return GAJudicialHearingType.TELEPHONE;
        }
        boolean anyVideo = attendees.stream()
            .anyMatch(a -> a.getHearingSubChannel() != null
                && List.of(HearingSubChannel.VID, HearingSubChannel.VIDCVP, HearingSubChannel.VIDTEAMS)
                    .contains(a.getHearingSubChannel()));
        return anyVideo ? GAJudicialHearingType.VIDEO : GAJudicialHearingType.IN_PERSON;
    }

    private DynamicList resolveLocation(String venueId, String bearerToken, String serviceId) {
        if (venueId == null) {
            throw new IllegalStateException("HMC hearing response has no venue, cannot build a hearing notice");
        }
        List<LocationRefData> locations = locationRefDataService.getCourtLocationsByEpimmsId(bearerToken, venueId, serviceId);
        if (locations == null || locations.isEmpty()) {
            // The notice tells the parties where to attend, so a hearing whose venue cannot be
            // resolved must not produce one. Failing here leaves parties notified unsent, so HMC
            // resends and the next poll retries once reference data has the venue.
            throw new IllegalStateException(
                "No location reference data for HMC venue " + venueId + ", cannot build a hearing notice");
        }
        LocationRefData location = locations.get(0);
        DynamicListElement element = new DynamicListElement()
            .setCode(venueId)
            .setLabel(LocationReferenceDataService.getDisplayEntry(location));
        return new DynamicList().setValue(element).setListItems(List.of(element));
    }
}
