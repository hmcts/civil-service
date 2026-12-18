#!/usr/bin/env bash

# Centralized organisational role assignment script.
# This is the single source of truth — consumer repos pull it via bin/pull-latest-civil-shared.sh.
#
# Password variables use fallbacks so the script works across all repo contexts:
#   civil-ccd-definition uses DEFAULT_PASSWORD / JUDGE_DEFAULT_PASSWORD
#   civil-citizen-ui uses CITIZEN_PASSWORD / JUDGE_PASSWORD / WLU_DEFAULT_PASSWORD

dir=$(dirname ${0})

JUDGE_PWD="${JUDGE_PASSWORD:-${JUDGE_DEFAULT_PASSWORD}}"
ADMIN_PWD="${DEFAULT_PASSWORD:-${CITIZEN_PASSWORD}}"
WLU_PWD="${WLU_DEFAULT_PASSWORD:-Password123}"

# Each user is given several roles. organisational-role-assignment.sh keeps a user's tokens here after the first
# role, so the user signs in to IDAM once per run instead of once per role. Private to this run, removed on exit.
ORG_ROLE_TOKEN_CACHE=$(mktemp -d "${TMPDIR:-/tmp}/org-role-tokens.XXXXXX")
export ORG_ROLE_TOKEN_CACHE
trap 'rm -rf "${ORG_ROLE_TOKEN_CACHE}"' EXIT

echo ""
echo "Setting up Users with role assignments..."

# --- CTSC ---

${dir}/organisational-role-assignment.sh "ctsc_admin@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hmcts-ctsc" '{"jurisdiction":"CIVIL","primaryLocation":"366774"}' "CTSC"
${dir}/organisational-role-assignment.sh "ctsc_admin@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"366774"}' "CTSC"
${dir}/organisational-role-assignment.sh "ctsc_admin@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "ctsc-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"366774","workTypes":"routine_work"}' "CTSC"
${dir}/organisational-role-assignment.sh "ctsc_admin@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "ctsc" '{"jurisdiction":"CIVIL","primaryLocation":"366774","workTypes":"routine_work,query_work"}' "CTSC"

${dir}/organisational-role-assignment.sh "ga_ctsc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "ctsc" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,query_work"}' "CTSC"
${dir}/organisational-role-assignment.sh "ga_ctsc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hmcts-ctsc" '{"jurisdiction":"CIVIL","primaryLocation":"283922"}' "CTSC"
${dir}/organisational-role-assignment.sh "ga_ctsc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"283922"}' "CTSC"
${dir}/organisational-role-assignment.sh "ga_ctsc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,hearing_work,access_requests"}' "CTSC"
${dir}/organisational-role-assignment.sh "ga_ctsc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"283922"}' "CTSC"
${dir}/organisational-role-assignment.sh "ga_ctsc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "ctsc-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "CTSC"

${dir}/organisational-role-assignment.sh "ctsc_team_leader@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hmcts-ctsc" '{"jurisdiction":"CIVIL","primaryLocation":"366774"}' "CTSC"
${dir}/organisational-role-assignment.sh "ctsc_team_leader@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"366774"}' "CTSC"
${dir}/organisational-role-assignment.sh "ctsc_team_leader@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "ctsc" '{"jurisdiction":"CIVIL","primaryLocation":"366774","workTypes":"routine_work,query_work"}' "CTSC"
${dir}/organisational-role-assignment.sh "ctsc_team_leader@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "ctsc-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"366774","workTypes":"routine_work,access_requests,query_work"}' "CTSC"
${dir}/organisational-role-assignment.sh "ctsc_team_leader@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"366774","workTypes":"routine_work,hearing_work,access_requests"}' "CTSC"

# --- JUDICIAL ---

${dir}/organisational-role-assignment.sh "4917924EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4917924EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "circuit-judge" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"hearing_work,decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4917924EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4917924EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "leadership-judge" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"access_requests,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4917924EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4917924EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL" '["294"]'
${dir}/organisational-role-assignment.sh "4917924EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "DJ.Amy.Powell@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"739514"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "DJ.Amy.Powell@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"739514","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL" '["294"]'
${dir}/organisational-role-assignment.sh "DJ.Amy.Powell@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"739514"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "DJ.Amy.Powell@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"739514"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "judge_reg1@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg1@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"20262","region":"1","workTypes":"hearing_work,decision_making_work,applications,routine_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg1@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "district-judge" '{"jurisdiction":"CIVIL","primaryLocation":"20262","region":"1","workTypes":"decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg1@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg1@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "judge_reg2@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"424213"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg2@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"424213","region":"2","workTypes":"hearing_work,decision_making_work,applications,routine_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg2@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "district-judge" '{"jurisdiction":"CIVIL","primaryLocation":"424213","region":"2","workTypes":"decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg2@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"424213"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg2@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"424213"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "judge_reg3@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg3@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"455174","region":"3","workTypes":"hearing_work,decision_making_work,applications,routine_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg3@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "district-judge" '{"jurisdiction":"CIVIL","primaryLocation":"455174","region":"3","workTypes":"decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg3@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg3@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "judge_reg4@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"345663"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg4@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"345663","region":"4","workTypes":"hearing_work,decision_making_work,applications,routine_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg4@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "district-judge" '{"jurisdiction":"CIVIL","primaryLocation":"345663","region":"4","workTypes":"decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg4@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"345663"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg4@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"345663"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "judge_reg5@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"185657"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg5@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"185657","region":"5","workTypes":"hearing_work,decision_making_work,applications,routine_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg5@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "district-judge" '{"jurisdiction":"CIVIL","primaryLocation":"185657","region":"5","workTypes":"decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg5@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"185657"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg5@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"185657"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "judge_reg6@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"819890"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg6@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"819890","region":"6","workTypes":"hearing_work,decision_making_work,applications,routine_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg6@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "district-judge" '{"jurisdiction":"CIVIL","primaryLocation":"819890","region":"6","workTypes":"decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg6@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"819890"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg6@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"819890"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "judge_reg7@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"234850"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg7@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"234850","region":"7","workTypes":"hearing_work,decision_making_work,applications,routine_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg7@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "district-judge" '{"jurisdiction":"CIVIL","primaryLocation":"234850","region":"7","workTypes":"decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL" '["294","315"]'
${dir}/organisational-role-assignment.sh "judge_reg7@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"234850"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "judge_reg7@hmcts.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"234850"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "4924246EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"214320"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4924246EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"214320","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4924246EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"214320"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "4924221EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4924221EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "4924221EMP-@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"455174","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "EMP42506@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"231596"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "EMP42506@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "circuit-judge" '{"jurisdiction":"CIVIL","primaryLocation":"231596","workTypes":"hearing_work,decision_making_work,applications,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "EMP42506@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"231596","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "EMP42506@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"231596","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "EMP42506@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "leadership-judge" '{"jurisdiction":"CIVIL","primaryLocation":"231596","workTypes":"access_requests,multi_track_decision_making_work,intermediate_track_decision_making_work"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "EMP42506@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"231596"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "EMP42506@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"231596"}' "JUDICIAL"

${dir}/organisational-role-assignment.sh "DJ.Angel.Morgan@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hmcts-judiciary" '{"jurisdiction":"CIVIL","primaryLocation":"177463"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "DJ.Angel.Morgan@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"177463"}' "JUDICIAL"
${dir}/organisational-role-assignment.sh "DJ.Angel.Morgan@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "judge" '{"jurisdiction":"CIVIL","primaryLocation":"177463","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL" '["294"]'
${dir}/organisational-role-assignment.sh "DJ.Angel.Morgan@ejudiciary.net" "${JUDGE_PWD}" "PUBLIC" "circuit-judge" '{"jurisdiction":"CIVIL","primaryLocation":"177463","workTypes":"hearing_work,decision_making_work,applications"}' "JUDICIAL"

# --- ADMIN (Hearing Centre) ---

${dir}/organisational-role-assignment.sh "hearing_center_admin_reg1@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-admin" '{"primaryLocation":"20262"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"routine_work,hearing_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"hearing_work,access_requests,routine_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-admin" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"hearing_work,routine_work,multi_track_hearing_work,intermediate_track_hearing_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "ADMIN"

${dir}/organisational-role-assignment.sh "hearing_center_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-admin" '{"primaryLocation":"20262"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"routine_work,hearing_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"hearing_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-admin" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"hearing_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "ADMIN"

${dir}/organisational-role-assignment.sh "hearing_center_admin_reg3@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-admin" '{"primaryLocation":"455174"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"455174","workTypes":"hearing_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-admin" '{"jurisdiction":"CIVIL","primaryLocation":"455174","workTypes":"hearing_work,multi_track_hearing_work,intermediate_track_hearing_work,routine_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "ADMIN"

${dir}/organisational-role-assignment.sh "hearing_center_admin_reg4@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-admin" '{"primaryLocation":"345663"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"345663"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"345663"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"345663","workTypes":"hearing_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-admin" '{"jurisdiction":"CIVIL","primaryLocation":"345663","workTypes":"hearing_work,multi_track_hearing_work,intermediate_track_hearing_work,routine_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"345663"}' "ADMIN"

${dir}/organisational-role-assignment.sh "hearing_center_admin_reg5@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-admin" '{"primaryLocation":"185657"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"185657"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"185657","workTypes":"routine_work,hearing_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"185657","workTypes":"hearing_work,access_requests,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-admin" '{"jurisdiction":"CIVIL","primaryLocation":"185657","workTypes":"hearing_work,multi_track_hearing_work,intermediate_track_hearing_work,routine_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"185657"}' "ADMIN"

${dir}/organisational-role-assignment.sh "hearing_center_admin_reg6@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-admin" '{"primaryLocation":"819890"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"819890"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"819890","workTypes":"routine_work,hearing_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"819890","workTypes":"hearing_work,access_requests,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-admin" '{"jurisdiction":"CIVIL","primaryLocation":"819890","workTypes":"hearing_work,multi_track_hearing_work,intermediate_track_hearing_work,routine_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"819890"}' "ADMIN"

${dir}/organisational-role-assignment.sh "hearing_center_admin_reg7@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-admin" '{"primaryLocation":"234850"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"234850"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"234850","workTypes":"routine_work,hearing_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"234850","workTypes":"hearing_work,access_requests,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-centre-admin" '{"jurisdiction":"CIVIL","primaryLocation":"234850","workTypes":"hearing_work,multi_track_hearing_work,intermediate_track_hearing_work,routine_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "hearing_center_admin_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"234850"}' "ADMIN"

# --- LEGAL OPERATIONS ---

${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg1@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-legal-operations" '{"primaryLocation":"20262"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"decision_making_work"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "senior-tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"20262","workTypes":"decision_making_work,access_requests"}' "LEGAL_OPERATIONS"

${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg2@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-legal-operations" '{"primaryLocation":"231596"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"231596"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"231596"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"231596","workTypes":"decision_making_work"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "senior-tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"231596","workTypes":"decision_making_work,access_requests"}' "LEGAL_OPERATIONS"

${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg3@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-legal-operations" '{"primaryLocation":"455174"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"455174"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"455174","workTypes":"decision_making_work"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg3@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "senior-tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"455174","workTypes":"decision_making_work,access_requests"}' "LEGAL_OPERATIONS"

${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg4@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-legal-operations" '{"primaryLocation":"345663"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"345663"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"345663"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"345663","workTypes":"decision_making_work"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "senior-tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"345663","workTypes":"decision_making_work,access_requests"}' "LEGAL_OPERATIONS"

${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg5@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-legal-operations" '{"primaryLocation":"185657"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"185657"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"185657"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"185657","workTypes":"decision_making_work"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg5@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "senior-tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"185657","workTypes":"decision_making_work,access_requests"}' "LEGAL_OPERATIONS"

${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg6@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-legal-operations" '{"primaryLocation":"819890"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"819890"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"819890"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"819890","workTypes":"decision_making_work"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg6@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "senior-tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"819890","workTypes":"decision_making_work,access_requests"}' "LEGAL_OPERATIONS"

${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg7@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-legal-operations" '{"primaryLocation":"234850"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"234850"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"234850"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"234850","workTypes":"decision_making_work"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "tribunal_legal_caseworker_reg7@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "senior-tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"234850","workTypes":"decision_making_work,access_requests"}' "LEGAL_OPERATIONS"

${dir}/organisational-role-assignment.sh "ga_tribunal_legal_caseworker_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hmcts-legal-operations" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "ga_tribunal_legal_caseworker_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "ga_tribunal_legal_caseworker_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "LEGAL_OPERATIONS"
${dir}/organisational-role-assignment.sh "ga_tribunal_legal_caseworker_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "tribunal-caseworker" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "LEGAL_OPERATIONS"

# --- ADMIN (NBC) ---

${dir}/organisational-role-assignment.sh "nbc_team_leader_region4@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "nbc-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "ADMIN"

${dir}/organisational-role-assignment.sh "nbc_admin_region1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hmcts-admin" '{"jurisdiction":"CIVIL","primaryLocation":"20262"}' "ADMIN"
${dir}/organisational-role-assignment.sh "nbc_admin_region1@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "national-business-centre" '{"jurisdiction":"CIVIL","primaryLocation":"20262","region":"1","workTypes":"routine_work,query_work"}' "ADMIN"

${dir}/organisational-role-assignment.sh "nbc_admin_region2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hmcts-admin" '{"jurisdiction":"CIVIL","primaryLocation":"424213","region":"2"}' "ADMIN"
${dir}/organisational-role-assignment.sh "nbc_admin_region2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "national-business-centre" '{"jurisdiction":"CIVIL","primaryLocation":"424213","region":"2","workTypes":"routine_work,query_work"}' "ADMIN"

# Used by civil-ccd-definition's playwright-tests as its National Business Centre admin, with the roles it has on AAT
${dir}/organisational-role-assignment.sh "nbc_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PRIVATE" "hmcts-admin" '{"primaryLocation":"424213"}' "ADMIN"
${dir}/organisational-role-assignment.sh "nbc_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "national-business-centre" '{"jurisdiction":"CIVIL","primaryLocation":"424213","region":"2","workTypes":"routine_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "nbc_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "nbc-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"424213","region":"2","workTypes":"routine_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "nbc_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"424213"}' "ADMIN"
${dir}/organisational-role-assignment.sh "nbc_admin_reg2@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"424213"}' "ADMIN"

${dir}/organisational-role-assignment.sh "ga_nbc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "nbc-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "ga_nbc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "national-business-centre" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "ga_nbc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "ga_nbc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "case-allocator" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "ga_nbc_team_leader_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hmcts-admin" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"

${dir}/organisational-role-assignment.sh "ga_nbc_admin_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "national-business-centre" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "ga_nbc_admin_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-manager" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "ga_nbc_admin_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hearing-viewer" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"
${dir}/organisational-role-assignment.sh "ga_nbc_admin_national@justice.gov.uk" "${ADMIN_PWD}" "PUBLIC" "hmcts-admin" '{"jurisdiction":"CIVIL","primaryLocation":"283922","workTypes":"routine_work,access_requests"}' "ADMIN"

# --- WLU ---

${dir}/organisational-role-assignment.sh "casewrokerWLU@justice.gov.uk" "${WLU_PWD}" "PUBLIC" "wlu-admin" '{"jurisdiction":"CIVIL","primaryLocation":"420219","workTypes":"welsh_translation_work,routine_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "welsh_translation_unit@justice.gov.uk" "${WLU_PWD}" "PUBLIC" "wlu-admin" '{"jurisdiction":"CIVIL","primaryLocation":"420219","workTypes":"welsh_translation_work,routine_work,query_work"}' "ADMIN"

${dir}/organisational-role-assignment.sh "caseworkerwlutl@justice.gov.uk" "${WLU_PWD}" "PUBLIC" "wlu-team-leader" '{"jurisdiction":"CIVIL","primaryLocation":"420219","workTypes":"welsh_translation_work,routine_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "caseworkerwlutl@justice.gov.uk" "${WLU_PWD}" "PUBLIC" "wlu-admin" '{"jurisdiction":"CIVIL","primaryLocation":"420219","workTypes":"welsh_translation_work,routine_work,query_work"}' "ADMIN"
${dir}/organisational-role-assignment.sh "caseworkerwlutl@justice.gov.uk" "${WLU_PWD}" "PUBLIC" "task-supervisor" '{"jurisdiction":"CIVIL","primaryLocation":"420219","workTypes":"welsh_translation_work,routine_work,query_work"}' "ADMIN"
