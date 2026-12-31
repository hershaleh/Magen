// Minimal GitHub Git Data API client (atomic commits, fast-forward only: never force-pushes).
function toB64(str) { const u = new TextEncoder().encode(str); let bin = ''; for (let i = 0; i < u.length; i += 8192) bin += String.fromCharCode(...u.subarray(i, i + 8192)); return btoa(bin); }
export class GitHub {
  constructor(repo, token, branch) { this.repo = repo; this.token = token; this.branch = branch; }
  async api(method, path, body) {
    const r = await fetch(`https://api.github.com/repos/${this.repo}${path}`, {
      method, headers: { Authorization: `Bearer ${this.token}`, Accept: 'application/vnd.github+json', 'User-Agent': 'magen-pm', 'X-GitHub-Api-Version': '2022-11-28', ...(body ? { 'Content-Type': 'application/json' } : {}) },
      body: body ? JSON.stringify(body) : undefined });
    const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch {}
    if (!r.ok) { const e = new Error(`github ${method} ${path} -> ${r.status}`); e.status = r.status; throw e; }
    return json;
  }
  async head() { const ref = await this.api('GET', `/git/ref/heads/${this.branch}`); return ref.object.sha; }
  async snapshot(headSha) {
    const commit = await this.api('GET', `/git/commits/${headSha}`);
    const tree = await this.api('GET', `/git/trees/${commit.tree.sha}?recursive=1`);
    return { treeSha: commit.tree.sha, entries: tree.tree.filter((t) => t.type === 'blob') };
  }
  async blob(sha) {
    const b = await this.api('GET', `/git/blobs/${sha}`);
    return new TextDecoder().decode(Uint8Array.from(atob(b.content.replace(/\n/g, '')), (c) => c.charCodeAt(0)));
  }
  /** files: {path: string|null(delete)} on top of baseHead. Throws status 409 if the branch moved meanwhile. */
  async commit(baseHead, baseTree, files, message, author) {
    const entries = [];
    for (const [path, content] of Object.entries(files)) {
      if (content === null) entries.push({ path, mode: '100644', type: 'blob', sha: null });
      else { const b = await this.api('POST', '/git/blobs', { content: toB64(content), encoding: 'base64' }); entries.push({ path, mode: '100644', type: 'blob', sha: b.sha }); }
    }
    const tree = await this.api('POST', '/git/trees', { base_tree: baseTree, tree: entries });
    const c = await this.api('POST', '/git/commits', { message, tree: tree.sha, parents: [baseHead], author: { ...author, date: new Date().toISOString() } });
    try { await this.api('PATCH', `/git/refs/heads/${this.branch}`, { sha: c.sha, force: false }); }
    catch (e) { if (e.status === 422 || e.status === 409) { const x = new Error('branch moved'); x.status = 409; throw x; } throw e; }
    return c.sha;
  }
}
