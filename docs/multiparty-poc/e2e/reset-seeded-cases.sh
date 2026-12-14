#!/usr/bin/env bash
# Removes the multiparty PoC's seeded cases from the local stack, so the next bootWithCCD seeds them afresh and the
# walkthroughs start from the beginning. Stop the stack first. Uses cftlib's Postgres container.
set -euo pipefail

container=${CFTLIB_DB_CONTAINER:-cftlib-shared-database-pg-1}
refs="1800000000000018, 1800000000000026, 1800000000000034, 1800000000000125"

psql() {
  docker exec -i "$container" psql -U postgres -v ON_ERROR_STOP=1 -q -d "$1"
}

psql cmc <<SQL
begin;
delete from multiparty.judgment_in_favour where judgment_id in
  (select id from multiparty.judgment where case_reference in ($refs));
delete from multiparty.judgment where case_reference in ($refs);
delete from multiparty.appointment_claim where appointment_id in
  (select id from multiparty.appointment where case_reference in ($refs));
delete from multiparty.appointment where case_reference in ($refs);
delete from multiparty.agent where case_reference in ($refs);
delete from multiparty.party_group_member where party_group_id in
  (select id from multiparty.party_group where case_reference in ($refs));
delete from multiparty.party_group where case_reference in ($refs);
delete from multiparty.claim_party where case_reference in ($refs);
delete from multiparty.claim where case_reference in ($refs);
delete from multiparty.party where case_reference in ($refs);
delete from multiparty.case_record where case_reference in ($refs);
delete from ccd.case_event_significant_items where case_event_id in (select e.id from ccd.case_event e
  join ccd.case_data d on d.id = e.case_data_id where d.reference in ($refs));
delete from ccd.case_event_audit where case_event_id in (select e.id from ccd.case_event e
  join ccd.case_data d on d.id = e.case_data_id where d.reference in ($refs));
delete from ccd.case_event where case_data_id in (select id from ccd.case_data where reference in ($refs));
delete from ccd.es_queue where reference in ($refs);
delete from ccd.message_queue_candidates where reference in ($refs);
delete from ccd.case_data where reference in ($refs);
commit;
SQL

psql datastore <<SQL
delete from case_data where reference in ($refs);
SQL

psql am <<SQL
delete from role_assignment where role_type = 'CASE'
  and attributes->>'caseId' in ('1800000000000018', '1800000000000026', '1800000000000034', '1800000000000125');
SQL

echo "Removed the seeded multiparty PoC cases; the next bootWithCCD with CIVIL_MULTIPARTY_POC=true seeds them again."
