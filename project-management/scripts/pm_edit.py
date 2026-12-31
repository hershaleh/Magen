#!/usr/bin/env python3
"""Agent-side edits with actor "claude" + activity log. Refuses owner-only fields (approvals). Usage:
  pm_edit.py set <collection> <id> <path> <json-value> [--note TEXT] [--root DIR]
  pm_edit.py note <collection> <id> <text> [--root DIR]
Validates after the change and rolls back on any validation error."""
import json, os, sys, subprocess, datetime, shutil
a = [x for x in sys.argv[1:]]
def opt(n):
    if n in a: i = a.index(n); v = a[i+1]; del a[i:i+2]; return v
ROOT = os.path.abspath(opt('--root') or os.path.join(os.path.dirname(__file__), '..', '..')); note = opt('--note')
D = os.path.join(ROOT, 'project-data')
OWNER_ONLY = [('decisions', 'status', {'approved', 'rejected'}), ('ideas', 'decision.status', {'approved', 'rejected'}), ('decisions', 'approved_by', None), ('ideas', 'decision.approved_by', None)]
EDITABLE = {'features': ['name','purpose','priority','class','implementation.state','verification.achieved','verification.flags','verification.not_tested','verification.evidence','acceptance'],
 'tasks': ['title','description','status','priority','owner','awaiting','can_defer','needs_device','needs_decision','depends_on','commit','date'],
 'decisions': ['status','decision','rationale','question'], 'risks': ['status','severity','likelihood','mitigation','description'],
 'devices': ['name','tested_on','features_tested','known_issues','still_required','results'], 'tests': ['results','limits'], 'roadmap': ['state','name','date','note','commit','verified'], 'ideas': ['review.category','review.importance','review.complexity','review.risk']}
def die(m): sys.exit('pm_edit: ' + m)
if len(a) < 4: die(__doc__)
cmd, col, iid = a[0], a[1], a[2]
f = os.path.join(D, col + '.json'); orig = open(f, encoding='utf8').read(); arr = json.loads(orig)
it = next((x for x in arr if x['id'] == iid), None) or die(f'{col}/{iid} not found')
now = datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'); entry = {'id': 'ACT-c' + now.replace('-', '').replace(':', '').replace('T', '')[:14], 'at': now, 'actor': 'claude', 'collection': col, 'item': iid, 'type': cmd}
if cmd == 'set':
    path, val = a[3], json.loads(a[4])
    for c, p, vals in OWNER_ONLY:
        if col == c and path == p and (vals is None or val in vals): die('approvals/rejections are owner-only; propose it and let the owner decide in the site')
    if path not in EDITABLE.get(col, []): die(f'field not editable: {col}.{path}')
    ks = path.split('.'); o = it
    for k in ks[:-1]: o = o.setdefault(k, {})
    entry.update(field=path, previous=o.get(ks[-1]), value=val); o[ks[-1]] = val
elif cmd == 'note':
    n = {'id': 'N-c' + now.replace('-', '').replace(':', '')[:14], 'by': 'claude', 'at': now, 'text': a[3]}; it.setdefault('notes', []).append(n); entry.update(field='notes', value=n)
else: die('unknown command')
if note: entry['note'] = note
open(f, 'w', encoding='utf8').write(json.dumps(arr, ensure_ascii=False, indent=2) + '\n')
lf = os.path.join(D, 'activity', now[:7] + '.jsonl'); os.makedirs(os.path.dirname(lf), exist_ok=True); prev_log = open(lf, encoding='utf8').read() if os.path.exists(lf) else None
open(lf, 'a', encoding='utf8').write(json.dumps(entry, ensure_ascii=False) + '\n')
r = subprocess.run([sys.executable, os.path.join(os.path.dirname(__file__), 'validate.py'), '--root', ROOT] + (['--code-root', os.environ['PM_CODE_ROOT']] if os.environ.get('PM_CODE_ROOT') else []), capture_output=True, text=True)
if r.returncode:
    open(f, 'w', encoding='utf8').write(orig)
    if prev_log is None: os.remove(lf)
    else: open(lf, 'w', encoding='utf8').write(prev_log)
    die('validation failed, change rolled back:\n' + r.stdout[-600:])
print('ok', entry['id'])
