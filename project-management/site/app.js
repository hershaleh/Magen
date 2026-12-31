'use strict';
/* מגן · ניהול פרויקט — קורא רק את data/bundle.json (נוצר מ-project-data/ בעזרת build.py). אין כתיבה, אין טוקנים. */
const HE={
 impl:{idea:'רעיון',research:'במחקר',designing:'בתכנון',ready:'מוכן למימוש',in_progress:'בפיתוח',implemented:'מומש',deprecated:'הוצא משימוש'},
 ver:{not_tested:'לא נבדק',unit_passed:'בדיקות יחידה',integration_passed:'בדיקות אינטגרציה',ci_passed:'CI ירוק',emulator_tested:'נבדק באמולטור',device_tested:'נבדק במכשיר אמיתי',multi_device_verified:'אומת בכמה מכשירים'},
 flag:{partial:'חלקי',failed:'נכשל'},
 cls:{essential:'חיוני',important:'חשוב',advanced:'מתקדם',experimental:'ניסיוני',high_risk:'סיכון גבוה',unsupported:'לא נתמך',deferred:'נדחה',out_of_scope:'מחוץ להיקף'},
 dec:{agent_proposal:'הצעת סוכן',recommendation:'המלצה',pending:'ממתין להחלטה',approved:'אושר ע"י המשתמש',rejected:'נדחה',superseded:'הוחלף'},
 task:{todo:'לביצוע',in_progress:'בעבודה',blocked:'חסום',awaiting_user:'ממתין לי (למשתמש)',done:'בוצע',cancelled:'בוטל'},
 sev:{critical:'קריטי',high:'גבוה',medium:'בינוני',low:'נמוך'},
 lik:{high:'גבוהה',medium:'בינונית',low:'נמוכה',unknown:'לא ידועה'},
 rstat:{open:'פתוח',mitigated:'מופחת',closed:'סגור',accepted:'מקובל',monitoring:'במעקב'},
 market:{exists:'קיים בשוק',partial:'קיים חלקית',original:'מקורי',unknown:'לא ידוע'},
 feas:{proven_in_code:'הוכח בקוד של אחרים',documented_api:'API מתועד',none:'לא הוכחה היתכנות',verified_here:'אומת אצלנו'},
 adv:{approve:'כדאי לאשר',hold:'להשאיר לבדיקה',reject:'כדאי לדחות',already_exists:'כבר קיים',duplicate:'כפילות'},
 rel:{verified_repo:'מאומת מהמאגר',first_party_doc:'מסמך פנימי',agent_report:'דיווח סוכן',external_claim:'טענה חיצונית'}
};
const T=(m,k)=>(HE[m]&&HE[m][k])||k;
const COLOR={impl:{implemented:'ok',in_progress:'info',ready:'info',designing:'warn',research:'warn',idea:'grey',deprecated:'grey'},
 cls:{essential:'ok',important:'info',advanced:'grey',experimental:'warn',high_risk:'bad',unsupported:'bad',deferred:'grey',out_of_scope:'grey'},
 sev:{critical:'bad',high:'bad',medium:'warn',low:'grey'},dec:{approved:'ok',pending:'warn',agent_proposal:'info',recommendation:'info',rejected:'bad',superseded:'grey'}};
let B=null,LIVE=false; const q=s=>document.querySelector(s);
const EP=(c,i)=>window.PMEdit&&window.PMEdit.live?window.PMEdit.panel(c,i):null;const EI=a=>window.PMEdit&&window.PMEdit.live?window.PMEdit.ideaDecision(a):null;const EC=c=>window.PMEdit&&window.PMEdit.live?window.PMEdit.createBtn(c):null;
function h(tag,attrs,...kids){const e=document.createElement(tag);
 for(const[k,v]of Object.entries(attrs||{})){if(v==null||v===false)continue;if(k==='class')e.className=v;else if(k.startsWith('on'))e.addEventListener(k.slice(2),v);else if(k==='html')throw new Error('no html');else e.setAttribute(k,v===true?'':v);}
 for(const c of kids.flat(9)){if(c==null||c===false)continue;e.append(c.nodeType?c:document.createTextNode(String(c)));}return e;}
const badge=(t,c)=>h('span',{class:'badge b-'+(c||'grey')},t);
const idx=(arr)=>Object.fromEntries(arr.map(x=>[x.id,x]));
const FILE_URL=p=>`https://github.com/${B.meta.repo}/blob/${B.meta.repo_head}/${p}`;
const link=(href,t,ext)=>h('a',{href,...(ext?{target:'_blank',rel:'noopener'}:{})},t);
const pathLink=p=>h('a',{href:FILE_URL(p),target:'_blank',rel:'noopener',class:'ltr'},p);
const R=Object.fromEntries;
function verRank(f){const o=B.enums.verification;return Math.max(0,...f.verification.achieved.map(v=>o.indexOf(v)));}
function verBadges(f){const a=f.verification.achieved.filter(v=>v!=='not_tested');
 const out=a.length?a.map(v=>badge(T('ver',v),v==='emulator_tested'||v==='ci_passed'?'info':v.startsWith('device')||v.startsWith('multi')?'ok':'grey')):[badge(T('ver','not_tested'),'bad')];
 f.verification.flags.forEach(x=>out.push(badge(T('flag',x),'warn')));return out;}
function evid(e){if(typeof e==='string')return e;const t={ci:'ריצת CI',doc:'מסמך',test:'בדיקה',manual:'בדיקה ידנית'}[e.type]||e.type;
 const l=e.type==='ci'?link(`https://github.com/${B.meta.repo}/actions/runs/${e.ref}`,'#'+e.ref,1):e.type==='doc'?pathLink(e.ref):h('span',{class:'ltr'},e.ref||'');
 return [t+': ',l,e.note?' — '+e.note:''];}
function jobBadges(jobs){if(!jobs||!jobs.length)return h('span',{class:'mute'},'אין פירוט משרות');
 return jobs.map(j=>{const c=j.conclusion;let t=j.name+': ',cl;if(c==='success'){t+='עבר';cl='ok'}else if(c==='skipped'){t+='דולג';cl='grey'}else if(c==='failure'){t+=j.cause==='secrets_missing'?'נכשל — חסרים סודות חתימה (לא כשל קוד)':'נכשל — כשל בקוד/בבדיקה';cl=j.cause==='secrets_missing'?'warn':'bad'}else{t+=c||'?';cl='grey'}return badge(t,cl);});}
const implBadge=f=>badge(T('impl',f.implementation.state),COLOR.impl[f.implementation.state]);
function chips(ids,route,map,label){return ids.length?h('span',{},ids.map(i=>h('a',{class:'badge b-info',href:`#/${route}/${i}`,title:map&&map[i]?label(map[i]):i},i))):h('span',{class:'mute'},'—');}
function sel(opts,onchange,ph){const s=h('select',{onchange});s.append(h('option',{value:''},ph));for(const[v,t]of opts)s.append(h('option',{value:v},t));return s;}
function bar(parts){const tot=parts.reduce((a,p)=>a+p.n,0)||1;return h('div',{class:'bar',role:'img','aria-label':parts.map(p=>p.t+' '+p.n).join(', ')},parts.map(p=>h('i',{style:`width:${p.n/tot*100}%;background:var(--${p.c})`,title:p.t+': '+p.n})));}
const count=(a,fn)=>{const m={};a.forEach(x=>{const k=fn(x);m[k]=(m[k]||0)+1});return m;};
function note(kind,txt){return h('div',{class:kind==='bad'?'badbox':'warnbox',role:'note'},txt);}
function proposeUrl(kind,id,title){const t=encodeURIComponent(`[הצעת שינוי] ${kind} ${id}: ${title}`);const b=encodeURIComponent(`**פריט:** ${id}\n**מה לשנות ולמה:**\n\n**ראיה/מקור:**\n\n_הצעה בלבד — לא משנה את הנתונים עד שסוכן/מנהל מחייב אותה ב-commit (ראו project-management/README.md)._`);return `https://github.com/${B.meta.repo}/issues/new?title=${t}&body=${b}`;}
function proposeBox(kind,id,title){const txt=`הצעת שינוי ל-${id} (${title})\nמה לשנות: \nמקור/ראיה: `;
 return h('div',{class:'card'},h('h4',{},'הצעת שינוי'),h('p',{class:'mute'},'האתר קורא בלבד. שינוי נכנס רק דרך commit למאגר (ראו README). אפשר לפתוח Issue מוכן מראש — הוא הצעה, לא החלטה.'),
 h('a',{class:'btn',href:proposeUrl(kind,id,title),target:'_blank',rel:'noopener'},'פתיחת Issue עם הצעה ↗'),' ',
 h('button',{class:'btn',onclick:async e=>{try{await navigator.clipboard.writeText(txt);e.target.textContent='הועתק ✓'}catch{e.target.textContent='העתקה נכשלה'}}},'העתקת נוסח'));}

/* ---------- screens ---------- */
const SCREENS=[['dash','לוח בקרה'],['priority','תעדוף והחלטות'],['features','מפת יכולות'],['plan','תכנית עבודה'],['arch','ארכיטקטורה'],['tests','בדיקות ואיכות'],['security','אבטחה ועמידות לעקיפה'],['research','מחקר ורעיונות'],['decisions','החלטות ומסמכים'],['devices','מכשירים וסביבות'],['activity','יומן פעילות']];

function dash(){const F=B.features,I=B.ideas,K=B.tasks;const g=B.generated.github;
 const impl=count(F,f=>f.implementation.state),maxv=count(F,f=>B.enums.verification[verRank(f)]);
 const dev=F.filter(f=>f.verification.achieved.some(v=>v==='device_tested'||v==='multi_device_verified')).length;
 const wait=K.filter(t=>t.status==='awaiting_user'),open=B.risks.filter(r=>['open','monitoring'].includes(r.status)||r.severity==='critical');
 const ideasPending=I.filter(i=>i.decision.status==='pending').length;
 const card=(t,n,sub,href)=>h('a',{class:'card',href,style:'text-decoration:none;color:inherit'},h('h4',{},t),h('div',{class:'big'},n),h('div',{class:'mute'},sub));
  return h('div',{},h('h2',{},'לוח בקרה'),
  note('warn','CI ירוק אינו אימות במכשיר אמיתי; בדיקת יחידה אינה בדיקת אינטגרציה; דיווח סוכן אינו ראיה. שני הצירים — מצב מימוש ומצב אימות — מוצגים בנפרד בכל מקום.'),
  h('div',{class:'grid'},
   card('יכולות במפה',F.length,`${impl.implemented||0} מומשו · ${impl.in_progress||0} בפיתוח · ${(impl.idea||0)+(impl.research||0)+(impl.designing||0)+(impl.ready||0)} מתוכננות/רעיון`,'#/features'),
   card('נבדקו במכשיר אמיתי',dev,'מתוך '+F.length+' יכולות. עד כה לא בוצעה בדיקה במכשיר אמיתי.','#/devices'),
   card('ממתין לך',wait.length,'משימות שרק אתה יכול לבצע/להכריע','#/plan'),
   card('רעיוני מחקר ללא החלטה',ideasPending,`מתוך ${I.length} · אין הוספה אוטומטית לתכנית`,'#/research'),
   card('סיכונים קריטיים/פתוחים',open.length,B.risks.filter(r=>r.severity==='critical').length+' קריטיים','#/security')),
  h('h3',{},'מצב מימוש'),bar(Object.keys(HE.impl).filter(k=>impl[k]).map(k=>({t:T('impl',k),n:impl[k],c:({implemented:'ok',in_progress:'info'}[k]||'warn')}))),
  h('div',{class:'mute'},Object.keys(HE.impl).filter(k=>impl[k]).map(k=>`${T('impl',k)}: ${impl[k]}`).join(' · ')),
  h('h3',{},'מצב אימות (הרמה הגבוהה ביותר שהושגה)'),bar(B.enums.verification.filter(k=>maxv[k]).map(k=>({t:T('ver',k),n:maxv[k],c:({not_tested:'bad',unit_passed:'grey',integration_passed:'warn',ci_passed:'acc',emulator_tested:'info',device_tested:'ok',multi_device_verified:'ok'})[k]}))),
  h('div',{class:'mute'},B.enums.verification.filter(k=>maxv[k]).map(k=>`${T('ver',k)}: ${maxv[k]}`).join(' · ')),
  h('h3',{},'GitHub ו-CI'),g?h('div',{class:'card'},
    (()=>{const app=g.runs.filter(r=>r.name==='Build APK'&&r.status==='completed'&&r.jobs);const r0=app[0];if(!r0)return h('p',{},'אין ריצה עם פירוט משרות.');
     const allok=r0.jobs.every(j=>j.conclusion==='success'||j.conclusion==='skipped');
     return h('div',{},h('p',{},'ריצת Build APK אחרונה: ',link(r0.url,'#'+r0.id,1),' · ענף ',h('span',{class:'ltr'},r0.branch),' · commit ',h('span',{class:'ltr'},r0.sha),' '),
      h('p',{},badge(allok?'כל המשרות עברו':'CI אינו ירוק במלואו',allok?'ok':'warn')),h('div',{},jobBadges(r0.jobs)),
      r0.jobs.some(j=>j.cause==='secrets_missing')?h('p',{class:'mute'},'release-build נכשל בצעד "Require the signing secrets" כי חסרים 4 סודות חתימה (K-001, פעולה שלך). אין כשל בקוד; לא נבנה APK שחרור חתום.'):null);})(),
    h('p',{},`Issues פתוחים: ${g.issues.filter(i=>i.state==='open').map(i=>'#'+i.number).join(', ')||'אין'} (נשארים פתוחים עד אימות במכשיר אמיתי) · PRs פתוחים: ${g.pulls.filter(p=>p.state==='open').map(p=>'#'+p.number).join(', ')||'אין'}`),
    h('p',{class:'mute'},'סונכרן: '+g.synced_at.slice(0,16).replace('T',' ')+' UTC · מאגר '+(g.visibility==='public'?'ציבורי':'פרטי'))):h('p',{},'אין תמונת מצב של GitHub (הריצו sync_github.py).'),
  g&&g.visibility==='public'?note('bad','המאגר ציבורי: כל מה שמוצג כאן (כולל מודל איומים ומחקר עקיפות) גלוי לכולם אם האתר או הנתונים מתפרסמים. ראו משימה K-012.'):null,
  h('h3',{},'ממתין להחלטה/פעולה שלך'),h('ul',{class:'clean'},wait.map(t=>h('li',{},badge(t.priority,t.priority==='P0'?'bad':'grey'),' ',t.title,' — ',h('span',{class:'mute'},t.awaiting)))));}

function features(arg){
 if(arg)return featureDetail(arg);
 const F=B.features,st={q:'',cat:'',impl:'',ver:'',cls:'',pri:'',view:'cards',gap:''};const box=h('div');
 const cats=[...new Set(F.map(f=>f.category))];
 const ctl=h('div',{class:'filters'},h('input',{type:'search','aria-label':'חיפוש',placeholder:'חיפוש (שם, מטרה, קובץ, מזהה)…',oninput:e=>{st.q=e.target.value;draw()}}),
  sel(cats.map(c=>[c,c]),e=>{st.cat=e.target.value;draw()},'כל הקטגוריות'),
  sel(Object.entries(HE.impl),e=>{st.impl=e.target.value;draw()},'כל מצבי המימוש'),
  sel(B.enums.verification.map(v=>[v,T('ver',v)]),e=>{st.ver=e.target.value;draw()},'כל רמות האימות (הגבוהה)'),
  sel(Object.entries(HE.cls),e=>{st.cls=e.target.value;draw()},'כל הסיווגים'),
  sel(['P0','P1','P2','P3'].map(p=>[p,p]),e=>{st.pri=e.target.value;draw()},'כל העדיפויות'),
  sel([['nodevice','ללא בדיקת מכשיר אמיתי'],['partial','מסומן חלקי/כושל']],e=>{st.gap=e.target.value;draw()},'פערים'),
  sel([['cards','כרטיסים'],['list','רשימה'],['tree','עץ']],e=>{st.view=e.target.value;draw()},'תצוגה'));
 ctl.lastChild.firstChild.remove();
 const out=h('div');
 function ok(f){const s=(f.id+f.name+f.purpose+f.category+f.implementation.code.join(' ')).toLowerCase();
  if(st.q&&!s.includes(st.q.toLowerCase()))return 0;if(st.cat&&f.category!==st.cat)return 0;if(st.impl&&f.implementation.state!==st.impl)return 0;
  if(st.ver&&B.enums.verification[verRank(f)]!==st.ver)return 0;if(st.cls&&f.class!==st.cls)return 0;if(st.pri&&f.priority!==st.pri)return 0;
  if(st.gap==='nodevice'&&f.verification.achieved.some(v=>v.startsWith('device')||v.startsWith('multi')))return 0;
  if(st.gap==='partial'&&!f.verification.flags.length)return 0;return 1;}
 const card=f=>h('div',{class:'card'},h('h4',{},h('a',{href:'#/features/'+f.id},f.id+' · '+f.name)),h('div',{class:'mute'},f.category+' / '+f.subcategory),
   h('div',{},implBadge(f),badge(T('cls',f.class),COLOR.cls[f.class]),badge(f.priority,'grey')),h('div',{},verBadges(f)));
 function draw(){const L=F.filter(ok);out.replaceChildren(h('p',{class:'mute',role:'status'},`${L.length} מתוך ${F.length}`));
  if(!L.length){out.append(h('p',{},'אין תוצאות.'));return;}
  if(st.view==='cards')out.append(h('div',{class:'grid'},L.map(card)));
  else if(st.view==='list')out.append(h('div',{class:'tw'},h('table',{},h('tr',{},['מזהה','יכולת','קטגוריה','מימוש','אימות','סיווג','עד'].map(x=>h('th',{},x))),
    L.map(f=>h('tr',{},h('td',{},h('a',{href:'#/features/'+f.id},f.id)),h('td',{},f.name),h('td',{},f.category),h('td',{},implBadge(f)),h('td',{},verBadges(f)),h('td',{},badge(T('cls',f.class),COLOR.cls[f.class])),h('td',{},f.priority))))));
  else{const t=h('div',{class:'tree'});for(const c of [...new Set(L.map(f=>f.category))]){const sub=[...new Set(L.filter(f=>f.category===c).map(f=>f.subcategory))];
   t.append(h('details',{open:true},h('summary',{},c+' ('+L.filter(f=>f.category===c).length+')'),h('ul',{},sub.map(s=>h('li',{},h('details',{open:true},h('summary',{},s),h('ul',{},L.filter(f=>f.category===c&&f.subcategory===s).map(f=>h('li',{},h('a',{href:'#/features/'+f.id},f.id+' '+f.name),' ',implBadge(f),verBadges(f)))))))))); }
   out.append(t);}}
 box.append(h('h2',{},'מפת יכולות'),ctl,out);draw();return box;}

function featureDetail(id){const f=B.features.find(x=>x.id===id);if(!f)return h('p',{class:'notfound'},'יכולת לא נמצאה: '+id);
 const S=idx(B.sources),Tt=idx(B.tests),Rr=idx(B.risks),Dd=idx(B.decisions),Kk=idx(B.tasks),Ii=idx(B.ideas);
 const gh=B.generated.github;const issues=f.issues.map(n=>gh&&gh.issues.find(i=>i.number===n)||{number:n,title:'(לא בתמונת המצב)',url:`https://github.com/${B.meta.repo}/issues/${n}`,state:'?'});
 const ideas=B.ideas.filter(a=>a.magen_overlap.includes(f.id));
 return h('div',{},h('p',{},h('a',{href:'#/features'},'← מפת יכולות')),h('h2',{},f.id+' · '+f.name),EP('features',f),
  h('div',{},badge(f.category+' / '+f.subcategory,'grey'),badge(T('cls',f.class),COLOR.cls[f.class]),badge(f.priority,'grey')),h('p',{},f.purpose),
  h('div',{class:'split'},
   h('div',{class:'card'},h('h4',{},'מצב מימוש'),h('div',{},implBadge(f)),h('p',{class:'mute'},'מאז: '+(f.implementation.since||'—')),
     h('h4',{},'קוד'),h('ul',{class:'clean'},f.implementation.code.map(p=>h('li',{},pathLink(p))))),
   h('div',{class:'card'},h('h4',{},'מצב אימות'),h('div',{},verBadges(f)),
     f.verification.evidence.length?h('ul',{class:'clean'},f.verification.evidence.map(e=>h('li',{},evid(e)))):h('p',{class:'mute'},'אין ראיות מצורפות מעבר לתוצאות הסוויטות המקושרות.'),
     h('h4',{},'עדיין לא אומת'),h('ul',{class:'clean'},f.verification.not_verified.map(x=>h('li',{},x))))),
  h('div',{class:'split'},
   h('div',{class:'card'},h('h4',{},'דרישות Android'),h('p',{},'API מינימלי: '+(f.android.min_api??'—')),h('p',{},'הרשאות: '+(f.permissions.join(', ')||'—'))),
   h('div',{class:'card'},h('h4',{},'קריטריוני קבלה'),h('ul',{class:'clean'},f.acceptance.map(x=>h('li',{},x))))),
  h('h3',{},'קישורים'),
  h('div',{class:'card'},
   h('p',{},'בדיקות: ',chips(f.tests,'tests',Tt,x=>x.name)),
   h('p',{},'מסמכים: ',f.docs.length?f.docs.map(d=>[pathLink(d),' ']):'—'),
   h('p',{},'Issues: ',issues.length?issues.map(i=>[link(i.url,'#'+i.number+' '+i.title+' ('+i.state+')',1),' ']):'—'),
   h('p',{},'סיכונים: ',chips(f.risks,'risk',Rr,x=>x.title)),
   h('p',{},'החלטות: ',chips(f.decisions,'dec',Dd,x=>x.question)),
   h('p',{},'משימות: ',chips(f.tasks,'task',Kk,x=>x.title)),
   h('p',{},'תלוי ב: ',f.depends_on.length?f.depends_on.map(d=>[h('a',{href:'#/features/'+d},d),' ']):'—'),
   h('p',{},'מקורות רעיון: ',f.origin.map(o=>[h('span',{class:'badge b-grey',title:S[o]?.title},o+' '+(S[o]?T('rel',S[o].reliability):'')),' '])),
   h('p',{},'רעיונות מחקר חופפים: ',ideas.length?ideas.map(a=>[h('a',{href:'#/research/'+a.id},a.id),' ']):'—')),
  proposeBox('יכולת',f.id,f.name));}

function plan(){const K=B.tasks;const cols=['awaiting_user','blocked','todo','in_progress','done'];const Kk=idx(K);
 const taskCard=t=>h('div',{class:'card',id:'task-'+t.id},h('div',{},badge(t.id,'grey'),badge(t.priority,t.priority==='P0'?'bad':'grey'),badge(t.owner==='user'?'משתמש':'Claude','info')),h('strong',{},t.title),
   h('div',{class:'mute'},t.description),t.awaiting?h('div',{class:'mute'},'ממתין ל: '+t.awaiting):null,
   t.depends_on.length?h('div',{class:'mute'},'תלוי: '+t.depends_on.join(', ')):null,
   t.issues.length?h('div',{},t.issues.map(n=>link(`https://github.com/${B.meta.repo}/issues/${n}`,'#'+n+' ',1))):null,
   t.commit?h('div',{class:'mute ltr'},t.commit+' · '+(t.date||'')):null,EP('tasks',t));
 const blockers=K.filter(t=>['blocked','awaiting_user'].includes(t.status)&&t.priority!=='P3');
 return h('div',{},h('h2',{},'תכנית עבודה'),EC('tasks'),
  h('h3',{},'ציר זמן'),h('div',{class:'tl'},B.roadmap.map(m=>h('div',{class:m.state},h('strong',{},m.name),' ',badge(m.state==='done'?'בוצע':m.state==='blocked'?'חסום':m.state==='in_progress'?'בעבודה':'מתוכנן',m.state==='done'?'ok':m.state==='blocked'?'bad':'info'),
    h('div',{class:'mute'},(m.date||'ללא תאריך')+(m.commit?' · '+m.commit:'')+(m.verified?' · '+m.verified:'')+(m.note?' · '+m.note:''))))),
  h('h3',{},'חסמים: מה עוצר התקדמות'),h('ul',{class:'clean'},blockers.map(t=>h('li',{},h('a',{href:'#task-'+t.id,onclick:e=>{e.preventDefault();document.getElementById('task-'+t.id)?.scrollIntoView()}},t.id),' ',t.title,' — ',h('span',{class:'mute'},t.awaiting||'חסום')))),
  h('h3',{},'קאנבן'),h('div',{class:'cols'},cols.map(c=>h('div',{class:'col'},h('h4',{},T('task',c)+' ('+K.filter(t=>t.status===c).length+')'),K.filter(t=>t.status===c).map(taskCard)))),
  h('h3',{},'תלויות בין יכולות'),h('div',{class:'tw'},h('table',{},h('tr',{},['יכולת','תלויה ב','תומכת עבור'].map(x=>h('th',{},x))),
   B.features.filter(f=>f.depends_on.length||B.features.some(g=>g.depends_on.includes(f.id))).map(f=>h('tr',{},h('td',{},h('a',{href:'#/features/'+f.id},f.id+' '+f.name)),h('td',{},f.depends_on.join(', ')||'—'),h('td',{},B.features.filter(g=>g.depends_on.includes(f.id)).map(g=>g.id).join(', ')||'—'))))));}

function arch(){const Rr=idx(B.risks);
 const perms=[...new Set(B.features.flatMap(f=>f.permissions))].sort();
 const api=B.features.filter(f=>f.android.min_api).sort((a,b)=>b.android.min_api-a.android.min_api);
 return h('div',{},h('h2',{},'ארכיטקטורה'),
  h('p',{class:'mute'},'רכיבים מרכזיים כפי שמופו מהקוד. "מגבלות ונקודות כשל" לקוחות מהמסמכים בקוד ולא נבדקו על מכשירים אמיתיים.'),
  h('div',{class:'grid'},B.components.map(c=>h('div',{class:'card'},h('h4',{},c.name),h('div',{class:'mute'},c.title),h('p',{},c.role),
   h('p',{},h('span',{class:'mute'},'מיקום: '),h('code',{},c.code)),h('p',{},'הרשאות/דרישות: '+(c.permissions.join(', ')||'—')),
   h('p',{},h('strong',{},'מגבלות ונקודות כשל: '),c.limits),h('div',{},c.risks.map(r=>h('a',{class:'badge b-'+COLOR.sev[Rr[r].severity],href:'#/risk/'+r,title:Rr[r].title},r)))))),
  h('h3',{},'הרשאות והרשאות מערכת בשימוש (מכל היכולות)'),h('p',{},perms.map(p=>badge(p,'grey'))),
  h('h3',{},'מגבלות גרסת Android'),h('ul',{class:'clean'},api.slice(0,12).map(f=>h('li',{},'API '+f.android.min_api+'+ — ',h('a',{href:'#/features/'+f.id},f.id+' '+f.name)))),
  h('h3',{},'יכולות בסיכון גבוה'),h('ul',{class:'clean'},B.features.filter(f=>f.class==='high_risk'||f.risks.some(r=>Rr[r].severity==='critical')).map(f=>h('li',{},h('a',{href:'#/features/'+f.id},f.id+' '+f.name),' ',f.risks.map(r=>badge(r,COLOR.sev[Rr[r].severity]))))),
  h('h3',{},'מפות קוד'),B.generated.code?h('p',{},`${B.generated.code.files.length} קבצי מקור ראשיים · ${B.generated.code.total_lines} שורות (נוצר אוטומטית ${B.generated.code.generated_at}).`):null);}

function tests(arg){
 const Tt=B.tests,Ti=B.generated['tests-inventory'],g=B.generated.github;
 const rows=Tt.map(t=>{const r=(t.results||[])[0];return h('tr',{id:'ts-'+t.id},h('td',{},t.id),h('td',{},t.name),h('td',{},t.covers.map(c=>h('a',{class:'badge b-info',href:'#/features/'+c},c))),
  h('td',{},r?[badge(r.outcome==='pass'?'עבר':r.outcome==='partial'?'חלקי':'נכשל',r.outcome==='pass'?'ok':r.outcome==='partial'?'warn':'bad'),r.kind==='unit'?badge(r.tests+' בדיקות','info'):null,h('div',{class:'mute'},r.summary+' · '+r.date+' · ',r.ci_run?link(`https://github.com/${B.meta.repo}/actions/runs/${r.ci_run}`,'run '+r.ci_run,1):'',r.evidence?[' · ',pathLink(r.evidence)]:'')]:badge('אין תוצאה','grey')),
  h('td',{class:'mute'},t.limits+(t.known_failures?' | ידוע: '+JSON.stringify(t.known_failures):'')))});
 const gaps=B.features.filter(f=>f.implementation.state==='implemented'&&!f.verification.achieved.some(v=>v.startsWith('device')||v.startsWith('multi')));
 return h('div',{},h('h2',{},'בדיקות ואיכות'),
  note('warn','הטבלה מציגה מה רץ בפועל. אמולטור CI אינו מכשיר אמיתי ואינו מייצג יצרנים. אין בדיקה במכשיר אמיתי עד כה.'),
  Ti?h('div',{class:'grid'},h('div',{class:'card'},h('h4',{},'בדיקות יחידה בקוד'),h('div',{class:'big'},Ti.unit_tests),h('div',{class:'mute'},'ספירת @Test (לא תוצאות)')),
   h('div',{class:'card'},h('h4',{},'בדיקות מכשיר/אמולטור בקוד'),h('div',{class:'big'},Ti.android_tests),h('div',{class:'mute'},'מקור: '+Ti.generated_at))):null,
  h('h3',{},'סוויטות'),h('div',{class:'tw'},h('table',{},h('tr',{},['מזהה','סוויטה','מכסה','תוצאה אחרונה (מתועדת)','מגבלות'].map(x=>h('th',{},x))),rows)),
  h('h3',{},'היסטוריית CI (מ-GitHub)'),g?h('div',{class:'tw'},h('table',{},h('tr',{},['ריצה','ענף','commit','מצב','משרות','תאריך'].map(x=>h('th',{},x))),g.runs.slice(0,15).map(r=>h('tr',{},h('td',{},link(r.url,'#'+r.id,1)),h('td',{class:'ltr'},r.branch),h('td',{class:'ltr'},r.sha),h('td',{},badge(r.conclusion||r.status,r.conclusion==='success'?'ok':r.conclusion?'bad':'warn')),h('td',{},jobBadges(r.jobs)),h('td',{class:'mute'},r.created.slice(0,16).replace('T',' ')))))):h('p',{},'אין נתונים.'),
  h('p',{class:'mute'},'סטטוס ריצה כולל נשאר "נכשל" כל עוד משרה אחת נכשלה; הפירוט מבחין בין חסרים סודות חתימה (K-001) לבין כשל בקוד. פירוט משרות נשלף ל-4 הריצות האחרונות בלבד.'),
  h('h3',{},'פערי אימות: יכולות שמומשו ללא בדיקת מכשיר אמיתי ('+gaps.length+')'),h('p',{},gaps.map(f=>h('a',{class:'badge b-warn',href:'#/features/'+f.id,title:f.name},f.id))),
  h('h3',{},'כיסוי לכל יכולת'),h('div',{class:'tw'},h('table',{},h('tr',{},['יכולת','סוויטות','אימות'].map(x=>h('th',{},x))),B.features.map(f=>h('tr',{},h('td',{},h('a',{href:'#/features/'+f.id},f.id+' '+f.name)),h('td',{},f.tests.join(', ')||h('span',{class:'badge b-bad'},'אין')),h('td',{},verBadges(f)))))));}

function security(){const Rr=[...B.risks].sort((a,b)=>Object.keys(HE.sev).indexOf(a.severity)-Object.keys(HE.sev).indexOf(b.severity));
 const hi=B.ideas.filter(i=>i.recommendation.class==='high_risk');
 return h('div',{},h('h2',{},'אבטחה ועמידות לעקיפה'),
  note('bad','המאגר ציבורי. תוכן הדף ברמת המסמכים הקיימים בלבד ואינו כולל מתכוני ניצול. אין להוסיף כאן הוראות עקיפה מפורטות (K-012).'),
  note('warn','כל הערכת "מופחת" מבוססת על קוד ובדיקות יחידה/אמולטור. לא נבדקה על מכשיר אמיתי.'),
  h('h3',{},'מודל איומים — רשימת סיכונים'),h('div',{class:'tw'},h('table',{},h('tr',{},['','סיכון','חומרה','סבירות','סטטוס','הפחתה'].map(x=>h('th',{},x))),
   Rr.map(r=>h('tr',{id:'risk-'+r.id},h('td',{},r.id),h('td',{},h('strong',{},r.title),h('div',{class:'mute'},r.description)),h('td',{},badge(T('sev',r.severity),COLOR.sev[r.severity])),h('td',{},T('lik',r.likelihood)),h('td',{},badge(T('rstat',r.status),r.status==='open'?'bad':'grey')),h('td',{},r.mitigation,EP('risks',r)))))),
  h('h3',{},'סיכון נעילת משתמש מחוץ למכשיר'),h('p',{},B.risks.filter(r=>r.id==='R-001').map(r=>r.description+' '+r.mitigation)),
  h('h3',{},'רעיוני מחקר שסווגו בהמלצה כסיכון גבוה (לא אושרו)'),h('ul',{class:'clean'},hi.map(i=>h('li',{},h('a',{href:'#/research/'+i.id},i.id+' '+i.title),' — ',i.recommendation.reason))),
  h('h3',{},'יכולות הגנה ועמידות'),h('ul',{class:'clean'},B.features.filter(f=>/הגנה|שחרור|עקיפ|אבטח|VPN|נגישות/.test(f.category+f.name)).map(f=>h('li',{},h('a',{href:'#/features/'+f.id},f.id+' '+f.name),' ',implBadge(f),verBadges(f)))));}

const ADV_C={approve:'ok',hold:'warn',reject:'bad',already_exists:'info',duplicate:'grey'};
const LV={low:'נמוכה',medium:'בינונית',high:'גבוהה'};const LVC={low:'ok',medium:'warn',high:'bad'};
const EXT={none:'לא קיים',partial:'קיים חלקית',full:'כבר קיים'};
function marks(){try{return JSON.parse(localStorage.getItem('pm-idea-marks')||'{}')}catch{return{}}}
function setMark(id,v){try{const m=marks();if(v)m[id]=v;else delete m[id];localStorage.setItem('pm-idea-marks',JSON.stringify(m))}catch{}}
const MK={approve:'נוטה לאשר',hold:'לבדיקה',reject:'נוטה לדחות'};
function ideaCard(a){const rv=a.review,mk=marks()[a.id];
 const card=h('div',{class:'card idea',id:'idea-'+a.id,style:'margin-bottom:10px'},
  h('h4',{},h('a',{href:'#/research/'+a.id},a.id+' · '+a.title)),
  h('div',{},badge(T('adv',rv.advice),ADV_C[rv.advice]),badge('קיום: '+EXT[rv.exists.status],rv.exists.status==='none'?'grey':'info'),badge('סיכון '+LV[rv.risk],LVC[rv.risk]),badge('מורכבות '+LV[rv.complexity],LVC[rv.complexity]),badge('חשיבות '+LV[rv.importance].replace('נמוכה','נמוכה'),'grey'),badge(T('dec',a.decision.status),COLOR.dec[a.decision.status])),
  h('p',{},h('strong',{},'מה מציע: '),a.description||a.title),
  a.problem?h('p',{},h('strong',{},'בעיה שנפתרת: '),a.problem):null,
  h('p',{},h('strong',{},'קיים ב-Magen? '),rv.exists.status==='none'?'לא נמצא. '+(rv.exists.features.length?'קשור ל-':'')+rv.exists.features.join(', '):[rv.exists.where,' ',rv.exists.features.map(f=>h('a',{class:'badge b-info',href:'#/features/'+f},f)),rv.exists.code_matches.length?h('div',{},rv.exists.code_matches.map(p=>[pathLink(p),' '])):null]),
  h('p',{},h('strong',{},'תועלת אפשרית: '),rv.benefit),
  h('p',{},h('strong',{},'מורכבות וסיכונים: '),`מורכבות ${LV[rv.complexity]}, סיכון ${LV[rv.risk]}. `,a.risks.join('; ')||'', a.android_limits?' מגבלות: '+a.android_limits:''),
  h('p',{},h('strong',{},'המלצה: '),h('span',{},rv.advice_reason),' ',h('span',{class:'mute'},'(עמדת הסוכן בלבד — לא החלטה)')),
  a.duplicate_of?h('p',{class:'mute'},'כפילות של '+a.duplicate_of+' — לא נספרת כרעיון נפרד.'):null,
  EI(a),LIVE?null:h('div',{class:'filters'},h('span',{class:'mute'},'טיוטה אישית (נשמרת רק בדפדפן, לא משנה כלום):'),
    ...['approve','hold','reject'].map(k=>h('button',{class:'btn'+(mk===k?' pri':''),'aria-pressed':String(mk===k),onclick:()=>{setMark(a.id,mk===k?null:k);const n=ideaCard(a);card.replaceWith(n);}},MK[k]))));
 return card;}
function research(arg){
 const I=B.ideas,st={q:'',cat:'',imp:'',risk:'',cx:'',ex:'',adv:'',dec:'',src:''};const out=h('div');
 const keys=['cat','imp','risk','cx','ex','adv','src'];
 const ok=a=>{const rv=a.review,s=(a.id+a.title+(a.description||'')+(a.problem||'')+rv.benefit).toLowerCase();
  return(!st.q||s.includes(st.q.toLowerCase()))&&(!st.cat||rv.category===st.cat)&&(!st.imp||rv.importance===st.imp)&&(!st.risk||rv.risk===st.risk)&&(!st.cx||rv.complexity===st.cx)&&(!st.ex||rv.exists.status===st.ex)&&(!st.adv||rv.advice===st.adv)&&(!st.src||a.source.ref.includes(st.src));};
 const f=()=>{const L=I.filter(ok),dups=L.filter(a=>a.duplicate_of),main=L.filter(a=>!a.duplicate_of);
  out.replaceChildren(h('p',{class:'mute',role:'status'},`${main.length} רעיונות מוצגים מתוך ${I.filter(a=>!a.duplicate_of).length} (ללא כפילויות)`));
  if(!L.length){out.append(h('p',{},'אין תוצאות.'));return;}
  for(const[k,t]of Object.entries(B.enums.idea_category)){const g=main.filter(a=>a.review.category===k);if(!g.length)continue;
   out.append(h('details',{open:true,class:'catgrp'},h('summary',{},h('strong',{},t+' ('+g.length+')'),' ',h('span',{class:'mute'},`חדשים: ${g.filter(a=>a.review.exists.status==='none').length} · קיימים חלקית: ${g.filter(a=>a.review.exists.status==='partial').length} · כבר קיימים: ${g.filter(a=>a.review.exists.status==='full').length}`)),g.map(ideaCard)));}
  if(dups.length)out.append(h('details',{},h('summary',{},'כפילויות ('+dups.length+') — מצביעות על הרעיון המקורי'),dups.map(ideaCard)));};
 const cnt=(fn)=>I.filter(a=>!a.duplicate_of&&fn(a)).length;
 const root=h('div',{},h('h2',{},'מחקר ורעיונות — ממשק סקירה'),
  note('warn','כל הרעיונות מדיווח סוכן (Antigravity) ולא נבדקו עצמאית. ההמלצות הן עמדת הסוכן. המערכת לא אישרה ולא דחתה אף רעיון; ההחלטה שלך. "כבר קיים" מוצג כקיים ולא כיכולת חדשה.'),
  h('div',{class:'grid'},
   h('div',{class:'card'},h('h4',{},'רעיונות ייחודיים'),h('div',{class:'big'},I.filter(a=>!a.duplicate_of).length),h('div',{class:'mute'},I.filter(a=>a.duplicate_of).length+' כפילויות מוסתרות מהספירה')),
   h('div',{class:'card'},h('h4',{},'ממתינים להחלטה'),h('div',{class:'big'},I.filter(a=>a.decision.status==='pending'&&!a.duplicate_of).length)),
   h('div',{class:'card'},h('h4',{},'המלצות'),h('div',{},Object.entries(HE.adv).filter(([k])=>k!=='duplicate').map(([k,t])=>h('div',{},badge(t,ADV_C[k]),' '+cnt(a=>a.review.advice===k))))),
   h('div',{class:'card'},h('h4',{},'קיום ב-Magen'),h('div',{},['none','partial','full'].map(k=>h('div',{},EXT[k]+': '+cnt(a=>a.review.exists.status===k)))))),
  h('div',{class:'filters'},h('input',{type:'search','aria-label':'חיפוש',placeholder:'חיפוש רעיון (שם, תיאור, תועלת)…',oninput:e=>{st.q=e.target.value;f()}}),
   sel(Object.entries(B.enums.idea_category),e=>{st.cat=e.target.value;f()},'כל הקטגוריות'),
   sel([['high','גבוהה'],['medium','בינונית'],['low','נמוכה']],e=>{st.imp=e.target.value;f()},'כל רמות החשיבות'),
   sel([['low','סיכון נמוך'],['medium','סיכון בינוני'],['high','סיכון גבוה']],e=>{st.risk=e.target.value;f()},'כל רמות הסיכון'),
   sel([['low','מורכבות נמוכה'],['medium','מורכבות בינונית'],['high','מורכבות גבוהה']],e=>{st.cx=e.target.value;f()},'כל המורכבויות'),
   sel(Object.entries(EXT),e=>{st.ex=e.target.value;f()},'כל מצבי הקיום'),
   sel(Object.entries(HE.adv),e=>{st.adv=e.target.value;f()},'כל ההמלצות'),
   sel([['S-001','אנגרויטי (מקורי)'],['S-023','ניתוח "סוויצ\'"']],e=>{st.src=e.target.value;f()},'כל המקורות')),
  h('div',{class:'filters'},h('button',{class:'btn',onclick:async e=>{const m=marks();const o=Object.fromEntries(Object.entries(m).map(([k,v])=>[k,MK[v]]));try{await navigator.clipboard.writeText(JSON.stringify({note:'טיוטת סימונים אישית — אינה החלטה. סוכן רשאי לעדכן ideas.json רק לפי הוראה מפורשת שלך.',marks:o},null,1));e.target.textContent='הועתק ✓ ('+Object.keys(o).length+')'}catch{e.target.textContent='העתקה נכשלה'}}},'העתקת הטיוטות שסימנתי (JSON)'),
   h('button',{class:'btn',onclick:()=>{try{localStorage.removeItem('pm-idea-marks')}catch{}f()}},'ניקוי טיוטות')),
  out,
  h('h3',{},'מקורות המחקר'),h('ul',{class:'clean'},B.sources.filter(s=>s.kind==='research').map(s=>h('li',{},s.id+' · '+s.title+' ',badge(T('rel',s.reliability),'warn'),h('div',{class:'mute'},s.note)))),
  h('p',{class:'mute'},'סקירת השוק (Qustodio, Bark, Canopy, Covenant Eyes, AppBlock, Opal, One Sec, Brick, Unpluq, Lock Me Out, Hexnode, 42Gears, Family Link, Knox, נטפרי ועוד) היא דיווח בלבד ולא נבדקה.'));
 f();return root;}
function ideaDetail(id){const a=B.ideas.find(x=>x.id===id);if(!a)return h('p',{class:'notfound'},'רעיון לא נמצא');const P=B.generated.probes&&B.generated.probes.ideas[id];const row=(k,v)=>h('tr',{},h('th',{},k),h('td',{},v));
 return h('div',{},h('p',{},h('a',{href:'#/research'},'← מחקר')),h('h2',{},a.id+' · '+a.title),
  note('warn','מקור: דיווח סוכן. לא אומת בעצמאות. '+(a.note||'')),ideaCard(a),
  h('div',{class:'tw'},h('table',{},row('מקור',a.source.ref.join(', ')+' — '+a.source.section),row('דרישות / הרשאות',a.requirements.join(', ')||'—'),row('הוכחת היתכנות',T('feas',a.feasibility)),row('שוק',T('market',a.market)),
   row('תלויות',a.depends_on.length?a.depends_on.map(d=>h('a',{href:d.startsWith('A-')?'#/research/'+d:'#/features/'+d},d+' ')):'—'),
   row('בדיקת קוד אוטומטית',P?P.probes.map(p=>h('div',{},h('code',{},p.probe),' → ',p.found_in.length?p.found_in.map(pathLink):'לא נמצא')):'אין probes'),
   a.duplicate_of?row('כפילות של',h('a',{href:'#/research/'+a.duplicate_of},a.duplicate_of)):null)),
  proposeBox('רעיון',a.id,a.title));}

function decSupport(d){const sp=d.support;return h('div',{class:'warnbox'},
 h('p',{},h('strong',{},'מה צריך להחליט: '),sp.what),h('p',{},h('strong',{},'למה זה חשוב: '),sp.why),
 h('div',{class:'tw'},h('table',{},h('tr',{},['אפשרות','יתרונות','חסרונות'].map(x=>h('th',{},x))),sp.options.map(o=>h('tr',{},h('td',{},h('strong',{},o.id+'. '),o.label,sp.recommendation.option===o.id?badge('המלצה','info'):null),h('td',{},o.pros),h('td',{},o.cons))))),
 h('p',{},h('strong',{},'אם נדחה: '),sp.if_deferred),
 h('p',{},h('strong',{},'המלצה: '),'אפשרות '+sp.recommendation.option+' — '+sp.recommendation.reason,' ',h('span',{class:'mute'},'(עמדת הסוכן; ההחלטה שלך)')),
 sp.blocks&&sp.blocks.length?h('p',{class:'mute'},'חוסם/משפיע על: ',sp.blocks.map(t=>h('a',{href:'#/task/'+t},t+' '))):null);}
function decisions(){const D=B.decisions;const order=['pending','agent_proposal','recommendation','approved','rejected','superseded'];
 const docs=B.sources.filter(s=>s.repo_path);
 return h('div',{},h('h2',{},'החלטות ומסמכים'),
  EC('decisions'),note('warn','הפרדה: הצעת סוכן / המלצה / ממתין להחלטה / החלטה שאושרה בפועל על ידי המשתמש. רק האחרונה מחייבת.'),
  order.map(s=>D.some(d=>d.status===s)?h('div',{},h('h3',{},T('dec',s)),D.filter(d=>d.status===s).map(d=>h('div',{class:'card',id:'dec-'+d.id,style:'margin-bottom:8px'},h('h4',{},d.id+' · '+d.question),h('p',{},d.decision),h('p',{class:'mute'},'נימוק: '+d.rationale),
    h('p',{class:'mute'},(d.approved_by?'אושר ע"י: '+d.approved_by+' · ':'')+(d.date||'')+' · מקור: '+d.source_kind),h('div',{},(d.impacts||[]).map(x=>h('a',{class:'badge b-info',href:'#/features/'+x},x))),d.support?decSupport(d):null,EP('decisions',d)))):null),
  h('h3',{},'מסמכים במאגר'),h('ul',{class:'clean'},docs.map(s=>h('li',{},pathLink(s.repo_path),' — ',s.title,' ',badge(T('rel',s.reliability),'grey')))),
  h('h3',{},'מקורות חסרים'),h('ul',{class:'clean'},B.sources.filter(s=>/חסר|MISSING/.test(s.location+s.note)).map(s=>h('li',{},s.id+' · '+s.title+' — ',h('span',{class:'mute'},s.note)))),
  h('h3',{},'היסטוריית שינויים (git)'),h('ul',{class:'clean'},(B.generated.changelog?B.generated.changelog.commits.slice(0,25):[]).map(c=>h('li',{},h('code',{},c.hash),' ',c.date,' ',c.subject))));}

function devices(){const D=B.devices;const kinds=['real','emulator'];
 return h('div',{},h('h2',{},'מכשירים וסביבות בדיקה'),
  kinds.map(k=>h('div',{},h('h3',{},k==='real'?'מכשירים אמיתיים':'אמולטורים'),
   D.filter(d=>d.kind===k).map(d=>h('div',{class:'card',style:'margin-bottom:8px'},h('h4',{},d.id+' · '+d.name),h('p',{},[d.vendor,d.model,'Android '+d.android].join(' · ')),
    h('p',{class:'mute'},'נבדק: '+(d.tested_on||'לא נבדק מעולם')),h('p',{},'יכולות שנבדקו: '+(d.features_tested.join(', ')||'—')),
    h('p',{},'בעיות/מגבלות: '+(d.known_issues.join('; ')||'—')),h('details',{},h('summary',{},'עוד נדרש'),h('ul',{class:'clean'},d.still_required.map(x=>h('li',{},x)))),EP('devices',d))))),
  B.devices.every(d=>d.kind!=='real'||!d.tested_on)?note('bad','אין אף מכשיר אמיתי שנבדק. אף יכולת אינה במצב "נבדקה במכשיר אמיתי".'):null);}

function simple(kind,id){ // deep links for risk/task/dec/test
 const m={risk:['security','risk-'],task:['plan','task-'],dec:['decisions','dec-'],tests:['tests','ts-']}[kind];return m;}

function priority(){const K=B.tasks,Kk=idx(K),Dd=idx(B.decisions);const open=t=>!['done','cancelled'].includes(t.status);const O=K.filter(open);
 const depsOpen=t=>t.depends_on.filter(x=>Kk[x]&&open(Kk[x]));
 const pend=t=>(t.needs_decision||[]).filter(d=>Dd[d]&&Dd[d].status==='pending');
 const lanes=[
  ['חוסם התקדמות',O.filter(t=>t.status==='blocked'||depsOpen(t).length),t=>depsOpen(t).length?'ממתין ל: '+depsOpen(t).join(', '):'חסום'],
  ['ניתן לביצוע עכשיו (Claude, ללא החלטה/מכשיר)',O.filter(t=>t.owner==='claude'&&!depsOpen(t).length&&!pend(t).length&&!t.needs_device&&!t.can_defer&&t.status!=='blocked'),()=>''],
  ['מחייב מכשיר אמיתי',O.filter(t=>t.needs_device),t=>'דורש מכשיר Android אמיתי'],
  ['מחייב החלטה שלך',O.filter(t=>pend(t).length||t.status==='awaiting_user'),t=>pend(t).length?'החלטות: '+pend(t).join(', '):(t.awaiting||'')],
  ['ניתן לדחות',O.filter(t=>t.can_defer),()=>'לא חוסם דבר']];
 const lane=([title,L,why])=>h('div',{class:'col'},h('h4',{},title+' ('+L.length+')'),L.length?L.map(t=>h('div',{class:'card'},h('div',{},badge(t.id,'grey'),badge(t.priority,t.priority==='P0'?'bad':'grey'),pend(t).map(d=>h('a',{class:'badge b-warn',href:'#/decisions'},d)),t.needs_device?badge('מכשיר אמיתי','info'):null),h('strong',{},t.title),why(t)?h('div',{class:'mute'},why(t)):null)):h('p',{class:'mute'},'אין'));
 const wo=B['work-order'][0];
 return h('div',{},h('h2',{},'תעדוף המשך הפיתוח'),
  note('warn','החלוקה נגזרת אוטומטית משדות המשימות ומהתלויות. סדר העבודה למטה הוא הצעת Claude ולא אושר על ידך.'),
  h('div',{class:'cols'},lanes.map(lane)),
  h('h3',{},'סדר עבודה מוצע (הצעת סוכן, לא אושר)'),
  h('ol',{},wo.steps.map(st=>h('li',{style:'margin-bottom:10px'},h('strong',{},st.title),h('div',{},st.tasks.map(t=>{const k=Kk[t];return h('a',{class:'badge b-'+(k&&k.status==='done'?'ok':'info'),href:'#/task/'+t,title:k&&k.title},t+' · '+(k?T('task',k.status):''));})),h('div',{class:'mute'},st.reason)))),
  h('h3',{},'החלטות פתוחות'),h('ul',{class:'clean'},B.decisions.filter(d=>d.status==='pending').map(d=>h('li',{},h('a',{href:'#/decisions'},d.id),' ',d.question,d.support?h('span',{class:'mute'},' — המלצה: '+d.support.recommendation.option):null))));}
function activity(){const A=B.activity||[];const E=window.PMEdit&&window.PMEdit.live;
 return h('div',{},h('h2',{},'יומן פעילות'),
  LIVE?null:note('warn','היומן זמין במצב חי בלבד (אחרי התחברות). זהו עותק סטטי.'),
  E?h('div',{class:'filters'},h('button',{class:'btn',onclick:()=>window.PMEdit.exportBackup()},'ייצוא גיבוי (JSON)')):null,
  h('p',{class:'mute'},'מי שינה מה ומתי. שינויי המשתמש (דרך האתר) ושינויי Claude מופרדים. מוצגים שינויי החודש הנוכחי.'),
  h('div',{class:'tw'},h('table',{},h('tr',{},['זמן','מי','פריט','שינוי','קודם','חדש',''].map(x=>h('th',{},x))),
   A.map(a=>h('tr',{},h('td',{class:'ltr'},(a.at||'').slice(0,16).replace('T',' ')),h('td',{},badge(a.actor==='claude'?'Claude':'המשתמש',a.actor==='claude'?'info':'ok'),a.email?h('div',{class:'mute ltr'},a.email):null),
    h('td',{},a.collection+'/'+a.item),h('td',{},a.type+(a.field?' · '+a.field:'')+(a.note?' — '+a.note:'')),h('td',{},sv(a.previous)),h('td',{},sv(a.value)),
    h('td',{},E&&['set','create','delete','note'].includes(a.type)?h('button',{class:'btn',onclick:()=>window.PMEdit.revert(a.id)},'שחזור'):null))))));}
const sv=v=>v==null?'—':(typeof v==='object'?JSON.stringify(v).slice(0,120):String(v).slice(0,120));
const ROUTES={activity,priority,dash,features,plan,arch,tests,security,research:(a)=>a?ideaDetail(a):research(),decisions,devices};
function render(){const parts=location.hash.replace(/^#\/?/,'').split('/');let r=parts[0]||'dash',arg=parts[1];
 if(!B)return;
 let target=null;
 if(r==='risk'||r==='task'||r==='dec'||(r==='tests'&&arg)){const m=simple(r,arg);target=m[1]+arg;r=m[0];arg=null;}
 if(!ROUTES[r]){r='dash';}
 document.querySelectorAll('nav a').forEach(a=>{const on=a.dataset.r===r;a.classList.toggle('on',on);on?a.setAttribute('aria-current','page'):a.removeAttribute('aria-current');});
 const main=q('#main');main.replaceChildren(ROUTES[r](arg));q('#nav').classList.remove('open');q('#menuBtn').setAttribute('aria-expanded','false');
 if(target){const el=document.getElementById(target);if(el)el.scrollIntoView();}else{window.scrollTo(0,0);}
 document.title='מגן · '+(SCREENS.find(s=>s[0]===r)||[0,'ניהול'])[1];}
async function loadBundle(){const r=await fetch(LIVE?'/api/data':'data/bundle.json',{cache:'no-store'});if(!r.ok)throw new Error('HTTP '+r.status);B=await r.json();for(const k of ['verification']){if(!Array.isArray(B.enums[k])){B.enums[k+'_meta']=B.enums[k];B.enums[k]=Object.keys(B.enums[k]);}}}
async function init(){
 const nav=q('#nav');SCREENS.forEach(([k,t])=>nav.append(h('a',{href:'#/'+k,'data-r':k},t)));
 q('#menuBtn').addEventListener('click',()=>{const o=nav.classList.toggle('open');q('#menuBtn').setAttribute('aria-expanded',o)});
 LIVE=!!(document.querySelector('meta[name="pm-live"]')&&document.querySelector('meta[name="pm-live"]').content==='1');
 window.PM={h,HE,get B(){return B;},reload:async()=>{await loadBundle();render();stampIt();}};
 if(LIVE&&window.PMEdit){await window.PMEdit.init();}
 try{await loadBundle();}
 catch(e){q('#main').replaceChildren(note('bad','לא ניתן לטעון את הנתונים ('+e.message+'). '+(LIVE?'ייתכן שההתחברות פגה — רענן את הדף.':'יש להריץ build.py ולהגיש את התיקייה בשרת סטטי (ראו README).')));return;}
 stampIt();
 window.addEventListener('hashchange',render);render();}
function stampIt(){const g=B.generated.github;const L=(t)=>h('bdi',{class:'ltr'},t);q('#stamp').replaceChildren(LIVE?h('span',{class:'badge b-'+(window.PMEdit&&window.PMEdit.live?'ok':'warn')},window.PMEdit&&window.PMEdit.live?'מצב עריכה · '+window.PMEdit.email:'צפייה בלבד'):null,' נבנה ',L(B.meta.built_at.slice(0,16).replace('T',' ')),' · commit ',L(B.meta.repo_head.slice(0,7)),...(g?[' · GitHub סונכרן ',L(g.synced_at.slice(0,16).replace('T',' '))]:[]));
}
init();
