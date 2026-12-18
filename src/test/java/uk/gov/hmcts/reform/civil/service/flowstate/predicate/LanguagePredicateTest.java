package uk.gov.hmcts.reform.civil.service.flowstate.predicate;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.enums.RespondentResponseTypeSpec;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.welshenhancements.ChangeLanguagePreference;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LanguagePredicateTest {

    @Mock
    private CaseData caseData;

    @Nested
    class ClaimantIsBilingual {

        @Test
        void should_return_true_for_claimantIsBilingual_when_claimant_is_bilingual() {
            when(caseData.isClaimantBilingual()).thenReturn(true);
            assertTrue(LanguagePredicate.claimantIsBilingual.test(caseData));
        }

        @Test
        void should_return_false_for_claimantIsBilingual_when_claimant_is_not_bilingual() {
            when(caseData.isClaimantBilingual()).thenReturn(false);
            assertFalse(LanguagePredicate.claimantIsBilingual.test(caseData));
        }

        @Test
        void should_return_true_for_responseIsBilingual_when_case_data_is_bilingual() {
            when(caseData.isRespondentResponseBilingual()).thenReturn(true);
            assertTrue(LanguagePredicate.respondentIsBilingual.test(caseData));
        }

        @Test
        void should_return_false_for_responseIsBilingual_when_case_data_is_not_bilingual() {
            when(caseData.isRespondentResponseBilingual()).thenReturn(false);
            assertFalse(LanguagePredicate.respondentIsBilingual.test(caseData));
        }
    }

    @Nested
    class OnlyInitialResponseIsBilingual {

        private final LocalDateTime extensionDate = LocalDateTime.of(2026, 12, 18, 16, 0);

        @Test
        void savedLanguageOnUnansweredExtensionDoesNotTriggerTranslation() {
            when(caseData.isRespondentResponseBilingual()).thenReturn(true);
            when(caseData.getRespondent1TimeExtensionDate()).thenReturn(extensionDate);

            assertFalse(LanguagePredicate.onlyInitialResponseIsBilingual.test(caseData));
        }

        @Test
        void datedResponseAfterExtensionStillTriggersTranslation() {
            when(caseData.isRespondentResponseBilingual()).thenReturn(true);
            when(caseData.getRespondent1TimeExtensionDate()).thenReturn(extensionDate);
            when(caseData.getRespondent1ResponseDate()).thenReturn(extensionDate.minusDays(1));

            assertTrue(LanguagePredicate.onlyInitialResponseIsBilingual.test(caseData));
        }

        @Test
        void typedResponseAfterExtensionStillTriggersTranslation() {
            when(caseData.isRespondentResponseBilingual()).thenReturn(true);
            when(caseData.getRespondent1TimeExtensionDate()).thenReturn(extensionDate);
            when(caseData.getRespondent1ClaimResponseTypeForSpec()).thenReturn(RespondentResponseTypeSpec.FULL_DEFENCE);

            assertTrue(LanguagePredicate.onlyInitialResponseIsBilingual.test(caseData));
        }

        @Test
        void should_return_true_for_onlyInitialResponseIsBilingual_when_only_initial_response_is_bilingual_and_no_language_change() {
            when(caseData.isRespondentResponseBilingual()).thenReturn(true);
            when(caseData.getChangeLanguagePreference()).thenReturn(null);
            assertTrue(LanguagePredicate.onlyInitialResponseIsBilingual.test(caseData));
        }

        @Test
        void should_return_false_for_onlyInitialResponseIsBilingual_when_response_is_not_bilingual() {
            when(caseData.isRespondentResponseBilingual()).thenReturn(false);
            assertFalse(LanguagePredicate.onlyInitialResponseIsBilingual.test(caseData));
        }

        @Test
        void should_return_false_for_onlyInitialResponseIsBilingual_when_response_is_bilingual_and_language_has_changed() {
            when(caseData.isRespondentResponseBilingual()).thenReturn(true);
            when(caseData.getChangeLanguagePreference()).thenReturn(new ChangeLanguagePreference());
            assertFalse(LanguagePredicate.onlyInitialResponseIsBilingual.test(caseData));
        }
    }

}
