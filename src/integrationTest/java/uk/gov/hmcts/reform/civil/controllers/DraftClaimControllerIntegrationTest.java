package uk.gov.hmcts.reform.civil.controllers;

import com.jayway.jsonpath.JsonPath;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.hibernate.SessionFactory;
import org.hibernate.stat.EntityStatistics;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Testcontainers;
import uk.gov.hmcts.reform.civil.BaseIntegrationTest;
import uk.gov.hmcts.reform.dashboard.data.DraftClaimRequest;
import uk.gov.hmcts.reform.dashboard.exceptions.DraftClaimAlreadyExistsException;
import uk.gov.hmcts.reform.dashboard.exceptions.DraftClaimNotFoundException;
import uk.gov.hmcts.reform.dashboard.services.DraftClaimService;
import uk.gov.hmcts.reform.draftstore.DraftType;
import uk.gov.hmcts.reform.draftstore.entities.DraftStoreEntity;
import uk.gov.hmcts.reform.draftstore.repositories.DraftStoreRepository;
import uk.gov.hmcts.reform.draftstore.services.DraftStoreService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Execution(ExecutionMode.SAME_THREAD)
public class DraftClaimControllerIntegrationTest extends BaseIntegrationTest {

    private static final String DRAFT_CLAIMS_URL = "/dashboard/draft-claims";
    private static final String DRAFT_CLAIM_BY_ID_URL = "/dashboard/draft-claims/{draft-id}";
    private static final String DRAFT_CLAIM_PAYMENT_RETENTION_URL =
        "/dashboard/draft-claims/{draft-id}/payment-retention";
    private static final String ACTIVE_DRAFT_CLAIM_URL = "/dashboard/draft-claims/active";
    private static final String DRAFT_CLAIM_BY_CASE_URL = "/dashboard/draft-claims/case/{case-id}";
    private static final String USER_ID = "user1";
    private static final Map<String, Object> PAYLOAD = Map.of("step", "claimant-details");
    private static final DraftType DRAFT_TYPE = DraftType.DRAFT_CLAIM;
    private static final long RETENTION_DAYS = 30L;
    private static final long PAYMENT_RETENTION_DAYS = DRAFT_TYPE.getPaymentRetentionDays();
    private static final String CONCURRENTLY_LINKED_CASE_ID = "12345";

    @Autowired
    private DraftStoreRepository draftStoreRepository;

    @Autowired
    private DraftClaimService draftClaimService;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private DraftStoreService draftStoreService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private DataSource dataSource;

    private UUID draftId;

    @BeforeEach
    void setUp() {
        draftStoreRepository.deleteAll();
        draftId = UUID.randomUUID();

        given(userService.getUserInfo(anyString()))
            .willReturn(
                UserInfo.builder()
                    .uid(USER_ID)
                    .sub("test@test.com")
                    .build()
            );

        OffsetDateTime now = OffsetDateTime.now();
        DraftStoreEntity draftClaim = new DraftStoreEntity();
        draftClaim.setId(draftId);
        draftClaim.setUserId(USER_ID);
        draftClaim.setCaseId(null); // Set to null so this represents a blank active draft
        draftClaim.setDraftType(DRAFT_TYPE);
        draftClaim.setPayload(new HashMap<>(Map.of("step", "active-test")));
        draftClaim.setCreatedAt(now);
        draftClaim.setUpdatedAt(now);
        draftClaim.setExpiresAt(now.plusDays(RETENTION_DAYS));

        draftStoreRepository.save(draftClaim);
    }

    @AfterEach
    void tearDown() {
        draftStoreRepository.deleteAll();
    }

    @Test
    void shouldCreateAndPersistDraftWhenNoActiveDraftExists() throws Exception {
        draftStoreRepository.deleteAll();
        DraftClaimRequest request = new DraftClaimRequest(null, PAYLOAD);

        MvcResult result = doPost(BEARER_TOKEN, request, DRAFT_CLAIMS_URL)
            .andExpect(status().isCreated())
            .andExpectAll(
                jsonPath("$.draftId").exists(),
                jsonPath("$.payload.step").value("claimant-details")
            )
            .andReturn();

        String responseBody = result.getResponse().getContentAsString();
        UUID createdDraftId = UUID.fromString(JsonPath.read(responseBody, "$.draftId"));

        DraftStoreEntity draftInDb = draftStoreRepository.findById(createdDraftId)
            .orElseThrow(() -> new AssertionError("Draft claim should be persisted in database"));

        assertThat(draftInDb.getPayload()).extracting("step").isEqualTo("claimant-details");
        assertThat(draftInDb.getUserId()).isEqualTo(USER_ID);
        assertThat(draftInDb.getExpiresAt()).isEqualTo(
            DraftStoreService.calculateExpiresAt(draftInDb.getCreatedAt(), RETENTION_DAYS)
        );
    }

    @Test
    void shouldReturnConflictAndLeaveDraftUnchangedWhenActiveBlankDraftExists() throws Exception {
        DraftStoreEntity originalDraft = saveInProgressDraft(draftId);
        OffsetDateTime originalCreatedAt = originalDraft.getCreatedAt();
        OffsetDateTime originalExpiresAt = originalDraft.getExpiresAt();

        doPost(BEARER_TOKEN, new DraftClaimRequest(null, PAYLOAD), DRAFT_CLAIMS_URL)
            .andExpect(status().isConflict());

        assertThat(draftStoreRepository.count()).isOne();
        DraftStoreEntity unchangedDraft = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should exist in DB"));
        assertThat(unchangedDraft.getCaseId()).isNull();
        assertThat(unchangedDraft.getPayload()).containsEntry("step", "active-test");
        assertThat(unchangedDraft.getCreatedAt()).isEqualTo(originalCreatedAt);
        assertThat(unchangedDraft.getExpiresAt()).isEqualTo(originalExpiresAt);
    }

    @Test
    void shouldReturnBadRequestAndNotCreateWhenCaseIdIsSentOnCreate() throws Exception {
        draftStoreRepository.deleteAll();

        doPost(BEARER_TOKEN, new DraftClaimRequest("12345", PAYLOAD), DRAFT_CLAIMS_URL)
            .andExpect(status().isBadRequest());

        assertThat(draftStoreRepository.count()).isZero();
    }

    @Test
    void shouldReturnActiveDraftForCase() throws Exception {
        draftStoreRepository.deleteAll();
        OffsetDateTime now = OffsetDateTime.now();
        draftStoreRepository.save(draftClaim(draftId, now, now.plusDays(RETENTION_DAYS), "payment-step", "12345"));

        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_CASE_URL, "12345")
            .andExpectAll(
                status().isOk(),
                jsonPath("$.draftId").value(draftId.toString()),
                jsonPath("$.caseId").value("12345"),
                jsonPath("$.payload.step").value("payment-step")
            );
    }

    @Test
    void shouldAllowNewBlankDraftWhileSubmittedDraftAwaitsPayment() throws Exception {
        // Submit: the blank draft is linked to the CCD case
        doDraftPut(BEARER_TOKEN, new DraftClaimRequest("12345", PAYLOAD), draftId)
            .andExpect(status().isOk());

        // A submitted draft is no longer the users active draft
        doGet(BEARER_TOKEN, ACTIVE_DRAFT_CLAIM_URL)
            .andExpect(status().isNoContent());

        // The user starts another claim while the first is unpaid
        doPost(BEARER_TOKEN, new DraftClaimRequest(null, PAYLOAD), DRAFT_CLAIMS_URL)
            .andExpectAll(
                status().isCreated(),
                jsonPath("$.caseId").doesNotExist()
            );

        // The unpaid draft can still be loaded by its case id
        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_CASE_URL, "12345")
            .andExpectAll(
                status().isOk(),
                jsonPath("$.draftId").value(draftId.toString())
            );

        assertThat(draftStoreRepository.findByUserIdAndDraftTypeAndDeletedAtIsNull(USER_ID, DRAFT_TYPE)).hasSize(2);
    }

    @Test
    void shouldReturnNoContentWhenUserHasNoDraft() throws Exception {
        draftStoreRepository.deleteAll();

        doGet(BEARER_TOKEN, ACTIVE_DRAFT_CLAIM_URL)
            .andExpect(status().isNoContent());
    }

    @Test
    void shouldReturnNoContentWhenNoDraftExistsForCase() throws Exception {
        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_CASE_URL, "12345")
            .andExpect(status().isNoContent());
    }

    @Test
    void shouldReturnNoContentWhenCaseDraftIsExpired() throws Exception {
        draftStoreRepository.deleteAll();
        OffsetDateTime expiredDate = OffsetDateTime.now().minusDays(RETENTION_DAYS + 1);
        draftStoreRepository.save(draftClaim(
            draftId,
            expiredDate,
            expiredDate.plusDays(RETENTION_DAYS),
            "payment-step",
            "12345"
        ));

        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_CASE_URL, "12345")
            .andExpect(status().isNoContent());

        assertThat(draftStoreRepository.findById(draftId)).isPresent();
    }

    @Test
    void shouldReturnNoContentWhenDifferentUserRequestsDraftForCase() throws Exception {
        draftStoreRepository.deleteAll();
        OffsetDateTime now = OffsetDateTime.now();
        draftStoreRepository.save(draftClaim(draftId, now, now.plusDays(RETENTION_DAYS), "payment-step", "12345"));
        String otherUserToken = "Bearer other-user";
        given(userService.getUserInfo(otherUserToken))
            .willReturn(UserInfo.builder().uid("user2").build());

        doGet(otherUserToken, DRAFT_CLAIM_BY_CASE_URL, "12345")
            .andExpect(status().isNoContent());
    }

    @Test
    void shouldCreateDraftWhenDifferentUserHasActiveDraft() throws Exception {
        String otherUserToken = "Bearer other-user";
        given(userService.getUserInfo(otherUserToken))
            .willReturn(UserInfo.builder().uid("user2").build());

        doPost(otherUserToken, new DraftClaimRequest(null, PAYLOAD), DRAFT_CLAIMS_URL)
            .andExpect(status().isCreated());

        assertThat(draftStoreRepository.count()).isEqualTo(2);
    }

    @Test
    void shouldCreateOneDraftAndRejectTheOtherWhenTwoCreatesRunConcurrently() throws Exception {
        draftStoreRepository.deleteAll();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<DraftStoreEntity> created = Collections.synchronizedList(new ArrayList<>());
        List<DraftClaimAlreadyExistsException> conflicts = Collections.synchronizedList(new ArrayList<>());

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Runnable createDraft = () -> {
                try {
                    ready.countDown();
                    start.await();
                    created.add(draftClaimService.createDraftClaim(USER_ID, new HashMap<>(PAYLOAD)));
                } catch (DraftClaimAlreadyExistsException ex) {
                    conflicts.add(ex);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
            };
            final Future<?> first = executor.submit(createDraft);
            final Future<?> second = executor.submit(createDraft);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }

        assertThat(created).hasSize(1);
        assertThat(conflicts).hasSize(1);
        assertThat(draftStoreRepository.findByUserIdAndDraftTypeAndDeletedAtIsNull(USER_ID, DRAFT_TYPE))
            .singleElement()
            .extracting(DraftStoreEntity::getId)
            .isEqualTo(created.getFirst().getId());
    }

    @Test
    void shouldRejectDuplicateDraftWhenUserAlreadyHasDraftClaim() {
        draftStoreRepository.deleteAll(); // Clean state before testing
        OffsetDateTime now = OffsetDateTime.now();
        DraftStoreEntity duplicateDraft = draftClaim(
            UUID.randomUUID(),
            now,
            now.plusDays(RETENTION_DAYS),
            "duplicate",
            "12345"
        );

        draftStoreRepository.saveAndFlush(draftClaim(UUID.randomUUID(), now, now.plusDays(RETENTION_DAYS), "original", "12345"));
        assertThatThrownBy(() -> draftStoreRepository.saveAndFlush(duplicateDraft))
            .isInstanceOf(DataIntegrityViolationException.class);

        draftStoreRepository.deleteAll();
    }

    @Test
    void shouldReturnDraftWhenDraftExists() throws Exception {
        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpectAll(
                status().is(HttpStatus.OK.value()),
                jsonPath("$.draftId").value(draftId.toString()),
                jsonPath("$.payload.step").value("active-test")
            );
    }

    @Test
    void shouldReturnDraftWhenActiveDraftExists() throws Exception {
        saveInProgressDraft(draftId);

        doGet(BEARER_TOKEN, ACTIVE_DRAFT_CLAIM_URL)
            .andExpectAll(
                status().is(HttpStatus.OK.value()),
                jsonPath("$.draftId").value(draftId.toString()),
                jsonPath("$.payload.step").value("active-test")
            );
    }

    @Test
    void shouldUpdatePayloadAndTimestampWhenDraftExists() throws Exception {
        DraftStoreEntity draftClaim = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should exist in DB"));
        OffsetDateTime initialUpdatedAt = draftClaim.getUpdatedAt();

        Map<String, Object> updatedPayload = Map.of("step", "updated-step");
        DraftClaimRequest updatedRequest = new DraftClaimRequest(null, updatedPayload);

        doDraftPut(BEARER_TOKEN, updatedRequest, draftId)
            .andExpectAll(
                status().isOk(),
                jsonPath("$.draftId").value(draftId.toString()),
                jsonPath("$.payload.step").value("updated-step"));

        DraftStoreEntity updatedEntity = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should exist in DB"));

        assertThat(updatedEntity.getPayload()).extracting("step").isEqualTo("updated-step");
        assertThat(updatedEntity.getUpdatedAt()).isAfter(initialUpdatedAt);
    }

    @Test
    void shouldPreserveCreationAndExpiryTimestampsWhenDraftIsUpdated() throws Exception {
        DraftStoreEntity initialDraft = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should exist in db"));
        OffsetDateTime initialCreatedAt = initialDraft.getCreatedAt();
        OffsetDateTime initialExpiresAt = initialDraft.getExpiresAt();

        Map<String, Object> updatedPayload = Map.of("step", "updated-step");
        DraftClaimRequest updatedRequest = new DraftClaimRequest(null, updatedPayload);

        doDraftPut(BEARER_TOKEN, updatedRequest, draftId)
            .andExpect(status().isOk());

        DraftStoreEntity updatedEntity = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should exist in DB"));

        assertThat(updatedEntity.getCreatedAt()).isEqualTo(initialCreatedAt);
        assertThat(updatedEntity.getExpiresAt()).isEqualTo(initialExpiresAt);
    }

    @Test
    void shouldReadAndWriteTheDraftOnceWhenDraftIsUpdated() throws Exception {
        EntityStatistics draftStatistics = recordDraftStatistics(() ->
            doDraftPut(BEARER_TOKEN, new DraftClaimRequest(null, Map.of("step", "updated-step")), draftId)
                .andExpect(status().isOk())
        );

        // One load of the owned draft and one UPDATE. Saving through a new transaction used to merge it into
        // a second persistence context (a second load and UPDATE) and then flush it again on commit.
        assertThat(draftStatistics.getLoadCount()).isEqualTo(1);
        assertThat(draftStatistics.getUpdateCount()).isEqualTo(1);
        assertThat(draftStoreRepository.findById(draftId).orElseThrow().getPayload())
            .extracting("step").isEqualTo("updated-step");
    }

    @Test
    void shouldReadAndWriteTheDraftOnceWhenUpdateLinksCaseWithNestedPayload() throws Exception {
        // Nested objects, decimals and integers go through the jsonb round trip that Hibernate's dirty check
        // compares against. A value that came back as a different type would leave the draft dirty after
        // the flush and the commit would write it a second time.
        Map<String, Object> payload = Map.of(
            "step", "payment",
            "draftClaimCacheTtlDays", RETENTION_DAYS,
            "totalClaimAmount", 1234.56,
            "claimant", Map.of("name", "Jane", "address", Map.of("postCode", "SW1A 1AA")),
            "claimAmountBreakup", List.of(Map.of("reason", "rent", "amount", 1000), Map.of("amount", 234.56))
        );

        EntityStatistics draftStatistics = recordDraftStatistics(() ->
            doDraftPut(BEARER_TOKEN, new DraftClaimRequest("12345", payload), draftId)
                .andExpect(status().isOk())
        );

        assertThat(draftStatistics.getLoadCount()).isEqualTo(1);
        assertThat(draftStatistics.getUpdateCount()).isEqualTo(1);
        DraftStoreEntity updated = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(updated.getCaseId()).isEqualTo("12345");
        assertThat(((Number) updated.getPayload().get("totalClaimAmount")).doubleValue()).isEqualTo(1234.56);
        assertThat(updated.getPayload())
            .extractingByKey("claimant").asInstanceOf(InstanceOfAssertFactories.MAP)
            .containsEntry("name", "Jane");
    }

    @Test
    void shouldSetExpiryTo30DaysAfterDraftCreationWhenDraftIsCreated() {
        DraftStoreEntity draftInDB = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should exist in DB"));

        assertThat(draftInDB.getExpiresAt()).isEqualTo(draftInDB.getCreatedAt().plusDays(30));
    }

    @Test
    void shouldNotReturnExpiredDraftByIdOrAsActive() throws Exception {
        draftStoreRepository.deleteById(draftId);
        OffsetDateTime expiredDate = OffsetDateTime.now().minusDays(RETENTION_DAYS + 1);

        draftStoreRepository.save(draftClaim(
            draftId,
            expiredDate,
            OffsetDateTime.now().minusDays(1)
        ));

        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNotFound());

        doGet(BEARER_TOKEN, ACTIVE_DRAFT_CLAIM_URL)
            .andExpect(status().isNoContent());
    }

    @Test
    void shouldReturnNotFoundWhenUpdatingExpiredDraft() throws Exception {
        draftStoreRepository.deleteById(draftId);
        OffsetDateTime expiredDate = OffsetDateTime.now().minusDays(RETENTION_DAYS + 1);
        draftStoreRepository.save(draftClaim(
            draftId,
            expiredDate,
            expiredDate.plusDays(RETENTION_DAYS)
        ));

        DraftClaimRequest updateRequest = new DraftClaimRequest(
            "updated-case-id",
            Map.of("step", "updated-step")
        );

        doDraftPut(BEARER_TOKEN, updateRequest, draftId)
            .andExpect(status().isNotFound());

        assertThat(draftStoreRepository.count()).isOne();
        DraftStoreEntity expiredDraft = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Expired draft claim should remain in DB"));
        assertThat(expiredDraft.getPayload()).containsEntry("step", "expired-test");
    }

    @Test
    void shouldReplaceExpiredDraftWhenCreatingDraftClaim() throws Exception {
        draftStoreRepository.deleteById(draftId);
        OffsetDateTime expiredDate = OffsetDateTime.now().minusDays(RETENTION_DAYS + 1);
        draftStoreRepository.save(draftClaim(
            draftId,
            expiredDate,
            expiredDate.plusDays(RETENTION_DAYS),
            "expired-test",
            null
        ));

        MvcResult result = doPost(
            BEARER_TOKEN,
            new DraftClaimRequest(null, PAYLOAD),
            DRAFT_CLAIMS_URL
        )
            .andExpect(status().isCreated())
            .andReturn();

        UUID newDraftId = UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.draftId"));
        assertThat(newDraftId).isNotEqualTo(draftId);
        DraftStoreEntity replaced = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Expired draft should be soft-deleted, not removed"));
        assertThat(replaced.getDeletedAt()).isNotNull();
        assertThat(draftStoreRepository.count()).isEqualTo(2);

        DraftStoreEntity newDraft = draftStoreRepository.findById(newDraftId)
            .orElseThrow(() -> new AssertionError("New draft claim should exist in DB"));
        assertThat(newDraft.getExpiresAt()).isEqualTo(
            DraftStoreService.calculateExpiresAt(newDraft.getCreatedAt(), RETENTION_DAYS)
        );
    }

    @Test
    void shouldReturnNotFoundWhenDifferentUserAccessesDraft() throws Exception {
        String bearerToken2 = "Bearer jgiofdjbinaiogokfabinnaojpefjeapb.user2";

        given(userService.getUserInfo(bearerToken2))
            .willReturn(UserInfo.builder().uid("2").build());

        doGet(bearerToken2, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNotFound());

        DraftClaimRequest updateRequest = new DraftClaimRequest("1234", Map.of("step", "unauthorised-step"));
        doDraftPut(bearerToken2, updateRequest, draftId)
            .andExpect(status().isNotFound());

        doDelete(bearerToken2, null, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNotFound());

        DraftStoreEntity draftClaim = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should still exist in DB"));

        assertThat(draftClaim.getUserId()).isEqualTo(USER_ID);
    }

    @Test
    void shouldSoftDeleteDraftWhenOwnedByUserAndRefuseToResumeIt() throws Exception {
        assertThat(draftStoreRepository.findById(draftId)).isPresent();

        doDelete(BEARER_TOKEN, null, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNoContent());

        DraftStoreEntity deleted = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Soft-deleted draft should remain in the database"));
        assertThat(deleted.getDeletedAt()).isNotNull();
        assertThat(deleted.getPayload()).containsEntry("step", "active-test");
        assertThat(deleted.getUserId()).isEqualTo(USER_ID);

        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNotFound());
        doGet(BEARER_TOKEN, ACTIVE_DRAFT_CLAIM_URL)
            .andExpect(status().isNoContent());

        doDelete(BEARER_TOKEN, null, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNotFound());
        assertThat(draftStoreRepository.findById(draftId)).isPresent();
    }

    @Test
    void shouldLeaveOtherDraftsAndAllowANewDraftAfterSoftDelete() throws Exception {
        OffsetDateTime now = OffsetDateTime.now();
        UUID otherUserDraftId = UUID.randomUUID();
        UUID caseDraftId = UUID.randomUUID();
        draftStoreRepository.save(new DraftStoreEntity(
            otherUserDraftId,
            "user2",
            null,
            DRAFT_TYPE,
            new HashMap<>(Map.of("step", "other-user")),
            now,
            now,
            now.plusDays(RETENTION_DAYS),
            null,
            null
        ));
        draftStoreRepository.save(new DraftStoreEntity(
            caseDraftId,
            USER_ID,
            "12345",
            DRAFT_TYPE,
            new HashMap<>(Map.of("step", "awaiting-payment")),
            now,
            now,
            now.plusDays(RETENTION_DAYS),
            null,
            null
        ));

        doDelete(BEARER_TOKEN, null, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNoContent());

        assertThat(draftStoreRepository.findById(draftId).orElseThrow().getDeletedAt()).isNotNull();
        assertThat(draftStoreRepository.findById(otherUserDraftId).orElseThrow().getDeletedAt()).isNull();
        assertThat(draftStoreRepository.findById(caseDraftId).orElseThrow().getDeletedAt()).isNull();

        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_CASE_URL, "12345")
            .andExpectAll(
                status().isOk(),
                jsonPath("$.draftId").value(caseDraftId.toString())
            );

        doPost(BEARER_TOKEN, new DraftClaimRequest(null, PAYLOAD), DRAFT_CLAIMS_URL)
            .andExpect(status().isCreated());

        assertThat(draftStoreRepository.findById(otherUserDraftId).orElseThrow().getDeletedAt()).isNull();
        assertThat(draftStoreRepository.findById(caseDraftId).orElseThrow().getDeletedAt()).isNull();
    }

    @Test
    void shouldSoftDeleteSubmittedDraftSoItIsNotInProgress() throws Exception {
        doDraftPut(BEARER_TOKEN, new DraftClaimRequest("12345", PAYLOAD), draftId)
            .andExpect(status().isOk());
        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_CASE_URL, "12345")
            .andExpect(status().isOk());

        doDelete(BEARER_TOKEN, null, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNoContent());

        DraftStoreEntity submitted = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(submitted.getDeletedAt()).isNotNull();
        assertThat(submitted.getCaseId()).isEqualTo("12345");
        assertThat(submitted.getPayload()).containsEntry("step", "claimant-details");

        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNotFound());
        doGet(BEARER_TOKEN, ACTIVE_DRAFT_CLAIM_URL)
            .andExpect(status().isNoContent());
        doGet(BEARER_TOKEN, DRAFT_CLAIM_BY_CASE_URL, "12345")
            .andExpect(status().isNoContent());
    }

    @Test
    void shouldCalculateExpiryFromDraftTypeRetentionWhenDraftIsCreated() throws Exception {
        draftStoreRepository.deleteAll();
        Map<String, Object> payload = Map.of(
            "step", "claimant-details",
            "draftClaimCacheTtlDays", RETENTION_DAYS
        );

        MvcResult result = doPost(BEARER_TOKEN, new DraftClaimRequest(null, payload), DRAFT_CLAIMS_URL)
            .andExpect(status().isCreated())
            .andReturn();

        UUID createdDraftId = UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.draftId"));
        DraftStoreEntity draftInDb = draftStoreRepository.findById(createdDraftId)
            .orElseThrow(() -> new AssertionError("Draft claim should be persisted in database"));

        assertThat(draftInDb.getDraftType()).isEqualTo(DRAFT_TYPE);
        assertThat(((Number) draftInDb.getPayload().get("draftClaimCacheTtlDays")).longValue())
            .isEqualTo(RETENTION_DAYS);
        assertThat(draftInDb.getExpiresAt()).isEqualTo(
            DraftStoreService.calculateExpiresAt(draftInDb.getCreatedAt(), RETENTION_DAYS)
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 14L, 9999L})
    void shouldRejectOutOfPolicyPayloadTtlWhenDraftIsCreated(long payloadTtlDays) throws Exception {
        draftStoreRepository.deleteAll();
        Map<String, Object> payload = Map.of(
            "step", "claimant-details",
            "draftClaimCacheTtlDays", payloadTtlDays
        );

        doPost(BEARER_TOKEN, new DraftClaimRequest(null, payload), DRAFT_CLAIMS_URL)
            .andExpect(status().isBadRequest());

        assertThat(draftStoreRepository.count()).isZero();
    }

    @Test
    void shouldShortenExpiryToPaymentRetentionWhenRequested() throws Exception {
        DraftStoreEntity before = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should exist in DB"));
        OffsetDateTime originalExpiry = before.getExpiresAt();

        MvcResult result = doPut(BEARER_TOKEN, null, DRAFT_CLAIM_PAYMENT_RETENTION_URL, draftId)
            .andExpect(status().isOk())
            .andReturn();

        DraftStoreEntity after = draftStoreRepository.findById(draftId)
            .orElseThrow(() -> new AssertionError("Draft claim should still exist in DB"));
        assertThat(after.getExpiresAt()).isBefore(originalExpiry);
        assertThat(after.getExpiresAt()).isEqualTo(
            DraftStoreService.calculateExpiresAt(after.getUpdatedAt(), PAYMENT_RETENTION_DAYS)
        );
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.expiresAt"))
            .isNotBlank();
    }

    @Test
    void shouldCreateClaimLinkAndDeleteDraftWithOneConnectionFromThePool() throws Exception {
        draftStoreRepository.deleteAll();
        // With every pooled connection but one held, an operation that kept a connection in an outer
        // transaction while a REQUIRES_NEW write waited for a second would time out and fail
        List<Connection> held = holdAllButOnePooledConnection();
        try {
            MvcResult created = doPost(BEARER_TOKEN, new DraftClaimRequest(null, PAYLOAD), DRAFT_CLAIMS_URL)
                .andExpect(status().isCreated())
                .andReturn();
            UUID createdId = UUID.fromString(JsonPath.read(created.getResponse().getContentAsString(), "$.draftId"));

            assertThat(draftStoreService.claimSubmission(createdId, USER_ID, "submission-1", DRAFT_TYPE)).isTrue();
            assertThat(draftStoreService.linkCaseId(createdId, USER_ID, "12345", DRAFT_TYPE))
                .hasValueSatisfying(linked -> assertThat(linked.getCaseId()).isEqualTo("12345"));
            doPut(BEARER_TOKEN, null, DRAFT_CLAIM_PAYMENT_RETENTION_URL, createdId)
                .andExpect(status().isOk());
            doDelete(BEARER_TOKEN, null, DRAFT_CLAIM_BY_ID_URL, createdId)
                .andExpect(status().isNoContent());
        } finally {
            for (Connection connection : held) {
                connection.close();
            }
        }

        assertThat(draftStoreRepository.findAll())
            .singleElement()
            .extracting(DraftStoreEntity::getDeletedAt)
            .isNotNull();
    }

    @Test
    void shouldReturnConflictAndKeepCaseLinkWhenUpdateMovesDraftToAnotherCase() throws Exception {
        draftStoreRepository.deleteAll();
        OffsetDateTime now = OffsetDateTime.now();
        draftStoreRepository.save(draftClaim(draftId, now, now.plusDays(RETENTION_DAYS), "payment-step", "12345"));

        // A stale tab still holding a different claim
        doDraftPut(BEARER_TOKEN, new DraftClaimRequest("67890", Map.of("step", "stale-tab")), draftId)
            .andExpect(status().isConflict());

        DraftStoreEntity unchanged = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(unchanged.getCaseId()).isEqualTo("12345");
        assertThat(unchanged.getPayload()).containsEntry("step", "payment-step");

        // The UI sends the linked case id again on every save
        doDraftPut(BEARER_TOKEN, new DraftClaimRequest("12345", Map.of("step", "paid")), draftId)
            .andExpect(status().isOk());
        assertThat(draftStoreRepository.findById(draftId).orElseThrow().getPayload())
            .containsEntry("step", "paid");
    }

    @Test
    void shouldReturnConflictWhenUpdateLinksCaseAlreadyLinkedToAnotherDraft() throws Exception {
        OffsetDateTime now = OffsetDateTime.now();
        draftStoreRepository.save(draftClaim(
            UUID.randomUUID(),
            now,
            now.plusDays(RETENTION_DAYS),
            "payment-step",
            "12345"
        ));

        doDraftPut(BEARER_TOKEN, new DraftClaimRequest("12345", Map.of("step", "second-claim")), draftId)
            .andExpect(status().isConflict());

        DraftStoreEntity blankDraft = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(blankDraft.getCaseId()).isNull();
        assertThat(blankDraft.getPayload()).containsEntry("step", "active-test");
    }

    @Test
    void shouldKeepSubmissionClaimThatCommitsWhileDraftUpdateIsInFlight() {
        OffsetDateTime now = OffsetDateTime.now();

        // The steps of a draft PUT, with a submission claim committing between its read and its write
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            DraftStoreEntity draft = draftStoreRepository.findById(draftId).orElseThrow();
            assertThat(draftStoreService.claimSubmission(draftId, USER_ID, "submission-1", DRAFT_TYPE)).isTrue();
            draft.setPayload(new HashMap<>(Map.of("step", "edited")));
            draft.setUpdatedAt(now);
            draftStoreRepository.saveAndFlush(draft);
        });

        // Writing every column back would have set submission_id to the null this transaction read, so the
        // CCD create callback could no longer find the draft to link
        DraftStoreEntity after = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(after.getSubmissionId()).isEqualTo("submission-1");
        assertThat(after.getPayload()).containsEntry("step", "edited");
    }

    @Test
    void shouldNotWritePayloadWhenDeleteCommitsBeforeTheUpdateLocksTheRow() throws Exception {
        try (ExecutorService executor = Executors.newSingleThreadExecutor();
             Connection otherRequest = dataSource.getConnection()) {
            otherRequest.setAutoCommit(false);
            try (PreparedStatement markDeleted = otherRequest.prepareStatement(
                "UPDATE dbs.draft_store SET deleted_at = now() WHERE id = ? AND deleted_at IS NULL")) {
                markDeleted.setObject(1, draftId);
                assertThat(markDeleted.executeUpdate()).isEqualTo(1);
            }

            Future<?> update = executor.submit(() -> {
                try {
                    draftClaimService.updateDraftClaim(
                        draftId,
                        USER_ID,
                        null,
                        new HashMap<>(Map.of("step", "stale-tab"))
                    );
                    throw new AssertionError("Update of a deleted draft should not succeed");
                } catch (DraftClaimNotFoundException ex) {
                    return null;
                }
            });
            awaitWriteBlockedBy(otherRequest);
            otherRequest.commit();
            update.get(10, TimeUnit.SECONDS);
        }

        DraftStoreEntity deleted = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(deleted.getDeletedAt()).isNotNull();
        assertThat(deleted.getPayload()).containsEntry("step", "active-test");
    }

    @Test
    void shouldReturnNotFoundWhenPaymentRetentionIsAppliedToASoftDeletedDraft() throws Exception {
        doDelete(BEARER_TOKEN, null, DRAFT_CLAIM_BY_ID_URL, draftId)
            .andExpect(status().isNoContent());
        OffsetDateTime expiresAt = draftStoreRepository.findById(draftId).orElseThrow().getExpiresAt();

        doPut(BEARER_TOKEN, null, DRAFT_CLAIM_PAYMENT_RETENTION_URL, draftId)
            .andExpect(status().isNotFound());

        DraftStoreEntity deleted = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(deleted.getDeletedAt()).isNotNull();
        assertThat(deleted.getExpiresAt()).isEqualTo(expiresAt);
    }

    @Test
    void shouldReturnConflictWhenAnotherCaseLinkCommitsWhileUpdateIsInFlight() {
        assertThatThrownBy(() -> updateWhileAnotherRequestLinksCase("67890"))
            .isInstanceOfSatisfying(ResponseStatusException.class, ex ->
                assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        // Writing case_id from the draft this update read would have moved it off the case linked meanwhile
        DraftStoreEntity after = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(after.getCaseId()).isEqualTo(CONCURRENTLY_LINKED_CASE_ID);
        assertThat(after.getPayload()).containsEntry("step", "active-test");
    }

    @Test
    void shouldSaveUpdateWhenTheSameCaseLinkCommitsWhileItIsInFlight() throws Exception {
        DraftStoreEntity updated = updateWhileAnotherRequestLinksCase(CONCURRENTLY_LINKED_CASE_ID);

        assertThat(updated.getCaseId()).isEqualTo(CONCURRENTLY_LINKED_CASE_ID);
        DraftStoreEntity after = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(after.getCaseId()).isEqualTo(CONCURRENTLY_LINKED_CASE_ID);
        assertThat(after.getPayload()).containsEntry("step", "second-tab");
    }

    @Test
    void shouldWriteOnlyTheExpiryWhenApplyingPaymentRetention() throws Exception {
        EntityStatistics draftStatistics = recordDraftStatistics(() ->
            doPut(BEARER_TOKEN, null, DRAFT_CLAIM_PAYMENT_RETENTION_URL, draftId)
                .andExpect(status().isOk())
        );

        // The expiry is written by one targeted UPDATE, which entity statistics do not count. Changing the
        // loaded draft as well used to flush a second, whole-row UPDATE on commit, writing back the payload
        // as it was when this request read it.
        assertThat(draftStatistics.getLoadCount()).isEqualTo(1);
        assertThat(draftStatistics.getUpdateCount()).isZero();
        DraftStoreEntity after = draftStoreRepository.findById(draftId).orElseThrow();
        assertThat(after.getExpiresAt()).isEqualTo(
            DraftStoreService.calculateExpiresAt(after.getUpdatedAt(), PAYMENT_RETENTION_DAYS)
        );
        assertThat(after.getPayload()).containsEntry("step", "active-test");
    }

    private ResultActions doDraftPut(String authorisation, DraftClaimRequest request, UUID draftClaimId)
        throws Exception {
        return mockMvc.perform(
            MockMvcRequestBuilders.put(DRAFT_CLAIM_BY_ID_URL, draftClaimId)
                .header(HttpHeaders.AUTHORIZATION, authorisation)
                .contentType(MediaType.APPLICATION_JSON)
                .content(toJson(request))
        );
    }

    /**
     * Counts Hibernate work on {@link DraftStoreEntity} only. The statistics belong to the whole
     * SessionFactory, which other threads share (schedulers, async handlers), but none of them load or
     * update draft entities. The previous statistics setting is restored for later tests in the fork.
     *
     * <p>{@code request} is a {@link Callable} rather than a nested functional interface on purpose: Gradle
     * deals test class files out to the CI forks in turn, so one extra class file here changes which fork
     * runs every class after it. The forks share one database in CI, and the dashboard tests then run in
     * both at once and delete each other's rows.
     */
    private EntityStatistics recordDraftStatistics(Callable<?> request) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean wasEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            request.call();
            return statistics.getEntityStatistics(DraftStoreEntity.class.getName());
        } finally {
            statistics.setStatisticsEnabled(wasEnabled);
        }
    }

    /**
     * Updates the blank draft with {@code sentCaseId} while another request is linking it to
     * {@link #CONCURRENTLY_LINKED_CASE_ID}. The update reads the draft before that link commits, so it sees no
     * case id, and writes after it.
     */
    private DraftStoreEntity updateWhileAnotherRequestLinksCase(String sentCaseId) throws Exception {
        // Resources close in reverse order: the connection's close rolls back an uncommitted link and frees the
        // row lock before the executor's close waits for the update, so a failed assertion cannot hang the test
        try (ExecutorService executor = Executors.newSingleThreadExecutor();
             Connection otherRequest = dataSource.getConnection()) {
            otherRequest.setAutoCommit(false);
            try (PreparedStatement link = otherRequest.prepareStatement(
                "UPDATE dbs.draft_store SET case_id = ? WHERE id = ?")) {
                link.setString(1, CONCURRENTLY_LINKED_CASE_ID);
                link.setObject(2, draftId);
                assertThat(link.executeUpdate()).isEqualTo(1);
            }

            Future<DraftStoreEntity> update = executor.submit(() -> draftClaimService.updateDraftClaim(
                draftId,
                USER_ID,
                sentCaseId,
                new HashMap<>(Map.of("step", "second-tab"))
            ));
            awaitWriteBlockedBy(otherRequest);
            otherRequest.commit();

            try {
                return update.get(10, TimeUnit.SECONDS);
            } catch (ExecutionException ex) {
                if (ex.getCause() instanceof Exception cause) {
                    throw cause;
                }
                throw ex;
            }
        }
    }

    /**
     * Waits until another connection is waiting for a row lock that {@code lockHolder} holds. Matching on the
     * holder's backend pid ignores lock waits in the other CI fork, which shares this database.
     */
    private void awaitWriteBlockedBy(Connection lockHolder) throws SQLException, InterruptedException {
        int holderPid;
        try (Statement statement = lockHolder.createStatement();
             ResultSet pid = statement.executeQuery("SELECT pg_backend_pid()")) {
            pid.next();
            holderPid = pid.getInt(1);
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        try (Connection monitor = dataSource.getConnection();
             PreparedStatement blocked = monitor.prepareStatement(
                 "SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))")) {
            blocked.setInt(1, holderPid);
            while (System.nanoTime() < deadline) {
                try (ResultSet count = blocked.executeQuery()) {
                    count.next();
                    if (count.getInt(1) > 0) {
                        return;
                    }
                }
                TimeUnit.MILLISECONDS.sleep(20);
            }
        }
        throw new AssertionError("The draft update never waited for the other request's row lock");
    }

    private List<Connection> holdAllButOnePooledConnection() throws SQLException {
        int poolSize = dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize();
        List<Connection> held = new ArrayList<>();
        try {
            for (int i = 1; i < poolSize; i++) {
                held.add(dataSource.getConnection());
            }
        } catch (SQLException ex) {
            for (Connection connection : held) {
                connection.close();
            }
            throw ex;
        }
        return held;
    }

    private DraftStoreEntity saveInProgressDraft(UUID id) {
        draftStoreRepository.deleteAll();
        OffsetDateTime now = OffsetDateTime.now();
        draftStoreRepository.saveAndFlush(draftClaim(
            id,
            now,
            now.plusDays(RETENTION_DAYS),
            "active-test",
            null
        ));
        return draftStoreRepository.findById(id)
            .orElseThrow(() -> new AssertionError("In-progress draft should exist in DB"));
    }

    private DraftStoreEntity draftClaim(UUID id,
                                        OffsetDateTime createdAt,
                                        OffsetDateTime expiresAt) {
        return draftClaim(id, createdAt, expiresAt, "expired-test", null);
    }

    private DraftStoreEntity draftClaim(UUID id,
                                        OffsetDateTime createdAt,
                                        OffsetDateTime expiresAt,
                                        String step,
                                        String caseId) {
        return new DraftStoreEntity(
            id,
            USER_ID,
            caseId,
            DRAFT_TYPE,
            new HashMap<>(Map.of("step", step)),
            createdAt,
            createdAt,
            expiresAt,
            null,
            null
        );
    }
}
