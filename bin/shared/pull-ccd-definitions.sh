#!/usr/bin/env bash
#
# Copies the Civil CCD definitions (civil/ and generalapplication/) from civil-service at the ref given.
# civil-service has been their source of truth since 2026-12-10; civil-ccd-definition no longer has any.
#
# Usage: pull-ccd-definitions.sh <civil-service ref> [ignored] [target dir]
#        pull-ccd-definitions.sh --check [civil-service ref]
#   civil-service ref:  branch, tag, full commit SHA, or pr-N (or prN) for the head of pull request N.
#                       Default master.
#   ignored:            once the civil-ccd-definition ref to fall back to. Callers still pass it (often "-"),
#                       so it keeps its place.
#   target dir:         default ./ccd-definition. Only its civil/ and generalapplication/ folders are
#                       replaced; anything else in it is left alone.
#   --check:            copy nothing and print civil-service, the source of truth. Kept for older branches of
#                       civil-ccd-definition that still ask.
#
# Prints what it copied. Any clone or fetch failure is an error, and so is a ref with no definitions (a branch
# from before they moved here).
#
# Other repos fetch this one file from civil-service master and run it, so it must not depend on
# anything else in this repo.

set -euo pipefail

if [ "${1:-}" = "--check" ]; then
  echo "civil-service"
  exit 0
fi

civilServiceRef=${1:-master}
targetDir=${3:-./ccd-definition}

definitionDirs=(civil generalapplication)

workDir=$(mktemp -d)
trap 'rm -rf "${workDir}"' EXIT

# Fetches one commit of civil-service into a new, blob-less repository, so that only the definitions'
# contents are downloaded. Accepts pr-N or prN for the head of pull request N, as the camunda and
# shared-script pulls in civil-ccd-definition and civil-citizen-ui do.
if [[ "${civilServiceRef}" =~ ^pr-?([0-9]+)$ ]]; then
  refspec="refs/pull/${BASH_REMATCH[1]}/head"
else
  refspec="${civilServiceRef}"
fi
dir="${workDir}/civil-service"
git init -q "${dir}"
git -C "${dir}" remote add origin "https://github.com/hmcts/civil-service.git"
if ! git -C "${dir}" fetch -q --depth 1 --filter=blob:none origin "${refspec}"; then
  echo "ERROR: could not fetch ${civilServiceRef} from hmcts/civil-service." >&2
  exit 1
fi

for name in "${definitionDirs[@]}"; do
  if [ -z "$(git -C "${dir}" ls-tree --name-only FETCH_HEAD "ccd-definition/${name}")" ]; then
    echo "ERROR: civil-service@${civilServiceRef} has no ccd-definition/${name}. Merge civil-service master into it." >&2
    exit 1
  fi
done

# A sparse checkout downloads the missing file contents in one batch. Checking out paths directly from
# the blob-less commit fetches them one at a time, which takes minutes.
git -C "${dir}" sparse-checkout set --no-cone "${definitionDirs[@]/#/ccd-definition/}"
git -C "${dir}" checkout -q FETCH_HEAD
mkdir -p "${targetDir}"
for name in "${definitionDirs[@]}"; do
  rm -rf "${targetDir:?}/${name}"
  cp -R "${dir}/ccd-definition/${name}" "${targetDir}/${name}"
done
echo "CCD definitions: copied from civil-service@${civilServiceRef} into ${targetDir}."
