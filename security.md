# Security Policy

## Purpose

This document outlines how security vulnerabilities should be reported for this
repository.

HMCTS is committed to responsible vulnerability disclosure and to addressing
legitimate security issues in a timely and coordinated manner.

## Reporting a vulnerability

If you believe you have identified a security vulnerability in this repository, please report it by email to:

HMCTSVulnerabilityDisclosure@justice.gov.uk

This email address is the sole approved point of contact for vulnerability disclosures relating to HMCTS-owned repositories and services.

Please **do not** create public GitHub issues or pull requests to report security vulnerabilities.

## What to Include in a Report

When reporting a vulnerability, please provide as much of the following information as possible:

- The repository, service, or component affected
- A clear description of the vulnerability
- Steps required to reproduce the issue
- Any non-destructive proof of concept or exploitation details

Where available, the following additional information is helpful:

- The suspected vulnerability type (for example, an OWASP category)
- Relevant logs, screenshot or error messages

Reports do not need to be fully validated before submission. If you are unsure whether an issue is exploitable or security-relevant, you are still encouraged to report it.

## Responsible Disclosure Guidelines

When investigating or reporting a vulnerability affecting HMCTS systems, reporters must not:

- Break the law or breach applicable regulations
- Access unnecessary, excessive, or unrelated data
- Modify or delete data
- Perform denial-of-service or other disruptive testing
- Use high-intensity, invasive, or destructive scanning techniques
- Publicly disclose the vulnerability before it has been addressed
- Attempt social engineering, Phishing, or physical attacks
- Demand payment or compensation in exchange for disclosure

These guidelines are intended to protect users, services, and data while allowing good-faith security research.


## Bug Bounty

HMCTS does not operate a paid bug bounty programme.

## Code of Conduct

All contributors and reporters are expected to act in good faith and in accordance with applicable laws and professional standards.

## ZAP findings — civil-service decisions

This section documents the security scan posture for civil-service, including
accepted residual risks, remediation decisions, and ownership boundaries.
It was last reviewed in June 2026.

### Swagger / OpenAPI exposure

Swagger UI and OpenAPI spec endpoints (`/swagger-ui.html`, `/swagger-ui/**`,
`/v3/api-docs/**`) are enabled and unauthenticated across all environments.

**Decision: accepted.** The OpenAPI schema only describes the API contract;
all business endpoints require IDAM user authentication and role-based
authorisation. The schema is also published via `OpenAPIPublisherTest` on
master for downstream consumers. Disabling it would reduce convenience for
developers without materially reducing attack surface.

### Testing-support endpoints

Testing-support endpoints (`/testing-support/**`) are conditionally enabled via
`TESTING_SUPPORT_ENABLED` (default `false`). They are active in AAT PR staging
and preview environments to support functional test automation.

**Decision (December 2026): ZAP findings on testing-support endpoints are
accepted** and listed in `audit.json`, because these endpoints are switched off
in production. The nightly scan of AAT found:

- 90022 Application Error Disclosure and 100000 Server Error (500) on
  `/testing-support/camunda-processes` and `/testing-support/case/{id}`
  (including `/business-process` and `/business-process/ga`)
- 90004 Cross-Origin-Resource-Policy Header Missing on
  `/testing-support/{id}/trigger-hearing-fee-paid`, `-hearing-fee-unpaid`,
  `-trial-arrangements` and `-trial-bundle`, and on
  `/testing-support/trigger-notify-claim-details-scheduler`
- 10049 Non-Storable Content on `/testing-support/case/{id}` (GET and PUT)

Findings of the same rules on production endpoints are not covered by this
decision. ZAP reports at most 10 alerts per passive rule, so which endpoints a
rule such as 90004 or 10049 is reported on can change from one scan to the
next; a testing-support endpoint not listed yet is added to `audit.json` under
this decision.

### Response hardening headers

The following headers are enforced via `SecurityConfiguration`:

- `X-Content-Type-Options: nosniff` (addresses ZAP rule 10021)
- `X-Frame-Options: SAMEORIGIN`
- `Referrer-Policy: no-referrer`
- `Permissions-Policy` (restrictive default)
- `Strict-Transport-Security` (1 year, includeSubDomains)
- `Cache-Control: no-cache, no-store, max-age=0, must-revalidate`
### Cookie-related findings (ZAP 10010, 10054, 90033)

Civil-service is stateless (`SessionCreationPolicy.STATELESS`), does not use
`HttpSession`, and sets no cookies anywhere in application code.

Cookies observed in ZAP scans against AAT originate from upstream
infrastructure layers:

- **Azure Application Gateway / Front Door** affinity cookies (e.g.
  `ARRAffinity`, `ARRAffinitySameSite`)
- **IDAM** session cookies on proxied authentication paths

**Decision: accepted as upstream responsibility.** Cookie hardening (HttpOnly,
SameSite, Secure, domain scope) must be applied at the layer that sets them.
The per-URL ignores in `audit.json` and the global rule suppressions in
`zap_hooks.py` (rules 90033, 10010, 10054) reflect this ownership boundary.
Remediation should be raised with HMCTS platform-engineering (for App Gateway
cookies) and the IDAM/identity team (for session cookies).

### ZAP scan rule suppressions (zap_hooks.py)

The following passive scan rules are globally suppressed in `zap_hooks.py`
with justification:

| Rule  | Name                                | Justification |
|-------|-------------------------------------|---------------|
| 90033 | Loosely Scoped Cookie               | Cookies set by Azure App Gateway / IDAM, not civil-service |
| 10010 | Cookie No HttpOnly Flag             | Same upstream cookie origin as 90033 |
| 10054 | Cookie without SameSite Attribute   | Same upstream cookie origin as 90033 |
| 10023 | Info Disclosure - Debug Error Msgs  | Error message reduction handled by sanitised `@ControllerAdvice` handlers |
| 10096 | Timestamp Disclosure - Unix         | False positives from numeric case IDs and epoch-based identifiers |
| 10049 | Non-Storable Content                | Informational: responses are deliberately not cacheable, as `SecurityConfiguration` sets `Cache-Control: no-store` |
| 90004 | Cross-Origin-Resource-Policy Header Missing | Accepted (December 2026): civil-service is called by other services, not loaded by browsers, so the cross-origin side-channel protection this header gives is not needed |
| 100000| Client Error response code          | Expected 4xx from ZAP probing endpoints that require valid payloads or auth. Only 4xx: a Server Error (5xx) alert from the same rule is kept, as it can point to a real bug |
| 100001| Unexpected Content-Type             | Binary document download endpoints return non-JSON content types |

Rules 100000 and 100001 are raised by ZAP's httpsender scripts, which ZAP loads
after the hook that switches off the passive rules, so they can't be switched off
the same way, and alerts deleted through ZAP's API still appear in the reports
it writes. Instead `.ci/security.sh` runs `.ci/zap-filter-report.py`, which
removes them from `report.json` before the `audit.json` check. The HTML and
Markdown reports still list them.

Rule **10021** (X-Content-Type-Options Header Missing) was previously
suppressed. It has been **removed from the suppression list** so it will alert
if the header is ever missing, serving as a regression detector.

### ZAP per-URL ignores (audit.json)

Per-URL ignores in `audit.json` cover specific endpoint + rule combinations
that generate noise in an unauthenticated scan context. The file includes a
`_comment` key pointing back to this document. Entries should be reviewed when
endpoints are added or removed.

Legacy `/v2/api-docs` entries (rules 10010, 10054, 90033, 10096, 90022) were
removed in the June 2026 review because the application uses springdoc
OpenAPI v3 (`/v3/api-docs`) and no longer serves the v2 endpoint.

### Nightly ZAP scan

The nightly pipeline (`Jenkinsfile_nightly`) runs a ZAP API scan of
civil-service on AAT in a `ZAP security scan` stage, except on a rerun of failed
tests. The stage calls the pipeline library's `YarnBuilder.securityScan()`
rather than `enableSecurityScan()`, because for a java pipeline that uses
`GradleBuilder.securityScan()`, which fails with `MissingFieldException: No
such field: securitytest` (JENKINS-47355). The HMCTS pipeline library runs
`.ci/security.sh` in its ZAP container, in place of its default backend
script, which this follows with these changes:

- it scans the springdoc spec at `/v3/api-docs` (the default scans
  `/v2/api-docs`, which civil-service no longer serves)
- it downloads the spec itself, retrying until it is ready, and ZAP imports
  that file. springdoc builds the spec on a pod's first request, which can take
  longer than the gateway's 30 second timeout (504); when ZAP fetched the URL
  itself, its 20 second timeout could reach a pod that had not built it yet,
  so ZAP imported no URLs and scanned nothing
- it passes `--hook=zap_hooks.py`, so the rule suppressions above apply
- it also writes a Markdown report (`api-report.md`)
- it fails if ZAP wrote no report, so a scan that never ran can't pass the
  `audit.json` check (an empty result has nothing to fail on)

The scan target is `TEST_URL` (the nightly's `CIVIL_SERVICE_URL`, by default
`http://civil-service-aat.service.core-compute-aat.internal`, the address the
`audit.json` entries use) and the rules are `SecurityRules` (the nightly's
`SECURITY_RULES` parameter). The library then checks the findings against
`audit.json`. A failing scan marks the nightly build unstable rather than
failing it. The HTML report is linked as **ZAP Security Report** in the
build's sidebar, and the HTML, Markdown and JSON reports are also archived from
`functional-output/`. If the sidebar report shows a blank page, read
`functional-output/api-report.md` in the build's artifacts, or download
`api-report.html` and open it locally.

When a new finding appears, decide it here first: fix it, or record the
decision in this file and suppress it in `zap_hooks.py` (a whole rule) or
`audit.json` (one endpoint and rule).
## Further Reading

- https://www.ncsc.gov.uk/information/vulnerability-reporting
- https://www.gov.uk/help/report-vulnerability
- https://github.com/Trewaters/security-README
