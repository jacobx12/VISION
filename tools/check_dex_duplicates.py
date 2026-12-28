#!/usr/bin/env python3
"""Compare class descriptors across the fresh app DEX and pinned dependency DEXes."""
import argparse
import re
import subprocess
import sys
from pathlib import Path

PATTERN = re.compile(r"Class descriptor\s*:\s*'([^']+)'")

def descriptors(dexdump, path):
    raw = subprocess.check_output([dexdump, '-d', str(path)], stderr=subprocess.STDOUT)
    # dexdump may emit non-UTF8 bytes for debug/source metadata; descriptors
    # are ASCII, so decode lossily without discarding the class table.
    output = raw.decode('utf-8', errors='replace')
    return set(PATTERN.findall(output))

def main():
    p = argparse.ArgumentParser()
    p.add_argument('--dexdump', required=True)
    p.add_argument('--app', required=True)
    p.add_argument('--deps', nargs='+', required=True)
    a = p.parse_args()
    app = descriptors(a.dexdump, a.app)
    deps = set()
    for path in a.deps:
        deps.update(descriptors(a.dexdump, path))
    duplicates = sorted(app.intersection(deps))
    print('App descriptors: %d' % len(app))
    print('Dependency descriptors: %d' % len(deps))
    print('Cross-set duplicate descriptors: %d' % len(duplicates))
    for item in duplicates[:40]: print('DUPLICATE: ' + item)
    if duplicates: sys.exit(1)

if __name__ == '__main__': main()
