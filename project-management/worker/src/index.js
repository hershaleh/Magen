import { authenticate } from './auth.js';
import { GitHub } from './github.js';
import { applyOps, inverseOps, ConflictError, ValidationError, COLLECTIONS } from './changes.js';

const J = (obj, status = 200, extra = {}) => new Response(JSON.stringify(obj), { status, headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...extra } });
const SEC = { 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer', 'X-Frame-Options': 'DENY',
  'Content-Security-Policy': "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'" };
const FILES = ['enums', 'sources', 'features', 'tests', 'devices', 'risks', 'decisions', 'ideas', 'tasks', 'roadmap', 'components', 'work-order'];
const GEN = ['github', 'code', 'tests-inventory', 'probes', 'changelog'];
const month = (d = new Date()) => d.toISOString().slice(0, 7);

async function loadAll(gh, head) {
  const snap = await gh.snapshot(head);
  const byPath = Object.fromEntries(snap.entries.map((e) => [e.path, e.sha]));
  const want = [...FILES.map((n) => `project-data/${n}.json`), ...GEN.map((n) => `project-data/generated/${n}.json`), `project-data/activity/${month()}.jsonl`].filter((p) => byPath[p]);
  if (want.length > 40) throw new Error('too many files');
  const texts = await Promise.all(want.map((p) => gh.blob(byPath[p])));
  const files = Object.fromEntries(want.map((p, i) => [p, texts[i]]));
  return { snap, files };
}
function dataOf(files) { const d = {}; for (const n of FILES) { const t = files[`project-data/${n}.json`]; if (t) d[n] = JSON.parse(t); } return d; }
const stringify = (o) => JSON.stringify(o, null, 2) + '\n';
function bundleOf(files, head, env) {
  const d = dataOf(files); const gen = {};
  for (const n of GEN) { const t = files[`project-data/generated/${n}.json`]; gen[n] = t ? JSON.parse(t) : null; }
  const act = (files[`project-data/activity/${month()}.jsonl`] || '').split('\n').filter(Boolean).map((l) => JSON.parse(l));
  return { ...d, generated: gen, activity: act.slice(-300).reverse(), meta: { built_at: new Date().toISOString(), repo: env.CODE_REPO, repo_head: gen.code?.repo_head || '', data_head: head, live: true } };
}

export default {
  async fetch(request, env) {
    let who;
    try { who = await authenticate(request, env); }
    catch { return new Response('Unauthorized', { status: 401, headers: { 'Cache-Control': 'no-store', ...SEC } }); }
    const url = new URL(request.url);
    try {
      if (!url.pathname.startsWith('/api/')) {
        const r = await env.ASSETS.fetch(request);
        const h = new Headers(r.headers); for (const [k, v] of Object.entries(SEC)) h.set(k, v); h.set('Cache-Control', 'no-store');
        return new Response(r.body, { status: r.status, headers: h });
      }
      const gh = new GitHub(env.DATA_REPO, env.GITHUB_TOKEN, env.DATA_BRANCH);
      if (url.pathname === '/api/session' && request.method === 'GET') return J({ email: who.email, live: true, repo: env.DATA_REPO }, 200, SEC);
      if (url.pathname === '/api/data' && request.method === 'GET') { const head = await gh.head(); const { files } = await loadAll(gh, head); return J(bundleOf(files, head, env), 200, SEC); }
      if (url.pathname === '/api/export' && request.method === 'GET') { const head = await gh.head(); const { files } = await loadAll(gh, head); return J({ exported_at: new Date().toISOString(), head, files }, 200, { ...SEC, 'Content-Disposition': 'attachment; filename="magen-pm-backup.json"' }); }
      if (url.pathname === '/api/changes' && request.method === 'POST') {
        // CSRF: custom header (cannot be sent cross-site without CORS) + same-origin check
        if (request.headers.get('X-PM-Request') !== '1') return J({ error: 'csrf' }, 403, SEC);
        const origin = request.headers.get('Origin'); if (origin && new URL(origin).host !== url.host) return J({ error: 'origin' }, 403, SEC);
        if (!(request.headers.get('Content-Type') || '').includes('application/json')) return J({ error: 'content-type' }, 415, SEC);
        const raw = await request.text(); if (raw.length > 262144) return J({ error: 'too large' }, 413, SEC);
        let body; try { body = JSON.parse(raw); } catch { return J({ error: 'bad json' }, 400, SEC); }
        return await commitChanges(gh, env, who, body);
      }
      return J({ error: 'not found' }, 404, SEC);
    } catch (e) {
      if (e instanceof ConflictError) return J({ error: 'conflict', conflicts: e.conflicts }, 409, SEC);
      if (e instanceof ValidationError) return J({ error: 'invalid', message: e.message }, 400, SEC);
      return J({ error: 'server' }, 502, SEC);   // no internal details to the client
    }
  },
};

async function commitChanges(gh, env, who, body) {
  const actor = { kind: 'user', email: who.email };
  for (let attempt = 0; attempt < 2; attempt++) {
    const head = await gh.head();
    const { snap, files } = await loadAll(gh, head);
    const data = dataOf(files);
    let ops = body.ops;
    if (body.revert) {
      const log = (files[`project-data/activity/${month()}.jsonl`] || '').split('\n').filter(Boolean).map((l) => JSON.parse(l));
      const ent = log.find((x) => x.id === body.revert); if (!ent) throw new ValidationError('activity entry not found (current month only)');
      ops = inverseOps(ent);
    }
    const res = applyOps(data, ops, actor);   // throws ConflictError / ValidationError
    const out = {};
    for (const c of res.changed) out[`project-data/${COLLECTIONS[c]}.json`] = stringify(res.data[c]);
    const stamp = Date.now().toString(36);
    const entries = res.entries.map((e, i) => ({ id: `ACT-${stamp}-${i}`, ...e, note: body.note || undefined, via: body.revert ? `revert:${body.revert}` : 'ui' }));
    const logPath = `project-data/activity/${month()}.jsonl`;
    out[logPath] = (files[logPath] || '') + entries.map((e) => JSON.stringify(e)).join('\n') + '\n';
    const summary = entries.map((e) => `${e.collection}/${e.item}${e.field ? '.' + e.field : ''}`).slice(0, 3).join(', ');
    try {
      const sha = await gh.commit(head, snap.treeSha, out, `[pm:user] ${body.revert ? 'שחזור' : 'עדכון'}: ${summary}\n\nby ${who.email}${body.note ? '\n' + body.note : ''}`, { name: 'Magen PM (user)', email: who.email });
      return J({ ok: true, commit: sha, entries }, 200, SEC);
    } catch (e) { if (e.status === 409 && attempt === 0) continue; if (e.status === 409) throw new ConflictError([{ reason: 'branch moved, retry' }]); throw e; }
  }
}
