import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import worker from '../src/index.js';
import { resetAuthCache } from '../src/auth.js';
import { TEAM, AUD, ME, setupKeys, jwt, makeGit } from './fakegit.mjs';

const ROOT = path.resolve(import.meta.dirname, '../../../project-data');
const seed = () => { const f = {}; for (const n of fs.readdirSync(ROOT)) { const p = path.join(ROOT, n); if (fs.statSync(p).isFile() && n.endsWith('.json')) f['project-data/' + n] = fs.readFileSync(p, 'utf8'); }
  for (const n of fs.readdirSync(path.join(ROOT, 'generated'))) f['project-data/generated/' + n] = fs.readFileSync(path.join(ROOT, 'generated', n), 'utf8'); return f; };
const ENV = (extra = {}) => ({ DATA_REPO: 'o/magen-pm-data', DATA_BRANCH: 'main', CODE_REPO: 'o/Magen', GITHUB_TOKEN: 'ghp_SECRET_TOKEN_VALUE', CF_ACCESS_TEAM_DOMAIN: TEAM, CF_ACCESS_AUD: AUD, ALLOWED_EMAILS: ME,
  ASSETS: { fetch: async () => new Response('<html>ui</html>', { headers: { 'Content-Type': 'text/html' } }) }, ...extra });
let keys, git;
test.before(async () => { keys = await setupKeys(); });
test.beforeEach(() => { resetAuthCache(); git = makeGit(seed(), keys); git.install(); });
test.afterEach(() => git.restore());

const call = async (p, { method = 'GET', body, token, headers = {}, env = ENV(), auth = true } = {}) => {
  const h = { ...headers }; if (auth) h['Cf-Access-Jwt-Assertion'] = token ?? await jwt(keys);
  if (body !== undefined) { h['Content-Type'] = 'application/json'; if (!('X-PM-Request' in h)) h['X-PM-Request'] = '1'; }
  return worker.fetch(new Request('https://magen-pm.example.workers.dev' + p, { method, headers: h, body: body === undefined ? undefined : JSON.stringify(body) }), env);
};
const data = async () => (await call('/api/data')).json();
const taskOp = (b, id, value, previous) => ({ type: 'set', collection: 'tasks', id, path: 'status', previous, value });

test('every path is 401 without valid Access token, and GitHub is never called', async () => {
  const bad = [undefined, 'x.y.z', 'garbage', await jwt(keys, { exp: 1 }), await jwt(keys, { aud: ['other'] }), await jwt(keys, { iss: 'https://evil' }), await jwt(keys, { email: 'x@evil.com' })];
  const other = await setupKeys(); bad.push(await jwt(keys, {}, 'k1', other.priv));
  for (const p of ['/', '/app.js', '/data/bundle.json', '/api/session', '/api/data', '/api/export', '/api/changes', '/nope'])
    for (const t of bad) { const r = await call(p, { token: t, auth: t !== undefined }); assert.equal(r.status, 401, p); }
  assert.equal(git.state.githubCalls, 0);
});
test('fails closed when Access config is missing', async () => {
  for (const k of ['CF_ACCESS_TEAM_DOMAIN', 'CF_ACCESS_AUD', 'ALLOWED_EMAILS']) { const r = await call('/api/data', { env: ENV({ [k]: '' }) }); assert.equal(r.status, 401); }
  assert.equal(git.state.githubCalls, 0);
});
test('authorized: data, headers, no token leak', async () => {
  const r = await call('/api/data'); assert.equal(r.status, 200);
  assert.match(r.headers.get('content-security-policy'), /default-src 'self'/); assert.equal(r.headers.get('cache-control'), 'no-store');
  const t = await r.text(); assert.ok(!t.includes('ghp_SECRET')); const d = JSON.parse(t); assert.equal(d.meta.live, true); assert.ok(d.tasks.length > 5);
  const ui = await call('/'); assert.equal(ui.status, 200); assert.ok(ui.headers.get('x-frame-options'));
  const s = await (await call('/api/session')).json(); assert.equal(s.email, ME);
});
test('CSRF: header and origin required', async () => {
  const d = await data(); const t = d.tasks[0];
  const op = taskOp(0, t.id, 'in_progress', t.status);
  assert.equal((await call('/api/changes', { method: 'POST', body: { ops: [op] }, headers: { 'X-PM-Request': '0' } })).status, 403);
  assert.equal((await call('/api/changes', { method: 'POST', body: { ops: [op] }, headers: { Origin: 'https://evil.example' } })).status, 403);
  assert.equal(git.state.commits && Object.keys(git.state.commits).length, 1);
});
test('edit -> commit + activity log + persisted', async () => {
  const d = await data(); const t = d.tasks.find((x) => x.status === 'todo') || d.tasks[0];
  const r = await call('/api/changes', { method: 'POST', body: { ops: [taskOp(0, t.id, 'in_progress', t.status)], note: 'התחלתי' } }); assert.equal(r.status, 200);
  const f = git.files(); assert.equal(JSON.parse(f['project-data/tasks.json']).find((x) => x.id === t.id).status, 'in_progress');
  const log = Object.entries(f).find(([p]) => p.startsWith('project-data/activity/'))[1].trim().split('\n').map(JSON.parse);
  assert.equal(log[0].actor, 'user'); assert.equal(log[0].email, ME); assert.equal(log[0].previous, t.status); assert.equal(log[0].value, 'in_progress');
  assert.match(git.state.commits[git.state.ref].message, /^\[pm:user\]/);
  assert.equal((await data()).tasks.find((x) => x.id === t.id).status, 'in_progress');
});
test('conflict: stale previous -> 409, nothing overwritten', async () => {
  const d = await data(); const t = d.tasks[0];
  const r = await call('/api/changes', { method: 'POST', body: { ops: [taskOp(0, t.id, 'done', 'WRONG')] } }); assert.equal(r.status, 409);
  const j = await r.json(); assert.equal(j.conflicts[0].current, t.status);
  assert.equal((await data()).tasks[0].status, t.status);
});
test('parallel edit on another file is retried and both survive', async () => {
  const d = await data(); const t = d.tasks[0]; const rk = d.risks[0];
  git.state.onBeforeRef = () => git.external({ 'project-data/risks.json': JSON.stringify(d.risks.map((x) => x.id === rk.id ? { ...x, mitigation: 'Claude edit' } : x), null, 2) + '\n' });
  const r = await call('/api/changes', { method: 'POST', body: { ops: [taskOp(0, t.id, 'in_progress', t.status)] } }); assert.equal(r.status, 200);
  const f = git.files(); assert.equal(JSON.parse(f['project-data/risks.json']).find((x) => x.id === rk.id).mitigation, 'Claude edit');
  assert.equal(JSON.parse(f['project-data/tasks.json']).find((x) => x.id === t.id).status, 'in_progress');
});
test('parallel edit of the same field -> 409 and Claude value kept', async () => {
  const d = await data(); const t = d.tasks[0];
  git.state.onBeforeRef = () => git.external({ 'project-data/tasks.json': JSON.stringify(d.tasks.map((x) => x.id === t.id ? { ...x, status: 'blocked' } : x), null, 2) + '\n' });
  const r = await call('/api/changes', { method: 'POST', body: { ops: [taskOp(0, t.id, 'done', t.status)] } }); assert.equal(r.status, 409);
  assert.equal(JSON.parse(git.files()['project-data/tasks.json']).find((x) => x.id === t.id).status, 'blocked');
});
test('approval is stamped with the authenticated email; revert restores', async () => {
  const d = await data(); const dec = d.decisions.find((x) => x.status === 'pending');
  const r = await call('/api/changes', { method: 'POST', body: { ops: [{ type: 'set', collection: 'decisions', id: dec.id, path: 'status', previous: 'pending', value: 'approved' }] } }); assert.equal(r.status, 200);
  const a = (await data()).decisions.find((x) => x.id === dec.id); assert.equal(a.status, 'approved'); assert.equal(a.approved_by, ME); assert.ok(a.date);
  const ent = (await data()).activity[0];
  const rv = await call('/api/changes', { method: 'POST', body: { revert: ent.id } }); assert.equal(rv.status, 200);
  const b = (await data()).decisions.find((x) => x.id === dec.id); assert.equal(b.status, 'pending'); assert.ok(!b.approved_by);
  const ia = (await data()).ideas[0];
  assert.equal((await call('/api/changes', { method: 'POST', body: { ops: [{ type: 'set', collection: 'ideas', id: ia.id, path: 'decision.status', previous: ia.decision.status, value: 'approved' }] } })).status, 200);
  const ib = (await data()).ideas[0]; assert.equal(ib.decision.approved_by, ME); assert.equal(ib.review.advice, ia.review.advice);
});
test('create / note / delete / revert', async () => {
  const item = { id: 'K-900', title: 'חדש', status: 'todo', priority: 'P2', owner: 'user', description: 'x', features: [], issues: [], risks: [], decisions: [], depends_on: [], needs_decision: [], needs_device: false, can_defer: true };
  assert.equal((await call('/api/changes', { method: 'POST', body: { ops: [{ type: 'create', collection: 'tasks', item }] } })).status, 200);
  assert.equal((await call('/api/changes', { method: 'POST', body: { ops: [{ type: 'note', collection: 'tasks', id: 'K-900', text: 'הערה' }] } })).status, 200);
  let t = (await data()).tasks.find((x) => x.id === 'K-900'); assert.equal(t.notes[0].text, 'הערה'); assert.equal(t.notes[0].email, ME);
  assert.equal((await call('/api/changes', { method: 'POST', body: { ops: [{ type: 'delete', collection: 'tasks', id: 'K-900', previous: { ...item, notes: t.notes } }] } })).status, 200);
  assert.ok(!(await data()).tasks.find((x) => x.id === 'K-900'));
  const del = (await data()).activity[0];
  assert.equal((await call('/api/changes', { method: 'POST', body: { revert: del.id } })).status, 200);
  assert.ok((await data()).tasks.find((x) => x.id === 'K-900'));
  assert.equal((await call('/api/changes', { method: 'POST', body: { ops: [{ type: 'create', collection: 'tasks', item: { ...item, id: 'bad id' } }] } })).status, 400);
});
test('honesty rules: new idea must be pending, non-editable fields, enums, unimplemented verification', async () => {
  const d = await data();
  const bad = async (op) => (await call('/api/changes', { method: 'POST', body: { ops: [op] } })).status;
  assert.equal(await bad({ type: 'create', collection: 'ideas', item: { id: 'A-900', decision: { status: 'approved' } } }), 400);
  assert.equal(await bad({ type: 'set', collection: 'tasks', id: d.tasks[0].id, path: 'id', previous: d.tasks[0].id, value: 'K-X' }), 400);
  assert.equal(await bad({ type: 'set', collection: 'tasks', id: d.tasks[0].id, path: 'status', previous: d.tasks[0].status, value: 'bogus' }), 400);
  const f = d.features.find((x) => ['idea', 'research', 'designing'].includes(x.implementation.state));
  if (f) assert.equal(await bad({ type: 'set', collection: 'features', id: f.id, path: 'verification.achieved', previous: f.verification.achieved, value: ['unit_passed'] }), 400);
  assert.equal(await bad({ type: 'bogus', collection: 'tasks', id: 'K-001' }), 400);
});
test('real-device verification requires a real tested device record', async () => {
  const d = await data(); const f = d.features.find((x) => x.implementation.state === 'implemented');
  const r = await call('/api/changes', { method: 'POST', body: { ops: [{ type: 'set', collection: 'features', id: f.id, path: 'verification.achieved', previous: f.verification.achieved, value: [...f.verification.achieved, 'device_tested'] }] } });
  assert.equal(r.status, 400); assert.match((await r.json()).message, /real tested device/);
});
test('errors do not leak internals or token', async () => {
  const orig = git.fetch; globalThis.fetch = async (u, i) => { if (String(u).includes('api.github.com')) throw new Error('boom ghp_SECRET_TOKEN_VALUE'); return orig(u, i); };
  const r = await call('/api/data'); assert.equal(r.status, 502); const t = await r.text(); assert.ok(!t.includes('ghp_') && !t.includes('boom'));
});
test('export returns the backup of all files', async () => {
  const r = await call('/api/export'); assert.equal(r.status, 200); assert.match(r.headers.get('content-disposition'), /attachment/);
  const j = await r.json(); assert.ok(j.files['project-data/tasks.json']); assert.ok(!JSON.stringify(j).includes('ghp_'));
});
