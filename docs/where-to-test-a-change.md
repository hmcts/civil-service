# Where to test a civil change

Three environments, three jobs. Picking the wrong one costs either hours of build and deploy
waiting, or a confident result that proves nothing.

Written 31 December 2026 from the DTSCCI-7333 work, where all three were used and the wrong
one was picked more than once.

## The short version

| Environment | Loop | Use it for |
| --- | --- | --- |
| **rse-cft-lib**, local | about 2 minutes | payload shaping, callbacks, flow state, notification decisions, document generation |
| **preview** | about 25 minutes | anything needing real reference data, real IDAM users and roles, or a case someone else can open |
| **demo** | a cnp-flux-config pull request | the HMC round trip, and anything involving List Assist |

Start local. Move out only when the thing you need is not there.

## rse-cft-lib, local

`./gradlew bootWithCCD`. See `docs/cftlib.md`. No VPN. About 2 minutes to restart, and the
general application seed in `civil-ccd-definition` runs against it in about a minute.

**Real:** CCD and its definitions, Camunda with the general application BPMNs, the Work
Allocation DMNs, the IDAM simulator, Postgres.

**Stubbed:** GOV.UK Notify, payments, and location reference data, all through the wiremock
mappings in `src/cftlib/wiremock`. The stub carries 206 real court venues, so venue lookups
work.

**Absent:** HMC, List Assist, the service bus, and anything that reads Elasticsearch.

**What it caught on DTSCCI-7333 that unit tests did not:** the litigants on a real parent
claim have no `partyID`, because the test fixture set one. Mocks describe what you expect the
data to look like, not what it does look like.

**The trap:** Elasticsearch is never populated, so every search returns nothing *and reports
success*. A scheduled job or a migration will appear to pass having found no cases. Do not
test anything sweep shaped here. See the Elasticsearch section of `docs/cftlib.md`.

## preview

A pull request preview, bundled under a civil-citizen-ui pull request for civil-service
changes. Needs the VPN. About 25 minutes from push to a running pod, and **the pod is not
replaced automatically**: the `pr-<N>` tag is mutable, so after a build you must
`kubectl rollout restart` the deployment or you are testing the previous image.

**Real:** reference data, IDAM, S2S, dm-store and payments all come from shared AAT. Each
preview has its own named subscription on the HMC service bus topic, so it receives HMC
messages.

**Use it for:** anything needing real reference data or real user roles, and anything someone
else needs to open, since preview URLs are shareable while a local stack is not.

**The hard limit:** HMC resolves cases against **AAT's** CCD. A preview case does not exist
there, so reading a hearing back fails with `Case could not be found`. You can send a hearing
request from a preview and it will be accepted, and List Assist will even list it, but nothing
comes back. The round trip cannot be completed from a preview.

**Also worth knowing:** a red `pr-head` still deploys, because `az acr build` pushes the image
about six minutes into a 20 to 25 minute pipeline and the Sonar gate fails later. To tell what
a pod is running, compare the ACR `createdTime` with the **build start**, never the commit
time, and check the pod's `imageID` digest rather than its tag.

## demo

A single shared slot, repointed by a pull request to `cnp-flux-config` that changes the image
policy pattern. Taking it evicts whoever is on it, so check first.

**Why it exists for this work:** HMC, CCD and the role assignment service are all the same
environment, so a case created there is one HMC can resolve. That is the only way to complete
the HMC round trip. List Assist TRG works against demo, and demo's ExUI is publicly reachable
without the VPN, which matters when someone outside the team needs to look.

**Check `provisioningState` before diagnosing anything.** A preview or demo cluster stopped
overnight presents exactly like a broken VPN: no API DNS and no ingress on 443.

```bash
az aks show --subscription DCD-CFTAPPS-DEV -g cft-preview-01-rg -n cft-preview-01-aks \
  --query '{state:provisioningState,power:powerState.code}' -o tsv
```

## Deciding

Ask what the change actually touches.

- **Does it only shape data our own code produces?** Local. Payload mapping, callback logic,
  flow state, who gets notified, what a document says
- **Does it need a real court, a real user with real roles, or a real document store?** Preview
- **Does it need HMC to answer, or List Assist to list?** Demo
- **Is it sweep shaped, a scheduled job or a migration?** Not local, because the search will
  silently find nothing. Preview or demo

## Notes

- **Currency:** 31 December 2026
- Related: `docs/cftlib.md` for the local stack, `docs/ga-hearing-request-mapping.md` for the
  general application hearing payload
