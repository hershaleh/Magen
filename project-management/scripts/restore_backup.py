#!/usr/bin/env python3
"""Restores project-data/ from a backup made by the site ("ייצוא גיבוי", /api/export) into a directory you choose.
It only writes files; you review `git diff` and commit yourself. Refuses paths outside project-data/ and secret-looking content.
Usage: restore_backup.py <backup.json> <target-dir> [--overwrite]"""
import json, os, re, sys
if len(sys.argv) < 3: sys.exit(__doc__)
b = json.load(open(sys.argv[1], encoding='utf8')); t = os.path.abspath(sys.argv[2]); ow = '--overwrite' in sys.argv
files = b.get('files') or sys.exit('not a PM backup (no files)')
pat = re.compile(r'(ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|-----BEGIN [A-Z ]*PRIVATE KEY-----)')
for p, c in files.items():
    if not re.match(r'^project-data/[A-Za-z0-9_./-]+$', p) or '..' in p: sys.exit('refused path: ' + p)
    if pat.search(c): sys.exit('refused: secret-looking content in ' + p)
    for json_f in [p] if p.endswith('.json') else []: json.loads(c)
    d = os.path.join(t, p)
    if os.path.exists(d) and not ow: sys.exit(f'exists: {d} (use --overwrite; review with git diff)')
for p, c in files.items():
    d = os.path.join(t, p); os.makedirs(os.path.dirname(d), exist_ok=True); open(d, 'w', encoding='utf8').write(c)
print(f'restored {len(files)} files from backup of head {b.get("head","?")[:7]} to {t}; now run validate.py and review git diff')
