// Applies edit operations to the data files with optimistic concurrency + the same honesty rules as validate.py (subset).
export const COLLECTIONS = { features: 'features', tasks: 'tasks', ideas: 'ideas', decisions: 'decisions', risks: 'risks', devices: 'devices', tests: 'tests', sources: 'sources', roadmap: 'roadmap', components: 'components', 'work-order': 'work-order' };
const PREFIX = { features: 'F', tasks: 'K', ideas: 'A', decisions: 'D', risks: 'R', devices: 'DV', tests: 'TS', sources: 'S', roadmap: 'M', components: 'C', 'work-order': 'WO' };
// Which fields a person may edit through the UI. Everything else (ids, links to code, generated data) is read-only here.
const EDITABLE = {
  features: [/^name$/, /^purpose$/, /^priority$/, /^class$/, /^implementation\.state$/, /^verification\.(achieved|flags|not_verified|evidence)$/, /^acceptance$/],
  tasks: [/^title$/, /^description$/, /^status$/, /^priority$/, /^owner$/, /^awaiting$/, /^can_defer$/, /^needs_device$/, /^needs_decision$/, /^depends_on$/],
  ideas: [/^decision\.status$/, /^decision\.note$/, /^review\.(category|importance|complexity|risk)$/],
  decisions: [/^status$/, /^decision$/, /^rationale$/, /^question$/],
  risks: [/^status$/, /^severity$/, /^likelihood$/, /^mitigation$/, /^description$/],
  devices: [/^name$/, /^tested_on$/, /^features_tested$/, /^known_issues$/, /^still_required$/, /^model$/, /^android$/, /^vendor$/],
  tests: [/^results$/, /^limits$/],
  sources: [/^note$/],
  roadmap: [/^state$/, /^name$/, /^date$/, /^note$/],
  components: [/^limits$/],
  'work-order': [],
};
const ENUM_FIELDS = {
  features: { 'implementation.state': 'implementation', class: 'idea_class', priority: 'priority' },
  tasks: { status: 'task_status', priority: 'priority' },
  decisions: { status: 'decision_status' },
  risks: { status: 'risk_status', severity: 'severity', likelihood: 'likelihood' },
  ideas: { 'decision.status': 'decision_status' },
  devices: {},
};
const keysOf = (e) => (Array.isArray(e) ? e : Object.keys(e));
export class ConflictError extends Error { constructor(conflicts) { super('conflict'); this.conflicts = conflicts; this.status = 409; } }
export class ValidationError extends Error { constructor(msg) { super(msg); this.status = 400; } }
const eq = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const clone = (x) => JSON.parse(JSON.stringify(x));
function getPath(o, p) { return p.split('.').reduce((a, k) => (a == null ? undefined : a[k]), o); }
function setPath(o, p, v) { const ks = p.split('.'); let c = o; for (const k of ks.slice(0, -1)) { if (c[k] == null || typeof c[k] !== 'object') c[k] = {}; c = c[k]; } if (v === undefined) delete c[ks[ks.length - 1]]; else c[ks[ks.length - 1]] = v; }
const today = () => new Date().toISOString().slice(0, 10);

/** data: {collection: array, enums: object}. Works on a clone; returns {data, entries, changed}. */
export function applyOps(dataIn, ops, actor) {
  if (!Array.isArray(ops) || !ops.length || ops.length > 50) throw new ValidationError('ops must be 1..50');
  const data = clone(dataIn); const conflicts = []; const entries = []; const changed = new Set();
  const at = new Date().toISOString();
  for (const op of ops) {
    const col = op.collection;
    if (!COLLECTIONS[col] || !Array.isArray(data[col])) throw new ValidationError('unknown collection');
    const arr = data[col];
    const base = { at, actor: actor.kind, email: actor.email, collection: col, type: op.type, item: op.id || op.item?.id };
    if (op.type === 'create') {
      const it = op.item; if (!it || typeof it !== 'object') throw new ValidationError('item required');
      if (!new RegExp(`^${PREFIX[col]}-[A-Za-z0-9-]+$`).test(String(it.id))) throw new ValidationError('bad id');
      if (arr.some((x) => x.id === it.id)) throw new ConflictError([{ op, reason: 'exists', current: arr.find((x) => x.id === it.id) }]);
      if (col === 'ideas' && it.decision?.status && it.decision.status !== 'pending') throw new ValidationError('new idea must be pending');
      if (col === 'decisions' && it.status === 'approved') throw new ValidationError('create decisions as pending, then approve');
      arr.push(it); entries.push({ ...base, value: it }); changed.add(col);
    } else if (op.type === 'delete') {
      const i = arr.findIndex((x) => x.id === op.id); if (i < 0) { conflicts.push({ op, reason: 'missing' }); continue; }
      if (!eq(arr[i], op.previous)) { conflicts.push({ op, reason: 'changed', current: arr[i] }); continue; }
      const [rm] = arr.splice(i, 1); entries.push({ ...base, previous: rm }); changed.add(col);
    } else if (op.type === 'set') {
      const it = arr.find((x) => x.id === op.id); if (!it) { conflicts.push({ op, reason: 'missing' }); continue; }
      if (!(EDITABLE[col] || []).some((re) => re.test(op.path))) throw new ValidationError(`field not editable: ${col}.${op.path}`);
      const cur = getPath(it, op.path);
      if (!eq(cur, op.previous)) { conflicts.push({ op, reason: 'changed', current: cur }); continue; }
      const en = (ENUM_FIELDS[col] || {})[op.path];
      if (en && !keysOf(dataIn.enums[en]).includes(op.value)) throw new ValidationError(`value not allowed for ${op.path}`);
      if (op.path === 'verification.achieved') for (const v of op.value) if (!keysOf(dataIn.enums.verification).includes(v)) throw new ValidationError('bad verification level');
      setPath(it, op.path, op.value);
      // Approvals are always attributed to the authenticated person and stamped.
      if (col === 'decisions' && op.path === 'status') { if (['approved', 'rejected'].includes(op.value)) { it.approved_by = actor.email; it.date = today(); } else { it.approved_by = null; } }
      if (col === 'ideas' && op.path === 'decision.status') { const d = ['approved', 'rejected'].includes(op.value); it.decision.approved_by = d ? actor.email : null; it.decision.date = d ? today() : null; }
      entries.push({ ...base, field: op.path, previous: op.previous, value: op.value }); changed.add(col);
    } else if (op.type === 'note') {
      const it = arr.find((x) => x.id === op.id); if (!it) { conflicts.push({ op, reason: 'missing' }); continue; }
      const text = String(op.text || '').trim(); if (!text || text.length > 4000) throw new ValidationError('note text 1..4000');
      const note = { id: 'N-' + at.replace(/\D/g, '').slice(0, 14) + '-' + Math.random().toString(36).slice(2, 6), by: actor.kind, email: actor.email, at, text };
      (it.notes = it.notes || []).push(note); entries.push({ ...base, field: 'notes', value: note }); changed.add(col);
    } else if (op.type === 'delete_note') {
      const it = arr.find((x) => x.id === op.id); const n = it?.notes?.find((x) => x.id === op.note_id);
      if (!n) { conflicts.push({ op, reason: 'missing' }); continue; }
      it.notes = it.notes.filter((x) => x.id !== op.note_id); entries.push({ ...base, field: 'notes', previous: n }); changed.add(col);
    } else throw new ValidationError('unknown op type');
  }
  if (conflicts.length) throw new ConflictError(conflicts);
  validateAll(data, [...changed]);
  return { data, entries, changed: [...changed] };
}

function validateAll(data, changed) {
  for (const col of changed) { const ids = new Set(); for (const it of data[col]) { if (ids.has(it.id)) throw new ValidationError('duplicate id ' + it.id); ids.add(it.id); } }
  const real = new Set((data.devices || []).filter((d) => d.kind === 'real' && d.tested_on).map((d) => d.id));
  const emu = new Set((data.devices || []).filter((d) => d.kind === 'emulator').map((d) => d.id));
  for (const f of data.features || []) {
    const a = f.verification?.achieved || [];
    if ((a.includes('device_tested') || a.includes('multi_device_verified')) && !(data.devices || []).some((d) => real.has(d.id) && (d.features_tested || []).includes(f.id))) throw new ValidationError(`${f.id}: device verification requires a real tested device in devices (honesty rule)`);
    if (a.includes('emulator_tested') && !(data.devices || []).some((d) => emu.has(d.id) && (d.features_tested || []).includes(f.id))) throw new ValidationError(`${f.id}: emulator_tested requires an emulator record`);
    if (['idea', 'research', 'designing'].includes(f.implementation?.state) && a.some((x) => x !== 'not_tested')) throw new ValidationError(`${f.id}: verification on an unimplemented feature`);
  }
  for (const d of data.decisions || []) if (d.status === 'approved' && !d.approved_by) throw new ValidationError(`${d.id}: approved without approver`);
}

/** Inverse operations of a logged entry (undo). The current value must still equal the logged new value, otherwise a conflict is raised. */
export function inverseOps(entry) {
  const c = entry.collection;
  if (entry.type === 'set') return [{ type: 'set', collection: c, id: entry.item, path: entry.field, previous: entry.value, value: entry.previous }];
  if (entry.type === 'create') return [{ type: 'delete', collection: c, id: entry.item, previous: entry.value }];
  if (entry.type === 'delete') return [{ type: 'create', collection: c, item: entry.previous }];
  if (entry.type === 'note') return [{ type: 'delete_note', collection: c, id: entry.item, note_id: entry.value.id }];
  throw new ValidationError('entry cannot be reverted');
}
