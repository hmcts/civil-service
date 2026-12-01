#!/usr/bin/env bash
# The ZAP scan the nightly pipeline runs (the 'ZAP security scan' stage in Jenkinsfile_nightly), in place of the pipeline library's
# default backend script (cnp-jenkins-library resources/uk/gov/hmcts/pipeline/security/backend/security.sh), which this
# follows with these changes:
#  - civil-service publishes its OpenAPI spec with springdoc at /v3/api-docs, not /v2/api-docs
#  - the spec is downloaded here, retrying until it is ready, and ZAP imports that file (see below)
#  - --hook=zap_hooks.py applies the rule suppressions documented in security.md
#  - a Markdown report (api-report.md) is written alongside the HTML one
#  - the script fails if ZAP wrote no report, so a scan that never ran can't pass the audit.json check
# Findings are then checked against audit.json by the pipeline library.
echo ${TEST_URL}
# ZAP's container runs as root, so a __pycache__ folder Python writes for zap_hooks.py would be root-owned and stop the
# next build's checkout from clearing the workspace. Don't write it, and remove one if it appears anyway.
export PYTHONDONTWRITEBYTECODE=1
trap 'rm -rf __pycache__ /zap/wrk/__pycache__' EXIT
if [[ -z ${SecurityRules} ]]; then
  echo "SecurityRules variable not set. Please set it in Jenkinsfile_nightly."
  exit 1
fi
# springdoc builds the OpenAPI spec on a pod's first request, which can take longer than the gateway's 30 second
# timeout (504). Download it here until it is ready, and give ZAP the file: when ZAP fetched the URL itself, its own
# 20 second timeout could hit a pod that had not built the spec yet, so it imported nothing and scanned nothing.
spec_file=/zap/wrk/openapi.json
for attempt in 1 2 3 4 5; do
  status=$(curl -s -o ${spec_file} --max-time 120 -w '%{http_code}' ${TEST_URL}/v3/api-docs)
  echo "OpenAPI spec attempt ${attempt}: ${status}"
  if [[ ${status} == 200 ]]; then
    break
  fi
  sleep 10
done
if [[ ${status} != 200 ]]; then
  echo "Could not download the OpenAPI spec from ${TEST_URL}/v3/api-docs"
  exit 1
fi
ZAP_URL_EXCLUSIONS="-config globalexcludeurl.url_list.url\(0\).regex='^https?:\/\/.*\/(?:.*login.*)+$' ${ZAP_URL_EXCLUSIONS}"
echo ${ZAP_URL_EXCLUSIONS}
# -t is relative to /zap/wrk; -O points the imported requests at TEST_URL whatever the spec's servers entry says
zap-api-scan.py -t openapi.json -O ${TEST_URL} -f openapi -S -d -u ${SecurityRules} -P 1001 --hook=zap_hooks.py -z "-config rules.cookie.ignorelist=_ga,_gid,_gat,dtCookie,dtLatC,dtPC,dtSa,rxVisitor,rxvt" -l FAIL -r /zap/wrk/api-report.html -w /zap/wrk/api-report.md -J /zap/wrk/report.json
if [[ ! -f /zap/wrk/api-report.html ]]; then
  echo "ZAP wrote no report, so the scan did not run (see the ZAP output above)"
  exit 1
fi
# ZAP writes report.json itself (-J), which the pipeline library checks against audit.json; ask its API only if it didn't
if [[ ! -f /zap/wrk/report.json ]]; then
  curl --fail http://0.0.0.0:1001/OTHER/core/other/jsonreport/?formMethod=GET --output report.json
fi
# Leave rule 100001 and the 4xx alerts of rule 100000 out of the audit.json check (see .ci/zap-filter-report.py).
# The HTML and Markdown reports still list them.
python3 .ci/zap-filter-report.py /zap/wrk/report.json
export LC_ALL=C.UTF-8
export LANG=C.UTF-8
mkdir -p functional-output
chmod a+wx functional-output
cp /zap/wrk/api-report.html functional-output/
# Markdown copy of the report, which reads as plain text from the build's artifacts
cp /zap/wrk/api-report.md functional-output/
cp *.* functional-output/
