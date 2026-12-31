// In-memory stand-ins for the GitHub Git Data API and Cloudflare Access (JWKS). Test-only.
import { createHash } from 'node:crypto';
export const TEAM = 'team.cloudflareaccess.com', AUD = 'aud-123', ME = 'owner@example.com';
const b64u = (b) => Buffer.from(b).toString('base64url');
export async function setupKeys() {
  const kp = await crypto.subtle.generateKey({ name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' }, true, ['sign', 'verify']);
  const jwk = { ...(await crypto.subtle.exportKey('jwk', kp.publicKey)), kid: 'k1', alg: 'RS256', use: 'sig' };
  return { priv: kp.privateKey, jwk };
}
export async function jwt(keys, over = {}, kid = 'k1', signWith) {
  const now = Math.floor(Date.now() / 1000);
  const pl = { aud: [AUD], iss: `https://${TEAM}`, email: ME, exp: now + 600, iat: now, ...over };
  const head = b64u(JSON.stringify({ alg: 'RS256', kid })); const body = b64u(JSON.stringify(pl));
  const sig = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', signWith || keys.priv, new TextEncoder().encode(head + '.' + body));
  return `${head}.${body}.${b64u(new Uint8Array(sig))}`;
}
const sha = (s) => createHash('sha1').update(s).digest('hex');
/** files: {path: text}. Returns {fetch, state, githubCalls, external(fn), onBeforeRef(fn)}. */
export function makeGit(files, keys, branch = 'main') {
  const st = { blobs: {}, trees: {}, commits: {}, ref: null, githubCalls: 0, onBeforeRef: null };
  const mk = (map) => { const t = {}; for (const [p, c] of Object.entries(map)) { const s = sha('b' + c); st.blobs[s] = c; t[p] = s; } return t; };
  const mkTree = (m) => { const id = sha('t' + JSON.stringify(m)); st.trees[id] = m; return id; };
  const mkCommit = (tree, parents, message) => { const id = sha('c' + tree + parents + message + Math.random()); st.commits[id] = { tree, parents, message }; return id; };
  st.ref = mkCommit(mkTree(mk(files)), [], 'init');
  const json = (o, s = 200) => new Response(JSON.stringify(o), { status: s, headers: { 'Content-Type': 'application/json' } });
  const realFetch = globalThis.fetch;
  async function fake(input, init = {}) {
    const url = new URL(typeof input === 'string' ? input : input.url); const method = (init.method || 'GET').toUpperCase();
    if (url.host === TEAM) return json({ keys: [keys.jwk] });
    if (url.host !== 'api.github.com') throw new Error('unexpected fetch ' + url.host);
    st.githubCalls++;
    if (!/^Bearer .+/.test(init.headers?.Authorization || '')) return json({ message: 'auth' }, 401);
    const p = url.pathname.replace(/^\/repos\/[^/]+\/[^/]+/, ''); const body = init.body ? JSON.parse(init.body) : null;
    let m;
    if (method === 'GET' && p === `/git/ref/heads/${branch}`) return json({ object: { sha: st.ref } });
    if (method === 'GET' && (m = p.match(/^\/git\/commits\/(\w+)$/))) return st.commits[m[1]] ? json({ tree: { sha: st.commits[m[1]].tree } }) : json({}, 404);
    if (method === 'GET' && (m = p.match(/^\/git\/trees\/(\w+)$/))) return json({ tree: Object.entries(st.trees[m[1]]).map(([path, s]) => ({ path, type: 'blob', sha: s })) });
    if (method === 'GET' && (m = p.match(/^\/git\/blobs\/(\w+)$/))) return json({ content: Buffer.from(st.blobs[m[1]]).toString('base64') });
    if (method === 'POST' && p === '/git/blobs') { const c = Buffer.from(body.content, 'base64').toString(); const s = sha('b' + c); st.blobs[s] = c; return json({ sha: s }, 201); }
    if (method === 'POST' && p === '/git/trees') { const t = { ...st.trees[body.base_tree] }; for (const e of body.tree) { if (e.sha === null) delete t[e.path]; else t[e.path] = e.sha; } return json({ sha: mkTree(t) }, 201); }
    if (method === 'POST' && p === '/git/commits') return json({ sha: mkCommit(body.tree, body.parents, body.message) }, 201);
    if (method === 'PATCH' && p === `/git/refs/heads/${branch}`) {
      if (st.onBeforeRef) { const f = st.onBeforeRef; st.onBeforeRef = null; f(); }
      if (body.force) throw new Error('force push attempted');
      if (!st.commits[body.sha].parents.includes(st.ref)) return json({ message: 'not fast forward' }, 422);
      st.ref = body.sha; return json({ ok: 1 });
    }
    return json({ message: 'nf ' + method + p }, 404);
  }
  const files_ = () => { const t = st.trees[st.commits[st.ref].tree]; return Object.fromEntries(Object.entries(t).map(([p, s]) => [p, st.blobs[s]])); };
  // a commit made by someone else (e.g. Claude) directly on the branch
  const external = (changes, msg = 'external') => { const t = { ...st.trees[st.commits[st.ref].tree] }; for (const [p, c] of Object.entries(changes)) { const s = sha('b' + c); st.blobs[s] = c; t[p] = s; } st.ref = mkCommit(mkTree(t), [st.ref], msg); };
  return { fetch: fake, state: st, files: files_, external, install() { globalThis.fetch = fake; }, restore() { globalThis.fetch = realFetch; } };
}
