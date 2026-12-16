#!/bin/bash
# Makes a CIVIL case in the local decentralised stack, gives it the one-against-two seed parties and claims, and puts
# two solicitors on it. Prints the case reference.
#   seed-ccd-case.sh [state] [firm] [shape]
#   firm   the seed firm the local organisation stub's one organisation stands for (default ORG-CLAIMANT)
#   shape  oneVTwo (default), or chain for the four linked claims the court's view is shown with
set -euo pipefail
PG="docker exec -i cftlib-shared-database-pg-1 psql -U postgres -qtA -v ON_ERROR_STOP=1"
CLAIMANT=hmcts.civil+organisation.1.solicitor.1@gmail.com
DEFENDANT=hmcts.civil+organisation.2.solicitor.1@gmail.com

REF=$(python3 - <<'E'
import random
d=[1]+[random.randint(0,9) for _ in range(14)]
s=0
for i in range(15):
    x=d[14-i]
    if i%2==0:
        x*=2
        if x>9: x-=9
    s+=x
print(''.join(map(str,d))+str((10-s%10)%10))
E
)
STATE=${1:-AWAITING_RESPONDENT_ACKNOWLEDGEMENT}
DATA='{"applicant1":{"type":"COMPANY","companyName":"Northgate Supplies Ltd","partyName":"Northgate Supplies Ltd"},"respondent1":{"type":"COMPANY","companyName":"placeholder","partyName":"placeholder"},"CaseAccessCategory":"SPEC_CLAIM","caseManagementLocation":{"region":"2","baseLocation":"20262"}}'

ID=$($PG -d datastore -c "insert into case_data (reference, jurisdiction, case_type_id, state, data, data_classification, security_classification, created_date, resolved_ttl) values ($REF, 'CIVIL', 'CIVIL', '', '{}'::jsonb, '{}'::jsonb, 'RESTRICTED', now(), current_date + 365) returning id" | head -1)
$PG -d cmc -c "insert into ccd.case_data (id, reference, jurisdiction, case_type_id, state, data, security_classification, created_date, last_modified, last_state_modified_date) values ($ID, $REF, 'CIVIL', 'CIVIL', '$STATE', '$DATA'::jsonb, 'PUBLIC', now(), now(), now())"

curl -sf -X POST "http://localhost:4000/testing-support/multiparty/seed/$REF?shape=${3:-oneVTwo}" >/dev/null
# A judge to open the court's view as. The IDAM simulator keeps users in memory, so this is repeated on every run.
curl -sf -X POST http://localhost:5062/testing-support/accounts -H 'Content-Type: application/json' -d '{"email":"judge.multiparty@example.com","forename":"Jo","surname":"Judge","password":"password","roles":[{"code":"caseworker"},{"code":"caseworker-civil"},{"code":"caseworker-civil-judge"}]}' >/dev/null
# Wiremock's PRD gives every user the same organisation, so that organisation stands for one seed firm per case.
FIRM=${2:-ORG-CLAIMANT}
$PG -d cmc -c "update multiparty.agent set organisation_id = 'Q1KOKP2' where organisation_id = '$FIRM' and id in (select agent_id from multiparty.agent_engagement where case_reference = $REF)"

token() {
  curl -sf -X POST http://localhost:5062/o/token -d grant_type=password --data-urlencode "username=$1" -d password=password \
    -d client_id=civil-service -d client_secret=x -d "scope=openid profile roles" | python3 -c 'import sys,json;print(json.load(sys.stdin)["access_token"])'
}
for pair in "$CLAIMANT APPLICANTSOLICITORONE" "$DEFENDANT RESPONDENTSOLICITORONE"; do
  set -- $pair
  curl -sf -X POST "http://localhost:4000/testing-support/assign-case/$REF/$2" -H "Content-Type: application/json" -H "Authorization: Bearer $(token "$1")" >/dev/null
done
echo "$REF"
