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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A litigant on the case. Solicitors, witnesses and experts are {@link AgentEntity agents}, not parties.
 */
@Entity
@Table(name = "party", schema = "multiparty")
@Getter
@Setter
@Accessors(chain = true)
@NoArgsConstructor
public class PartyEntity {

    @Id
    private UUID id;

    @Column(name = "case_reference", nullable = false)
    private long caseReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "party_type", nullable = false)
    private PartyType partyType;

    @Column(name = "title")
    private String title;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String lastName;

    @Column(name = "organisation_name")
    private String organisationName;

    @Column(name = "trading_as")
    private String tradingAs;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(name = "email")
    private String email;

    @Column(name = "phone")
    private String phone;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "address", columnDefinition = "jsonb")
    private Map<String, Object> address;

    @Column(name = "idam_user_id")
    private String idamUserId;

    @Column(name = "legacy_party_id")
    private String legacyPartyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "legacy_slot")
    private LegacySlot legacySlot;

    @Enumerated(EnumType.STRING)
    @Column(name = "breathing_space", nullable = false)
    private BreathingSpace breathingSpace = BreathingSpace.NONE;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    /**
     * The name shown for this party, built the way {@code PartyUtils.getPartyNameBasedOnType} builds it.
     */
    public String displayName() {
        return switch (partyType) {
            case INDIVIDUAL, SOLE_TRADER -> {
                String name = Stream.of(title, firstName, lastName)
                    .filter(part -> part != null && !part.isBlank())
                    .collect(Collectors.joining(" "));
                yield tradingAs == null ? name : name + " T/A " + tradingAs;
            }
            case COMPANY, ORGANISATION -> organisationName;
        };
    }
}
