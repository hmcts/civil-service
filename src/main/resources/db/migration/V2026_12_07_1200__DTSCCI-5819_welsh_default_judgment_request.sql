INSERT INTO dbs.scenario (name, notifications_to_delete, notifications_to_create)
VALUES ('Scenario.AAA6.DefResponse.ExtendedDeadline.CCJ.Requested.Claimant',
        '{"Notice.AAA6.DefResponse.MoreTimeRequested.Claimant","Notice.AAA6.DefResponse.ResponseTimeElapsed.Claimant"}',
        '{"Notice.AAA6.ClaimantIntent.RequestedCCJ.Claimant":["respondent1PartyName"]}');

UPDATE dbs.scenario
SET notifications_to_create = jsonb_set(notifications_to_create, '{Notice.AAA6.ClaimantIntent.RequestedCCJ.Claimant}',
                                        '["respondent1PartyName","repaymentPlanSentenceEn","repaymentPlanSentenceCy"]')
WHERE name = 'Scenario.AAA6.ClaimantIntent.RequestedCCJ.Claimant';

UPDATE dbs.scenario
SET notifications_to_delete = notifications_to_delete || ARRAY['Notice.AAA6.ClaimantIntent.RequestedCCJ.Claimant',
                                                             'Notice.AAA6.ClaimantIntent.CCJ.Requested.Defendant']::varchar[]
WHERE 'Notice.AAA6.DefLip.Judgment.Requested.Claimant' = ANY(notifications_to_delete);
