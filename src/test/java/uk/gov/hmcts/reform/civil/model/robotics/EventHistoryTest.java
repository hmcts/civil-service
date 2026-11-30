package uk.gov.hmcts.reform.civil.model.robotics;

import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import tools.jackson.databind.json.JsonMapper;

class EventHistoryTest {

    @Test
    void shouldSerialiseUnsetEventListsAsEmptyArraysNotNull() {
        JsonNode json = JsonMapper.builderWithJackson2Defaults().build().valueToTree(new EventHistory());

        assertThat(json.properties()).isNotEmpty();
        json.properties().forEach(field ->
            assertThat(field.getValue().isArray())
                .as("events.%s should be an array", field.getKey())
                .isTrue());
    }
}
