#!/usr/bin/env bash
# Saves the multiparty PoC's seeded cases as the stack seeded them, and puts them back, so a walkthrough or the demo
# video can run again without restarting the stack. Uses cftlib's Postgres container; the stack can be running.
#
#   seeded-cases-snapshot.sh save      # once, after a fresh start of the stack has seeded the cases
#   seeded-cases-snapshot.sh restore   # before each run
#   seeded-cases-snapshot.sh move-deadlines 14   # optional: running response deadlines 14 days from today
#
# The snapshot is kept in the cmc database's mp_snapshot schema: every multiparty table, and the cases' rows in
# ccd.case_data and ccd.case_event. Role assignments and data-store's case pointers do not change in a run.
set -euo pipefail

container=${CFTLIB_DB_CONTAINER:-cftlib-shared-database-pg-1}
refs="1800000000000018, 1800000000000026, 1800000000000034, 1800000000000125"

psql() {
  docker exec -i "$container" psql -U postgres -v ON_ERROR_STOP=1 -q -d cmc
}

case "${1:-}" in
  save)
    psql <<SQL
begin;
drop schema if exists mp_snapshot cascade;
create schema mp_snapshot;
do \$\$
declare t text;
begin
  for t in select tablename from pg_tables where schemaname = 'multiparty' loop
    execute format('create table mp_snapshot.%I as table multiparty.%I', t, t);
  end loop;
end \$\$;
create table mp_snapshot.ccd_case_data as select * from ccd.case_data where reference in ($refs);
create table mp_snapshot.ccd_case_event as select e.* from ccd.case_event e
  join ccd.case_data d on d.id = e.case_data_id where d.reference in ($refs);
commit;
SQL
    echo "Saved the seeded cases ($(docker exec "$container" psql -U postgres -d cmc -tA \
      -c 'select count(*) from mp_snapshot.ccd_case_data') cases)."
    ;;
  restore)
    psql <<SQL
begin;
-- the snapshot's rows go back as they were, so foreign keys are not checked while they do
set local session_replication_role = replica;
delete from ccd.case_event_significant_items where case_event_id in (select e.id from ccd.case_event e
  join ccd.case_data d on d.id = e.case_data_id where d.reference in ($refs));
delete from ccd.case_event_audit where case_event_id in (select e.id from ccd.case_event e
  join ccd.case_data d on d.id = e.case_data_id where d.reference in ($refs));
delete from ccd.case_event where case_data_id in (select id from ccd.case_data where reference in ($refs));
delete from ccd.es_queue where reference in ($refs);
delete from ccd.message_queue_candidates where reference in ($refs);
delete from ccd.case_data where reference in ($refs);
insert into ccd.case_data select * from mp_snapshot.ccd_case_data;
insert into ccd.case_event select * from mp_snapshot.ccd_case_event;
do \$\$
declare t text;
begin
  for t in select tablename from pg_tables where schemaname = 'multiparty' loop
    execute format('delete from multiparty.%I', t);
    execute format('insert into multiparty.%I select * from mp_snapshot.%I', t, t);
  end loop;
end \$\$;
commit;
SQL
    echo "Restored the seeded cases."
    ;;
  move-deadlines)
    # The seeded response deadlines are fixed dates (the seed data is dated 1 December 2026); a demo recorded later
    # would show every defendant past their deadline. This moves the deadlines still running to N days from today.
    days=${2:?Usage: $0 move-deadlines <days>}
    psql <<SQL
update multiparty.claim_party set deadline = (current_date + $days) + time '16:00'
  where state = 'AWAITING_RESPONSE' and deadline is not null;
SQL
    echo "Moved the running response deadlines to $days days from today."
    ;;
  *)
    echo "Usage: $0 save|restore|move-deadlines <days>" >&2
    exit 2
    ;;
esac
