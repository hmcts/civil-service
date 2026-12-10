"""Remove the ZAP alerts civil-service has decided to ignore as a whole rule from ZAP's report.json.

Run by .ci/security.sh after the scan, before the pipeline library checks report.json against audit.json.
Rules 100000 and 100001 are raised by ZAP's httpsender scripts, which can't be switched off with the passive rules in
zap_hooks.py, and alerts deleted through ZAP's API still appear in the reports it writes, so they are removed here
(see security.md):
  100000 - Client Error response code: 4xx expected from ZAP probing endpoints that require valid payloads/auth.
           Only 4xx: a Server Error (5xx) alert from the same rule is kept, as it can point to a real bug.
  100001 - Unexpected Content-Type: binary document download endpoints return non-JSON content types
"""
import json
import sys


def ignored(plugin_id, instance):
    if plugin_id == '100001':
        return True
    return plugin_id == '100000' and instance.get('evidence', '').strip().startswith('4')


def main(path):
    with open(path) as f:
        report = json.load(f)
    removed = 0
    for site in report.get('site', []):
        kept_alerts = []
        for alert in site.get('alerts', []):
            instances = alert.get('instances', [])
            kept = [instance for instance in instances if not ignored(alert.get('pluginid'), instance)]
            removed += len(instances) - len(kept)
            if kept:
                alert['instances'] = kept
                alert['count'] = str(len(kept))
                kept_alerts.append(alert)
        site['alerts'] = kept_alerts
    with open(path, 'w') as f:
        json.dump(report, f, indent=2)
    print('zap-filter-report: removed %d client error (4xx) and unexpected content type alert instances from %s'
          % (removed, path))


if __name__ == '__main__':
    main(sys.argv[1])
