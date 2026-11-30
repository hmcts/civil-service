package uk.gov.hmcts.reform.civil.model.robotics;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

public interface ToJsonString {

    default String toJsonString() throws JacksonException {
        return JsonMapper.builderWithJackson2Defaults().build()
            .writeValueAsString(this);
    }
}
