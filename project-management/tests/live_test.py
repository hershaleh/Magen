#!/usr/bin/env python3
"""End-to-end test of the LIVE editing UI in Chromium against the real Worker + built assets.
GitHub and Cloudflare Access are in-memory stand-ins (worker/test/live_server.mjs). This is NOT a test against real Cloudflare/GitHub."""
import json, subprocess, sys, time, os, pathlib, urllib.request
from playwright.sync_api import sync_playwright
ROOT = pathlib.Path(__file__).resolve().parent.parent
NODE = '/opt/node22/bin/node' if os.path.exists('/opt/node22/bin/node') else 'node'
PORT = 8791; BASE = f'http://127.0.0.1:{PORT}'
subprocess.run([sys.executable, str(ROOT / 'worker/build_assets.py')], check=True, stdout=subprocess.DEVNULL)
srv = subprocess.Popen([NODE, str(ROOT / 'worker/test/live_server.mjs'), str(PORT)], stdout=subprocess.PIPE, text=True)
assert srv.stdout.readline().strip() == 'READY'
ok = bad = 0
def check(name, cond, extra=''):
    global ok, bad
    if cond: ok += 1
    else: bad += 1; print('FAIL', name, extra)
def openp(pg, sel):
    pg.wait_for_selector(sel)
    if not pg.evaluate(f"document.querySelector('{sel}').open"): pg.click(sel + ' summary')
def wt(pg, bad=False):
    pg.wait_for_selector('.toast.bad' if bad else '.toast:not(.bad)'); txt = pg.inner_text('.toast')
    pg.evaluate("document.querySelectorAll('.toast').forEach(t=>t.remove())"); return txt
def repo(): return json.load(urllib.request.urlopen(BASE + '/__test/read'))
def col(name): return json.loads(repo()[f'project-data/{name}.json'])
def external(changes): urllib.request.urlopen(urllib.request.Request(BASE + '/__test/external', data=json.dumps(changes).encode(), method='POST'))
try:
    with sync_playwright() as pw:
        br = pw.chromium.launch(); ctx = br.new_context(locale='he-IL', accept_downloads=True)
        # 1. anonymous
        for p in ['/', '/app.js', '/api/data', '/api/session']:
            r = ctx.request.get(BASE + p); check('anon 401 ' + p, r.status == 401, r.status)
        check('anon no data leak', 'tasks' not in ctx.request.get(BASE + '/api/data').text())
        ctx.add_cookies([{'name': 'sim_access', 'value': '1', 'url': BASE}])
        pg = ctx.new_page(); errs = []; pg.on('pageerror', lambda e: errs.append(str(e)))
        pg.goto(BASE + '/#/plan'); pg.wait_for_selector('.card')
        check('live badge', 'מצב עריכה' in pg.inner_text('#stamp') and 'owner@example.com' in pg.inner_text('#stamp'))
        tasks = col('tasks'); t = next((x for x in tasks if x['status'] == 'todo'), None) or next(x for x in tasks if x['status'] not in ('done',))
        tid = t['id']; new = 'in_progress' if t['status'] != 'in_progress' else 'todo'
        panel = f'#edit-tasks-{tid}'
        openp(pg, panel); pg.select_option(f'{panel} select[aria-label="סטטוס"]', new)
        check('unsaved banner', pg.locator('#dirty').count() == 1)
        pg.click(f'{panel} button:has-text("שמירה")'); pg.click('dialog.dlg button:has-text("אישור")')
        wt(pg)
        check('saved to repo', next(x for x in col('tasks') if x['id'] == tid)['status'] == new)
        check('banner cleared', pg.locator('#dirty').count() == 0)
        pg.reload(); pg.wait_for_selector('.card')
        check('persists after reload', new in pg.inner_text(f'#task-{tid}') or pg.locator(f'.col:has(#task-{tid}) h4').inner_text().startswith({'in_progress': 'בעבודה', 'todo': 'לביצוע'}[new]))
        # activity + revert
        pg.goto(BASE + '/#/activity'); pg.wait_for_selector('table tr:nth-child(2)')
        check('activity row by user', 'המשתמש' in pg.inner_text('table tr:nth-child(2)') and tid in pg.inner_text('table tr:nth-child(2)'))
        pg.click('table tr:nth-child(2) button:has-text("שחזור")'); pg.click('dialog.dlg button:has-text("אישור")'); wt(pg)
        check('revert restored', next(x for x in col('tasks') if x['id'] == tid)['status'] == t['status'])
        with pg.expect_download() as dl: pg.click('button:has-text("ייצוא גיבוי")')
        check('export backup', 'project-data/tasks.json' in json.load(open(dl.value.path())).get('files', {}))
        # idea decision separate from advice
        pg.goto(BASE + '/#/research'); pg.wait_for_selector('.decbox')
        ideas0 = col('ideas'); first = pg.locator('.idea').first; iid = first.get_attribute('id').replace('idea-', '')
        advice0 = next(i for i in ideas0 if i['id'] == iid)['review']['advice']
        check('advice labelled as agent only', 'עמדת הסוכן בלבד' in first.inner_text())
        first.locator('.decbox button:has-text("אישור")').click(); pg.click('dialog.dlg button:has-text("אישור")'); wt(pg)
        a = next(i for i in col('ideas') if i['id'] == iid)
        check('idea approved & stamped', a['decision']['status'] == 'approved' and a['decision']['approved_by'] == 'owner@example.com' and a['review']['advice'] == advice0)
        pg.goto(BASE + '/#/activity'); pg.wait_for_selector('table tr:nth-child(2)')
        pg.click('table tr:nth-child(2) button:has-text("שחזור")'); pg.click('dialog.dlg button:has-text("אישור")'); wt(pg)
        check('idea back to pending', next(i for i in col('ideas') if i['id'] == iid)['decision']['status'] == 'pending')
        # note
        pg.goto(BASE + '/#/plan'); pg.wait_for_selector('.card'); openp(pg, panel)
        pg.fill(f'{panel} textarea[aria-label="הערה חדשה"]', 'הערת בדיקה'); pg.click(f'{panel} button:has-text("הוספת הערה")'); wt(pg)
        check('note saved', any(n['text'] == 'הערת בדיקה' and n['by'] == 'user' for n in next(x for x in col('tasks') if x['id'] == tid).get('notes', [])))
        # honesty: device_tested rejected server-side
        before = repo()['project-data/features.json']
        pg.goto(BASE + '/#/features/F-001'); pg.wait_for_selector('details.edit'); openp(pg, 'details.edit')
        pg.locator('details.edit input[value="device_tested"]').check(); pg.click('details.edit button:has-text("שמירה")'); pg.click('dialog.dlg button:has-text("אישור")')
        tx = wt(pg, True); check('device_tested rejected', 'נדחה' in tx and repo()['project-data/features.json'] == before)
        # create / delete / restore
        pg.goto(BASE + '/#/plan'); pg.wait_for_selector('.card'); pg.click('button:has-text("משימה חדשה")')
        pg.fill('dialog.dlg input', 'משימת בדיקה E2E'); pg.click('dialog.dlg button:has-text("יצירה")'); wt(pg)
        nt = next(x for x in col('tasks') if x['title'] == 'משימת בדיקה E2E'); check('task created', True)
        pg.wait_for_selector(f'#edit-tasks-{nt["id"]}'); openp(pg, f'#edit-tasks-{nt["id"]}'); pg.click(f'#edit-tasks-{nt["id"]} button:has-text("מחיקה")')
        check('delete asks confirmation', pg.locator('dialog.dlg').count() == 1 and any(x['id'] == nt['id'] for x in col('tasks')))
        pg.click('dialog.dlg button:has-text("אישור")'); wt(pg)
        check('task deleted', not any(x['id'] == nt['id'] for x in col('tasks')))
        pg.goto(BASE + '/#/activity'); pg.wait_for_selector('table tr:nth-child(2)'); pg.click('table tr:nth-child(2) button:has-text("שחזור")'); pg.click('dialog.dlg button:has-text("אישור")'); wt(pg)
        check('task restored', any(x['id'] == nt['id'] for x in col('tasks')))
        # conflict
        pg.goto(BASE + '/#/plan'); pg.wait_for_selector('.card'); openp(pg, panel)
        cur = next(x for x in col('tasks') if x['id'] == tid)['status']; mine = 'done' if cur != 'done' else 'todo'; theirs = 'blocked' if cur != 'blocked' else 'todo'
        pg.select_option(f'{panel} select[aria-label="סטטוס"]', mine)
        ts = col('tasks'); external({'project-data/tasks.json': json.dumps([{**x, 'status': theirs} if x['id'] == tid else x for x in ts], ensure_ascii=False, indent=2) + '\n'})
        pg.click(f'{panel} button:has-text("שמירה")'); pg.click('dialog.dlg button:has-text("אישור")'); pg.wait_for_selector('dialog.dlg h3:has-text("התנגשות")')
        check('conflict dialog, nothing overwritten', next(x for x in col('tasks') if x['id'] == tid)['status'] == theirs)
        pg.click('dialog.dlg button:has-text("טען מחדש")'); pg.wait_for_timeout(400)
        # mobile + secrets
        pg.set_viewport_size({'width': 375, 'height': 800})
        for r in ['plan', 'activity', 'research', 'decisions']:
            pg.goto(BASE + '/#/' + r); pg.wait_for_selector('main *'); pg.wait_for_timeout(200)
            check('no h-scroll mobile ' + r, pg.evaluate('document.documentElement.scrollWidth<=window.innerWidth'))
        for f in ['/app.js', '/edit.js', '/']: check('no token in ' + f, 'ghp_' not in ctx.request.get(BASE + f).text() and 'github_pat' not in ctx.request.get(BASE + f).text())
        check('no JS page errors', not errs, errs)
        br.close()
finally:
    srv.terminate()
print(f'live_test: {ok} passed, {bad} failed'); sys.exit(1 if bad else 0)
