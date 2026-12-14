package uk.gov.hmcts.reform.civil.multiparty.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.Accessors;

/**
 * Marks a case as being on the new model, and holds the one cross-cutting machine that applies to the whole case:
 * whether it is still run by this service or has been handed to Caseman.
 */
@Entity
@Table(name = "case_record", schema = "multiparty")
@Getter
@Setter
@Accessors(chain = true)
@NoArgsConstructor
public class CaseRecordEntity {

    @Id
    @Column(name = "case_reference")
    private Long caseReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "online", nullable = false)
    private Online online = Online.ONLINE;

    @Column(name = "offline_reason")
    private String offlineReason;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    public boolean isOffline() {
        return online == Online.OFFLINE;
    }
}
