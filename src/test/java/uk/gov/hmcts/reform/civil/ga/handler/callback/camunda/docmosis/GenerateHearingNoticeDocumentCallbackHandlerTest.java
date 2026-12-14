package uk.gov.hmcts.reform.civil.ga.handler.callback.camunda.docmosis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.ga.enums.welshenhancements.PreTranslationGaDocumentType.HEARING_NOTICE_DOC;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.Document;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.ga.handler.GeneralApplicationBaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.GaForLipService;
import uk.gov.hmcts.reform.civil.ga.service.SendFinalOrderPrintService;
import uk.gov.hmcts.reform.civil.ga.service.docmosis.GaHearingFormGenerator;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.GeneralAppParentCaseLink;
import uk.gov.hmcts.reform.civil.model.genapplication.GAInformOtherParty;
import uk.gov.hmcts.reform.civil.sampledata.GeneralApplicationCaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;
import uk.gov.hmcts.reform.civil.utils.AssignCategoryId;

@ExtendWith(MockitoExtension.class)
class GenerateHearingNoticeDocumentCallbackHandlerTest
        extends GeneralApplicationBaseCallbackHandlerTest {

    @InjectMocks private GenerateHearingNoticeDocumentCallbackHandler handler;
    @Mock private GaHearingFormGenerator hearingFormGenerator;
    @Spy private ObjectMapper mapper = ObjectMapperFactory.instance();

    @Mock private GaForLipService gaForLipService;
    @Mock private CaseDetailsConverter caseDetailsConverter;
    @Mock private CoreCaseDataService coreCaseDataService;
    @Mock private SendFinalOrderPrintService sendFinalOrderPrintService;

    @Spy private AssignCategoryId assignCategoryId = new AssignCategoryId();

    @Test
    void shouldReturnCorrectActivityId_whenRequested() {
        assertThat(handler.camundaActivityId(new CallbackParams()))
                .isEqualTo("GenerateHearingNoticeDocument");
    }

    @Test
    void shouldGenerateHearingNoticeDocumentForBilingualApplication_whenAboutToSubmitEventIsCalled() {
        CaseDocument caseDocument =
                new CaseDocument().setDocumentLink(new Document().setDocumentUrl("doc"));

        when(hearingFormGenerator.generate(any(), any())).thenReturn(caseDocument);
        when(gaForLipService.isGaForLip(any())).thenReturn(false);
        GeneralApplicationCaseData caseData =
                GeneralApplicationCaseDataBuilder.builder()
                        .generalOrderApplication()
                        .isGaApplicantLip(YesOrNo.YES)
                        .applicantBilingualLanguagePreference(YesOrNo.YES)
                        .build();
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
        GeneralApplicationCaseData updatedData =
                mapper.convertValue(response.getData(), GeneralApplicationCaseData.class);
        assertThat(updatedData.getHearingNoticeDocument().size()).isEqualTo(0);
        assertThat(updatedData.getPreTranslationGaDocuments().size()).isEqualTo(1);
        assertThat(updatedData.getPreTranslationGaDocumentType()).isEqualTo(HEARING_NOTICE_DOC);
    }

    @Test
    void shouldGenerateHearingNoticeDocument_whenAboutToSubmitEventIsCalled() {
        CaseDocument caseDocument =
                new CaseDocument().setDocumentLink(new Document().setDocumentUrl("doc"));

        when(hearingFormGenerator.generate(any(), any())).thenReturn(caseDocument);
        when(gaForLipService.isGaForLip(any())).thenReturn(false);
        GeneralApplicationCaseData caseData =
                GeneralApplicationCaseDataBuilder.builder().generalOrderApplication().build();
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
        GeneralApplicationCaseData updatedData =
                mapper.convertValue(response.getData(), GeneralApplicationCaseData.class);
        assertThat(updatedData.getHearingNoticeDocument().size()).isEqualTo(1);
    }

    @Test
    void shouldGenerateHearingNoticeDocumentWithCoverLetterTwice() {
        CaseDocument caseDocument =
                new CaseDocument().setDocumentLink(new Document().setDocumentUrl("doc"));

        when(hearingFormGenerator.generate(any(), any())).thenReturn(caseDocument);
        when(gaForLipService.isLipApp(any())).thenReturn(true);
        when(gaForLipService.isLipResp(any())).thenReturn(true);
        when(hearingFormGenerator.generate(any(), any(), any(), any())).thenReturn(caseDocument);

        GeneralApplicationCaseData caseData =
                GeneralApplicationCaseDataBuilder.builder()
                        .generalOrderApplication()
                        .applicationIsUncloakedOnce(YesOrNo.YES)
                        .generalAppParentCaseLink(
                                new GeneralAppParentCaseLink().setCaseReference("1234"))
                        .build();
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
        GeneralApplicationCaseData updatedData =
                mapper.convertValue(response.getData(), GeneralApplicationCaseData.class);
        assertThat(updatedData.getHearingNoticeDocument().size()).isEqualTo(1);
        verify(hearingFormGenerator, times(1)).generate(any(), any());
        verify(hearingFormGenerator, times(2)).generate(any(), any(), any(), any());
        verify(sendFinalOrderPrintService, times(2))
                .sendJudgeFinalOrderToPrintForLIP(any(), any(), any(), any(), any());
    }

    @Test
    void shouldGenerateHearingNoticeDocumentWithCoverLetterTwiceWhenWithoutNotice() {
        CaseDocument caseDocument =
                new CaseDocument().setDocumentLink(new Document().setDocumentUrl("doc"));

        when(hearingFormGenerator.generate(any(), any())).thenReturn(caseDocument);
        when(gaForLipService.isLipApp(any())).thenReturn(true);
        when(gaForLipService.isLipResp(any())).thenReturn(true);
        when(hearingFormGenerator.generate(any(), any(), any(), any())).thenReturn(caseDocument);

        GeneralApplicationCaseData caseData =
                GeneralApplicationCaseDataBuilder.builder()
                        .generalOrderApplication()
                        .generalAppInformOtherParty(
                                new GAInformOtherParty().setIsWithNotice(YesOrNo.NO))
                        .generalAppParentCaseLink(
                                new GeneralAppParentCaseLink().setCaseReference("1234"))
                        .build();
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
        GeneralApplicationCaseData updatedData =
                mapper.convertValue(response.getData(), GeneralApplicationCaseData.class);
        assertThat(updatedData.getHearingNoticeDocument().size()).isEqualTo(1);
        verify(hearingFormGenerator, times(2)).generate(any(), any(), any(), any());
        verify(sendFinalOrderPrintService, times(2))
                .sendJudgeFinalOrderToPrintForLIP(any(), any(), any(), any(), any());
    }

    @Test
    void shouldNotPostAnEarlierApplicationsLipLetter_whenNextApplicationHasNoLip() {
        CaseDocument hearingNotice =
                new CaseDocument().setDocumentLink(new Document().setDocumentUrl("notice"));
        CaseDocument lipLetter =
                new CaseDocument().setDocumentLink(new Document().setDocumentUrl("lip-letter"));

        when(hearingFormGenerator.generate(any(), any())).thenReturn(hearingNotice);
        when(hearingFormGenerator.generate(any(), any(), any(), any())).thenReturn(lipLetter);
        when(gaForLipService.isLipApp(any())).thenReturn(true, false);
        when(gaForLipService.isLipResp(any())).thenReturn(true, false);

        GeneralApplicationCaseData lipApplication =
                GeneralApplicationCaseDataBuilder.builder()
                        .generalOrderApplication()
                        .generalAppParentCaseLink(
                                new GeneralAppParentCaseLink().setCaseReference("1234"))
                        .build();
        GeneralApplicationCaseData representedApplication =
                GeneralApplicationCaseDataBuilder.builder()
                        .generalOrderApplication()
                        .generalAppParentCaseLink(
                                new GeneralAppParentCaseLink().setCaseReference("5678"))
                        .build();

        handler.handle(callbackParamsOf(lipApplication, ABOUT_TO_SUBMIT));
        handler.handle(callbackParamsOf(representedApplication, ABOUT_TO_SUBMIT));

        // both letters for the LiP application, and nothing for the represented one
        verify(sendFinalOrderPrintService, times(2))
                .sendJudgeFinalOrderToPrintForLIP(any(), any(), eq(lipApplication), any(), any());
        verify(sendFinalOrderPrintService, never())
                .sendJudgeFinalOrderToPrintForLIP(any(), any(), eq(representedApplication), any(), any());
    }

    @Test
    void shouldNotGenerateHearingNoticeDocumentWithCoverLetterWhenLanguagePreference() {
        CaseDocument caseDocument =
                new CaseDocument().setDocumentLink(new Document().setDocumentUrl("doc"));

        when(hearingFormGenerator.generate(any(), any())).thenReturn(caseDocument);
        when(gaForLipService.isLipApp(any())).thenReturn(true);
        when(gaForLipService.isLipResp(any())).thenReturn(true);

        GeneralApplicationCaseData caseData =
                GeneralApplicationCaseDataBuilder.builder()
                        .generalOrderApplication()
                        .isGaApplicantLip(YesOrNo.YES)
                        .applicantBilingualLanguagePreference(YesOrNo.YES)
                        .generalAppInformOtherParty(
                                new GAInformOtherParty().setIsWithNotice(YesOrNo.NO))
                        .generalAppParentCaseLink(
                                new GeneralAppParentCaseLink().setCaseReference("1234"))
                        .build();
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
        GeneralApplicationCaseData updatedData =
                mapper.convertValue(response.getData(), GeneralApplicationCaseData.class);
        assertThat(updatedData.getHearingNoticeDocument().size()).isEqualTo(0);
        verifyNoInteractions(sendFinalOrderPrintService);
    }
}
