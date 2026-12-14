package uk.gov.hmcts.reform.civil.multiparty.access;

import uk.gov.hmcts.reform.civil.multiparty.model.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.AppointmentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The one place that decides, for a user and a case, which parties the user is or acts for, what they may see and what
 * they may do. It reads only the new model's tables (parties, positions, groups, agents, appointments): no case role or
 * CCD field permission encodes a party slot, and granting or ending an appointment changes the answer with no change
 * to the CCD definition.
 *
 * <p>The rules:
 * <ul>
 *   <li><b>Citizens</b> are the party whose {@code idam_user_id} is theirs. They act for themselves on each claim they
 *       are on, unless a representative is acting for them on that claim (a represented party acts through their
 *       representative).</li>
 *   <li><b>Representatives</b> are firms. A user acts for every party covered by an active appointment of an agent
 *       whose organisation is the user's own, on that appointment's claims only. An appointment to a group covers its
 *       current members.</li>
 *   <li><b>Witnesses and experts</b> are agents too, but never give access.</li>
 *   <li><b>Staff and judiciary</b> see the whole case. Staff may act for any party (for example to record a response
 *       that came in on paper); judiciary act through orders, not party actions, so they may not.</li>
 * </ul>
 */
public final class CaseAccessPolicy {

    public CaseAccess evaluate(CaseUser user, CaseParticipation c, LocalDateTime now) {
        Set<UUID> partiesIAm = user.isCitizen()
            ? c.parties().stream()
                .filter(party -> user.userId().equals(party.getIdamUserId()))
                .map(PartyEntity::getId)
                .collect(Collectors.toSet())
            : Set.of();

        Map<UUID, Set<UUID>> actingFor = new HashMap<>();
        for (UUID partyId : partiesIAm) {
            for (ClaimPartyEntity position : c.positionsOf(partyId)) {
                if (c.representativesOf(partyId, position.getClaimId(), now).isEmpty()) {
                    actingFor.computeIfAbsent(position.getClaimId(), claim -> new HashSet<>()).add(partyId);
                }
            }
        }
        if (user.organisationId() != null) {
            for (AppointmentEntity appointment : c.activeAppointments(now)) {
                AgentEntity agent = c.agent(appointment.getAgentId());
                if (agent.isRepresentative() && user.organisationId().equals(agent.getOrganisationId())) {
                    Set<UUID> covered = c.partiesCoveredBy(appointment);
                    for (UUID claimId : appointment.getClaimIds()) {
                        covered.stream()
                            .filter(partyId -> c.position(claimId, partyId).isPresent())
                            .forEach(partyId -> actingFor.computeIfAbsent(claimId, claim -> new HashSet<>())
                                .add(partyId));
                    }
                }
            }
        }
        Map<UUID, Set<UUID>> frozen = new HashMap<>();
        actingFor.forEach((claimId, parties) -> frozen.put(claimId, Set.copyOf(parties)));
        return new CaseAccess(c, Set.copyOf(partiesIAm), Map.copyOf(frozen), user.isInternal(), user.isStaff());
    }
}
