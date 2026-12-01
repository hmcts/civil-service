import logging


def zap_started(zap, target):
    # Rules suppressed with documented justification (see security.md for full rationale)
    # 90033 - Loosely Scoped Cookie: cookies set by Azure App Gateway / IDAM, not civil-service (stateless)
    # 10010 - Cookie No HttpOnly Flag: same upstream cookie origin as 90033
    # 10054 - Cookie without SameSite Attribute: same upstream cookie origin as 90033
    # 10023 - Information Disclosure - Debug Error Messages: reduced by sanitised @ControllerAdvice handlers
    # 10096 - Timestamp Disclosure - Unix: false positives from numeric case IDs and epoch-based identifiers
    rules_to_ignore = (
        '90033', '10010', '10054', '10023', '10096',
    )
    for rule in rules_to_ignore:
        zap.pscan.set_scanner_alert_threshold(id=rule, alertthreshold='OFF')


def zap_get_alerts(zap, baseurl, ignore_scan_rules, out_of_scope_dict):
    # 100000 and 100001 are raised by ZAP's httpsender scripts, which it loads after zap_started, so they can't be
    # switched off like the passive rules above. ZAP calls this hook after the scan and before it writes its reports,
    # so delete those alerts here and they are left out of every report and the audit.json check:
    # 100000 - Client Error response code: 4xx expected from ZAP probing endpoints that require valid payloads/auth.
    #          Only 4xx: a Server Error (5xx) alert from the same rule is kept, as it can point to a real bug.
    # 100001 - Unexpected Content-Type: binary document download endpoints return non-JSON content types
    to_delete = []
    start = 0
    page = 5000
    while True:
        alerts = zap.core.alerts(start=start, count=page)
        for alert in alerts:
            plugin_id = alert.get('pluginId')
            evidence = alert.get('evidence', '').strip()
            if plugin_id == '100001' or (plugin_id == '100000' and evidence.startswith('4')):
                to_delete.append(alert.get('id'))
        if len(alerts) < page:
            break
        start += page
    for alert_id in to_delete:
        zap.alert.delete_alert(id=alert_id)
    logging.info('zap_hooks: deleted %d client error (4xx) and unexpected content type alerts', len(to_delete))
