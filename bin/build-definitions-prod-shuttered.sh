#!/usr/bin/env bash

# Builds the shuttered prod CCD definitions for a manual import, for example to shutter Civil during a
# release: build/ccd-release-config/civil-ccd-prod.xlsx and civil-ga-ccd-prod.xlsx, with callbacks to prod
# civil-service. Import them by hand in prod. The next civil-service master build imports the unshuttered
# definitions again.
#
# It builds from this checkout's ccd-definition/, so check out the commit you mean to import first.

set -eu

rootDir=$(realpath "$(dirname "${0}")/..")

export CCD_DEF_CASE_SERVICE_BASE_URL=http://civil-service-prod.service.core-compute-prod.internal
"${rootDir}/bin/build-civil-xlsx-definitions.sh" prod true
