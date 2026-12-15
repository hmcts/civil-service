package uk.gov.hmcts.reform.civil.cftlib.support;

import lombok.SneakyThrows;
import uk.gov.hmcts.rse.ccd.lib.Database;
import uk.gov.hmcts.rse.ccd.lib.api.CFTLib;

import java.sql.Connection;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Copies of a case, so that one journey through CCD can seed many tests.
 *
 * <p>A journey's test takes a case to a state by submitting its events, as users would. Each test that starts from
 * that state then takes a copy, which is the case as the journey left it under a new reference: its data, its event
 * history and its users' case roles. A test's events on its copy leave the original, and the other copies, alone.
 *
 * <p>Copy a case only when it is at rest, with its business process finished. What other services hold for the
 * original isn't copied: its work allocation tasks, its hearings in HMC and its Camunda history. A test that needs
 * one of those on its copy submits the event that creates it.
 */
public final class CaseCopies {

    private final CFTLib cftlib;

    public CaseCopies(CFTLib cftlib) {
        this.cftlib = cftlib;
    }

    /**
     * Copies a case and returns the copy's reference. The original's reference is replaced with the copy's wherever
     * the case data holds it.
     */
    @SneakyThrows
    public long copy(long reference) {
        long copy = newReference();
        try (Connection datastore = cftlib.getConnection(Database.Datastore)) {
            datastore.setAutoCommit(false);
            try (var insert = datastore.prepareStatement(
                "insert into case_data (reference, jurisdiction, case_type_id, state, data, data_classification,"
                    + " security_classification, supplementary_data, created_date, last_modified,"
                    + " last_state_modified_date)"
                    + " select ?, jurisdiction, case_type_id, state, replace(data::text, ?, ?)::jsonb,"
                    + " data_classification, security_classification, supplementary_data, created_date,"
                    + " last_modified, last_state_modified_date from case_data where reference = ?")) {
                insert.setLong(1, copy);
                insert.setString(2, Long.toString(reference));
                insert.setString(3, Long.toString(copy));
                insert.setLong(4, reference);
                if (insert.executeUpdate() != 1) {
                    throw new IllegalArgumentException("There is no case " + reference + " to copy");
                }
            }
            try (var events = datastore.prepareStatement(
                "insert into case_event (created_date, event_id, summary, description, user_id, case_data_id,"
                    + " case_type_id, case_type_version, state_id, data, user_first_name, user_last_name,"
                    + " event_name, state_name, data_classification, security_classification)"
                    + " select e.created_date, e.event_id, e.summary, e.description, e.user_id, target.id,"
                    + " e.case_type_id, e.case_type_version, e.state_id, replace(e.data::text, ?, ?)::jsonb,"
                    + " e.user_first_name, e.user_last_name, e.event_name, e.state_name, e.data_classification,"
                    + " e.security_classification"
                    + " from case_event e join case_data source on source.id = e.case_data_id,"
                    + " case_data target where source.reference = ? and target.reference = ? order by e.id")) {
                events.setString(1, Long.toString(reference));
                events.setString(2, Long.toString(copy));
                events.setLong(3, reference);
                events.setLong(4, copy);
                events.executeUpdate();
            }
            datastore.commit();
        }
        // The users' roles on the case, which decide who can see it and submit its events.
        try (Connection am = cftlib.getConnection(Database.AM);
             var roles = am.prepareStatement(
                 "insert into role_assignment (id, actor_id_type, actor_id, role_type, role_name, classification,"
                     + " grant_type, role_category, read_only, begin_time, end_time, attributes, created,"
                     + " authorisations)"
                     + " select gen_random_uuid(), actor_id_type, actor_id, role_type, role_name, classification,"
                     + " grant_type, role_category, read_only, begin_time, end_time,"
                     + " jsonb_set(attributes, '{caseId}', to_jsonb(?::text)), created, authorisations"
                     + " from role_assignment where attributes ->> 'caseId' = ?")) {
            roles.setString(1, Long.toString(copy));
            roles.setString(2, Long.toString(reference));
            roles.executeUpdate();
        }
        return copy;
    }

    // CCD's case references are 16 digits, the last a Luhn check digit.
    static long newReference() {
        var digits = new StringBuilder("1");
        while (digits.length() < 15) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        int sum = 0;
        for (int i = 0; i < 15; i++) {
            int digit = digits.charAt(14 - i) - '0';
            if (i % 2 == 0) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
        }
        return Long.parseLong(digits.append((10 - sum % 10) % 10).toString());
    }
}
