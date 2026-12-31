'use strict';
/* שכבת עריכה: פעילה רק במצב חי (meta pm-live=1 + /api/session). כל שמירה עוברת ל-Worker מאובטח; אין טוקנים/סיסמאות בדפדפן. */
(function(){
const meta=document.querySelector('meta[name="pm-live"]');
if(!meta||meta.content!=='1')return;
const dirty=new Set();let email=null;
const el=(t,a,...k)=>window.PM.h(t,a,...k);
const EN={task_status:'task',priority:null,idea_class:'cls',implementation:'impl',decision_status:'dec',severity:'sev',likelihood:'lik',risk_status:'rstat',verification:'ver'};
const lab=(en,v)=>EN[en]&&window.PM.HE[EN[en]]?window.PM.HE[EN[en]][v]||v:v;
const SCHEMA={
 features:[['name','שם','text'],['purpose','מטרה','area'],['priority','עדיפות','sel','priority'],['class','סיווג','sel','idea_class'],['implementation.state','מצב מימוש','sel','implementation'],['verification.achieved','רמות אימות שהושגו','multi','verification']],
 tasks:[['title','כותרת','text'],['description','תיאור','area'],['status','סטטוס','sel','task_status'],['priority','עדיפות','sel','priority'],['owner','אחראי','sel',['user','claude']],['awaiting','ממתין ל','text'],['can_defer','אפשר לדחות','bool'],['needs_device','דורש מכשיר אמיתי','bool']],
 decisions:[['question','שאלה','area'],['decision','ההחלטה / התוכן','area'],['rationale','נימוק','area'],['status','סטטוס','sel','decision_status']],
 risks:[['description','תיאור','area'],['mitigation','הפחתה','area'],['status','סטטוס','sel','risk_status'],['severity','חומרה','sel','severity'],['likelihood','סבירות','sel','likelihood']],
 devices:[['name','שם','text'],['tested_on','נבדק בתאריך','text'],['features_tested','יכולות שנבדקו (שורה לכל אחת)','lines'],['known_issues','בעיות ידועות','lines'],['still_required','עוד נדרש','lines']]
};
const DELETABLE=new Set(['tasks','decisions','risks','ideas']);
const enumOf=(en)=>{const v=window.PM.B.enums[en];return Array.isArray(v)?v:Object.keys(v||{});};
const get=(o,p)=>p.split('.').reduce((a,k)=>a==null?undefined:a[k],o);
function toast(msg,bad){const t=el('div',{class:'toast'+(bad?' bad':''),role:'status'},msg);document.body.append(t);setTimeout(()=>t.remove(),bad?9000:3500);}
function dialog(title,body,buttons){return new Promise(res=>{const d=el('dialog',{class:'dlg'},el('h3',{},title),body,el('div',{class:'filters'},buttons.map(([t,v,cls])=>el('button',{class:'btn '+(cls||''),onclick:()=>{d.close();d.remove();res(v)}},t))));document.body.append(d);d.showModal();d.addEventListener('cancel',()=>{d.remove();res(null)});});}
const confirmBox=(msg)=>dialog('אישור פעולה',el('p',{},msg),[['אישור',true,'pri'],['ביטול',false]]);
function banner(){let b=document.getElementById('dirty');if(!dirty.size){b&&b.remove();return;}if(!b){b=el('div',{id:'dirty',class:'dirty',role:'status'});document.body.append(b);}b.textContent='יש שינויים שלא נשמרו ('+dirty.size+')';}
window.addEventListener('beforeunload',e=>{if(dirty.size){e.preventDefault();e.returnValue='';}});
async function post(body){
 let r;try{r=await fetch('/api/changes',{method:'POST',headers:{'Content-Type':'application/json','X-PM-Request':'1'},body:JSON.stringify(body)});}catch{toast('שגיאת רשת — לא נשמר דבר',true);return{ok:false};}
 let j={};try{j=await r.json();}catch{}
 if(r.ok){toast('נשמר ✓ (commit '+String(j.commit||'').slice(0,7)+')');return{ok:true,j};}
 if(r.status===409){await conflict(j,body);return{ok:false,conflict:true};}
 if(r.status===400)toast('נדחה: '+(j.message||'נתונים לא תקינים'),true);
 else if(r.status===401||r.status===403)toast('אין הרשאה / ההתחברות פגה — יש לרענן את הדף',true);
 else toast('שגיאת שרת — לא נשמר דבר',true);
 return{ok:false};}
async function conflict(j,body){
 const lines=(j.conflicts||[]).map(c=>el('li',{},(c.op?c.op.collection+'/'+(c.op.id||'')+(c.op.path?'.'+c.op.path:''):'ענף השתנה')+' — '+(c.reason==='missing'?'הפריט נמחק':'מישהו (או Claude) שינה את הערך בינתיים: '+JSON.stringify(c.current??'').slice(0,160))));
 const v=await dialog('התנגשות: הנתונים השתנו מאז שטענת אותם',el('div',{},el('p',{},'לא נשמר כלום ולא נדרס כלום.'),el('ul',{},lines)),[['טען מחדש (ויתור על השינוי שלי)','reload','pri'],['החל את שלי על הערך הנוכחי','force'],['סגור',null]]);
 if(v==='reload'){dirty.clear();banner();await window.PM.reload();}
 else if(v==='force'&&body.ops){const d=await (await fetch('/api/data',{cache:'no-store'})).json();const ops=body.ops.map(o=>{if(o.type!=='set')return o;const it=d[o.collection].find(x=>x.id===o.id);return{...o,previous:it?get(it,o.path):o.previous};});const ok=await confirmBox('להחיל את השינוי שלך מעל הערך הנוכחי? הערך הנוכחי יידרס (נשמר ביומן ואפשר לשחזר).');if(ok){const r=await post({ops,note:body.note});if(r.ok){dirty.clear();banner();await window.PM.reload();}}}
}
const ex={
 async init(){try{const r=await fetch('/api/session',{cache:'no-store'});if(!r.ok)return false;const j=await r.json();email=j.email;this.email=email;this.live=true;return true;}catch{return false;}},
 live:false,email:null,
 panel(col,item){
  const sch=SCHEMA[col];if(!sch||!this.live)return null;const B=window.PM.B;const inputs=[];const key=col+item.id;
  const mark=()=>{const ch=inputs.some(i=>i.changed());if(ch)dirty.add(key);else dirty.delete(key);banner();};
  const field=([p,l,t,en])=>{const cur=get(item,p);let inp,read,changed;const orig=JSON.stringify(cur===undefined?(t==='lines'||t==='multi'?[]:''):cur);
   if(t==='text'||t==='area'){inp=el(t==='area'?'textarea':'input',{rows:3,'aria-label':l});inp.value=cur??'';read=()=>inp.value;}
   else if(t==='bool'){inp=el('input',{type:'checkbox','aria-label':l});inp.checked=!!cur;read=()=>inp.checked;}
   else if(t==='lines'){inp=el('textarea',{rows:3,'aria-label':l});inp.value=(cur||[]).join('\n');read=()=>inp.value.split('\n').map(s=>s.trim()).filter(Boolean);}
   else if(t==='sel'){const opts=Array.isArray(en)?en:enumOf(en);inp=el('select',{'aria-label':l},opts.map(o=>el('option',{value:o},lab(en,o))));inp.value=cur;read=()=>inp.value;}
   else if(t==='multi'){const box=el('div',{});const cbs=enumOf(en).map(o=>{const c=el('input',{type:'checkbox',value:o});c.checked=(cur||[]).includes(o);c.addEventListener('change',mark);box.append(el('label',{style:'display:block'},c,' '+lab(en,o)));return c;});inp=box;read=()=>cbs.filter(c=>c.checked).map(c=>c.value);}
   changed=()=>JSON.stringify(read())!==orig;inp.addEventListener('input',mark);inp.addEventListener('change',mark);
   inputs.push({p,read,changed,prev:cur});return el(t==='multi'?'div':'label',{class:'fld'},el('span',{class:'mute'},l),inp);};
  const note=el('textarea',{rows:2,placeholder:'הערת שינוי (אופציונלי, נכנסת ליומן)','aria-label':'הערת שינוי'});
  const save=el('button',{class:'btn pri',onclick:async()=>{const ops=inputs.filter(i=>i.changed()).map(i=>({type:'set',collection:col,id:item.id,path:i.p,previous:i.prev===undefined?(Array.isArray(i.read())?[]:''):i.prev,value:i.read()}));
    if(!ops.length){toast('אין שינויים');return;}
    if(!(await confirmBox('לשמור '+ops.length+' שינויים ב-'+item.id+'?')))return;
    const r=await post({ops,note:note.value||undefined});if(r.ok){dirty.delete(key);banner();await window.PM.reload();}}},'שמירה');
  const del=DELETABLE.has(col)?el('button',{class:'btn',onclick:async()=>{if(!(await confirmBox('למחוק את '+item.id+'? אפשר לשחזר מיומן הפעילות.')))return;const r=await post({ops:[{type:'delete',collection:col,id:item.id,previous:item}]});if(r.ok){await window.PM.reload();}}},'מחיקה'):null;
  const nt=el('textarea',{rows:2,placeholder:'הערה חדשה','aria-label':'הערה חדשה'});
  const addNote=el('button',{class:'btn',onclick:async()=>{if(!nt.value.trim())return;const r=await post({ops:[{type:'note',collection:col,id:item.id,text:nt.value}]});if(r.ok)await window.PM.reload();}},'הוספת הערה');
  const notes=(item.notes||[]).map(n=>el('li',{},el('strong',{},n.by==='claude'?'Claude':'המשתמש'),' · ',el('span',{class:'ltr'},(n.at||'').slice(0,16).replace('T',' ')),': ',n.text));
  const hist=(window.PM.B.activity||[]).filter(a=>a.collection===col&&a.item===item.id).slice(0,8).map(a=>el('li',{},el('span',{class:'ltr'},a.at.slice(0,16).replace('T',' ')),' · ',a.actor==='claude'?'Claude':'המשתמש',' · '+a.type+(a.field?' '+a.field:'')));
  return el('details',{class:'edit',id:'edit-'+col+'-'+item.id},el('summary',{},'עריכה'),SCHEMA[col].map(field),note,el('div',{class:'filters'},save,del),
   el('h5',{},'הערות'),el('ul',{class:'clean'},notes.length?notes:[el('li',{class:'mute'},'אין')]),nt,addNote,el('h5',{},'היסטוריה אחרונה'),el('ul',{class:'clean'},hist.length?hist:[el('li',{class:'mute'},'אין שינויים ביומן החודש')]));},
 ideaDecision(a){if(!this.live)return null;const cur=a.decision.status;
  const mk=(label,val)=>el('button',{class:'btn'+(cur===val?' pri':''),'aria-pressed':String(cur===val),onclick:async()=>{if(cur===val)return;const msg=val==='pending'?'להחזיר את '+a.id+' ל"ממתין להחלטה"?':'אתה מאשר שזו ההחלטה שלך (לא של Claude): '+label+' — '+a.id+'?';if(!(await confirmBox(msg)))return;const r=await post({ops:[{type:'set',collection:'ideas',id:a.id,path:'decision.status',previous:cur,value:val}]});if(r.ok)await window.PM.reload();}},label);
  return el('div',{class:'decbox'},el('strong',{},'ההחלטה שלך: '),el('span',{class:'badge b-'+(cur==='approved'?'ok':cur==='rejected'?'bad':'warn')},cur==='approved'?'אושר':cur==='rejected'?'נדחה':'ממתין'),a.decision.approved_by?el('span',{class:'mute'},' · '+a.decision.approved_by+' · '+(a.decision.date||'')):null,' ',mk('אישור','approved'),mk('דחייה','rejected'),mk('חזרה להמתנה','pending'),el('div',{class:'mute'},'המלצת הסוכן מוצגת בנפרד ואינה החלטה.'));},
 createBtn(col){if(!this.live)return null;const B=window.PM.B;return el('button',{class:'btn',onclick:async()=>{
   const title=el('input',{'aria-label':'כותרת'}),desc=el('textarea',{rows:3,'aria-label':'תיאור'});
   const v=await dialog(col==='tasks'?'משימה חדשה':'החלטה חדשה (תיווצר כממתינה)',el('div',{},el('label',{},'כותרת',title),el('label',{},'תיאור',desc)),[['יצירה','ok','pri'],['ביטול',null]]);if(v!=='ok'||!title.value.trim())return;
   const nums=B[col].map(x=>+String(x.id).replace(/\D/g,'')).filter(Number.isFinite);const n=String(Math.max(0,...nums)+1).padStart(3,'0');
   const item=col==='tasks'?{id:'K-'+n,title:title.value,description:desc.value,status:'todo',priority:'P2',owner:'user',features:[],issues:[],risks:[],decisions:[],depends_on:[],needs_decision:[],needs_device:false,can_defer:true}:{id:'D-'+n,question:title.value,options:[],decision:desc.value,rationale:'',status:'pending',source_kind:'user',impacts:[]};
   const r=await post({ops:[{type:'create',collection:col,item}]});if(r.ok)await window.PM.reload();}},col==='tasks'?'＋ משימה חדשה':'＋ החלטה חדשה');},
 revert:async(id)=>{if(!(await confirmBox('לשחזר את השינוי הזה? (פעולה הפוכה תירשם ביומן)')))return;const r=await post({revert:id});if(r.ok)await window.PM.reload();},
 exportBackup:async()=>{const r=await fetch('/api/export',{cache:'no-store'});if(!r.ok){toast('הייצוא נכשל',true);return;}const b=await r.blob();const a=el('a',{href:URL.createObjectURL(b),download:'magen-pm-backup.json'});document.body.append(a);a.click();a.remove();},
 toast,dialog,confirmBox,
};
window.PMEdit=ex;
})();
