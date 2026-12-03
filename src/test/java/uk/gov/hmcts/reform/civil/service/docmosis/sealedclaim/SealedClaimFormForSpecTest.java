package uk.gov.hmcts.reform.civil.service.docmosis.sealedclaim;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.model.TimelineOfEventDetails;
import uk.gov.hmcts.reform.civil.model.docmosis.sealedclaim.SealedClaimFormForSpec;
import uk.gov.hmcts.reform.civil.model.docmosis.sealedclaim.TimelineEventDetailsDocmosis;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

public class SealedClaimFormForSpecTest {

    private ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

    private String eventAsJson = "{\"timelineDate\":\"2020-02-01\",\"timelineDescription\":\"asdf\"}";

    @Test
    public void canDeserializeAsFromFront() throws JacksonException {
        TimelineOfEventDetails object = objectMapper.readerFor(TimelineOfEventDetails.class).readValue(eventAsJson);
        Assertions.assertEquals(object.getTimelineDate(), LocalDate.of(2020, 2, 1));
    }

    @Test
    public void serializesAsExpectedByDocmosis() throws JacksonException {
        SealedClaimFormForSpec form = new SealedClaimFormForSpec()
            .setTimeline(Collections.singletonList(
                new TimelineEventDetailsDocmosis(
                    objectMapper.readerFor(TimelineOfEventDetails.class).readValue(eventAsJson)
                )
            ));
        @SuppressWarnings({"rawtypes", "unchecked"}) Object serialized = ((Map<String, Object>)
            ((List) form.toMap(objectMapper).get("timeline"))
                .get(0)).get("timelineDate");
        Assertions.assertEquals("01-02-2020", serialized);
    }
}
