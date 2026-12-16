"""Generate an offline file and, optionally, a data-only tree for the jsDelivr branch."""
import argparse
import json
from pathlib import Path
import re
import subprocess

from catalog_release import info, pack_name, verify


def package(manifest, pack, output):
    data = info(manifest)
    verify(pack, data)
    # Keep the on-device header small. Never include release URLs or repository credentials.
    header = {k: data[k] for k in ('schema', 'revision', 'stations', 'streams', 'sha256', 'bytes')}
    line = json.dumps(header, separators=(',', ':')).encode() + b'\n'
    if len(line) > 16385 or header['revision'] <= 0:
        raise ValueError('Invalid offline header')
    output.write_bytes(line + pack.read_bytes())
    return header, line


def git(*args, payload=None):
    return subprocess.check_output(['git', *args], input=payload).decode('ascii').strip()


def mirror_tree(header, line, pack, parent):
    files = {'manifest.json': git('hash-object', '-w', '--stdin', payload=line)}
    name = pack_name(header)
    files[name] = git('hash-object', '-w', '--no-filters', str(pack))
    if parent:
        if not re.fullmatch('[a-f0-9]{40,64}', parent):
            raise ValueError('Expected a commit ID')
        previous = json.loads(git('show', parent + ':manifest.json'))
        if (previous['revision'] > header['revision'] or
                (previous['revision'] == header['revision'] and previous != header)):
            raise ValueError('Refusing to replace a newer or conflicting mirror')
        # The CDN may still serve the preceding manifest for a while.
        if previous['sha256'] != header['sha256']:
            old = pack_name(previous)
            if not re.fullmatch(r'stations-[a-f0-9]{64}\.pack', old):
                raise ValueError('Invalid previous pack')
            files[old] = git('rev-parse', '--verify', parent + ':' + old)
        elif previous == header:
            return git('rev-parse', parent + '^{tree}')
    entries = ''.join(f'100644 blob {oid}\t{key}\n' for key, oid in sorted(files.items()))
    return git('mktree', payload=entries.encode('ascii'))


if __name__ == '__main__':
    cli = argparse.ArgumentParser()
    cli.add_argument('manifest', type=Path)
    cli.add_argument('pack', type=Path)
    cli.add_argument('output', type=Path)
    cli.add_argument('--tree', action='store_true')
    cli.add_argument('--parent', default='')
    args = cli.parse_args()
    header, line = package(args.manifest, args.pack, args.output)
    if args.tree:
        print(mirror_tree(header, line, args.pack, args.parent))
