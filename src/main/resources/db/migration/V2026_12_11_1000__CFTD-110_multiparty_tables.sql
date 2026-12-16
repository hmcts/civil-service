/**
 * CFTD-110 (proof of concept): parties, claims and the people who act for parties, held as rows beside the case blob.
 *
 * A case is a container. It holds any number of parties and any number of claims. A party is linked to a claim in a
 * capacity (claimant or defendant), so the same party can be a claimant on one claim and a defendant on another.
 * Progress is recorded on claim lines: one defendant on a claim, against the claimants who are being treated alike.
 * Every table carries case_reference so that a whole case loads with one indexed query per table.
 */

CREATE SCHEMA IF NOT EXISTS multiparty;

CREATE TABLE multiparty.party
(
  id             UUID         NOT NULL PRIMARY KEY,
  case_reference BIGINT       NOT NULL,
  kind           VARCHAR(20)  NOT NULL,
  name           VARCHAR(500) NOT NULL,
  idam_id        VARCHAR(64),
  -- The numbered case field this party came from (APPLICANT1, RESPONDENT2, ...); null for a party that never had one.
  legacy_slot    VARCHAR(20),
  -- The party as the CCD Party complex type holds it, so the numbered field can be rebuilt unchanged.
  details        JSONB,
  created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_party_id_case UNIQUE (id, case_reference)
);
CREATE INDEX idx_party_case ON multiparty.party (case_reference);
CREATE INDEX idx_party_idam ON multiparty.party (idam_id) WHERE idam_id IS NOT NULL;
CREATE UNIQUE INDEX uq_party_legacy_slot ON multiparty.party (case_reference, legacy_slot) WHERE legacy_slot IS NOT NULL;

CREATE TABLE multiparty.claim
(
  id              UUID        NOT NULL PRIMARY KEY,
  case_reference  BIGINT      NOT NULL,
  -- Order of the claim within the case: 1 is the claim the case was issued with.
  sequence        INT         NOT NULL,
  kind            VARCHAR(20) NOT NULL,
  -- The claim this one arose from: the claim counterclaimed against, or the claim an additional claim passes on.
  origin_claim_id UUID,
  category        VARCHAR(10) NOT NULL,
  state           VARCHAR(40) NOT NULL,
  -- A hold that can apply at any step, kept apart from the step itself.
  hold            VARCHAR(20) NOT NULL DEFAULT 'NONE',
  summary         VARCHAR(500),
  amount          NUMERIC(14, 2),
  issued_on       DATE,
  created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_claim_id_case UNIQUE (id, case_reference),
  CONSTRAINT uq_claim_sequence UNIQUE (case_reference, sequence),
  CONSTRAINT fk_claim_origin FOREIGN KEY (origin_claim_id, case_reference)
    REFERENCES multiparty.claim (id, case_reference)
);
CREATE INDEX idx_claim_case ON multiparty.claim (case_reference);

CREATE TABLE multiparty.claim_party
(
  id             UUID        NOT NULL PRIMARY KEY,
  case_reference BIGINT      NOT NULL,
  claim_id       UUID        NOT NULL,
  party_id       UUID        NOT NULL,
  capacity       VARCHAR(20) NOT NULL,
  rank           INT         NOT NULL,
  CONSTRAINT uq_claim_party UNIQUE (claim_id, party_id, capacity),
  CONSTRAINT uq_claim_party_id_claim UNIQUE (id, claim_id),
  CONSTRAINT fk_claim_party_claim FOREIGN KEY (claim_id, case_reference)
    REFERENCES multiparty.claim (id, case_reference),
  CONSTRAINT fk_claim_party_party FOREIGN KEY (party_id, case_reference)
    REFERENCES multiparty.party (id, case_reference)
);
CREATE INDEX idx_claim_party_case ON multiparty.claim_party (case_reference);
CREATE INDEX idx_claim_party_party ON multiparty.claim_party (party_id);

CREATE TABLE multiparty.claim_line
(
  id                       UUID        NOT NULL PRIMARY KEY,
  case_reference           BIGINT      NOT NULL,
  claim_id                 UUID        NOT NULL,
  defendant_claim_party_id UUID        NOT NULL,
  state                    VARCHAR(40) NOT NULL,
  response_type            VARCHAR(30),
  served_at                TIMESTAMP,
  acknowledged_at          TIMESTAMP,
  response_deadline        TIMESTAMP,
  responded_at             TIMESTAMP,
  step_deadline            TIMESTAMP,
  liability_decided        BOOLEAN     NOT NULL DEFAULT FALSE,
  -- A hold on this line alone, such as breathing space for its defendant.
  hold                     VARCHAR(20) NOT NULL DEFAULT 'NONE',
  -- Why the line ended, when it has; a fact about the outcome, not a step.
  outcome                  VARCHAR(40),
  amount_admitted          NUMERIC(14, 2),
  version                  INT         NOT NULL DEFAULT 0,
  updated_at               TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uq_claim_line_id_claim UNIQUE (id, claim_id),
  CONSTRAINT fk_claim_line_defendant FOREIGN KEY (defendant_claim_party_id, claim_id)
    REFERENCES multiparty.claim_party (id, claim_id)
);
CREATE INDEX idx_claim_line_case ON multiparty.claim_line (case_reference);

-- The claimants a line is against its defendant for. A claimant and a defendant on a claim share exactly one line.
CREATE TABLE multiparty.claim_line_claimant
(
  id                       UUID   NOT NULL PRIMARY KEY,
  case_reference           BIGINT NOT NULL,
  claim_id                 UUID   NOT NULL,
  claim_line_id            UUID   NOT NULL,
  defendant_claim_party_id UUID   NOT NULL,
  claimant_claim_party_id  UUID   NOT NULL,
  CONSTRAINT uq_line_pair UNIQUE (defendant_claim_party_id, claimant_claim_party_id),
  CONSTRAINT fk_line_claimant_line FOREIGN KEY (claim_line_id, claim_id)
    REFERENCES multiparty.claim_line (id, claim_id) ON DELETE CASCADE,
  CONSTRAINT fk_line_claimant_claimant FOREIGN KEY (claimant_claim_party_id, claim_id)
    REFERENCES multiparty.claim_party (id, claim_id)
);
CREATE INDEX idx_line_claimant_case ON multiparty.claim_line_claimant (case_reference);

-- A named set of parties, used to say who someone acts for. A group has no progress of its own.
CREATE TABLE multiparty.party_group
(
  id              UUID         NOT NULL PRIMARY KEY,
  case_reference  BIGINT       NOT NULL,
  label           VARCHAR(200) NOT NULL,
  parent_group_id UUID REFERENCES multiparty.party_group (id)
);
CREATE INDEX idx_party_group_case ON multiparty.party_group (case_reference);

CREATE TABLE multiparty.party_group_member
(
  id             UUID   NOT NULL PRIMARY KEY,
  case_reference BIGINT NOT NULL,
  group_id       UUID   NOT NULL REFERENCES multiparty.party_group (id) ON DELETE CASCADE,
  party_id       UUID   NOT NULL REFERENCES multiparty.party (id),
  CONSTRAINT uq_group_member UNIQUE (group_id, party_id)
);
CREATE INDEX idx_party_group_member_case ON multiparty.party_group_member (case_reference);

-- Someone who acts for or supports parties without being a party. Only representatives can use the service.
CREATE TABLE multiparty.agent
(
  id              UUID         NOT NULL PRIMARY KEY,
  case_reference  BIGINT       NOT NULL,
  kind            VARCHAR(20)  NOT NULL,
  name            VARCHAR(500) NOT NULL,
  organisation_id VARCHAR(64),
  idam_id         VARCHAR(64)
);
CREATE INDEX idx_agent_case ON multiparty.agent (case_reference);
CREATE INDEX idx_agent_organisation ON multiparty.agent (organisation_id) WHERE organisation_id IS NOT NULL;

-- Who an agent acts for, on which claim, and for how long. A null claim means every claim the party is on.
CREATE TABLE multiparty.agent_engagement
(
  id             UUID   NOT NULL PRIMARY KEY,
  case_reference BIGINT NOT NULL,
  agent_id       UUID   NOT NULL REFERENCES multiparty.agent (id) ON DELETE CASCADE,
  party_id       UUID REFERENCES multiparty.party (id),
  party_group_id UUID REFERENCES multiparty.party_group (id),
  claim_id       UUID REFERENCES multiparty.claim (id),
  starts_on      DATE   NOT NULL,
  ends_on        DATE,
  CONSTRAINT ck_engagement_target CHECK ((party_id IS NULL) <> (party_group_id IS NULL))
);
CREATE INDEX idx_agent_engagement_case ON multiparty.agent_engagement (case_reference);
