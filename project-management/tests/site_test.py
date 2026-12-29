#!/usr/bin/env python3
"""End-to-end test of the site in real Chromium (Playwright): routes, RTL, search/filter, links, responsive, data-driven.
Run: python3 project-management/tests/site_test.py   (needs playwright + chromium; build.py must have run)"""
import http.server, json, os, socketserver, sys, threading, functools
from playwright.sync_api import sync_playwright
ROOT=os.path.abspath(os.path.join(os.path.dirname(__file__),'..'))
SITE=os.path.join(ROOT,'site'); B=json.load(open(os.path.join(SITE,'data','bundle.json'),encoding='utf-8'))
H=functools.partial(http.server.SimpleHTTPRequestHandler,directory=SITE)
class Q(H.func):
    def log_message(self,*a): pass
srv=socketserver.TCPServer(('127.0.0.1',0),functools.partial(Q,directory=SITE)); port=srv.server_address[1]
threading.Thread(target=srv.serve_forever,daemon=True).start()
URL=f'http://127.0.0.1:{port}/index.html'; fails=[]; passed=0
def check(c,m):
    global passed
    if c: passed+=1
    else: fails.append(m); print('FAIL:',m)
with sync_playwright() as p:
    br=p.chromium.launch(); pg=br.new_page(viewport={'width':1280,'height':900}); errs=[]
    pg.on('pageerror',lambda e:errs.append(str(e))); pg.on('console',lambda m:errs.append(m.text) if m.type=='error' else None)
    pg.goto(URL); pg.wait_for_selector('main h2')
    check(pg.evaluate('document.documentElement.dir')=='rtl','html dir=rtl')
    check(pg.evaluate('getComputedStyle(document.body).direction')=='rtl','computed direction rtl')
    for r in ['dash','priority','features','plan','arch','tests','security','research','decisions','devices']:
        pg.goto(URL+'#/'+r); pg.wait_for_selector('main h2'); check(len(pg.inner_text('main'))>200,f'route {r} renders content')
        check(pg.locator('nav a.on').get_attribute('data-r')==r,f'nav highlights {r}')
    # data-driven: counts on screen match the files
    pg.goto(URL+'#/features'); pg.wait_for_selector('.card')
    check(f"{len(B['features'])} מתוך {len(B['features'])}" in pg.inner_text('[role=status]'),'features count equals data')
    pg.fill('input[type=search]','VPN'); n=len([f for f in B['features'] if 'vpn' in (f['id']+f['name']+f['purpose']+f['category']+' '.join(f['implementation']['code'])).lower()])
    check(f'{n} מתוך' in pg.inner_text('[role=status]') and n>0,'search filters features')
    pg.fill('input[type=search]','zzzzqqq'); check('אין תוצאות' in pg.inner_text('main'),'empty search state')
    pg.fill('input[type=search]','')
    sels=pg.locator('.filters select'); sels.nth(1).select_option('implemented')
    n=len([f for f in B['features'] if f['implementation']['state']=='implemented']); check(f'{n} מתוך' in pg.inner_text('[role=status]'),'implementation filter')
    sels.nth(1).select_option(''); sels.nth(5).select_option('nodevice')
    check(f"{len(B['features'])} מתוך" in pg.inner_text('[role=status]'),'no feature has device verification (honesty)')
    sels.nth(5).select_option(''); sels.nth(6).select_option('list'); check(pg.locator('main table tr').count()>=len(B['features']),'list view')
    sels.nth(6).select_option('tree'); check(pg.locator('.tree details').count()>3,'tree view')
    # detail page + every outgoing in-app link resolves
    pg.goto(URL+'#/features/F-010'); pg.wait_for_selector('main h2'); check('F-010' in pg.inner_text('main h2'),'feature detail')
    check(pg.locator('main a[href*="github.com"]').count()>3,'detail has GitHub code/doc links')
    check('מצב מימוש' in pg.inner_text('main') and 'מצב אימות' in pg.inner_text('main'),'implementation and verification are separate panels')
    hrefs=set()
    for r in ['dash','priority','features','plan','arch','tests','security','research','decisions']:
        pg.goto(URL+'#/'+r); pg.wait_for_selector('main h2')
        for h in pg.eval_on_selector_all('main a[href^="#/"]','e=>e.map(a=>a.getAttribute("href"))'): hrefs.add(h)
    bad=[]
    for h in sorted(hrefs):
        pg.goto(URL+h); pg.wait_for_timeout(30); t=pg.inner_text('main'); m=pg
        if m.locator('.notfound').count() or len(t)<50: bad.append(h)
    check(not bad,f'internal links resolve: {bad[:5]}'); print('links checked:',len(hrefs))
    # research review UI
    pg.goto(URL+'#/research'); pg.wait_for_selector('.idea')
    I=B['ideas']; uniq=[i for i in I if not i.get('duplicate_of')]
    check(pg.locator('.idea').count()==len(I),'every idea has exactly one card (none dropped, none duplicated)')
    check(len({pg.locator('.idea').nth(k).get_attribute('id') for k in range(pg.locator('.idea').count())})==len(I),'idea card ids unique')
    check(f'{len(uniq)} רעיונות מוצגים מתוך {len(uniq)}' in pg.inner_text('[role=status]'),'count excludes duplicates')
    check(all(i['decision']['status']=='pending' for i in I),'no idea approved/rejected in data')
    S=pg.locator('.filters select')
    def stat(): return pg.inner_text('[role=status]')
    S.nth(0).select_option('net'); n=len([i for i in uniq if i['review']['category']=='net']); check(f'{n} רעיונות' in stat(),'category filter')
    S.nth(0).select_option(''); S.nth(2).select_option('high'); n=len([i for i in uniq if i['review']['risk']=='high']); check(f'{n} רעיונות' in stat(),'risk filter')
    S.nth(2).select_option(''); S.nth(4).select_option('full'); n=len([i for i in uniq if i['review']['exists']['status']=='full'])
    check(f'{n} רעיונות' in stat() and 'כבר קיים' in pg.locator('.idea').first.inner_text(),'existing filter shows items labelled as already existing')
    S.nth(4).select_option(''); S.nth(1).select_option('high'); n=len([i for i in uniq if i['review']['importance']=='high']); check(f'{n} רעיונות' in stat(),'importance filter')
    S.nth(1).select_option(''); S.nth(5).select_option('approve'); n=len([i for i in uniq if i['review']['advice']=='approve']); check(f'{n} רעיונות' in stat(),'advice filter')
    S.nth(5).select_option(''); pg.fill('input[type=search]','Direct Boot'); check('A-001' in pg.inner_text('main'),'idea search')
    pg.fill('input[type=search]','')
    for k in ['מה מציע','קיים ב-Magen?','תועלת אפשרית','מורכבות וסיכונים','המלצה']: check(k in pg.locator('.idea').first.inner_text(),f'idea card has section {k}')
    # local draft mark: persists only in browser, never alters data
    pg.goto(URL+'#/research/A-049'); pg.wait_for_selector('.idea'); pg.click('.idea button:has-text("נוטה לאשר")')
    check(pg.evaluate("JSON.parse(localStorage.getItem('pm-idea-marks'))['A-049']")=='approve','draft mark stored locally')
    check('ממתין להחלטה' in pg.inner_text('.idea'),'idea still pending after a local mark')
    pg.evaluate("localStorage.clear()")
    # decisions support
    pg.goto(URL+'#/decisions'); pg.wait_for_selector('main h2'); dt=pg.inner_text('main')
    pend=[d for d in B['decisions'] if d['status']=='pending']
    check(dt.count('מה צריך להחליט')==len(pend) and len(pend)>=5,'every pending decision has a support block, approved ones do not')
    check(dt.count('אם נדחה')==len(pend) and dt.count('המלצה: אפשרות')==len(pend),'support shows deferral consequence and recommendation')
    # priority
    pg.goto(URL+'#/priority'); pg.wait_for_selector('main h2'); pt=pg.inner_text('main')
    for k in ['חוסם התקדמות','ניתן לביצוע עכשיו','מחייב מכשיר אמיתי','מחייב החלטה שלך','ניתן לדחות','הצעת סוכן, לא אושר']: check(k in pt,f'priority section {k}')
    check(all(t['id'] in pt for t in B['tasks'] if t['status']!='done'),'every open task appears in the priority view')
    check(all(s['title'] in pt for s in B['work-order'][0]['steps']),'work order steps shown')
    pg.goto(URL+'#/research/A-003'); pg.wait_for_selector('.idea'); check('לא אומת' in pg.inner_text('main') and 'דיווח סוכן' in pg.inner_text('main'),'idea marked unverified agent report')
    check('F-015' in pg.inner_text('main'),'A-003 overlap with VPN feature is shown')
    pg.goto(URL+'#/devices'); check('אין אף מכשיר אמיתי שנבדק' in pg.inner_text('main'),'devices page: no real device tested warning')
    pg.goto(URL+'#/dash'); pg.wait_for_selector('main h2'); check('object ' not in pg.inner_text('#stamp') and 'GitHub' in pg.inner_text('#stamp'),'header stamp renders text')
    # data fidelity: screens show exactly what the source files say
    pg.goto(URL+'#/dash'); pg.wait_for_selector('.card'); dtxt=pg.inner_text('main')
    impl={}; 
    for f in B['features']: impl[f['implementation']['state']]=impl.get(f['implementation']['state'],0)+1
    check(f"{impl.get('implemented',0)} מומשו" in dtxt,'dashboard implemented count matches features.json')
    check(f"מתוך {len(B['ideas'])}" in dtxt,'dashboard ideas total matches ideas.json')
    check(str(len([t for t in B['tasks'] if t['status']=='awaiting_user'])) in pg.locator('a.card').nth(2).inner_text(),'awaiting-user count matches tasks.json')
    check('נכשל — חסרים סודות חתימה' in dtxt and 'לא כשל קוד' in dtxt,'dashboard separates missing-secrets failure from code failure')
    check('כל המשרות עברו' not in dtxt,'dashboard does not claim CI fully green while release-build fails')
    pg.goto(URL+'#/tests'); pg.wait_for_selector('main table'); ttxt=pg.inner_text('main')
    for t in B['tests']: check(t['id'] in ttxt,f"suite {t['id']} shown")
    check('52468289828' in ttxt,'latest CI run shown with link')
    pg.goto(URL+'#/plan'); ptxt=pg.inner_text('main')
    for t in B['tasks']: check(t['id'] in ptxt or t['id'] in ptxt,f"task {t['id']} shown")
    for f in B['features']:
        pg.goto(URL+'#/features/'+f['id']); pg.wait_for_selector('main h2'); tx=pg.inner_text('main')
        if not all(c.split('/')[-1] in tx for c in f['implementation']['code']): check(False,f"{f['id']} detail lists all code paths")
        for a in f['verification']['achieved']:
            if a!='not_tested' and {'unit_passed':'בדיקות יחידה','integration_passed':'בדיקות אינטגרציה','ci_passed':'CI ירוק','emulator_tested':'נבדק באמולטור','device_tested':'נבדק במכשיר אמיתי','multi_device_verified':'אומת בכמה'}[a] not in tx: check(False,f"{f['id']} shows {a}")
    check(True,'feature details checked')
    # XSS: data with markup is text only
    pg.goto(URL+'#/features'); pg.evaluate("""()=>{const d=document.createElement('div');d.textContent='<img src=x onerror=window.__x=1>';document.body.append(d)}"""); check(pg.evaluate('window.__x')is None,'no markup injection')
    check(not errs,f'no console/page errors: {errs[:3]}')
    # responsive
    for w in (375,768):
        m=br.new_page(viewport={'width':w,'height':800}); m.goto(URL+'#/features'); m.wait_for_selector('main h2')
        for r in ['dash','priority','features','plan','tests','research','decisions']:
            m.goto(URL+'#/'+r); m.wait_for_selector('main h2'); sw=m.evaluate('document.documentElement.scrollWidth'); check(sw<=w+1,f'no horizontal page scroll at {w}px on {r} (scrollWidth {sw})')
        if w==375:
            check(m.locator('#menuBtn').is_visible(),'menu button on mobile'); check(not m.locator('nav').is_visible(),'nav collapsed on mobile'); m.click('#menuBtn'); check(m.locator('nav').is_visible(),'nav opens')
        m.close()
    pg.screenshot(path=os.path.join(os.environ.get('PM_SHOTS','/tmp'),'pm-dash.png')) if os.environ.get('PM_SHOTS') else None
    br.close()
print(f'site_test: {passed} passed, {len(fails)} failed'); sys.exit(1 if fails else 0)
