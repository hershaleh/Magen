#!/usr/bin/env python3
"""Run ANONYMOUSLY (no cookies, no login) against the deployed address. Passes only if nothing is readable without Access."""
import sys, urllib.request, urllib.error
if len(sys.argv) != 2 or not sys.argv[1].startswith('https://'):
    sys.exit('usage: verify_live.py https://<worker-address>')
base = sys.argv[1].rstrip('/')
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k): return None
op = urllib.request.build_opener(NoRedirect)
bad = 0
for p in ['/', '/index.html', '/app.js', '/edit.js', '/style.css', '/data/bundle.json', '/api/session', '/api/data', '/api/export', '/api/changes', '/project-data/tasks.json', '/nope']:
    try:
        r = op.open(urllib.request.Request(base + p, headers={'User-Agent': 'pm-verify'}), timeout=20); code = r.status; body = r.read(2000).decode('utf8', 'ignore')
    except urllib.error.HTTPError as e:
        code = e.code; body = e.read(2000).decode('utf8', 'ignore')
    ok = code in (301, 302, 307, 401, 403) and 'מגן' not in body and '"tasks"' not in body
    print(('OK  ' if ok else 'FAIL'), code, p); bad += (not ok)
print('RESULT:', 'PASS - anonymous access blocked' if not bad else f'FAIL - {bad} path(s) reachable. DO NOT USE.')
sys.exit(1 if bad else 0)
