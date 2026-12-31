// Test harness: real Worker + real built assets, in-memory GitHub seeded from project-data, Access simulated by a cookie.
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path';
import worker from '../src/index.js';
import { TEAM, AUD, ME, setupKeys, jwt, makeGit } from './fakegit.mjs';
const ROOT = path.resolve(import.meta.dirname, '../../../project-data'); const ASSETS = path.resolve(import.meta.dirname, '../assets');
const seed = {}; for (const n of fs.readdirSync(ROOT)) if (n.endsWith('.json')) seed['project-data/' + n] = fs.readFileSync(path.join(ROOT, n), 'utf8');
for (const n of fs.readdirSync(path.join(ROOT, 'generated'))) seed['project-data/generated/' + n] = fs.readFileSync(path.join(ROOT, 'generated', n), 'utf8');
const keys = await setupKeys(); const git = makeGit(seed, keys); git.install();
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css' };
const env = { DATA_REPO: 'o/magen-pm-data', DATA_BRANCH: 'main', CODE_REPO: 'hershaleh/Magen', GITHUB_TOKEN: 'ghp_TEST_ONLY_FAKE', CF_ACCESS_TEAM_DOMAIN: TEAM, CF_ACCESS_AUD: AUD, ALLOWED_EMAILS: ME,
  ASSETS: { fetch: async (req) => { let p = new URL(req.url).pathname; if (p === '/') p = '/index.html'; const f = path.join(ASSETS, path.normalize(p)); if (!f.startsWith(ASSETS) || !fs.existsSync(f)) return new Response('nf', { status: 404 }); return new Response(fs.readFileSync(f), { headers: { 'Content-Type': MIME[path.extname(f)] || 'application/octet-stream' } }); } } };
const srv = http.createServer(async (req, res) => {
  const chunks = []; for await (const c of req) chunks.push(c); const body = Buffer.concat(chunks);
  const u = new URL(req.url, 'http://x');
  if (u.pathname === '/__test/external' && req.method === 'POST') { git.external(JSON.parse(body.toString())); res.end('ok'); return; }
  if (u.pathname === '/__test/read') { res.setHeader('Content-Type', 'application/json'); res.end(JSON.stringify(git.files())); return; }
  const h = new Headers(); for (const [k, v] of Object.entries(req.headers)) if (k !== 'cf-access-jwt-assertion') h.set(k, String(v));
  if ((req.headers.cookie || '').includes('sim_access=1')) h.set('Cf-Access-Jwt-Assertion', await jwt(keys));   // stand-in for Cloudflare Access
  const r = await worker.fetch(new Request('http://' + req.headers.host + req.url, { method: req.method, headers: h, body: ['GET', 'HEAD'].includes(req.method) ? undefined : body }), env);
  res.writeHead(r.status, Object.fromEntries(r.headers)); res.end(Buffer.from(await r.arrayBuffer()));
});
srv.listen(+process.argv[2] || 8799, '127.0.0.1', () => console.log('READY'));
