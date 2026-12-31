#!/usr/bin/env python3
import json, os, shutil, subprocess, sys, tempfile, pathlib
R = pathlib.Path(__file__).resolve().parent.parent; REPO = R.parent; S = R / 'scripts'
ok = bad = 0
def check(n, c, x=''):
    global ok, bad
    if c: ok += 1
    else: bad += 1; print('FAIL', n, x)
def run(*a, cwd=None): return subprocess.run([sys.executable, *map(str, a)], capture_output=True, text=True)
t = pathlib.Path(tempfile.mkdtemp()); data = t / 'data'
r = run(S / 'export_data_repo.py', data); check('export to empty dir', r.returncode == 0, r.stderr)
check('export has template CI', (data / '.github/workflows/data-ci.yml').exists() and (data / 'project-data/tasks.json').exists())
check('export refuses non-empty', run(S / 'export_data_repo.py', data).returncode != 0)
env = dict(os.environ, PM_CODE_ROOT=str(REPO))
def edit(*a): return subprocess.run([sys.executable, S / 'pm_edit.py', *map(str, a), '--root', str(data)], capture_output=True, text=True, env=env)
tid = json.load(open(data / 'project-data/tasks.json'))[0]['id']
r = edit('set', 'tasks', tid, 'priority', '"P3"', '--note', 'בדיקה'); check('claude edit ok', r.returncode == 0, r.stderr + r.stdout)
check('edit applied', json.load(open(data / 'project-data/tasks.json'))[0]['priority'] == 'P3')
log = [json.loads(l) for f in (data / 'project-data/activity').glob('*.jsonl') for l in open(f)]
check('activity logged as claude', log and log[-1]['actor'] == 'claude' and log[-1]['field'] == 'priority')
did = next(d['id'] for d in json.load(open(data / 'project-data/decisions.json')) if d['status'] == 'pending')
check('approval refused', edit('set', 'decisions', did, 'status', '"approved"').returncode != 0)
check('idea approval refused', edit('set', 'ideas', 'A-001', 'decision.status', '"approved"').returncode != 0)
before = (data / 'project-data/tasks.json').read_text()
check('bad enum rolled back', edit('set', 'tasks', tid, 'status', '"bogus"').returncode != 0 and (data / 'project-data/tasks.json').read_text() == before)
fid = next(f['id'] for f in json.load(open(data / 'project-data/features.json')) if f['implementation']['state'] == 'implemented')
check('device_tested without device rolled back', edit('set', 'features', fid, 'verification.achieved', '["device_tested"]').returncode != 0 and (data / 'project-data/tasks.json').read_text() == before)
check('note ok', edit('note', 'tasks', tid, 'הערת Claude').returncode == 0)
# owner change appears in pm_status
with open(data / 'project-data/activity/2099-01.jsonl', 'w') as f: f.write(json.dumps({'id': 'ACT-x', 'at': '2099-01-01T00:00:00Z', 'actor': 'user', 'email': 'o@x', 'collection': 'tasks', 'item': tid, 'type': 'set', 'field': 'status', 'previous': 'todo', 'value': 'done'}) + '\n')
r = run(S / 'pm_status.py', '--root', data, '--mark'); check('status shows owner change', 'OWNER 2099-01-01' in r.stdout, r.stdout + r.stderr)
r = run(S / 'pm_status.py', '--root', data); check('checkpoint hides old changes', 'OWNER 2099' not in r.stdout)
# backup -> restore round trip
bk = {'head': 'abc1234', 'files': {f'project-data/{n}': (data / 'project-data' / n).read_text() for n in ['tasks.json', 'risks.json']}}
json.dump(bk, open(t / 'bk.json', 'w'))
tgt = t / 'restored'; r = run(S / 'restore_backup.py', t / 'bk.json', tgt); check('restore ok', r.returncode == 0 and (tgt / 'project-data/tasks.json').read_text() == bk['files']['project-data/tasks.json'], r.stderr)
check('restore refuses overwrite', run(S / 'restore_backup.py', t / 'bk.json', tgt).returncode != 0)
bk['files']['../evil.json'] = '{}'; json.dump(bk, open(t / 'bk2.json', 'w')); check('restore refuses path escape', run(S / 'restore_backup.py', t / 'bk2.json', t / 'r2').returncode != 0)
bk['files'] = {'project-data/x.json': '{"a":"ghp_' + 'a' * 30 + '"}'}; json.dump(bk, open(t / 'bk3.json', 'w')); check('restore refuses secrets', run(S / 'restore_backup.py', t / 'bk3.json', t / 'r3').returncode != 0)
shutil.rmtree(t)
print(f'agent_tools_test: {ok} passed, {bad} failed'); sys.exit(1 if bad else 0)
