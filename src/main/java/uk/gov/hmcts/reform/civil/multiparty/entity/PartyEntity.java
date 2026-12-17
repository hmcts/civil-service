package uk.gov.hmcts.reform.civil.multiparty.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;
import java.util.UUID;

/**
 * A litigant on a case. Solicitors, witnesses and experts are not parties; see {@link EngagementEntity}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "party", schema = "multiparty")
public class PartyEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference")
    private long caseReference;

    @Enumerated(EnumType.STRING)
    private PartyKind kind;

    private String name;

    @Column(name = "idam_id")
    private String idamId;

    /** The numbered case field this party came from, for a case that began on the numbered model. */
    @Enumerated(EnumType.STRING)
    @Column(name = "legacy_slot")
    private LegacySlot legacySlot;

    /** The party as the CCD Party complex type holds it. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> details;
}
