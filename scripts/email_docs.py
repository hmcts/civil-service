#!/usr/bin/env python3
"""Local verification helpers for the email docs workflows.

This module never fetches repositories or calls a remote API. Generation reads
the CCD definitions in this repository and uses only the standard library.
"""
from __future__ import annotations

import argparse
import hashlib
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
# The CCD definitions the labels come from. Changes to them count as documentation inputs.
IN_REPO_DEFINITIONS = ('ccd-definition/civil', 'ccd-definition/generalapplication')
IN_REPO_PREFIXES = tuple(f'{path}/' for path in IN_REPO_DEFINITIONS)
DOCUMENTS = ('docs/email-notifications.md', 'docs/email-notifications.html')
STRICT_FILES = {*DOCUMENTS, 'scripts/generate_email_notifications_table.py', 'scripts/email_docs.py'}
STRICT_PREFIXES = ('.github/actions/email-docs/',)
WORKFLOWS = {f'.github/workflows/{name}.yml' for name in (
    'update-email-docs', 'email-notifications', 'deploy-email-docs')}


def revision(value: str) -> str:
    if not isinstance(value, str) or not re.fullmatch(r'[0-9a-f]{40}', value) or value == '0' * 40:
        raise ValueError(f'Expected a full, non-zero Git commit SHA: {value!r}')
    return value


def definition_roots(root: Path = REPO_ROOT) -> tuple[Path, Path]:
    return tuple(root / path for path in IN_REPO_DEFINITIONS)


def git(*args: str, cwd: Path = REPO_ROOT, input: str | None = None) -> str:
    return subprocess.check_output(['git', *args], cwd=cwd, input=input, text=True).strip()


def classify(paths) -> str:
    paths = set(paths)
    if any(path in STRICT_FILES or path in WORKFLOWS or path.startswith(STRICT_PREFIXES)
           or (path.startswith('scripts/tests/') and 'email' in path)
           or path.startswith(('.github/scripts/update-email-docs-pr', '.github/scripts/email-docs-')) for path in paths):
        return 'sync'
    if any(path.startswith(('src/main/java/', 'src/main/resources/camunda/',
                            'src/main/resources/notification-templates/'))
           or path == 'src/main/resources/application.yaml'
           or path.startswith(IN_REPO_PREFIXES)
           for path in paths):
        return 'report'
    return 'skip'


def classify_commits(base: str, head: str) -> str:
    revision(head)
    if base == '0' * 40:
        return 'sync'
    revision(base)
    # A force push can leave the old tip outside even a full checkout. Batch mode
    # distinguishes a missing object from an actual Git failure without fetching.
    kind = git('cat-file', '--batch-check=%(objecttype)', input=f'{base}^{{commit}}\n')
    if kind == f'{base}^{{commit}} missing':
        print('Comparison base is unavailable locally; requiring strict synchronisation.', file=sys.stderr)
        return 'sync'
    if kind != 'commit':
        raise ValueError(f'Unexpected Git object probe result: {kind!r}')
    paths = git('diff', '--no-renames', '--name-only', '-z', base, head, '--').split('\0')
    return classify(paths)


def generate(mode: str, civil_root: Path | None = None, ga_root: Path | None = None,
             root: Path = REPO_ROOT) -> int:
    default_civil_root, default_ga_root = definition_roots(root)
    civil_root, ga_root = civil_root or default_civil_root, ga_root or default_ga_root
    with tempfile.TemporaryDirectory(prefix='email-docs-') as temporary:
        outputs = [Path(temporary) / Path(name).name for name in DOCUMENTS]
        command = [sys.executable, '-B', str(root / 'scripts/generate_email_notifications_table.py'),
                   '--bpmn-root', str(root / 'src/main/resources/camunda'),
                   '--ccd-definition-root', str(civil_root.expanduser().resolve()),
                   '--ga-ccd-definition-root', str(ga_root.expanduser().resolve()),
                   '--notify-service-id', 'a8b1617c-8e15-49aa-a8d3-a27a243f3c45',
                   '--output', str(outputs[0]), '--html-output', str(outputs[1])]
        subprocess.run(command, check=True, cwd=root)
        differences = []
        for name, output in zip(DOCUMENTS, outputs):
            target = root / name
            if not target.exists() or target.read_bytes() != output.read_bytes():
                differences.append(name)
            if mode == 'write':
                target.write_bytes(output.read_bytes())
        rows = sum(line.startswith('|') for line in outputs[0].read_text().splitlines()) - 2
        checksum = hashlib.sha256(outputs[1].read_bytes()).hexdigest()
        status = 'In sync' if not differences else (
            'Updated' if mode == 'write' else 'Documentation refresh needed')
        summary = '\n'.join([
            f'### Email notification documentation: {status}', '',
            f'- civil-service revision: `{git("rev-parse", "HEAD", cwd=root)}`',
            '- CCD definitions: in-repo `ccd-definition/`',
            f'- Generated data rows: {rows}', f'- Generated HTML SHA-256: `{checksum}`',
            f'- Changed outputs: {", ".join(differences) or "none"}', '',
        ])
        print(summary)
        if os.environ.get('GITHUB_OUTPUT'):
            with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as stream:
                stream.write(f'in_sync={str(not differences).lower()}\n')
        if os.environ.get('GITHUB_STEP_SUMMARY'):
            with open(os.environ['GITHUB_STEP_SUMMARY'], 'a', encoding='utf-8') as stream:
                stream.write(summary + '\n')
        if differences and mode == 'sync':
            print('Regenerate and include both documents before merging or publishing.', file=sys.stderr)
            return 1
        if differences and mode == 'report':
            print('::notice::Documentation drift detected. The updater will maintain a refresh PR after merge.')
        return 0


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    changes = commands.add_parser('classify')
    changes.add_argument('--base', required=True)
    changes.add_argument('--head', required=True)
    generate_parser = commands.add_parser('generate')
    generate_parser.add_argument('--mode', choices=('write', 'sync', 'report'), default='sync')
    generate_parser.add_argument('--civil-root', type=Path,
                                 help='Default: ccd-definition/civil')
    generate_parser.add_argument('--ga-root', type=Path,
                                 help='Default: ccd-definition/generalapplication')
    args = parser.parse_args(argv)
    try:
        if args.command == 'classify':
            print(f'mode={classify_commits(args.base, args.head)}')
        else:
            return generate(args.mode, args.civil_root, args.ga_root)
    except (ValueError, TypeError, OSError, subprocess.CalledProcessError) as error:
        print(error, file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
