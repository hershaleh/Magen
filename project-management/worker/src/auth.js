// Verifies the Cloudflare Access JWT (RS256) on EVERY request. Fail closed: any problem => no access.
const enc = new TextEncoder();
const b64u = (s) => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(s.length / 4) * 4, '=')), (c) => c.charCodeAt(0));
const jwksCache = { at: 0, keys: null };

async function getKeys(env, force) {
  if (!force && jwksCache.keys && Date.now() - jwksCache.at < 3600_000) return jwksCache.keys;
  const r = await fetch(`https://${env.CF_ACCESS_TEAM_DOMAIN}/cdn-cgi/access/certs`);
  if (!r.ok) throw new Error('jwks fetch failed');
  const j = await r.json();
  jwksCache.keys = j.keys || []; jwksCache.at = Date.now();
  return jwksCache.keys;
}

export function resetAuthCache() { jwksCache.keys = null; jwksCache.at = 0; }

/** @returns {Promise<{email:string}>} or throws an Error whose message is a short reason (never shown to the client). */
export async function authenticate(request, env) {
  if (!env.CF_ACCESS_TEAM_DOMAIN || !env.CF_ACCESS_AUD || !env.ALLOWED_EMAILS) throw new Error('access not configured');
  const token = request.headers.get('Cf-Access-Jwt-Assertion');
  if (!token) throw new Error('no token');
  const parts = token.split('.');
  if (parts.length !== 3) throw new Error('malformed');
  let header, payload;
  try { header = JSON.parse(new TextDecoder().decode(b64u(parts[0]))); payload = JSON.parse(new TextDecoder().decode(b64u(parts[1]))); } catch { throw new Error('malformed'); }
  if (header.alg !== 'RS256' || !header.kid) throw new Error('bad alg');
  let keys = await getKeys(env, false);
  let jwk = keys.find((k) => k.kid === header.kid);
  if (!jwk) { keys = await getKeys(env, true); jwk = keys.find((k) => k.kid === header.kid); }
  if (!jwk) throw new Error('unknown kid');
  const key = await crypto.subtle.importKey('jwk', jwk, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify']);
  const ok = await crypto.subtle.verify('RSASSA-PKCS1-v1_5', key, b64u(parts[2]), enc.encode(parts[0] + '.' + parts[1]));
  if (!ok) throw new Error('bad signature');
  const now = Math.floor(Date.now() / 1000);
  if (typeof payload.exp !== 'number' || payload.exp < now) throw new Error('expired');
  if (typeof payload.nbf === 'number' && payload.nbf > now + 60) throw new Error('not yet valid');
  const aud = Array.isArray(payload.aud) ? payload.aud : [payload.aud];
  if (!aud.includes(env.CF_ACCESS_AUD)) throw new Error('bad aud');
  if (payload.iss !== `https://${env.CF_ACCESS_TEAM_DOMAIN}`) throw new Error('bad iss');
  const email = String(payload.email || '').toLowerCase();
  const allowed = env.ALLOWED_EMAILS.split(',').map((s) => s.trim().toLowerCase()).filter(Boolean);
  if (!email || !allowed.includes(email)) throw new Error('not allowed');
  return { email };
}
