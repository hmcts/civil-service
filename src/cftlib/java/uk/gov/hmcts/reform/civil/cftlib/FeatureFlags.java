package uk.gov.hmcts.reform.civil.cftlib;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.launchdarkly.sdk.server.integrations.TestData;
import lombok.SneakyThrows;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.Map;
import java.util.TreeMap;

/**
 * The feature flags this service reads under cftlib, in place of LaunchDarkly.
 *
 * <p>They start as src/cftlib/feature-flags.json gives them. A flag the file leaves out is off, as every flag is
 * when LaunchDarkly is offline. civil-ccd-definition's master is written for the flags preview has on, so a flag
 * that changes the fields this service returns has to match it here, or CCD refuses the fields.
 *
 * <p>A test can turn a flag on or off with {@link #set} and put them all back with {@link #reset}.
 */
@Component
public class FeatureFlags {

    private final TestData flags = TestData.dataSource();
    private final Map<String, Boolean> initial;

    @SneakyThrows
    public FeatureFlags() {
        File file = new File(CivilCftlibConfig.requiredEnv("CIVIL_CFTLIB_FEATURE_FLAGS"));
        initial = new TreeMap<>(new ObjectMapper().readValue(file, new TypeReference<Map<String, Boolean>>() { }));
        reset();
    }

    TestData dataSource() {
        return flags;
    }

    /**
     * Turns a flag on or off for every case, user and location, until it is set again or {@link #reset}.
     */
    public void set(String flag, boolean on) {
        flags.update(flags.flag(flag).booleanFlag().variationForAll(on));
    }

    /**
     * Puts every flag the file names back to the file's value.
     */
    public void reset() {
        initial.forEach(this::set);
    }
}
