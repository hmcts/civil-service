#!/usr/bin/env bash
# Builds the Civil state-event model and diagram into docs/, where GitHub Pages
# serves them (https://civil-service-docs.platform.hmcts.net/state-event-model.svg).
#
# Inputs, all in this repo: the CCD definition (ccd-definition/civil), the callback
# handlers (src/main/java/.../handler) and the BPMN (src/main/resources/camunda).
# The output has no timestamps, so it only changes when the model does.
set -euo pipefail

cd "$(dirname "$0")/../.."
dir=bin/state-event-model
model=docs/state-event-model.json

node "$dir/generate-state-event-model.cjs" "$model"
node "$dir/enrich-state-event-model.cjs" "$model"
node "$dir/generate-state-event-svg.cjs" "$model" docs/state-event-model.svg
