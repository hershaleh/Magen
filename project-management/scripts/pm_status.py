#!/usr/bin/env python3
"""Agent start-of-task: what changed since the last checkpoint, what the owner decided, what is waiting.
Read-only unless --mark (writes .pm-checkpoint next to project-data). Usage: pm_status.py [--root DIR] [--mark]"""
import json, os, sys, glob
ROOT = os.path.abspath(sys.argv[sys.argv.index('--root')+1]) if '--root' in sys.argv else os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
D = os.path.join(ROOT, 'project-data'); CP = os.path.join(ROOT, '.pm-checkpoint')
L = lambda n: json.load(open(os.path.join(D, n + '.json'), encoding='utf8'))
since = open(CP).read().strip() if os.path.exists(CP) else ''
acts = []
for f in sorted(glob.glob(os.path.join(D, 'activity', '*.jsonl'))):
    acts += [json.loads(l) for l in open(f, encoding='utf8') if l.strip()]
new = [a for a in acts if a['at'] > since]
mine = [a for a in new if a.get('actor') == 'user']
print(f'== PM status (checkpoint: {since or "none"}) ==')
print(f'changes since checkpoint: {len(new)} (owner: {len(mine)}, claude: {len(new)-len(mine)})')
for a in mine: print(f"  OWNER {a['at'][:16]} {a['collection']}/{a['item']} {a.get('field','')} {a.get('previous','')!r} -> {a.get('value','')!r} {('— '+a['note']) if a.get('note') else ''}")
print('\nOWNER DECISIONS IN FORCE (do not override):')
for d in L('decisions'):
    if d['status'] in ('approved', 'rejected') and d.get('approved_by'): print(f"  {d['id']} {d['status']} by {d['approved_by']} {d.get('date','')}: {d['question'][:70]}")
for a in L('ideas'):
    if a['decision']['status'] in ('approved', 'rejected'): print(f"  {a['id']} idea {a['decision']['status']} by {a['decision'].get('approved_by')} {a['decision'].get('date','')}")
print('\nOWNER NOTES:')
for col in ('tasks', 'decisions', 'ideas', 'features', 'risks'):
    for it in L(col):
        for n in it.get('notes', []):
            if n.get('by') == 'user' and n['at'] > since: print(f"  {col}/{it['id']} {n['at'][:16]}: {n['text']}")
print('\nWAITING ON OWNER:')
for t in L('tasks'):
    if t['status'] == 'awaiting_user': print(f"  {t['id']} {t['title']}")
for d in L('decisions'):
    if d['status'] == 'pending': print(f"  {d['id']} pending: {d['question'][:70]}")
print('\nOPEN FOR CLAUDE:', ', '.join(t['id'] for t in L('tasks') if t['owner'] != 'user' and t['status'] in ('todo', 'in_progress', 'blocked')) or '—')
if '--mark' in sys.argv:
    open(CP, 'w').write(max([a['at'] for a in acts] + [since]) + '\n'); print('\ncheckpoint updated')
