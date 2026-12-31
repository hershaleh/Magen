#!/usr/bin/env python3
"""Copies the UI (site/) to worker/assets for deploy. Excludes data/ (the data is served only through the authenticated API)
and flips the live flag. Run before `wrangler deploy`."""
import pathlib, shutil, sys
here = pathlib.Path(__file__).resolve().parent
site = here.parent / 'site'
out = here / 'assets'
if out.exists():
    shutil.rmtree(out)   # only the generated build folder (git-ignored), never data
out.mkdir()
for f in site.iterdir():
    if f.is_file() and f.suffix in ('.html', '.js', '.css'):
        shutil.copy2(f, out / f.name)
idx = out / 'index.html'
t = idx.read_text(encoding='utf8')
assert '<meta name="pm-live" content="0">' in t
idx.write_text(t.replace('<meta name="pm-live" content="0">', '<meta name="pm-live" content="1">'), encoding='utf8')
assert not (out / 'data').exists() and not list(out.rglob('*.json')), 'data must not be in assets'
print('assets ready:', sorted(p.name for p in out.iterdir()))
