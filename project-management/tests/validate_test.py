#!/usr/bin/env python3
"""Negative tests for the validator: each honesty rule must actually reject bad data. Run: python3 project-management/tests/validate_test.py"""
import json, os, shutil, subprocess, sys, tempfile
ROOT=os.path.abspath(os.path.join(os.path.dirname(__file__),'..','..'))
V=os.path.join(ROOT,'project-management','scripts','validate.py'); fails=0; n=0
def run(mut):
    t=tempfile.mkdtemp(); shutil.copytree(os.path.join(ROOT,'project-data'),os.path.join(t,'project-data'))
    # paths are checked relative to root: link the repo content we need
    for d in ('Magen','Keeper','docs','.github'):
        if os.path.exists(os.path.join(ROOT,d)): os.symlink(os.path.join(ROOT,d),os.path.join(t,d))
    for f in ('UI_SPEC_AUDIT.md',):
        if os.path.exists(os.path.join(ROOT,f)): os.symlink(os.path.join(ROOT,f),os.path.join(t,f))
    mut(os.path.join(t,'project-data'))
    r=subprocess.run([sys.executable,V,'--root',t],capture_output=True,text=True); shutil.rmtree(t); return r
def edit(name,fn):
    def m(d):
        p=os.path.join(d,name); o=json.load(open(p,encoding='utf-8')); fn(o); json.dump(o,open(p,'w',encoding='utf-8'),ensure_ascii=False)
    return m
def case(title,mut,expect):
    global fails,n; n+=1; r=run(mut)
    ok=(r.returncode==1 and expect in r.stdout) if expect else r.returncode==0
    print(('PASS ' if ok else 'FAIL ')+title);
    if not ok: fails+=1; print(r.stdout[-400:])
case('clean data passes',lambda d:None,None)
case('device_tested without a real device is rejected',edit('features.json',lambda o:o[0]['verification']['achieved'].append('device_tested')),'real device record')
case('unimplemented feature cannot claim verification',edit('features.json',lambda o:(o[0]['implementation'].update(state='idea'))),'not implemented')
case('unknown enum value rejected',edit('features.json',lambda o:o[0]['implementation'].update(state='done')),'not in enum')
case('missing code path rejected',edit('features.json',lambda o:o[0]['implementation']['code'].append('Magen/nope.kt')),'path does not exist')
case('dangling link rejected',edit('features.json',lambda o:o[0]['risks'].append('R-999')),'unknown risks reference')
case('duplicate id rejected',edit('risks.json',lambda o:o.append(dict(o[0]))),'duplicate id')
case('idea approved without approver rejected',edit('ideas.json',lambda o:o[0]['decision'].update(status='approved')),'approved without approver')
case('agent report cannot be marked verified',edit('sources.json',lambda o:[s.update(independently_verified=True) for s in o if s['reliability']=='agent_report']),'agent report marked verified')
case('ci_passed needs a covering suite',edit('tests.json',lambda o:[t.update(covers=[]) for t in o]),'no test suite covers')
case('emulator_tested without an androidTest suite is rejected',edit('features.json',lambda o:[f['verification']['achieved'].append('emulator_tested') for f in o if f['id']=='F-028' and 'emulator_tested' not in f['verification']['achieved']]),'emulator_tested but no passing androidTest')
case('idea without review block rejected',edit('ideas.json',lambda o:o[0].pop('review')),'missing review block')
case('high-risk idea cannot be advised approve',edit('ideas.json',lambda o:[i['review'].update(advice='approve',risk='high') for i in o if i['review']['advice']=='hold' and i['review']['risk']=='high'][:1]),'cannot be advised approve')
case('pending decision needs support block',edit('decisions.json',lambda o:[d.pop('support') for d in o if d['status']=='pending'][:1]),'without decision-support')
case('already_exists must be full',edit('ideas.json',lambda o:[i['review'].update(advice='already_exists') for i in o if i['review']['exists']['status']=='none'][:1]),'already_exists requires')
case('work order cannot be pre-approved',edit('work-order.json',lambda o:o[0].update(status='approved')),'cannot be pre-approved')
case('secret-looking value rejected',edit('sources.json',lambda o:o[0].update(note='ghp_'+'a'*30)),'looks like a secret')
case('awaiting_user needs explanation',edit('tasks.json',lambda o:[t.pop('awaiting',None) for t in o if t['status']=='awaiting_user']),'awaiting_user without')
print(f'validate_test: {n-fails}/{n} passed'); sys.exit(1 if fails else 0)
