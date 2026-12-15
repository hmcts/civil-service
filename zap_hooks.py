def zap_started(zap, target):
    # Rules suppressed with documented justification (see security.md for full rationale)
    # 90033 - Loosely Scoped Cookie: cookies set by Azure App Gateway / IDAM, not civil-service (stateless)
    # 10010 - Cookie No HttpOnly Flag: same upstream cookie origin as 90033
    # 10054 - Cookie without SameSite Attribute: same upstream cookie origin as 90033
    # 10023 - Information Disclosure - Debug Error Messages: reduced by sanitised @ControllerAdvice handlers
    # 10096 - Timestamp Disclosure - Unix: false positives from numeric case IDs and epoch-based identifiers
    # 10049 - Non-Storable Content: responses are deliberately not cacheable (Cache-Control: no-store from
    #         SecurityConfiguration)
    # 90004 - Cross-Origin-Resource-Policy Header Missing: civil-service is called by other services, not loaded by
    #         browsers, so cross-origin side-channel protection is accepted as not needed
    # Rules 100000 (4xx only) and 100001 come from ZAP's httpsender scripts, not passive rules, so they can't be
    # switched off here; .ci/zap-filter-report.py removes them from report.json instead.
    rules_to_ignore = (
        '90033', '10010', '10054', '10023', '10096', '10049', '90004',
    )
    for rule in rules_to_ignore:
        zap.pscan.set_scanner_alert_threshold(id=rule, alertthreshold='OFF')
