package uk.gov.hmcts.reform.draftstore.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import uk.gov.hmcts.reform.draftstore.DraftType;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * {@link DynamicUpdate}: an UPDATE writes only the columns this request changed. Submission claims, case
 * links and expiry changes are written by targeted UPDATEs in their own transactions. Writing every column
 * back would undo one of those that committed after this request loaded the draft.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@DynamicUpdate
@Table(name = "draft_store", schema = "dbs")
public class DraftStoreEntity {

    @Id
    @NotNull
    private UUID id;

    @NotNull
    @Size(max = 200)
    @Column(name = "user_id")
    private String userId;

    @Size(max = 200)
    @Column(name = "case_id")
    private String caseId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "draft_type", length = 200)
    private DraftType draftType;

    @NotNull
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @NotNull
    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    @NotNull
    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    @NotNull
    @Column(name = "expires_at")
    private OffsetDateTime expiresAt;

    @Size(max = 200)
    @Column(name = "submission_id")
    private String submissionId;

    /**
     * Set when the draft is soft-deleted. The row stays for audit until the expired-draft purge.
     * Null means the draft can still be loaded and resumed.
     */
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;
}
