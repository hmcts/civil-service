package uk.gov.hmcts.reform.civil.handler.migration;

import tools.jackson.databind.ObjectMapper;
import org.camunda.bpm.client.task.ExternalTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.web.context.request.RequestContextHolder;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.CaseReference;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.CaseReferenceCsvLoader;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.ExcelCaseReference;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.DraftClaimReference;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.cmc.model.ClaimEvent;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import tools.jackson.databind.json.JsonMapper;

class AsyncCaseMigrationServiceTest {

    @Mock
    private CaseReferenceCsvLoader caseReferenceCsvLoader;

    @Mock
    private CoreCaseDataService coreCaseDataService;

    @Mock
    private CaseDetailsConverter caseDetailsConverter;

    private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

    private AsyncCaseMigrationService asyncCaseMigrationService;

    @BeforeEach
    void setUp() {
        caseDetailsConverter = new CaseDetailsConverter(objectMapper);
        MockitoAnnotations.openMocks(this);
        asyncCaseMigrationService = new AsyncCaseMigrationService(
            coreCaseDataService,
            caseDetailsConverter,
            objectMapper,
            500, // migrationBatchSize
            10 // migrationWaitTime
        );
    }

    @Test
    void shouldSubmitDataReturnedByCmcMigrationTask() {
        @SuppressWarnings("unchecked")
        MigrationTask<ExcelCaseReference> migrationTask = mock(MigrationTask.class);
        when(migrationTask.getEventSummary()).thenReturn("summary");
        when(migrationTask.getEventDescription()).thenReturn("description");

        Map<String, Object> existingData = Map.of("existing", "value");
        CaseDetails caseDetails = CaseDetails.builder().id(1L).state("STATE").data(existingData).build();
        StartEventResponse startEventResponse = StartEventResponse.builder()
            .eventId("migrateCase")
            .token("token123")
            .caseDetails(caseDetails)
            .build();
        when(coreCaseDataService.startCMCUpdate(
            ArgumentMatchers.anyString(),
            ArgumentMatchers.eq(ClaimEvent.MIGRATE_CASE)
        )).thenReturn(startEventResponse);

        ExcelCaseReference firstReference = excelCaseReference("1111222233334444");
        ExcelCaseReference secondReference = excelCaseReference("5555666677778888");
        Map<String, Object> migratedData = Map.of("existing", "value", "new", "data");
        when(migrationTask.migrateCmcCaseData(caseDetails, firstReference)).thenReturn(migratedData);
        when(migrationTask.migrateCmcCaseData(caseDetails, secondReference)).thenReturn(migratedData);

        asyncCaseMigrationService.migrateCMCCasesAsync(migrationTask, List.of(firstReference, secondReference));

        verify(coreCaseDataService).startCMCUpdate("1111222233334444", ClaimEvent.MIGRATE_CASE);
        verify(coreCaseDataService).startCMCUpdate("5555666677778888", ClaimEvent.MIGRATE_CASE);
        verify(migrationTask, never()).migrateCaseData(ArgumentMatchers.any(), ArgumentMatchers.any());
        verify(migrationTask).migrateCmcCaseData(caseDetails, firstReference);
        verify(migrationTask).migrateCmcCaseData(caseDetails, secondReference);

        ArgumentCaptor<CaseDataContent> contentCaptor = ArgumentCaptor.forClass(CaseDataContent.class);
        verify(coreCaseDataService).submitCMCUpdate(ArgumentMatchers.eq("1111222233334444"), contentCaptor.capture());
        verify(coreCaseDataService).submitCMCUpdate(ArgumentMatchers.eq("5555666677778888"), contentCaptor.capture());
        assertEquals("migrateCase", contentCaptor.getAllValues().get(0).getEvent().getId());
        assertEquals("token123", contentCaptor.getAllValues().get(0).getEventToken());
        assertEquals("summary", contentCaptor.getAllValues().get(0).getEvent().getSummary());
        assertEquals("description", contentCaptor.getAllValues().get(0).getEvent().getDescription());
        assertEquals(migratedData, contentCaptor.getAllValues().get(0).getData());
    }

    @Test
    void shouldMigrateUserDraftsForEachDraftReference() {
        @SuppressWarnings("unchecked")
        MigrationTask<DraftClaimReference> migrationTask = mock(MigrationTask.class);
        DraftClaimReference first = draftReference("draft-1", "user-1");
        DraftClaimReference second = draftReference("draft-2", "user-2");

        asyncCaseMigrationService.migrateUserDrafts(migrationTask, List.of(first, second));

        verify(migrationTask).migrateUserDrafts(first);
        verify(migrationTask).migrateUserDrafts(second);
    }

    @Test
    void shouldContinueDraftMigrationWhenOneDraftFails() {
        @SuppressWarnings("unchecked")
        MigrationTask<DraftClaimReference> migrationTask = mock(MigrationTask.class);
        DraftClaimReference failed = draftReference("draft-1", "user-1");
        DraftClaimReference successful = draftReference("draft-2", "user-2");
        doThrow(new RuntimeException("failure"))
            .when(migrationTask).migrateUserDrafts(failed);

        asyncCaseMigrationService.migrateUserDrafts(migrationTask, List.of(failed, successful));

        verify(migrationTask).migrateUserDrafts(failed);
        verify(migrationTask).migrateUserDrafts(successful);
        assertNull(RequestContextHolder.getRequestAttributes());
    }

    @Test
    void shouldReadDraftClaimReferenceFromExcelRow() {
        DraftClaimReference reference = new DraftClaimReference();

        reference.fromExcelRow(Map.of("caseReference", "case-1", "userId", "user-1", "draftId", "draft-1"));

        assertEquals("case-1", reference.getCaseReference());
        assertEquals("user-1", reference.getUserId());
        assertEquals("draft-1", reference.getDraftId());
    }

    private DraftClaimReference draftReference(String caseReference, String userId) {
        DraftClaimReference reference = new DraftClaimReference();
        reference.setCaseReference(caseReference);
        reference.setUserId(userId);
        return reference;
    }

    @Test
    void shouldHandleTaskSuccessfully() {
        // Arrange
        ExternalTask externalTask = mock(ExternalTask.class);
        when(externalTask.getVariable("taskName")).thenReturn("testTask");
        String csvFileName = "test.csv";
        when(externalTask.getVariable("csvFileName")).thenReturn(csvFileName);

        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        when(migrationTask.getType()).thenReturn(CaseReference.class);
        when(migrationTask.getEventDescription()).thenReturn("Test Migration Task");
        when(migrationTask.getEventSummary()).thenReturn("Migrating cases for test task");

        StartEventResponse startEventResponse = mock(StartEventResponse.class);
        when(coreCaseDataService.startGeneralApplicationUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.eq(CaseEvent.UPDATE_CASE_DATA))).thenReturn(startEventResponse);

        uk.gov.hmcts.reform.ccd.client.model.CaseDetails caseDetails = mock(uk.gov.hmcts.reform.ccd.client.model.CaseDetails.class);
        when(startEventResponse.getCaseDetails()).thenReturn(caseDetails);

        CaseData caseData = mock(CaseData.class);
        GeneralApplicationCaseData gaCaseData = mock(GeneralApplicationCaseData.class);
        when(caseData.toMap(ArgumentMatchers.any())).thenReturn(Map.of());

        final List<CaseReference> mockReferences = List.of(new CaseReference("12345"), new CaseReference("67890"));

        when(caseDetailsConverter.toGACaseData(startEventResponse.getCaseDetails())).thenReturn(caseData);
        when(caseDetailsConverter.toGeneralApplicationCaseData(startEventResponse.getCaseDetails())).thenReturn(gaCaseData);
        when(migrationTask.migrateGeneralApplicationCaseData(
            ArgumentMatchers.any(CaseData.class),
            ArgumentMatchers.any(GeneralApplicationCaseData.class),
            ArgumentMatchers.any(CaseReference.class)
        )).thenReturn(caseData);

        asyncCaseMigrationService.migrateCasesAsync(migrationTask, mockReferences, null, true);

        // Assert
        verify(coreCaseDataService, times(2)).startGeneralApplicationUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.eq(CaseEvent.UPDATE_CASE_DATA));
        verify(coreCaseDataService, times(2)).submitGeneralApplicationUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any(CaseDataContent.class));
    }

    @Test
    void shouldBuildCaseDataContentSuccessfully() {
        // Arrange
        StartEventResponse startEventResponse = mock(StartEventResponse.class);
        when(startEventResponse.getToken()).thenReturn("testToken");
        when(startEventResponse.getEventId()).thenReturn("testEventId");

        CaseData caseData = mock(CaseData.class);
        Map<String, Object> mockData = Map.of("key1", "value1", "key2", "value2");
        when(caseData.toMap(ArgumentMatchers.any())).thenReturn(mockData);

        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        when(migrationTask.getEventDescription()).thenReturn("Test Migration Task");
        when(migrationTask.getEventSummary()).thenReturn("Migrating cases for test task");

        // Act
        CaseDataContent result = asyncCaseMigrationService.buildCaseDataContent(startEventResponse, caseData, migrationTask);

        // Assert
        assertEquals("testToken", result.getEventToken());
        assertEquals("testEventId", result.getEvent().getId());
        assertEquals(mockData, result.getData());

        assertEquals("Test Migration Task", result.getEvent().getDescription());
        assertEquals("Migrating cases for test task", result.getEvent().getSummary());
    }

    @Test
    void shouldUpdateCaseStateWhenUpdatedStatePresent() {
        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        CaseData caseData = mock(CaseData.class);
        StartEventResponse startEventResponse = mock(StartEventResponse.class);
        uk.gov.hmcts.reform.ccd.client.model.CaseDetails caseDetails = mock(uk.gov.hmcts.reform.ccd.client.model.CaseDetails.class);

        when(coreCaseDataService.startUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.eq(CaseEvent.UPDATE_CASE_DATA))).thenReturn(startEventResponse);
        when(startEventResponse.getCaseDetails()).thenReturn(caseDetails);
        when(caseDetailsConverter.toCaseData(caseDetails)).thenReturn(caseData);

        CaseReference caseReference = new CaseReference("12345");
        when(migrationTask.migrateCaseData(caseData, caseReference)).thenReturn(caseData);
        when(migrationTask.getUpdatedState(ArgumentMatchers.any())).thenReturn(Optional.of("NEW_STATE"));
        when(migrationTask.getEventSummary()).thenReturn("summary");
        when(migrationTask.getEventDescription()).thenReturn("description");

        // Act
        List<CaseReference> caseReferences = List.of(caseReference);
        asyncCaseMigrationService.migrateCasesAsync(migrationTask, caseReferences, "OLD_STATE", false);

        // Assert
        verify(coreCaseDataService).startUpdate(ArgumentMatchers.eq("12345"), ArgumentMatchers.any(CaseEvent.class));
    }

    @Test
    void shouldStartTheEventSelectedByMigrationTask() {
        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        CaseReference caseReference = new CaseReference("12345");
        CaseDetails caseDetails = mock(CaseDetails.class);
        CaseData caseData = mock(CaseData.class);
        StartEventResponse startEventResponse = StartEventResponse.builder()
            .eventId(CaseEvent.CREATE_CASE_FLAGS.name())
            .token("token")
            .caseDetails(caseDetails)
            .build();

        when(migrationTask.getCaseEvent()).thenReturn(CaseEvent.CREATE_CASE_FLAGS);
        when(coreCaseDataService.startUpdate("12345", CaseEvent.CREATE_CASE_FLAGS))
            .thenReturn(startEventResponse);
        when(caseDetailsConverter.toCaseData(caseDetails)).thenReturn(caseData);
        when(migrationTask.migrateCaseData(caseData, caseReference)).thenReturn(caseData);
        when(migrationTask.getUpdatedState(ArgumentMatchers.any())).thenReturn(Optional.empty());
        when(migrationTask.getEventSummary()).thenReturn("summary");
        when(migrationTask.getEventDescription()).thenReturn("description");
        when(caseData.toMap(ArgumentMatchers.any())).thenReturn(Map.of());

        asyncCaseMigrationService.migrateCasesAsync(
            migrationTask,
            List.of(caseReference),
            null,
            false
        );

        verify(coreCaseDataService).startUpdate("12345", CaseEvent.CREATE_CASE_FLAGS);
        verify(coreCaseDataService).submitUpdate(
            ArgumentMatchers.eq("12345"),
            ArgumentMatchers.any(CaseDataContent.class)
        );
    }

    @Test
    void shouldHandleRuntimeExceptionDuringMigration() {
        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        when(coreCaseDataService.startUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.eq(CaseEvent.UPDATE_CASE_DATA)))
            .thenThrow(new RuntimeException("Test Exception"));

        CaseReference caseReference = new CaseReference("12345");
        List<CaseReference> caseReferences = List.of(caseReference);
        asyncCaseMigrationService.migrateCasesAsync(migrationTask, caseReferences, null, false);

        // Assert: verify no submission attempted
        verify(coreCaseDataService, times(0)).submitUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any(CaseDataContent.class));
    }

    @Test
    void shouldResetRequestContextHolderAfterEachCase() {
        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        when(coreCaseDataService.startUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any())).thenReturn(mock(StartEventResponse.class));

        asyncCaseMigrationService.migrateCasesAsync(migrationTask, List.of(new CaseReference("12345")), null, false);

        assertNull(RequestContextHolder.getRequestAttributes(), "RequestContext should be reset after migration");
    }

    @Test
    void shouldPauseBetweenBatchesWhenBatchSizeReached() {
        AsyncCaseMigrationService batchService = new AsyncCaseMigrationService(
            coreCaseDataService,
            caseDetailsConverter,
            objectMapper,
            1, // batch size = 1
            0  // avoid real sleep
        );

        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        when(migrationTask.migrateCaseData(ArgumentMatchers.any(), ArgumentMatchers.any())).thenReturn(mock(CaseData.class));
        when(coreCaseDataService.startUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any())).thenReturn(mock(StartEventResponse.class));

        List<CaseReference> caseReferences = List.of(new CaseReference("1"), new CaseReference("2"));
        batchService.migrateCasesAsync(migrationTask, caseReferences, null, false);

        verify(coreCaseDataService, times(2)).startUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.eq(CaseEvent.UPDATE_CASE_DATA));
    }

    @Test
    void shouldNotChangeStateWhenUpdatedStateNotPresent() {
        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);

        StartEventResponse startEventResponse = StartEventResponse.builder()
            .eventId("eventX")
            .token("tokenX")
            .caseDetails(CaseDetails.builder().id(10L).state("STATE").build())
            .build();

        when(coreCaseDataService.startUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any())).thenReturn(startEventResponse);
        when(caseDetailsConverter.toCaseData((CaseDetails) ArgumentMatchers.any())).thenReturn(mock(CaseData.class));
        when(migrationTask.migrateCaseData(ArgumentMatchers.any(), ArgumentMatchers.any())).thenReturn(mock(CaseData.class));
        when(migrationTask.getUpdatedState(ArgumentMatchers.any())).thenReturn(Optional.empty());
        when(migrationTask.getEventSummary()).thenReturn("summary");
        when(migrationTask.getEventDescription()).thenReturn("description");

        asyncCaseMigrationService.migrateCasesAsync(migrationTask, List.of(new CaseReference("123")), "STATE", false);

        // Should still submit updates but without new state
        verify(coreCaseDataService).submitUpdate(ArgumentMatchers.eq("123"), ArgumentMatchers.any(CaseDataContent.class));
    }

    @Test
    void shouldIncludeCorrectEventDetailsInBuiltCaseDataContent() {
        StartEventResponse startEventResponse = StartEventResponse.builder()
            .eventId("event123")
            .token("tokenABC")
            .caseDetails(CaseDetails.builder().id(999L).state("STATE").build())
            .build();

        CaseData caseData = mock(CaseData.class);
        when(caseData.toMap(ArgumentMatchers.any())).thenReturn(Map.of("a", "b"));

        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        when(migrationTask.getEventSummary()).thenReturn("Summary123");
        when(migrationTask.getEventDescription()).thenReturn("Desc456");

        CaseDataContent content = asyncCaseMigrationService.buildCaseDataContent(startEventResponse, caseData, migrationTask);

        assertEquals("event123", content.getEvent().getId());
        assertEquals("tokenABC", content.getEventToken());
        assertEquals("Summary123", content.getEvent().getSummary());
        assertEquals("Desc456", content.getEvent().getDescription());
        assertEquals(Map.of("a", "b"), content.getData());
    }

    @Test
    void shouldPassCorrectCaseDataContentToSubmitUpdate() {
        StartEventResponse startEventResponse = StartEventResponse.builder()
            .eventId("event123")
            .token("token123")
            .caseDetails(uk.gov.hmcts.reform.ccd.client.model.CaseDetails.builder()
                             .id(1L)
                             .state("STATE")
                             .build())
            .build();

        when(coreCaseDataService.startUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any())).thenReturn(startEventResponse);
        when(caseDetailsConverter.toCaseData((CaseDetails) ArgumentMatchers.any())).thenReturn(mock(CaseData.class));

        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        when(migrationTask.migrateCaseData(ArgumentMatchers.any(), ArgumentMatchers.any())).thenReturn(mock(CaseData.class));
        when(migrationTask.getEventSummary()).thenReturn("summary");
        when(migrationTask.getEventDescription()).thenReturn("description");

        ArgumentCaptor<CaseDataContent> captor = ArgumentCaptor.forClass(CaseDataContent.class);

        asyncCaseMigrationService.migrateCasesAsync(migrationTask, List.of(new CaseReference("1")), null, false);

        verify(coreCaseDataService).submitUpdate(ArgumentMatchers.eq("1"), captor.capture());
        CaseDataContent sent = captor.getValue();

        assertEquals("event123", sent.getEvent().getId());
        assertEquals("token123", sent.getEventToken());
        assertEquals("summary", sent.getEvent().getSummary());
    }

    @Test
    void shouldIncludeExplicitNullFieldsInBuiltCaseDataContent() {
        StartEventResponse startEventResponse = StartEventResponse.builder()
            .eventId("event123")
            .token("tokenABC")
            .caseDetails(CaseDetails.builder().id(999L).state("STATE").build())
            .build();

        CaseData caseData = mock(CaseData.class);
        when(caseData.toMap(ArgumentMatchers.any())).thenReturn(Map.of("a", "b"));

        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> migrationTask = mock(MigrationTask.class);
        when(migrationTask.getEventSummary()).thenReturn("Summary123");
        when(migrationTask.getEventDescription()).thenReturn("Desc456");
        when(migrationTask.getFieldsToNullify()).thenReturn(List.of("caseDismissedHearingFeeDueDate"));

        CaseDataContent content = asyncCaseMigrationService.buildCaseDataContent(startEventResponse, caseData, migrationTask);
        @SuppressWarnings("unchecked")
        Map<String, Object> contentData = (Map<String, Object>) content.getData();

        assertEquals("b", contentData.get("a"));
        assertNull(contentData.get("caseDismissedHearingFeeDueDate"));
    }

    @Test
    void shouldFetchWithoutSubmittingEvent_whenTaskIsReadOnly() {
        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> readOnlyTask = mock(MigrationTask.class);
        when(readOnlyTask.isReadOnly()).thenReturn(true);

        CaseDetails caseDetails = mock(CaseDetails.class);
        CaseData caseData = mock(CaseData.class);
        when(coreCaseDataService.getCase(12345L)).thenReturn(caseDetails);
        when(caseDetailsConverter.toCaseData(caseDetails)).thenReturn(caseData);

        CaseReference caseReference = new CaseReference("12345");
        asyncCaseMigrationService.migrateCasesAsync(readOnlyTask, List.of(caseReference), null, false);

        verify(coreCaseDataService).getCase(12345L);
        verify(readOnlyTask).migrateCaseData(caseData, caseReference);
        verify(coreCaseDataService, times(0)).startUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any(CaseEvent.class));
        verify(coreCaseDataService, times(0)).submitUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any(CaseDataContent.class));
    }

    @Test
    void shouldFetchGaCaseWithoutSubmittingEvent_whenReadOnlyTaskIsGA() {
        @SuppressWarnings("unchecked")
        MigrationTask<CaseReference> readOnlyTask = mock(MigrationTask.class);
        when(readOnlyTask.isReadOnly()).thenReturn(true);

        CaseDetails caseDetails = mock(CaseDetails.class);
        CaseData caseData = mock(CaseData.class);
        GeneralApplicationCaseData gaCaseData = mock(GeneralApplicationCaseData.class);
        when(coreCaseDataService.getCase(67890L)).thenReturn(caseDetails);
        when(caseDetailsConverter.toGACaseData(caseDetails)).thenReturn(caseData);
        when(caseDetailsConverter.toGeneralApplicationCaseData(caseDetails)).thenReturn(gaCaseData);

        CaseReference caseReference = new CaseReference("67890");
        asyncCaseMigrationService.migrateCasesAsync(readOnlyTask, List.of(caseReference), null, true);

        verify(coreCaseDataService).getCase(67890L);
        verify(readOnlyTask).migrateGeneralApplicationCaseData(caseData, gaCaseData, caseReference);
        verify(coreCaseDataService, times(0)).startGeneralApplicationUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any(CaseEvent.class));
        verify(coreCaseDataService, times(0)).submitGeneralApplicationUpdate(ArgumentMatchers.anyString(), ArgumentMatchers.any(CaseDataContent.class));
    }

    private ExcelCaseReference excelCaseReference(String caseReference) {
        ExcelCaseReference reference = new ExcelCaseReference();
        reference.setCaseReference(caseReference);
        return reference;
    }
}
