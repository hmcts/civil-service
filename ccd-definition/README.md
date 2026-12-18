# CCD definitions

`civil/` and `generalapplication/` are Civil's CCD definitions, for the `CIVIL` and `GENERALAPPLICATION` case
types. **Make definition changes here, in the same PR as the code that depends on them.** Keep matching test
changes in civil-ccd-definition, the Civil test repo, with a `civilServicePr:<number>` label.

civil-service's pipeline imports these definitions into each PR's preview, and into the shared AAT, prod, demo,
perftest and ithc stores in its high level data setup stages. A definition-only change goes through the whole
civil-service pipeline.

They moved here from [hmcts/civil-ccd-definition](https://github.com/hmcts/civil-ccd-definition) on 2026-12-10
(#8801). Their history before that is in that repo. civil-ccd-definition, civil-citizen-ui and
civil-wa-task-configuration copy them from here with
[`bin/shared/pull-ccd-definitions.sh`](../bin/shared/pull-ccd-definitions.sh) `<civil-service ref>`, which takes
a branch, tag, commit or `pr-N`.

## File naming conventions

Some files exist only for some environments, marked by a suffix:

| Pattern | Local | Preview | AAT | Production |
| --- | --- | --- | --- | --- |
| Base files | Yes | Yes | Yes | Yes |
| `*-prod.json` | No | No | Yes | Yes |
| `*-testing.json` | Yes | Yes | Yes | No |
| `*-nonprod.json` | Yes | Yes | No | No |

`AuthorisationCaseType-shuttered.json` and `AuthorisationCaseType-unshuttered.json` are the two shutter variants:
every build includes exactly one of them.

## Building the spreadsheets

`bin/build-civil-xlsx-definitions.sh <environment> [true|false]` builds
`build/ccd-release-config/civil-ccd-<environment>.xlsx` and `civil-ga-ccd-<environment>.xlsx`. `true` builds
the shuttered variant. Which files each environment leaves out is set in [`exclusions.json`](exclusions.json),
which the specs below also read, so the specs check exactly what each environment imports. The patterns are
passed to `json2xlsx -e`: `*` matches any characters, matching ignores case, and a pattern that matches any
folder or file name in a path leaves that file out.

Change exclusion rules only in `exclusions.json`. civil-ccd-definition's `bin/build-release-ccd-definition.sh`
builds its own preview, local and staging spreadsheets with a copy of those three environments' rules, so change
it too if one of them changes.

### Shuttering Civil for a release

Every civil-service master build imports the definitions into prod, so the shutter lives on master:

1. **Release prep PR:** make `bin/build-civil-xlsx-definitions.sh` build the shuttered variant for prod. When it
   merges, the pipeline imports the shuttered definitions into prod.
2. Merge the release's code changes. Each master build re-imports the shuttered definitions, so Civil stays
   shuttered while they go out and are tested.
3. **Unshutter PR:** take the change back out. Its master build imports the unshuttered definitions.

`bin/build-definitions-prod-shuttered.sh` and `bin/build-definitions-demo.sh` build the shuttered prod and the
demo spreadsheets, with the environment's callback URL, for an import by hand. A shutter imported by hand lasts
only until the next civil-service master build reaches prod.

## UI journeys on definition PRs

A PR that changes `civil/`, `generalapplication/` or `exclusions.json` also runs civil-ccd-definition's own PR
checks: its UI journeys, tagged `@civil-ccd-master-pr-smoke` and `@civil-ccd-pr`. Other PRs run only
civil-service's API journeys. `Jenkinsfile_CNP` compares the PR with its merge base and sets
`PLAYWRIGHT_RUN_CIVIL_CCD_PR_TESTS=true`. The runner scripts, which come from civil-ccd-definition with the rest
of the test code, then add those projects to the same Playwright run, so the two sets share its workers. A
`pr_ft_pw_` label still picks the functional tests on its own.

## Definition specs

`test/` holds mocha specs that check the JSON for duplicates, missing references and invalid values. They need
no running services.

```bash
npm ci --ignore-scripts
npm run test:definitions
```

`--ignore-scripts` stops puppeteer, which the BPMN rendering tooling uses, from downloading Chrome. The specs
don't need it.

`bin/run-ccd-definition-specs.sh` does the same without touching `./node_modules`: it installs into a temporary
folder. Jenkins runs it in a `CCD definition specs` stage at the start of the Build stage, so a broken definition
fails in about a minute. The [CCD definition specs](../.github/workflows/ccd-definition-specs.yml) workflow also
runs them, on PRs that touch this folder.

Use Node 20.19+ or 22.12+ (`.nvmrc` has the version CI uses). chai 6 is published only as an ES module, and older
Node versions can't `require` it.

`test/package.json` sets `"type": "commonjs"`, because the root `package.json` is an ES module package and the
specs use `require`.
