#!/usr/bin/env python3
"""Validates, then bundles project-data/** into project-management/site/data/bundle.json (the site reads only this file).
Usage: python3 project-management/scripts/build.py [--sync]   (--sync refreshes generated/ first)"""
import json, os, subprocess, sys, datetime
ROOT=os.path.abspath(os.path.join(os.path.dirname(__file__),'..','..'))
S=os.path.join(ROOT,'project-management','scripts'); D=os.path.join(ROOT,'project-data')
if '--sync' in sys.argv:
    for s in ('sync_code.py','sync_github.py'): subprocess.run([sys.executable,os.path.join(S,s)],check=False)
if subprocess.run([sys.executable,os.path.join(S,'validate.py')]).returncode: sys.exit('build refused: validation failed')
L=lambda p: json.load(open(os.path.join(D,p),encoding='utf-8'))
b={k:L(k+'.json') for k in ['enums','sources','features','tests','devices','risks','decisions','ideas','tasks','roadmap','components','work-order']}
b['generated']={}
for n in ['github','code','tests-inventory','probes','changelog']:
    p=os.path.join(D,'generated',n+'.json')
    b['generated'][n]=json.load(open(p,encoding='utf-8')) if os.path.exists(p) else None
b['meta']={'built_at':datetime.datetime.now(datetime.timezone.utc).isoformat(timespec='seconds'),
  'repo':'hershaleh/Magen','repo_head':subprocess.run(['git','rev-parse','HEAD'],cwd=ROOT,capture_output=True,text=True).stdout.strip()}
o=os.path.join(ROOT,'project-management','site','data'); os.makedirs(o,exist_ok=True)
json.dump(b,open(os.path.join(o,'bundle.json'),'w',encoding='utf-8'),ensure_ascii=False)
print('build: bundle.json',os.path.getsize(os.path.join(o,'bundle.json')),'bytes')
