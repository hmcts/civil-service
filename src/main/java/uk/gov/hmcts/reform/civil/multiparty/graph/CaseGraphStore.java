package uk.gov.hmcts.reform.civil.multiparty.graph;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.civil.multiparty.repository.AgentEngagementRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.AgentRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.ClaimLineClaimantRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.ClaimLineRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.ClaimPartyRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.ClaimRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.PartyGroupMemberRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.PartyGroupRepository;
import uk.gov.hmcts.reform.civil.multiparty.repository.PartyRepository;

import java.util.List;

/**
 * Saves the rows of a case. Rows are written parents first so the foreign keys hold. Each line carries a version, so
 * two people changing different lines of one case do not block or overwrite each other, and two changing the same
 * line cannot both win.
 */
@Service
@Profile("!contract-test")
@RequiredArgsConstructor
public class CaseGraphStore {

    private final PartyRepository parties;
    private final ClaimRepository claims;
    private final ClaimPartyRepository claimParties;
    private final ClaimLineRepository lines;
    private final ClaimLineClaimantRepository lineClaimants;
    private final PartyGroupRepository groups;
    private final PartyGroupMemberRepository groupMembers;
    private final AgentRepository agents;
    private final AgentEngagementRepository engagements;
    private final JdbcTemplate jdbc;

    @Transactional
    public void save(CaseGraph graph) {
        parties.saveAllAndFlush(graph.parties());
        claims.saveAllAndFlush(graph.claims());
        claimParties.saveAllAndFlush(graph.claimParties());
        lines.saveAllAndFlush(graph.lines());
        lineClaimants.saveAllAndFlush(graph.lineClaimants());
        groups.saveAllAndFlush(graph.groups());
        groupMembers.saveAllAndFlush(graph.groupMembers());
        agents.saveAllAndFlush(graph.agents());
        engagements.saveAllAndFlush(graph.engagements());
    }

    /** Removes a case's rows, children first. Each table is cleared in one statement so claims that refer to each
     * other go together. */
    @Transactional
    public void delete(long caseReference) {
        for (String table : List.of("agent_engagement", "agent", "party_group_member", "party_group",
                                    "claim_line_claimant", "claim_line", "claim_party", "claim", "party")) {
            jdbc.update("delete from multiparty." + table + " where case_reference = ?", caseReference);
        }
    }
}
