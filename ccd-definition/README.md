# CCD definitions

`civil/` and `generalapplication/` are Civil's CCD definitions, and this repo is where they are changed.
**Make definition changes here, in the same PR as the code that depends on them.** civil-ccd-definition is
now the Civil test repo. Its own `ccd-definition/` stopped at the switch, and a check there fails any PR
that edits it.

civil-service's pipeline imports these definitions into each PR's preview, and into the shared AAT, prod,
demo, perftest and ithc stores in its high level data setup stages. A definition-only change goes through
the whole civil-service pipeline.

They came from [hmcts/civil-ccd-definition](https://github.com/hmcts/civil-ccd-definition) at the commit
in [`.source-sha`](.source-sha). Their history before the switch is in that repo.

## The source-of-truth toggle

The switch is a file: `SOURCE_OF_TRUTH` in this folder. It is here, so this repo is the source of truth.

- **Present:** `bin/pull-latest-civil-ccd-files.sh` and
  `bin/dev-setup/start-devuser-preview-environment.sh` use this folder as it is, and only copy the test
  code from civil-ccd-definition. A civil-ccd-definition branch passed to them, or set by a PR's CCD
  definition branch label, then changes only the test code. The pull script prints a warning when that
  happens. `./gradlew bootWithCCD` imports this folder too.
- **Absent:** civil-ccd-definition is the source of truth. This repo's builds replace `civil/` and
  `generalapplication/` with its copy, and its pipeline imports into the shared stores.

Removing the file switches everything back. Any definition change merged here in the meantime then has to
be made again in civil-ccd-definition.

Other repos decide the same way with
[`bin/shared/pull-ccd-definitions.sh`](../bin/shared/pull-ccd-definitions.sh)
`<civil-service ref> [civil-ccd-definition ref] [target dir]`. It checks for the file at the civil-service
ref they would pull from (master, or `pr-N`/`prN`), then copies `civil/` and `generalapplication/` from
civil-service if it is there, or from civil-ccd-definition if not, and prints which. It fails on any
fetch error instead of falling back to the other repo.

`pr-N` is the head of the pull request, not the result of merging it into master, as in the other
scripts that pull from civil-service. A civil-service PR's own Jenkins build uses the merge result, so
the two can disagree. For example, a PR branched before the file reached master builds from this repo
itself, but a consumer pointed at its `pr-N` still copies from civil-ccd-definition until the PR is
updated from master.

## Building the spreadsheets

`bin/build-civil-xlsx-definitions.sh <environment> [true|false]` builds
`build/ccd-release-config/civil-ccd-<environment>.xlsx` and `civil-ga-ccd-<environment>.xlsx`. `true` builds
the shuttered variant. Which files each environment leaves out is set in [`exclusions.json`](exclusions.json),
which the specs below also read, so the specs check exactly what each environment imports. The patterns are
passed to `json2xlsx -e`: `*` matches any characters, matching ignores case, and a pattern that matches any
folder or file name in a path leaves that file out.

Change exclusion rules only in `exclusions.json`. Until the switch, `bin/compare-ccd-definition-builds.sh`
checked that every environment, and the shuttered prod variant, built the same spreadsheets as
civil-ccd-definition's `bin/build-release-ccd-definition.sh`. The mirror workflow no longer runs it.

### Shuttering Civil for a release

Every civil-service master build imports the definitions into prod, so the shutter lives on master:

1. **Release prep PR:** make `bin/build-civil-xlsx-definitions.sh` build the shuttered variant for prod, as
   civil-ccd-definition's release prep PRs did in its `build-release-ccd-definition.sh`. When it merges, the
   pipeline imports the shuttered definitions into prod.
2. Merge the release's code changes. Each master build re-imports the shuttered definitions, so Civil stays
   shuttered while they go out and are tested.
3. **Unshutter PR:** take the change back out. Its master build imports the unshuttered definitions.

Release prep and unshutter PRs made in civil-ccd-definition do nothing: its pipeline no longer imports into
prod. One made there by mistake passes its checks and merges, and the release goes out unshuttered.

`bin/build-definitions-prod-shuttered.sh` and `bin/build-definitions-demo.sh` build the shuttered prod and
the demo spreadsheets, with the environment's callback URL, for an import by hand. A shutter imported by
hand lasts only until the next civil-service master build reaches prod. Both scripts refuse to run without
`SOURCE_OF_TRUTH`. civil-ccd-definition's scripts of the same name build from its stopped copy, so don't
use them.

## UI journeys on definition PRs

A PR that changes `civil/`, `generalapplication/` or `exclusions.json` also runs civil-ccd-definition's
own PR checks: its UI journeys, tagged `@civil-ccd-master-pr-smoke` and `@civil-ccd-pr`. Other PRs run only
civil-service's API journeys. `Jenkinsfile_CNP` compares the PR with its merge base and sets
`PLAYWRIGHT_RUN_CIVIL_CCD_PR_TESTS=true`. The runner scripts, which come from civil-ccd-definition with
the rest of the test code, then add those projects to the same Playwright run, so the two sets share its
workers. A `pr_ft_pw_` label still picks the functional tests on its own.

## Definition specs

`test/` holds civil-ccd-definition's mocha specs from `e2e/tests/unit`. They check the JSON for
duplicates, missing references and invalid values, and need no running services.

```bash
npm ci --ignore-scripts
npm run test:definitions
```

`--ignore-scripts` stops puppeteer, which the BPMN rendering tooling uses, from downloading Chrome.
The specs don't need it.

`bin/run-ccd-definition-specs.sh` does the same without touching `./node_modules`: it installs into a
temporary folder. Jenkins runs it in a `CCD definition specs` stage at the start of the Build stage, so a
broken definition fails in about a minute. It runs there so it checks the checkout: without
`SOURCE_OF_TRUTH`, the preview import later replaces `civil/` and `generalapplication/` with
civil-ccd-definition's copy (see above). The
[CCD definition mirror](../.github/workflows/ccd-definition-mirror.yml) workflow also runs them, on PRs
that touch this folder.

Use Node 20.19+ or 22.12+ (`.nvmrc` has the version CI uses). chai 6 is published only as an ES
module, and older Node versions can't `require` it.

`test/package.json` sets `"type": "commonjs"`, because the root `package.json` is an ES module
package and the specs use `require`.
