#!/usr/bin/env python3
"""Reads Issues, PRs, branches, releases and CI runs from GitHub (READ-ONLY) into project-data/generated/github.json.
Auth (optional, never stored): env GITHUB_TOKEN, or `gh auth token` if gh exists. Public repo works without a token (rate-limited).
If GitHub is unreachable, the previous snapshot is kept untouched and its date is shown in the site (no silent fake data)."""
import json, os, subprocess, sys, urllib.request, datetime
ROOT=os.path.abspath(os.path.join(os.path.dirname(__file__),'..','..'))
OUT=os.path.join(ROOT,'project-data','generated','github.json')
REPO=os.environ.get('PM_REPO','hershaleh/Magen')
tok=os.environ.get('GITHUB_TOKEN')
if not tok:
    try: tok=subprocess.run(['gh','auth','token'],capture_output=True,text=True,timeout=10).stdout.strip() or None
    except Exception: tok=None
def get(path):
    if os.environ.get('PM_USE_GH','1')=='1':
        try:
            o=subprocess.run(['gh','api',('repos/%s/%s'%(REPO,path)).rstrip('/')],capture_output=True,text=True,timeout=60)
            if o.returncode==0: return json.loads(o.stdout)
        except Exception: pass
    r=urllib.request.Request(('https://api.github.com/repos/%s/%s'%(REPO,path)).rstrip('/'),headers={'Accept':'application/vnd.github+json','User-Agent':'magen-pm'})
    if tok: r.add_header('Authorization','Bearer '+tok)
    return json.load(urllib.request.urlopen(r,timeout=30))
try:
    issues=[i for i in get('issues?state=all&per_page=100') if 'pull_request' not in i]
    prs=get('pulls?state=all&per_page=100')
    runs=get('actions/runs?per_page=30')['workflow_runs']
    rel=get('releases?per_page=10'); br=get('branches?per_page=100'); repo=get('')
except Exception as e:
    print('sync_github: unreachable, keeping previous snapshot:',e); sys.exit(0)
# per-job breakdown for the latest completed app-CI runs, so 'failure' can be told apart: missing secrets vs. code failure
def jobs_of(run_id):
    out=[]
    for j in get('actions/runs/%s/jobs?per_page=30'%run_id)['jobs']:
        fs=[st['name'] for st in j.get('steps',[]) if st.get('conclusion')=='failure']
        out.append({'name':j['name'],'conclusion':j['conclusion'],'failed_steps':fs,
                    'cause':('secrets_missing' if fs and fs[0]=='Require the signing secrets' else 'code_or_other') if j['conclusion']=='failure' else None})
    return out
try:
    for r in [r for r in runs if r['name']=='Build APK' and r['status']=='completed'][:4]:
        r['_jobs']=jobs_of(r['id'])
except Exception as e: print('jobs unavailable:',e)
snap={'repo':REPO,'synced_at':datetime.datetime.now(datetime.timezone.utc).isoformat(timespec='seconds'),'visibility':'private' if repo.get('private') else 'public',
 'default_branch':repo.get('default_branch'),
 'issues':[{'number':i['number'],'title':i['title'],'state':i['state'],'url':i['html_url'],'labels':[l['name'] for l in i['labels']],'updated':i['updated_at'],'comments':i['comments']} for i in issues],
 'pulls':[{'number':p['number'],'title':p['title'],'state':p['state'],'merged':bool(p.get('merged_at')),'head':p['head']['ref'],'base':p['base']['ref'],'url':p['html_url'],'updated':p['updated_at']} for p in prs],
 'runs':[{'id':r['id'],'name':r['name'],'branch':r['head_branch'],'sha':r['head_sha'][:7],'status':r['status'],'conclusion':r['conclusion'],'url':r['html_url'],'created':r['created_at'],'jobs':r.get('_jobs')} for r in runs],
 'releases':[{'tag':r['tag_name'],'date':r['published_at'],'url':r['html_url']} for r in rel],
 'branches':[b['name'] for b in br]}
os.makedirs(os.path.dirname(OUT),exist_ok=True)
open(OUT,'w',encoding='utf-8').write(json.dumps(snap,ensure_ascii=False,indent=1)+'\n')
print('sync_github: %d issues, %d PRs, %d runs'%(len(snap['issues']),len(snap['pulls']),len(snap['runs'])))
