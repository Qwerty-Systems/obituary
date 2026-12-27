import { useState } from 'react'
import { useAction, useApi, useLoad } from '../shared/api'
import type { Package } from '../shared/types'
import Settings from './Settings'

/** fullName -> Full name */
const label = (key: string) => key.replace(/([A-Z])/g, ' $1').replaceAll('_', ' ').toLowerCase().replace(/^./, (c) => c.toUpperCase())
const show = (key: string, v: Row[string] | undefined) =>
  key === 'createdAt' && v ? new Date(String(v)).toLocaleString() : String(v ?? '')

/** Saves the rows on screen as a spreadsheet file. */
function exportCsv(name: string, columns: string[], rows: Record<string, unknown>[]) {
  // A leading quote stops spreadsheet programs from running a value as a formula.
  const cell = (v: unknown) => `"${String(v ?? '').replace(/^[=+\-@\t\r]/, "'$&").replaceAll('"', '""')}"`
  const text = [columns.map(label), ...rows.map((r) => columns.map((c) => r[c]))].map((line) => line.map(cell).join(',')).join('\r\n')
  const url = URL.createObjectURL(new Blob(['\ufeff' + text], { type: 'text/csv' }))
  Object.assign(document.createElement('a'), { href: url, download: `${name}.csv` }).click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

type Row = Record<string, string | number | boolean | null> & { id: string }

/** Which roles see which section. The API enforces the same rules. */
const sections: Record<string, string[]> = {
  Overview: ['CONTENT_MODERATOR', 'SUPPORT_ADMIN', 'FINANCE_ADMIN'],
  Users: ['SUPPORT_ADMIN'],
  Memorials: ['CONTENT_MODERATOR'],
  Reports: ['CONTENT_MODERATOR'],
  Payments: ['FINANCE_ADMIN'],
  Packages: [],
  Templates: [],
  Audit: [],
}

export default function Admin({ role }: { role: string }) {
  const allowed = Object.keys(sections).filter((s) => role === 'SYSTEM_ADMIN' || sections[s].includes(role))
  if (role === 'SYSTEM_ADMIN') allowed.push('Settings')
  const [section, setSection] = useState(allowed[0])
  return (
    <>
      <h1>Administration</h1>
      <div className="tabs">{allowed.map((s) => <button key={s} className={s === section ? '' : 'ghost'} onClick={() => setSection(s)}>{s}</button>)}</div>
      {section === 'Overview' && <Overview />}
      {section === 'Settings' && <Settings />}
      {section === 'Users' && <Table path="/admin/users" columns={['email', 'fullName', 'role', 'status']} actions={[
        ['Suspend', (r) => [`/admin/users/${r.id}`, 'PUT', { status: 'SUSPENDED' }]],
        ['Activate', (r) => [`/admin/users/${r.id}`, 'PUT', { status: 'ACTIVE' }]],
      ]} />}
      {section === 'Memorials' && <Table path="/admin/memorials" columns={['fullName', 'ownerEmail', 'state', 'slug']} actions={[
        ['Suspend', (r) => { const reason = prompt('Reason for suspension'); return reason ? [`/admin/memorials/${r.id}/suspend`, 'POST', { reason }] : null }],
        ['Restore', (r) => [`/admin/memorials/${r.id}/restore`, 'POST']],
      ]} />}
      {section === 'Reports' && <Table path="/admin/reports" columns={['fullName', 'name', 'message', 'status']} actions={[
        ['Remove', (r) => [`/admin/reports/${r.id}/remove`, 'POST']],
        ['Dismiss', (r) => [`/admin/reports/${r.id}/dismiss`, 'POST']],
      ]} />}
      {section === 'Payments' && <Table path="/admin/payments" columns={['email', 'amountKes', 'status', 'receipt', 'createdAt']} actions={[
        ['Record reversal', (r) => confirm('Record this payment as reversed?') ? [`/admin/payments/${r.id}/reversed`, 'POST'] : null],
      ]} />}
      {section === 'Packages' && <Packages />}
      {section === 'Templates' && <NewTemplate />}
      {section === 'Audit' && <Table path="/admin/audit" columns={['createdAt', 'action', 'objectType', 'objectId', 'detail']} actions={[]} />}
    </>
  )
}

function Overview() {
  const { data, error } = useLoad<Record<string, number>>('/admin/stats')
  if (error) return <p className="error">{error}</p>
  return <div className="grid">{Object.entries(data ?? {}).map(([k, v]) => (
    <div className="card" key={k}><p className="muted">{label(k)}</p><h2>{v.toLocaleString()}</h2></div>
  ))}</div>
}

type Action = [string, (row: Row) => [string, string, unknown?] | null]

function Table({ path, columns, actions }: { path: string; columns: string[]; actions: Action[] }) {
  const { data, error, reload } = useLoad<Row[]>(path)
  const call = useApi()
  const action = useAction()
  const [query, setQuery] = useState('')
  const rows = data?.filter((row) => columns.some((c) => show(c, row[c]).toLowerCase().includes(query.toLowerCase())))
  return (
    <div className="card scroll">
      <label>Search this list<input type="search" value={query} onChange={(e) => setQuery(e.target.value)} /></label>
      <button className="ghost" disabled={!rows?.length} onClick={() => exportCsv(path.split('/').pop() ?? 'report', columns, rows ?? [])}>Export CSV</button>
      {!data && !error && <p className="muted">Loading…</p>}
      {rows?.length === 0 && <p className="muted">Nothing to show.</p>}
      {error && <p className="error">{error}</p>}
      {action.notice}
      <table>
        <thead><tr>{columns.map((c) => <th key={c}>{label(c)}</th>)}<th /></tr></thead>
        <tbody>{rows?.map((row) => (
          <tr key={row.id}>
            {columns.map((c) => <td key={c}>{show(c, row[c])}</td>)}
            <td>{actions.map(([label, build]) => (
              <button key={label} className="ghost" disabled={action.busy} onClick={() => {
                const request = build(row)
                if (request) void action.run(async () => { await call(request[0], request[1], request[2]); await reload() }, 'Done')
              }}>{label}</button>
            ))}</td>
          </tr>
        ))}</tbody>
      </table>
    </div>
  )
}

function Packages() {
  const { data, reload } = useLoad<Package[]>('/packages')
  return <div className="grid">{data?.map((p) => <PackageForm key={p.id} pkg={p} reload={reload} />)}</div>
}

function PackageForm({ pkg, reload }: { pkg: Package; reload: () => Promise<void> }) {
  const call = useApi()
  const action = useAction()
  const [form, setForm] = useState({ ...pkg, active: true })
  const numbers = ['priceKes', 'maxPhotos', 'maxVideos', 'storageMb', 'accessDays', 'archiveDays'] as const
  return (
    <form className="card" onSubmit={(e) => { e.preventDefault(); void action.run(async () => { await call(`/admin/packages/${pkg.id}`, 'POST', form); await reload() }, 'Saved') }}>
      <label>Name<input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></label>
      {numbers.map((n) => <label key={n}>{label(n)}<input type="number" min={0} value={form[n]} onChange={(e) => setForm({ ...form, [n]: Number(e.target.value) })} /></label>)}
      <label><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />On sale</label>
      {action.notice}
      <button disabled={action.busy}>Save</button>
    </form>
  )
}

function NewTemplate() {
  const call = useApi()
  const action = useAction()
  const [form, setForm] = useState({ name: '', category: '', layout: 'classic', accent: '#5b4b3a', font: 'serif', tier: 1, active: true })
  return (
    <form className="card" onSubmit={(e) => { e.preventDefault(); void action.run(() => call('/admin/templates', 'POST', form), 'Template published') }}>
      <h3>New template</h3>
      <label>Name<input required value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></label>
      <label>Category<input required value={form.category} onChange={(e) => setForm({ ...form, category: e.target.value })} /></label>
      <label>Layout<select value={form.layout} onChange={(e) => setForm({ ...form, layout: e.target.value })}><option>classic</option><option>gallery</option><option>minimal</option></select></label>
      <label>Accent<input type="color" value={form.accent} onChange={(e) => setForm({ ...form, accent: e.target.value })} /></label>
      <label>Font<select value={form.font} onChange={(e) => setForm({ ...form, font: e.target.value })}><option>serif</option><option>sans</option></select></label>
      <label>Package level (1 to 3)<input type="number" min={1} max={3} value={form.tier} onChange={(e) => setForm({ ...form, tier: Number(e.target.value) })} /></label>
      {action.notice}
      <button disabled={action.busy}>Publish template</button>
    </form>
  )
}
