#!/usr/bin/env bash
#
# Copies civil-ccd-definition's test code (Playwright, Codecept and their Yarn files) into this checkout for
# the preview and staging test stages. The CCD definitions are this repo's own ccd-definition/; nothing here
# touches them.
#
# Usage: ./bin/pull-latest-civil-ccd-files.sh [civil-ccd-definition branch]   (default master)

set -eu

ccdRepoName="civil-ccd-definition"
branchName=${1:-master}

echo "Copying the test code from ${ccdRepoName}@${branchName}. The CCD definitions are this repo's ccd-definition/."

git clone https://github.com/hmcts/${ccdRepoName}.git
cd "${ccdRepoName}"

echo "Switch to ${branchName} branch on ${ccdRepoName}"
git checkout "${branchName}"
cd ..

cp -r "./${ccdRepoName}/e2e" .
cp -r "./${ccdRepoName}/playwright-e2e" .
cp -r "./${ccdRepoName}/playwright-categories.json" .
cp -r "./${ccdRepoName}/tsconfig.json" .
cp -r "./${ccdRepoName}/plugins" .
cp -r "./${ccdRepoName}/package.json" .
cp -r "./${ccdRepoName}/bin/run-commands-series.sh" ./bin/run-commands-series.sh
cp -r "./${ccdRepoName}/yarn.lock" .
cp -r "./${ccdRepoName}/.yarnrc.yml" .
cp -r "./${ccdRepoName}/.yarn" .
cp -r "./${ccdRepoName}/codecept.conf.js" .
cp -r "./${ccdRepoName}/playwright.config.ts" .
cp -r "./${ccdRepoName}/saucelabs.conf.js" .

rm -rf "./${ccdRepoName}"
