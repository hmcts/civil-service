#!/usr/bin/env bash

# Builds the demo CCD definitions for a manual import: build/ccd-release-config/civil-ccd-demo.xlsx and
# civil-ga-ccd-demo.xlsx, with callbacks to demo civil-service.
#
# It builds from this checkout's ccd-definition/, so check out the commit you mean to import first.

set -eu

rootDir=$(realpath "$(dirname "${0}")/..")

export CCD_DEF_CASE_SERVICE_BASE_URL=http://civil-service-demo.service.core-compute-demo.internal
"${rootDir}/bin/build-civil-xlsx-definitions.sh" demo
