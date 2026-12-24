package uk.gov.hmcts.reform.civil.controllers.testingsupport;

import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.reform.civil.handler.event.HearingNoticeSchedulerEventHandler;
import uk.gov.hmcts.reform.hmc.model.hearing.Attendees;
import uk.gov.hmcts.reform.hmc.model.hearing.CaseDetailsHearing;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingDaySchedule;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingDetails;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingGetResponse;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingResponse;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingSubChannel;
import uk.gov.hmcts.reform.hmc.model.hearing.ListAssistCaseStatus;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingRequestDetails;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Drive the general application hearing notice path without List Assist.
 *
 * <p>A listed hearing is otherwise the only trigger, which makes the path impossible to demonstrate
 * or regression check without another team listing a hearing in List Assist first. This builds the
 * hearing response List Assist would have produced and feeds it to the real scheduler handler, so
 * everything downstream runs unchanged: the state guard, the notice detail mapping, the
 * HEARING_SCHEDULED_GA event and the Camunda notice process behind it.</p>
 *
 * <p>Gated on <code>testing.support.enabled</code>, which the charts set for preview and AAT only,
 * so the bean does not exist in production. Note <code>hmc.support.enabled</code>, which
 * HmcSupportController uses, is defined nowhere and so leaves that controller permanently off.
 * The acknowledgement back to HMC at the end of the path will fail for a hearing id HMC does not
 * know, which is logged and happens after the notice has already been produced. See DTSCCI-7333.</p>
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@ConditionalOnExpression("${testing.support.enabled:false}")
public class GaHearingNoticeSupportController {

    private final HearingNoticeSchedulerEventHandler hearingNoticeSchedulerEventHandler;

    @PostMapping("/testing-support/ga-hearing-notice")
    @Operation(summary = "Run the GA hearing notice path for a case, as though List Assist had listed it")
    public ResponseEntity<String> triggerGaHearingNotice(
        @RequestParam String caseId,
        @RequestParam(defaultValue = "9999999999") String hearingId,
        @RequestParam(defaultValue = "30") int durationMinutes,
        @RequestParam(defaultValue = "000000") String venueId,
        @RequestParam(required = false) String startDateTime
    ) {
        LocalDateTime start = startDateTime == null
            ? LocalDateTime.now().plusDays(28).withHour(10).withMinute(30).withSecond(0).withNano(0)
            : LocalDateTime.parse(startDateTime);

        log.info("Testing support: running the GA hearing notice path for case {} hearing {} at {}",
                 caseId, hearingId, start);

        hearingNoticeSchedulerEventHandler.processSuppliedHearing(
            hearingId, buildListedHearing(caseId, hearingId, start, durationMinutes, venueId));

        return ResponseEntity.ok(
            String.format("Ran the hearing notice path for case %s using hearing %s listed at %s",
                          caseId, hearingId, start));
    }

    private HearingGetResponse buildListedHearing(String caseId, String hearingId, LocalDateTime start,
                                                  int durationMinutes, String venueId) {
        Attendees attendee = new Attendees();
        attendee.setPartyID("supplied-party");
        attendee.setHearingSubChannel(HearingSubChannel.INTER);

        HearingDaySchedule day = new HearingDaySchedule();
        day.setHearingStartDateTime(start);
        day.setHearingEndDateTime(start.plusMinutes(durationMinutes));
        day.setHearingVenueId(venueId);
        day.setAttendees(List.of(attendee));

        HearingResponse response = new HearingResponse();
        response.setHearingDaySchedule(List.of(day));
        response.setLaCaseStatus(ListAssistCaseStatus.LISTED);
        response.setReceivedDateTime(LocalDateTime.now());

        HearingDetails details = new HearingDetails();
        details.setDuration(durationMinutes);

        CaseDetailsHearing caseDetails = new CaseDetailsHearing();
        caseDetails.setCaseRef(caseId);

        HearingRequestDetails requestDetails = new HearingRequestDetails();
        requestDetails.setVersionNumber(1L);

        HearingGetResponse hearing = new HearingGetResponse();
        hearing.setHearingResponse(response);
        hearing.setHearingDetails(details);
        hearing.setCaseDetails(caseDetails);
        hearing.setRequestDetails(requestDetails);
        return hearing;
    }
}
