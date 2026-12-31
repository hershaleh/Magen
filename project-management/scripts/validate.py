#!/usr/bin/env python3
"""Validates project-data/*.json: ids, enums, links, paths, and the honesty rules.
Exit code 1 on any error. Usage: python3 project-management/scripts/validate.py [--root DIR] [--code-root DIR]"""
import json, os, re, sys
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
if '--root' in sys.argv: ROOT = os.path.abspath(sys.argv[sys.argv.index('--root')+1])
CODE = os.path.abspath(sys.argv[sys.argv.index('--code-root')+1]) if '--code-root' in sys.argv else ROOT
D = os.path.join(ROOT, 'project-data')
err, warn = [], []
def E(m): err.append(m)
def W(m): warn.append(m)
def load(n):
    try: return json.load(open(os.path.join(D, n), encoding='utf-8'))
    except Exception as x: E(f'{n}: cannot load ({x})'); return []
enums=load('enums.json')
data={k:load(k+'.json') for k in ['sources','features','tests','devices','risks','decisions','ideas','tasks','roadmap','components','work-order']}
PFX={'sources':'S','features':'F','tests':'TS','devices':'DV','risks':'R','decisions':'D','ideas':'A','tasks':'K','roadmap':'M','components':'C','work-order':'WO'}
ids={}
for k,items in data.items():
    seen=set()
    for it in items:
        i=it.get('id')
        if not i: E(f'{k}: item without id'); continue
        if not re.fullmatch(PFX[k]+r'-[A-Za-z0-9-]+', i): E(f'{k}: bad id format {i}')
        if i in seen: E(f'{k}: duplicate id {i}')
        seen.add(i)
    ids[k]=seen
def ref(k,src,i):
    if i not in ids[k]: E(f'{src}: unknown {k} reference {i}')
def enum(name,val,src):
    if val not in enums[name]: E(f'{src}: value {val!r} not in enum {name}')
def path(p,src):
    if p and not (os.path.exists(os.path.join(CODE,p)) or os.path.exists(os.path.join(ROOT,p))): E(f'{src}: path does not exist: {p}')
devs={d['id']:d for d in data['devices']}
real_ok={i for i,d in devs.items() if d.get('kind')=='real' and d.get('tested_on') and d.get('features_tested')}
RANK={v:i for i,v in enumerate(enums['verification'])}
for f in data['features']:
    s=f['id']
    enum('implementation',f['implementation']['state'],s); enum('idea_class',f['class'],s); enum('priority',f['priority'],s)
    for p in f['implementation'].get('code',[]): path(p,s)
    for p in f.get('docs',[]): path(p,s)
    for v in f['verification']['achieved']: enum('verification',v,s)
    for v in f['verification']['flags']: enum('verification_flags',v,s)
    for x in f['origin']: ref('sources',s,x)
    for x in f['tests']: ref('tests',s,x)
    for x in f['risks']: ref('risks',s,x)
    for x in f['decisions']: ref('decisions',s,x)
    for x in f['tasks']: ref('tasks',s,x)
    for x in f['depends_on']: ref('features',s,x)
    ach=set(f['verification']['achieved'])
    if f['implementation']['state'] in('idea','research','designing') and ach-{'not_tested'}:
        E(f'{s}: verification claimed for a feature that is not implemented')
    if ach&{'device_tested','multi_device_verified'}:
        if not any(f['id'] in devs[d].get('features_tested',[]) for d in real_ok): E(f'{s}: device verification claimed without a real device record in devices.json')
    if 'emulator_tested' in ach and not any(f['id'] in d.get('features_tested',[]) for d in devs.values() if d['kind']=='emulator'): E(f'{s}: emulator_tested without an emulator record listing it')
    cov=[t for t in data['tests'] if f['id'] in t.get('covers',[])]
    if 'ci_passed' in ach and not cov: E(f'{s}: ci_passed but no test suite covers it')
    if 'ci_passed' in ach and 'partial' not in f['verification']['flags'] and cov and not all(t.get('results') and t['results'][0]['outcome']=='pass' for t in cov): W(f'{s}: ci_passed but a covering suite has no passing latest result')
    if 'emulator_tested' in ach and not any(any('/androidTest/' in x for x in t['files']) and t.get('results') and t['results'][0]['outcome']=='pass' for t in cov): E(f'{s}: emulator_tested but no passing androidTest suite covers it')
    if not f['verification']['not_verified'] and not (ach&{'multi_device_verified'}): W(f'{s}: empty not_verified list')
for t in data['tests']:
    s=t['id']
    for p in t['files']: path(p,s)
    for x in t['covers']: ref('features',s,x)
    for r in t.get('results',[]):
        if r.get('device') and r['device'] not in devs: E(f'{s}: unknown device {r["device"]}')
        if r.get('evidence'): path(r['evidence'],s)
        if r.get('outcome') not in ('pass','fail','partial'): E(f'{s}: bad result outcome {r.get("outcome")}')
for r in data['risks']:
    s=r['id']; enum('severity',r['severity'],s); enum('likelihood',r['likelihood'],s); enum('risk_status',r['status'],s)
    for x in r.get('features',[]): ref('features',s,x)
    for x in r.get('sources',[]): ref('sources',s,x)
    for e in r.get('evidence',[]):
        if e.get('type')=='doc': path(e['ref'],s)
for d in data['decisions']:
    s=d['id']; enum('decision_status',d['status'],s)
    if d['status']=='approved' and not d.get('approved_by'): E(f'{s}: approved decision without approver')
    for x in d.get('impacts',[]): ref('features',s,x)
    for x in d.get('sources',[]): ref('sources',s,x)
for s_ in data['sources']:
    enum('source_reliability',s_['reliability'],s_['id'])
    if s_.get('repo_path'): path(s_['repo_path'],s_['id'])
    if s_['reliability']=='agent_report' and s_.get('independently_verified'): E(f'{s_["id"]}: agent report marked verified')
    for x in s_.get('derived_ideas',[]): ref('ideas',s_['id'],x)
for a in data['ideas']:
    s=a['id']
    for x in a['source']['ref']: ref('sources',s,x)
    enum('market',a['market'],s); enum('feasibility',a['feasibility'],s); enum('idea_class',a['recommendation']['class'],s)
    st=a['decision']['status']; enum('decision_status',st,s)
    if st=='approved' and not (a['decision'].get('approved_by') and a['decision'].get('date')): E(f'{s}: idea approved without approver/date')
    if a.get('independently_verified') and a['source']['ref']==['S-001']: E(f'{s}: agent claim marked verified')
    for x in a.get('depends_on',[]):
        if x.startswith('A-'): ref('ideas',s,x)
        elif x.startswith('F-'): ref('features',s,x)
    for x in a.get('magen_overlap',[]): ref('features',s,x)
    if a.get('duplicate_of'): ref('ideas',s,a['duplicate_of'])
for t in data['tasks']:
    s=t['id']; enum('task_status',t['status'],s); enum('priority',t['priority'],s)
    if t['status']=='awaiting_user' and not t.get('awaiting'): E(f'{s}: awaiting_user without explanation')
    for x in t['features']: ref('features',s,x)
    for x in t['risks']: ref('risks',s,x)
    for x in t['decisions']: ref('decisions',s,x)
    for x in t['depends_on']: ref('tasks',s,x)
for a in data['ideas']:
    rv=a.get('review'); s=a['id']
    if not rv: E(f'{s}: missing review block'); continue
    enum('idea_category',rv['category'],s); enum('exists_status',rv['exists']['status'],s)
    for k in('complexity','risk','importance'): enum('level',rv[k],s) if k!='importance' else None
    if rv['importance'] not in enums['level']: E(f'{s}: bad importance')
    enum('idea_advice',rv['advice'],s)
    if rv['advice']=='duplicate' and not a.get('duplicate_of'): E(f'{s}: advice duplicate without duplicate_of')
    if a.get('duplicate_of') and rv['advice']!='duplicate': E(f'{s}: duplicate_of but advice not duplicate')
    if rv['advice']=='already_exists' and rv['exists']['status']!='full': E(f'{s}: already_exists requires exists.status full')
    if rv['exists']['status']!='none' and not rv['exists']['where']: E(f'{s}: exists without location')
    if rv['advice']=='approve' and rv['risk']=='high': E(f'{s}: high-risk idea cannot be advised approve')
for d in data['decisions']:
    if d['status']=='pending':
        sp=d.get('support'); s=d['id']
        if not sp: E(f'{s}: pending decision without decision-support block'); continue
        for k in('what','why','if_deferred'):
            if not sp.get(k): E(f'{s}: support.{k} missing')
        if len(sp.get('options',[]))<2: E(f'{s}: support needs >=2 options')
        if sp['recommendation']['option'] not in [o['id'] for o in sp['options']]: E(f'{s}: recommended option not in options')
        for x in sp.get('blocks',[]): ref('tasks',s,x)
for t in data['tasks']:
    for k in('needs_device','can_defer','needs_decision'):
        if k not in t: E(f"{t['id']}: missing {k}")
    for x in t.get('needs_decision',[]): ref('decisions',t['id'],x)
for o in data['work-order']:
    for st in o['steps']:
        for x in st['tasks']: ref('tasks',o['id'],x)
    if o['status']=='approved' : E('work order cannot be pre-approved')
for c in data['components']:
    for x in c.get('risks',[]): ref('risks',c['id'],x)
for d in data['devices']:
    enum('device_kind',d['kind'],d['id'])
    for x in d.get('features_tested',[]): ref('features',d['id'],x)
if os.environ.get('PM_VALIDATE_SECRETS','1')=='1':
    pat=re.compile(r'(ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|-----BEGIN [A-Z ]*PRIVATE KEY-----|AKIA[0-9A-Z]{16})')
    for dp,_,fs in os.walk(D):
        for fn in fs:
            if fn.endswith('.json') and pat.search(open(os.path.join(dp,fn),encoding='utf-8').read()): E(f'{fn}: looks like a secret')
for w in warn: print('warn:',w)
for e in err: print('ERROR:',e)
print(f'validate: {sum(len(v) for v in data.values())} records, {len(err)} errors, {len(warn)} warnings')
sys.exit(1 if err else 0)
