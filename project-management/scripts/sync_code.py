#!/usr/bin/env python3
"""Generates project-data/generated/{code,tests-inventory,probes,changelog}.json from the working tree + git log.
Nothing here is hand-written: it is derived from the repo and can be regenerated at any time."""
import json, os, re, subprocess, datetime
ROOT=os.path.abspath(os.path.join(os.path.dirname(__file__),'..','..'))
OUT=os.path.join(ROOT,'project-data','generated'); os.makedirs(OUT,exist_ok=True)
def sh(*a):
    return subprocess.run(a,cwd=ROOT,capture_output=True,text=True).stdout
def w(n,o): open(os.path.join(OUT,n),'w',encoding='utf-8').write(json.dumps(o,ensure_ascii=False,indent=1)+'\n')
head=sh('git','rev-parse','HEAD').strip(); now=datetime.datetime.now(datetime.timezone.utc).isoformat(timespec='seconds')
meta={'generated_at':now,'repo_head':head,'tool':'sync_code.py'}
src=[]; tests=[]
for dp,dn,fs in os.walk(ROOT):
    dn[:]=[d for d in dn if d not in('.git','build','.gradle','node_modules','project-management')]
    for f in fs:
        if not f.endswith(('.kt','.java')): continue
        p=os.path.relpath(os.path.join(dp,f),ROOT).replace(os.sep,'/')
        txt=open(os.path.join(dp,f),encoding='utf-8',errors='replace').read()
        if '/src/test/' in p or '/src/androidTest/' in p:
            tests.append({'path':p,'kind':'androidTest' if 'androidTest' in p else 'unit','tests':len(re.findall(r'^\s*@Test\b',txt,re.M))})
        elif '/src/main/' in p:
            src.append({'path':p,'lines':txt.count('\n')+1})
src.sort(key=lambda x:x['path']); tests.sort(key=lambda x:x['path'])
w('code.json',{**meta,'files':src,'total_lines':sum(x['lines'] for x in src)})
w('tests-inventory.json',{**meta,'files':tests,'unit_tests':sum(t['tests'] for t in tests if t['kind']=='unit'),'android_tests':sum(t['tests'] for t in tests if t['kind']=='androidTest'),
  'note':'ספירת @Test בקוד המקור (לא תוצאות ריצה). תוצאות ריצה: tests.json + generated/github.json.'})
# probes: for every idea, does the code already contain the API names it relies on?
ideas=json.load(open(os.path.join(ROOT,'project-data','ideas.json'),encoding='utf-8'))
files=[(x['path'],open(os.path.join(ROOT,x['path']),encoding='utf-8',errors='replace').read()) for x in src]
manifest=[(p,open(os.path.join(ROOT,p),encoding='utf-8',errors='replace').read()) for p in ['Magen/app/src/main/AndroidManifest.xml','Keeper/src/main/AndroidManifest.xml'] if os.path.exists(os.path.join(ROOT,p))]
res={}
for a in ideas:
    hits=[]
    for pr in a.get('code_probes',[]):
        h=[p for p,t in files+manifest if pr in t]
        hits.append({'probe':pr,'found_in':h[:6]})
    if hits: res[a['id']]={'probes':hits,'any_found':any(h['found_in'] for h in hits)}
w('probes.json',{**meta,'note':'חיפוש טקסטואלי בקוד: מצביע על חפיפה אפשרית, אינו מוכיח התנהגות. מצא≠עובד.','ideas':res})
log=[]
for ln in sh('git','log','--date=short','--pretty=%h|%ad|%an|%s','-n','400').splitlines():
    h,d,a,s=ln.split('|',3); log.append({'hash':h,'date':d,'subject':s})
w('changelog.json',{**meta,'commits':log})
print('sync_code: files',len(src),'tests',sum(t['tests'] for t in tests),'commits',len(log))
