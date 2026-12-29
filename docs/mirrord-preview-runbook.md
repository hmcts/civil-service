# Runbook: mirrord against a Civil PR preview

Target cluster: `cft-preview-01-aks`, namespace `civil`. Approach: OSS **pod agent** in **steal** mode (not ephemeral). This is the same approach IA use.

## 0. One-time / per-session prereqs
```bash
# mirrord uses your ACTIVE kube context - point it at preview, or it 404s on the target
kubectl config use-context cft-preview-01-aks
```
Check `.mirrord/mirrord.json` has the pod-agent config (it already does):
```json
"operator": false,
"agent": { "flush_connections": false }
```
Do NOT add `"ephemeral": true` - it's blocked on this cluster (restricted Pod Security / setns).

## 0b. Choose what to steal

`.mirrord/mirrord.json` is gitignored, so each person sets their own. The default filter
only steals `/cases/.*`, which covers CCD callbacks and misses two paths that matter:

```json
"http_filter": { "path_filter": "^/(cases/.*|serviceHearingValues|testing-support/.*)$" }
```

- `/cases/.*` is the CCD callbacks, so document generation and the like.
- `/serviceHearingValues` is what the ExUI Hearings tab calls. Without it the tab still
  hits the deployed pod, so local changes to `HearingValuesService` appear to do nothing.
- `/testing-support/.*` is the testing support controllers, which are enabled on preview.

**Camunda external task handlers are not stolen at all**, because they are not HTTP. With
`"outgoing": true` your local JVM polls the cluster's Camunda and competes with the pod
for tasks, so which one runs a given task is a coin toss. Fine for watching behaviour,
unreliable for a demo. Scaling the deployment to zero does not help: `steal` needs a
running pod to attach to.

## 1. Point at your PR
In `.mirrord/mirrord.json` set the target to your PR's civil-service deployment:
```json
"target": { "path": { "deployment": "civil-citizen-ui-pr-<PR>-civil-service" }, "namespace": "civil" }
```

## 2. (Optional) Check the target node has headroom first
The mirrord agent must run on the SAME node as the target pod, and each node caps at 30 live pods.
```bash
PR=<PR>
N=$(kubectl -n civil get pod -o wide --no-headers | awk "/civil-citizen-ui-pr-$PR-civil-service-/{print \$7; exit}")
echo "target node: $N"
kubectl get pods -A --field-selector spec.nodeName=$N,status.phase=Running --no-headers | wc -l
```
If that count is at/near 30, do step 4 (restart) before running.

## 3. Run mirrord
Via the IDE plugin, or:
```bash
mirrord exec -f .mirrord/mirrord.json -- <your app start command>
```

## 4. If it fails with `OutOfpods`
The target's node is full. Move the target so it reschedules onto a node with a free slot (the agent follows it):
```bash
kubectl -n civil rollout restart deployment/civil-citizen-ui-pr-<PR>-civil-service
kubectl -n civil rollout status  deployment/civil-citizen-ui-pr-<PR>-civil-service
```
Then re-run step 3.

## Gotchas
- **Wrong cluster / `deployment not found` (404):** your active context isn't preview. Run `kubectl config use-context cft-preview-01-aks`.
- **Ephemeral agent errors (`setns` / `PermissionDenied` / stealer failed):** you have `"ephemeral": true` set - remove it. Use the pod agent.
- **Still `OutOfpods` after a restart:** the whole cluster is busy (shared with other teams). Wait and retry, or pick a moment when fewer previews are live. It is a shared-capacity constraint, not a Civil-specific config problem.

## Alternative (no live preview needed)
For CUI functional testing you can avoid mirrord-on-preview entirely via the reduced-stack WireMock local dev (DTSCCI-5971), which mocks the downstream services locally.
