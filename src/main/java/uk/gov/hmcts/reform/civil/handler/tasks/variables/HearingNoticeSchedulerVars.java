package uk.gov.hmcts.reform.civil.handler.tasks.variables;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
import uk.gov.hmcts.reform.civil.model.common.MappableObject;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Data
public class HearingNoticeSchedulerVars implements MappableObject {

    private String serviceId;
    private List<String> dispatchedHearingIds;
    private int totalNumberOfUnnotifiedHearings;

}
