/**
 * CFTD-110 multiparty PoC: parties, claims and the people who act for parties, held beside the case blob.
 *
 * A case is a container for any number of claims and parties. A party's capacity on a claim, and its state on that
 * claim, live on claim_party. Representatives, witnesses and experts are agents, never parties. Every table carries
 * the case reference, so one case loads with one query per table and no joins.
 */

CREATE SCHEMA IF NOT EXISTS multiparty;

-- One row per case on the new model. Taking a case offline hands the whole case to Caseman, so the offline machine
-- sits on the case; the CCD case state itself stays in ccd.case_data and is derived (see CaseStateDeriver).
CREATE TABLE multiparty.case_record
(
  case_reference BIGINT      NOT NULL PRIMARY KEY,
  online         VARCHAR(20) NOT NULL DEFAULT 'ONLINE',
  offline_reason VARCHAR(100),
  version        INT         NOT NULL DEFAULT 0
);

-- A litigant. Solicitors, witnesses and experts are not parties.
CREATE TABLE multiparty.party
(
  id                UUID         NOT NULL PRIMARY KEY,
  case_reference    BIGINT       NOT NULL,
  party_type        VARCHAR(20)  NOT NULL,
  title             VARCHAR(50),
  first_name        VARCHAR(200),
  last_name         VARCHAR(200),
  organisation_name VARCHAR(400),
  trading_as        VARCHAR(400),
  date_of_birth     DATE,
  email             VARCHAR(320),
  phone             VARCHAR(50),
  address           JSONB,
  -- set when an unrepresented party links their own account to the case
  idam_user_id      VARCHAR(64),
  -- Party.partyID in the case blob, kept so the two can be matched while both exist
  legacy_party_id   VARCHAR(64),
  -- applicant1/applicant2/respondent1/respondent2: the numbered slot this party is projected into, if any
  legacy_slot       VARCHAR(20),
  -- breathing space applies to a debtor across every claim, so it sits on the party (cross-cutting machine)
  breathing_space   VARCHAR(20)  NOT NULL DEFAULT 'NONE',
  display_order     INT          NOT NULL,
  version           INT          NOT NULL DEFAULT 0,
  CONSTRAINT uq_party_case_slot UNIQUE (case_reference, legacy_slot)
);
CREATE INDEX idx_party_case ON multiparty.party (case_reference);
CREATE INDEX idx_party_idam_user ON multiparty.party (idam_user_id) WHERE idam_user_id IS NOT NULL;

-- A claim: the original claim, a counterclaim, or an additional claim. CPR Part 20 covers the last two.
CREATE TABLE multiparty.claim
(
  id                   UUID          NOT NULL PRIMARY KEY,
  case_reference       BIGINT        NOT NULL,
  claim_number         INT           NOT NULL,
  kind                 VARCHAR(20)   NOT NULL,
  -- the claim this one was brought in (a counterclaim or additional claim); null for an original claim
  arises_from_claim_id UUID REFERENCES multiparty.claim (id),
  category             VARCHAR(20)   NOT NULL,
  amount_claimed       NUMERIC(19, 2),
  description          TEXT,
  state                VARCHAR(30)   NOT NULL,
  stay                 VARCHAR(20)   NOT NULL DEFAULT 'NONE',
  issued_on            DATE,
  outcome              VARCHAR(40),
  version              INT           NOT NULL DEFAULT 0,
  CONSTRAINT uq_claim_case_number UNIQUE (case_reference, claim_number)
);
CREATE INDEX idx_claim_case ON multiparty.claim (case_reference);

-- The capacity in which a party is on a claim, and that party's position (state) on it.
CREATE TABLE multiparty.claim_party
(
  id                UUID          NOT NULL PRIMARY KEY,
  case_reference    BIGINT        NOT NULL,
  claim_id          UUID          NOT NULL REFERENCES multiparty.claim (id),
  party_id          UUID          NOT NULL REFERENCES multiparty.party (id),
  capacity          VARCHAR(20)   NOT NULL,
  state             VARCHAR(40)   NOT NULL,
  -- the deadline running for this position, whoever it binds; which one it is follows from the state
  deadline          TIMESTAMP,
  -- facts recorded on the way through; data, not state
  claim_form_served TIMESTAMP,
  acknowledged      TIMESTAMP,
  extension_agreed  TIMESTAMP,
  response_type     VARCHAR(40),
  responded         TIMESTAMP,
  amount_admitted   NUMERIC(19, 2),
  claimant_decision VARCHAR(40),
  outcome           VARCHAR(40),
  outcome_date      TIMESTAMP,
  version           INT           NOT NULL DEFAULT 0,
  CONSTRAINT uq_claim_party UNIQUE (claim_id, party_id)
);
CREATE INDEX idx_claim_party_case ON multiparty.claim_party (case_reference);
CREATE INDEX idx_claim_party_party ON multiparty.claim_party (party_id);

-- A named set of parties, for example the passengers one firm acts for. A group has no state of its own.
CREATE TABLE multiparty.party_group
(
  id             UUID         NOT NULL PRIMARY KEY,
  case_reference BIGINT       NOT NULL,
  name           VARCHAR(400) NOT NULL
);
CREATE INDEX idx_party_group_case ON multiparty.party_group (case_reference);

CREATE TABLE multiparty.party_group_member
(
  party_group_id UUID NOT NULL REFERENCES multiparty.party_group (id),
  party_id       UUID NOT NULL REFERENCES multiparty.party (id),
  PRIMARY KEY (party_group_id, party_id)
);

-- Someone who acts for or supports parties without being one: a representative (with access), or a witness or
-- expert (without). A representative is a firm, identified by its PRD organisation id.
CREATE TABLE multiparty.agent
(
  id                UUID         NOT NULL PRIMARY KEY,
  case_reference    BIGINT       NOT NULL,
  kind              VARCHAR(20)  NOT NULL,
  name              VARCHAR(400) NOT NULL,
  organisation_id   VARCHAR(64),
  email             VARCHAR(320),
  CONSTRAINT ck_agent_representative_org CHECK (kind <> 'REPRESENTATIVE' OR organisation_id IS NOT NULL)
);
CREATE INDEX idx_agent_case ON multiparty.agent (case_reference);
CREATE INDEX idx_agent_organisation ON multiparty.agent (organisation_id) WHERE organisation_id IS NOT NULL;

-- An agent acting for a party, or for a group of parties, in relation to a set of claims, between two dates.
CREATE TABLE multiparty.appointment
(
  id             UUID      NOT NULL PRIMARY KEY,
  case_reference BIGINT    NOT NULL,
  agent_id       UUID      NOT NULL REFERENCES multiparty.agent (id),
  party_id       UUID REFERENCES multiparty.party (id),
  party_group_id UUID REFERENCES multiparty.party_group (id),
  starts         TIMESTAMP NOT NULL,
  ends           TIMESTAMP,
  CONSTRAINT ck_appointment_one_target CHECK ((party_id IS NULL) <> (party_group_id IS NULL))
);
CREATE INDEX idx_appointment_case ON multiparty.appointment (case_reference);

CREATE TABLE multiparty.appointment_claim
(
  appointment_id UUID NOT NULL REFERENCES multiparty.appointment (id),
  claim_id       UUID NOT NULL REFERENCES multiparty.claim (id),
  PRIMARY KEY (appointment_id, claim_id)
);

-- A judgment against one party on one claim, in favour of a set of parties (Caseman's JUDGMENTS and INFAVOUR_PARTIES).
CREATE TABLE multiparty.judgment
(
  id               UUID           NOT NULL PRIMARY KEY,
  case_reference   BIGINT         NOT NULL,
  claim_id         UUID           NOT NULL REFERENCES multiparty.claim (id),
  against_party_id UUID           NOT NULL REFERENCES multiparty.party (id),
  kind             VARCHAR(30)    NOT NULL,
  amount           NUMERIC(19, 2),
  entered          TIMESTAMP      NOT NULL
);
CREATE INDEX idx_judgment_case ON multiparty.judgment (case_reference);

CREATE TABLE multiparty.judgment_in_favour
(
  judgment_id UUID NOT NULL REFERENCES multiparty.judgment (id),
  party_id    UUID NOT NULL REFERENCES multiparty.party (id),
  PRIMARY KEY (judgment_id, party_id)
);
