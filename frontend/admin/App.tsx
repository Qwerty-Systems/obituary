import { useAuth0 } from '@auth0/auth0-react'
import { useEffect, useState } from 'react'
import { useAction, useApi, useLoad } from '../shared/api'
import type { Package } from '../shared/types'
import Settings from './Settings'

/** fullName -> Full name */
const label = (key: string) => key.replace(/([A-Z])/g, ' $1').replaceAll('_', ' ').toLowerCase().replace(/^./, (c) => c.toUpperCase())
const show = (key: string, v: Row[string] | undefined) =>
  ['createdAt', 'requestedAt'].includes(key) && v ? new Date(String(v)).toLocaleString() : String(v ?? '')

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
  const previewMatch = window.location.pathname.match(/^\/admin\/memorial-preview\/([^/]+)\/?/)
  if (previewMatch) return <AdminMemorialPreview id={previewMatch[1]} />
  const allowed = Object.keys(sections).filter((s) => role === 'SYSTEM_ADMIN' || sections[s].includes(role))
  if (role === 'SYSTEM_ADMIN') allowed.push('Settings')
  const [section, setSection] = useState(allowed[0])
  return (
    <>
      <header className="admin-page-heading">
        <div><p className="admin-kicker">PLATFORM MANAGEMENT</p><h1>Administration</h1></div>
        <p className="muted">Manage accounts, memorial content, payments, and platform settings.</p>
      </header>
      <div className="tabs admin-nav-tabs" aria-label="Administration sections">{allowed.map((s) => <button type="button" key={s} aria-pressed={s === section} className={s === section ? '' : 'ghost'} onClick={() => setSection(s)}>{s}</button>)}</div>
      {section === 'Overview' && <Overview onNavigate={setSection} />}
      {section === 'Settings' && <Settings />}
      {section === 'Users' && <Users role={role} />}
      {section === 'Memorials' && <MemorialManagement />}
      {section === 'Reports' && <Table path="/admin/reports" columns={['fullName', 'name', 'message', 'status']} actions={[
        ['Remove', (r) => [`/admin/reports/${r.id}/remove`, 'POST']],
        ['Dismiss', (r) => [`/admin/reports/${r.id}/dismiss`, 'POST']],
      ]} />}
      {section === 'Payments' && <Table path="/admin/payments" columns={['email', 'amountKes', 'listPriceKes', 'creditKes', 'status', 'receipt', 'createdAt']} actions={[
        ['Record reversal', (r) => confirm('Record this payment as reversed?') ? [`/admin/payments/${r.id}/reversed`, 'POST'] : null],
      ]} />}
      {section === 'Packages' && <Packages />}
      {section === 'Templates' && <NewTemplate />}
      {section === 'Audit' && <AuditLog />}
    </>
  )
}

function MemorialManagement() {
  const [view, setView] = useState<'memorials' | 'restorations'>('memorials')
  return (
    <>
      <div className="tabs" aria-label="Memorial management views">
        <button type="button" aria-pressed={view === 'memorials'} className={view === 'memorials' ? '' : 'ghost'}
          onClick={() => setView('memorials')}>Memorials</button>
        <button type="button" aria-pressed={view === 'restorations'} className={view === 'restorations' ? '' : 'ghost'}
          onClick={() => setView('restorations')}>Restoration requests</button>
      </div>
      {view === 'memorials' && <Table path="/admin/memorials" bulkDeletePath="/admin/memorials/bulk"
        columns={['fullName', 'ownerEmail', 'state', 'slug']} actions={[
          ['Preview', (r) => { window.open(`/admin/memorial-preview/${r.id}`, '_blank', 'noopener,noreferrer'); return null }],
          ['Suspend', (r) => { const reason = prompt('Reason for suspension'); return reason ? [`/admin/memorials/${r.id}/suspend`, 'POST', { reason }] : null }],
          ['Restore', (r) => [`/admin/memorials/${r.id}/restore`, 'POST']],
          ['Delete', (r) => confirm('Delete this memorial? This cannot be undone for drafts without payment history.') ? [`/admin/memorials/${r.id}`, 'DELETE'] : null],
        ]} />}
      {view === 'restorations' && <Table path="/admin/restore-requests"
        columns={['memorialName', 'ownerEmail', 'message', 'requestedAt']} actions={[
          ['Approve', (r) => { const note = prompt('Review note'); return note?.trim() ? [`/admin/restore-requests/${r.id}/approve`, 'POST', { note: note.trim() }] : null }],
          ['Reject', (r) => { const note = prompt('Reason for rejection'); return note?.trim() ? [`/admin/restore-requests/${r.id}/reject`, 'POST', { note: note.trim() }] : null }],
        ]} />}
    </>
  )
}

function AuditLog() {
  const { data, error } = useLoad<Array<{
    id: number
    actorId: string | null
    actorEmail: string | null
    actorRole: string | null
    action: string
    objectType: string
    objectId: string | null
    detail: string | null
    outcome: string
    sourceIp: string | null
    userAgent: string | null
    requestMethod: string | null
    requestPath: string | null
    requestId: string | null
    changes: string
    createdAt: string
  }>>('/admin/audit')
  const [query, setQuery] = useState('')
  const friendlyAction: Record<string, string> = {
    USER_CHANGE: 'Changed a user account', USER_DELETE: 'Disabled or purged a user',
    USER_INVITED: 'Invited a user', USER_ROLE_CHANGED: 'Changed application role',
    USER_STATUS_CHANGED: 'Changed sign-in status', AUTH0_PASSWORD_RESET_REQUESTED: 'Sent password-reset email',
    AUTH0_USER_DELETED: 'Deleted Auth0 identity',
    ADMIN_SUSPEND: 'Suspended a memorial', ADMIN_RESTORE: 'Restored a memorial',
    ADMIN_MEMORIAL_DELETE: 'Deleted a memorial', PACKAGE_CREATE: 'Created a package',
    PACKAGE_UPDATE: 'Updated a package', PACKAGE_DELETE: 'Deleted a package',
    TEMPLATE_CREATE: 'Created a template', TEMPLATE_UPDATE: 'Updated a template',
    TEMPLATE_DELETE: 'Deleted a template', SETTINGS_CHANGE: 'Changed platform settings',
    PAYMENT_REVERSED: 'Reversed a payment', REPORT_REMOVE: 'Removed reported content',
  }
  const rows = data?.filter((row) => [
    row.actorEmail, row.actorRole, row.action, row.objectType, row.objectId, row.detail, row.sourceIp, row.requestPath,
  ].some((value) => value?.toLowerCase().includes(query.toLowerCase())))
  return (
    <div className="card scroll">
      <h2>Audit history</h2>
      <p className="muted">Actor, target, request context, and recorded changes for significant actions.</p>
      <label>Search audit history<input type="search" value={query} onChange={(e) => setQuery(e.target.value)} /></label>
      {error && <p className="error">{error}</p>}
      {!data && !error && <p className="muted" role="status">Loading audit history…</p>}
      {rows?.length === 0 && <div className="admin-empty"><strong>{query ? 'No matching activity' : 'No audit activity yet'}</strong><p className="muted">{query ? 'Try another search term.' : 'Significant administrative actions will be recorded here.'}</p></div>}
      {rows && rows.length > 0 && <table>
        <thead><tr><th>When</th><th>Actor</th><th>Action / outcome</th><th>Target</th><th>Details</th><th>Request</th></tr></thead>
        <tbody>{rows?.map((row) => <tr key={row.id}>
          <td>{new Date(row.createdAt).toLocaleString()}</td>
          <td>{row.actorEmail || row.actorId || 'System'}<small>{row.actorRole}</small></td>
          <td><strong>{friendlyAction[row.action] ?? row.action.toLowerCase().replaceAll('_', ' ')}</strong>
            <small className={row.outcome === 'FAILURE' ? 'error' : 'muted'}>{row.outcome}</small></td>
          <td>{row.objectType}{row.objectId ? ` · ${row.objectId}` : ''}</td>
          <td>{row.detail || '—'}{row.changes && row.changes !== '{}' && <details><summary>Changes</summary><pre>{row.changes}</pre></details>}</td>
          <td><details><summary>{row.requestMethod || 'Request'} {row.requestPath || ''}</summary>
            <p>Source IP: {row.sourceIp || '—'}</p><p>Request ID: {row.requestId || '—'}</p>
            <p>User agent: {row.userAgent || '—'}</p>
          </details></td>
        </tr>)}</tbody>
      </table>}
    </div>
  )
}

type AdminAccount = { id: string; subject: string; email: string; fullName: string; role: string; status: string; createdAt: string }
type InviteResult = { id: string; email: string; role: string; passwordResetEmailSent: boolean; message: string }
const accountRoles = ['FAMILY', 'CONTENT_MODERATOR', 'SUPPORT_ADMIN', 'FINANCE_ADMIN', 'SYSTEM_ADMIN']

function Users({ role }: { role: string }) {
  const { data, error, reload } = useLoad<AdminAccount[]>('/admin/users')
  const { user: authUser } = useAuth0()
  const call = useApi()
  const action = useAction()
  const [query, setQuery] = useState('')
  const [roleDrafts, setRoleDrafts] = useState<Record<string, string>>({})
  const [invite, setInvite] = useState({ email: '', fullName: '', role: 'FAMILY' })
  const [inviteMessage, setInviteMessage] = useState('')
  const isSystemAdmin = role === 'SYSTEM_ADMIN'
  const rows = data?.filter((account) =>
    [account.email, account.fullName, account.role, account.status].some((value) => value.toLowerCase().includes(query.toLowerCase())))
  const totalCount = data?.length ?? 0
  const visibleCount = rows?.length ?? 0

  const updateAccount = (account: AdminAccount, changes: { role: string; status: string }, success: string) =>
    action.run(async () => {
      await call(`/admin/users/${account.id}`, 'PUT', changes)
      await reload()
      setRoleDrafts((current) => { const next = { ...current }; delete next[account.id]; return next })
    }, success)

  const sendPasswordReset = (account: AdminAccount) => {
    if (!confirm(`Send an Auth0 password-reset email to ${account.email}?`)) return
    void action.run(async () => {
      await call(`/admin/users/${account.id}/password-reset`, 'POST')
    }, 'Password-reset email requested from Auth0')
  }

  const deleteIdentity = (account: AdminAccount) => {
    if (!confirm(`Permanently delete ${account.email} from Auth0 and remove the local account and its owned memorial data? This cannot be undone.`)) return
    void action.run(async () => {
      await call(`/admin/users/${account.id}`, 'DELETE')
      await reload()
    }, 'Auth0 identity and local account deleted')
  }

  return (
    <section className="admin-users">
      <div className="card admin-invite-card">
        <div className="admin-section-heading">
          <div>
            <p className="admin-kicker">ACCOUNT PROVISIONING</p>
            <h2>Invite a user</h2>
            <p className="muted">Send Auth0 verification and password setup emails. {isSystemAdmin ? 'Choose their application role.' : 'New users receive the Family role.'}</p>
          </div>
          <span className="admin-invite-mark" aria-hidden="true">+</span>
        </div>
        <form className="admin-invite-form" onSubmit={(e) => {
          e.preventDefault()
          setInviteMessage('')
          void action.run(async () => {
            const result = await call<InviteResult>('/admin/users', 'POST', invite)
            setInviteMessage(result.message)
            setInvite({ email: '', fullName: '', role: 'FAMILY' })
            await reload()
          }, 'Invitation created')
        }}>
          <label>Email address<input required type="email" autoComplete="email" placeholder="name@example.com" value={invite.email} onChange={(e) => setInvite({ ...invite, email: e.target.value })} /></label>
          <label>Full name<input required autoComplete="name" placeholder="First and last name" value={invite.fullName} onChange={(e) => setInvite({ ...invite, fullName: e.target.value })} /></label>
          {isSystemAdmin && <label>Application role<select value={invite.role} onChange={(e) => setInvite({ ...invite, role: e.target.value })}>
            {accountRoles.map((item) => <option key={item} value={item}>{item}</option>)}
          </select></label>}
          <button className="admin-invite-submit" disabled={action.busy}>{action.busy ? 'Sending invite…' : 'Send invite'}</button>
        </form>
        {inviteMessage && <p className="admin-invite-result" role="status">{inviteMessage}</p>}
      </div>
      <div className="card scroll admin-users-panel">
        <div className="admin-users-toolbar">
          <div>
            <p className="admin-kicker">DIRECTORY</p>
            <h2>User accounts</h2>
            <p className="muted">Manage application access and Auth0 sign-in for each account.</p>
          </div>
          <div className="admin-users-search">
            <label htmlFor="admin-user-search">Search accounts</label>
            <input id="admin-user-search" type="search" placeholder="Name, email, role or status" value={query} onChange={(e) => setQuery(e.target.value)} />
            <span className="admin-user-count" aria-live="polite">{visibleCount} of {totalCount} {totalCount === 1 ? 'account' : 'accounts'}</span>
          </div>
        </div>
        {error && <p className="error">{error}</p>}
        {!data && !error && <p className="admin-users-empty muted" role="status">Loading accounts…</p>}
        {data?.length === 0 && <p className="admin-users-empty muted">No accounts yet. Send an invite to get started.</p>}
        {data && data.length > 0 && visibleCount === 0 && <p className="admin-users-empty muted">No accounts match <strong>{query}</strong>. Try another name, email, role or status.</p>}
        {action.notice}
        <table>
          <thead><tr><th>User</th><th>Application role</th><th>Access</th><th>Joined</th><th>Actions</th></tr></thead>
          <tbody>{rows?.map((account) => {
            const roleValue = roleDrafts[account.id] ?? account.role
            const isSelf = account.subject === authUser?.sub
            const canManageAccount = isSystemAdmin || account.role === 'FAMILY'
            const initials = account.fullName.trim().split(/\s+/).slice(0, 2).map((part) => part[0]).join('').toUpperCase()
            return <tr className={isSelf ? 'admin-user-self-row' : undefined} key={account.id}>
              <td><div className="admin-user-identity">
                <span className="admin-user-avatar" aria-hidden="true">{initials || 'U'}</span>
                <span className="admin-user-name">
                  <strong>{account.fullName || 'Unnamed user'}</strong>
                  <a href={`mailto:${account.email}`}>{account.email}</a>
                  {isSelf && <span className="admin-self-label">Your account</span>}
                </span>
              </div></td>
              <td>{isSystemAdmin
                ? <><select aria-label={`Application role for ${account.fullName}`} value={roleValue} disabled={action.busy || isSelf} onChange={(e) => setRoleDrafts({ ...roleDrafts, [account.id]: e.target.value })}>
                    {accountRoles.map((item) => <option key={item} value={item}>{item}</option>)}
                  </select>
                  {roleValue !== account.role && <button className="ghost admin-save-role" disabled={action.busy || isSelf} onClick={() => void updateAccount(account, { role: roleValue, status: account.status }, 'Application role updated')}>Save role</button>}
                </>
                : <span className="admin-role-value">{account.role.replaceAll('_', ' ')}</span>}</td>
              <td><span className={`admin-access-status ${account.status.toLowerCase()}`}>{account.status === 'ACTIVE' ? 'Active' : 'Suspended'}</span></td>
              <td>{new Date(account.createdAt).toLocaleDateString()}</td>
              <td className="admin-user-actions">
                <div className="admin-user-action-list">
                  <button className="ghost" disabled={action.busy || isSelf || !canManageAccount} title={isSelf ? 'You cannot block your own account' : !canManageAccount ? 'Only a System Admin can manage privileged accounts' : undefined} onClick={() => void updateAccount(account, {
                    role: account.role, status: account.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE',
                  }, account.status === 'ACTIVE' ? 'User blocked in Auth0' : 'User unblocked in Auth0')}>
                    {account.status === 'ACTIVE' ? 'Block' : 'Unblock'}
                  </button>
                  <button className="ghost" disabled={action.busy || !canManageAccount} title={!canManageAccount ? 'Only a System Admin can manage privileged accounts' : undefined} onClick={() => sendPasswordReset(account)}>Reset password</button>
                  {isSystemAdmin && <button className="danger" disabled={action.busy || isSelf} title={isSelf ? 'You cannot delete your own account' : undefined} onClick={() => deleteIdentity(account)}>Delete identity</button>}
                </div>
              </td>
            </tr>
          })}</tbody>
        </table>
      </div>
    </section>
  )
}

type Preview = {
  id: string
  fullName: string
  bornOn: string | null
  diedOn: string | null
  accent: string
  font: string
  layout: string
  state: string
  preservation: string
  visibility: string
  slug: string | null
  sections: Record<string, string>
  media: { id: string; kind: string; caption: string; description: string; album: string; cover: boolean }[]
}

function AdminMemorialPreview({ id }: { id: string }) {
  const { data, error, reload } = useLoad<Preview>(`/admin/memorials/${id}/preview`)
  const call = useApi()
  const action = useAction()
  const [mediaUrls, setMediaUrls] = useState<Record<string, string>>({})
  useEffect(() => {
    if (!data) return
    let cancelled = false
    const created: string[] = []
    data.media.forEach((item) => {
      void call<Blob>(`/admin/memorials/${id}/preview/media/${item.id}`).then((blob) => {
        if (cancelled) return
        const url = URL.createObjectURL(blob)
        created.push(url)
        setMediaUrls((current) => ({ ...current, [item.id]: url }))
      }).catch(() => {})
    })
    return () => { cancelled = true; created.forEach((url) => URL.revokeObjectURL(url)) }
  }, [call, data, id])
  if (error) return <main className="app-main"><p className="error">{error}</p></main>
  if (!data) return <main className="app-main"><p className="muted">Loading memorial preview…</p></main>
  const sectionTitles: Record<string, string> = {
    BIOGRAPHY: 'Biography', FAMILY: 'Family', EDUCATION: 'Education', CAREER: 'Career',
    MILESTONES: 'Milestones', FUNERAL: 'Funeral arrangements', REMEMBRANCE: 'Remembrance',
  }
  return (
    <main className="app-main admin-preview">
      <div className="admin-preview-bar">
        <a href="/admin">← Back to administration</a>
        <span className={`badge ${data.state.toLowerCase()}`}>{data.state}</span>
        <span className="muted">{data.visibility}</span>
        {action.notice}
      </div>
      <article className="card admin-preview-page" style={{ '--preview-accent': data.accent, fontFamily: data.font === 'serif' ? 'Georgia, serif' : 'Inter, sans-serif' } as React.CSSProperties}>
        <header>
          <p className="muted">Memorial preview</p>
          <h1>{data.fullName}</h1>
          <p>{data.bornOn ?? '?'} — {data.diedOn ?? '?'}</p>
        </header>
        {Object.entries(data.sections).map(([kind, text]) => text && (
          <section key={kind}><h2>{sectionTitles[kind] ?? kind}</h2><p style={{ whiteSpace: 'pre-wrap' }}>{text}</p></section>
        ))}
        {data.media.length > 0 && (
          <section><h2>Memories</h2><div className="admin-preview-media">
            {data.media.map((item) => (
              <figure key={item.id}>
                {mediaUrls[item.id] && (item.kind === 'PHOTO'
                  ? <img src={mediaUrls[item.id]} alt={item.caption} />
                  : <video src={mediaUrls[item.id]} controls />)}
                <figcaption>{item.caption}{item.album ? ` · ${item.album}` : ''}</figcaption>
                <button type="button" className="danger" disabled={action.busy} onClick={() => {
                  const reason = prompt('Reason for removing this media item')
                  if (!reason?.trim()) return
                  if (!confirm('Permanently remove this media item from the memorial?')) return
                  void action.run(async () => {
                    await call(`/admin/memorials/${id}/media/${item.id}`, 'DELETE', { reason: reason.trim() })
                    await reload()
                  }, 'Media item removed')
                }}>Remove media</button>
              </figure>
            ))}
          </div></section>
        )}
      </article>
    </main>
  )
}

function Overview({ onNavigate }: { onNavigate: (section: string) => void }) {
  const { data, error } = useLoad<Record<string, number>>('/admin/stats')
  const destinations: Record<string, string> = {
    users: 'Users', memorials: 'Memorials', published: 'Memorials', archived: 'Memorials', pending: 'Memorials', expired: 'Memorials',
    transactions: 'Payments', failed_transactions: 'Payments', revenue_kes: 'Payments', active_subscriptions: 'Packages',
    reviews: 'Reports', storage_bytes: 'Memorials',
  }
  return (
    <>
      <section className="admin-overview">
        <header className="admin-section-heading">
          <div><p className="admin-kicker">AT A GLANCE</p><h2>Platform overview</h2></div>
          <p className="muted">Current totals and shortcuts to the related administration sections.</p>
        </header>
        {error && <p className="error">{error}</p>}
        {!data && !error && <p className="muted" role="status">Loading platform overview…</p>}
        {data && (Object.keys(data).length === 0
          ? <div className="admin-empty"><strong>No overview data available</strong><p className="muted">Statistics will appear when platform activity is recorded.</p></div>
          : <div className="grid">{Object.entries(data).map(([k, v]) => (
            <button type="button" className="card overview-card" key={k} onClick={() => destinations[k] && onNavigate(destinations[k])}>
              <p className="muted">{label(k)}</p><h2>{v.toLocaleString()}</h2>
              {destinations[k] && <small>Open {destinations[k]} →</small>}
            </button>
          ))}</div>)}
      </section>
      <Analytics />
    </>
  )
}

function Analytics() {
  const today = new Date().toISOString().slice(0, 10)
  const monthAgo = new Date(Date.now() - 30 * 24 * 60 * 60 * 1000).toISOString().slice(0, 10)
  const [from, setFrom] = useState(monthAgo)
  const [to, setTo] = useState(today)
  const [range, setRange] = useState({ from: monthAgo, to: today })
  const { data, error } = useLoad<Record<string, number | string>>(
    `/admin/reporting?from=${encodeURIComponent(range.from)}&to=${encodeURIComponent(range.to)}`,
  )
  const values = data && Object.fromEntries(Object.entries(data).filter(([key]) => key !== 'from' && key !== 'to'))
  return (
    <section className="card">
      <header className="account-section-heading">
        <div><p className="admin-kicker">PERIOD REPORT</p><h2>Platform analytics</h2></div>
        <button type="button" className="ghost" disabled={!values} onClick={() => exportCsv('platform-report', Object.keys(values ?? {}), [{ ...values }])}>Export CSV</button>
      </header>
      <form className="inline-actions" onSubmit={(e) => { e.preventDefault(); setRange({ from, to }) }}>
        <label>From<input type="date" required value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>To<input type="date" required value={to} onChange={(e) => setTo(e.target.value)} /></label>
        <button>Apply dates</button>
      </form>
      <p className="muted">Period: {data?.from ?? range.from} through {data?.to ?? range.to}. Storage is the current total, not a historical snapshot.</p>
      {error && <p className="error">{error}</p>}
      {!data && !error && <p className="muted" role="status">Loading report…</p>}
      {values && <div className="grid">
        {Object.entries(values).map(([key, value]) => (
          <div className="card overview-card" key={key}><p className="muted">{label(key)}</p><h2>{Number(value).toLocaleString()}</h2></div>
        ))}
      </div>}
    </section>
  )
}

type Action = [string, (row: Row) => [string, string, unknown?] | null]

function Table({ path, columns, actions, bulkDeletePath }: { path: string; columns: string[]; actions: Action[]; bulkDeletePath?: string }) {
  const { data, error, reload } = useLoad<Row[]>(path)
  const call = useApi()
  const action = useAction()
  const [query, setQuery] = useState('')
  const [selected, setSelected] = useState<Set<string>>(new Set())
  const rows = data?.filter((row) => columns.some((c) => show(c, row[c]).toLowerCase().includes(query.toLowerCase())))
  const visibleIds = rows?.map((row) => row.id) ?? []
  const allVisibleSelected = visibleIds.length > 0 && visibleIds.every((id) => selected.has(id))
  const toggleAll = () => setSelected((current) => {
    const next = new Set(current)
    if (allVisibleSelected) visibleIds.forEach((id) => next.delete(id))
    else visibleIds.forEach((id) => next.add(id))
    return next
  })
  const bulkDelete = () => {
    if (!bulkDeletePath || selected.size === 0) return
    if (!confirm(`Delete or disable ${selected.size} selected record(s)?`)) return
    void action.run(async () => {
      await call(bulkDeletePath, 'DELETE', { ids: Array.from(selected) })
      setSelected(new Set())
      await reload()
    }, `${selected.size} selected record(s) processed`)
  }
  return (
    <div className="card scroll">
      <div className="table-toolbar">
        <label>Search this list<input type="search" value={query} onChange={(e) => setQuery(e.target.value)} /></label>
        <div className="inline-actions">
          <button className="ghost" disabled={!rows?.length} onClick={() => exportCsv(path.split('/').pop() ?? 'report', columns, rows ?? [])}>Export CSV</button>
          {bulkDeletePath && <button className="danger" disabled={action.busy || selected.size === 0} onClick={bulkDelete}>Delete selected ({selected.size})</button>}
        </div>
      </div>
      {error && <p className="error">{error}</p>}
      {!data && !error && <p className="muted" role="status">Loading records…</p>}
      {rows?.length === 0 && <div className="admin-empty"><strong>{query ? 'No matching records' : 'No records yet'}</strong><p className="muted">{query ? 'Try another search term.' : 'Records will appear here when available.'}</p></div>}
      {action.notice}
      {rows && rows.length > 0 && <table>
        <thead><tr>
          {bulkDeletePath && <th><input type="checkbox" aria-label="Select all visible rows" checked={allVisibleSelected} onChange={toggleAll} /></th>}
          {columns.map((c) => <th key={c}>{label(c)}</th>)}<th />
        </tr></thead>
        <tbody>{rows?.map((row) => (
          <tr key={row.id}>
            {bulkDeletePath && <td><input type="checkbox" aria-label={`Select ${row.id}`} checked={selected.has(row.id)} onChange={() => setSelected((current) => {
              const next = new Set(current)
              if (next.has(row.id)) next.delete(row.id); else next.add(row.id)
              return next
            })} /></td>}
            {columns.map((c) => <td key={c}>{show(c, row[c])}</td>)}
            <td>{actions.map(([label, build]) => (
              <button key={label} className="ghost" disabled={action.busy} onClick={() => {
                const request = build(row)
                if (request) void action.run(async () => { await call(request[0], request[1], request[2]); await reload() }, 'Done')
              }}>{label}</button>
            ))}</td>
          </tr>
        ))}</tbody>
      </table>}
    </div>
  )
}

function Packages() {
  const { data, error, reload } = useLoad<Package[]>('/packages')
  const call = useApi()
  const action = useAction()
  const [creating, setCreating] = useState(false)
  const [selected, setSelected] = useState<Set<string>>(new Set())
  const [form, setForm] = useState({ name: '', description: '', priceKes: 0, templateTier: 1, maxPhotos: 0, maxVideos: 0, storageMb: 0, accessDays: 30, archiveDays: 0, kind: 'PUBLICATION', active: true })
  const create = (e: React.FormEvent) => {
    e.preventDefault()
    void action.run(async () => { await call('/admin/packages', 'POST', form); setCreating(false); setForm({ name: '', description: '', priceKes: 0, templateTier: 1, maxPhotos: 0, maxVideos: 0, storageMb: 0, accessDays: 30, archiveDays: 0, kind: 'PUBLICATION', active: true }); await reload() }, 'Package created')
  }
  return <>
    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '1rem' }}>
      <h2>Packages</h2>
      <button type="button" aria-expanded={creating} onClick={() => setCreating((v) => !v)}>{creating ? 'Cancel' : 'New package'}</button>
    </div>
    {creating && <form className="card" onSubmit={create}>
      <label>Package name<input required value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></label>
      <label>Description<textarea required rows={3} value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} /><small>Shown to families so they know what this package includes.</small></label>
      {([
        ['priceKes', 'Price (KES)', 'Amount charged for this package.'],
        ['templateTier', 'Template level', 'Highest template level available: 1 Basic, 2 Standard, 3 Premium.'],
        ['maxPhotos', 'Photo limit', 'Maximum photos allowed on the memorial.'],
        ['maxVideos', 'Video limit', 'Maximum videos allowed on the memorial.'],
        ['storageMb', 'Storage (MB)', 'Maximum combined uploaded media storage.'],
        ['accessDays', 'Public access (days)', 'How many days the public page remains accessible.'],
        ['archiveDays', 'Archive period (days)', 'How long preserved/archive content is retained.'],
      ] as const).map(([key, title, help]) => <label key={key}>{title}<input type="number" min={0} value={form[key]} onChange={(e) => setForm({ ...form, [key]: Number(e.target.value) })} /><small>{help}</small></label>)}
      <label>Kind<select value={form.kind} onChange={(e) => setForm({ ...form, kind: e.target.value })}><option>PUBLICATION</option><option>ARCHIVE</option></select></label>
      <label className="check"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />Active</label>
      {action.notice}<button disabled={action.busy}>Create package</button>
    </form>}
    <div className="bulk-actions">
      <button className="ghost" disabled={selected.size === 0} onClick={() => {
        if (!confirm(`Delete ${selected.size} selected package(s)?`)) return
        void action.run(async () => { await call('/admin/packages/bulk', 'DELETE', { ids: Array.from(selected) }); setSelected(new Set()); await reload() }, 'Selected packages processed')
      }}>Delete selected ({selected.size})</button>
    </div>
    {error && <p className="error">{error}</p>}
    {!data && !error && <p className="muted" role="status">Loading packages…</p>}
    {data?.length === 0 && <div className="admin-empty"><strong>No packages configured</strong><p className="muted">Create a package to define what families can purchase.</p></div>}
    {data && data.length > 0 && <div className="grid">{data.map((p) => (
      <div className="selectable-card" key={p.id}>
        <label className="card-select"><input type="checkbox" checked={selected.has(p.id)} onChange={() => setSelected((current) => {
          const next = new Set(current); if (next.has(p.id)) next.delete(p.id); else next.add(p.id); return next
        })} /> Select</label>
        <PackageForm pkg={p} reload={reload} />
      </div>
    ))}</div>}
  </>
}

function PackageForm({ pkg, reload }: { pkg: Package; reload: () => Promise<void> }) {
  const call = useApi()
  const action = useAction()
  const [form, setForm] = useState({ ...pkg, description: pkg.description ?? '', active: pkg.active })
  const numbers = [
    ['priceKes', 'Price (KES)', 'Amount charged.'],
    ['maxPhotos', 'Photo limit', 'Maximum photos.'],
    ['maxVideos', 'Video limit', 'Maximum videos.'],
    ['storageMb', 'Storage (MB)', 'Maximum uploaded media.'],
    ['accessDays', 'Public access (days)', 'Public page duration.'],
    ['archiveDays', 'Archive period (days)', 'Preservation duration.'],
  ] as const
  return (
    <form className="card" onSubmit={(e) => { e.preventDefault(); void action.run(async () => { await call(`/admin/packages/${pkg.id}`, 'POST', form); await reload() }, 'Saved') }}>
      <label>Package name<input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} /></label>
      <label>Description<textarea rows={3} value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} /><small>Shown to families.</small></label>
      {numbers.map(([key, title, help]) => <label key={key}>{title}<input type="number" min={0} value={form[key]} onChange={(e) => setForm({ ...form, [key]: Number(e.target.value) })} /><small>{help}</small></label>)}
      <label><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />On sale</label>
      {action.notice}
      <button disabled={action.busy}>Save</button>
      {confirmDeleteButton('package', async () => {
        await call(`/admin/packages/${pkg.id}`, 'DELETE')
        await reload()
      }, action)}
    </form>
  )
}

function confirmDeleteButton(entity: string, remove: () => Promise<void>, action: ReturnType<typeof useAction>) {
  return <button type="button" className="ghost" disabled={action.busy} onClick={() => {
    if (confirm(`Delete this ${entity}?`)) void action.run(remove)
  }}>Delete</button>
}

type AdminTemplate = { id: string; name: string; category: string; layout: string; accent: string; font: string; tier: number; active: boolean }

const layouts = ['classic', 'gallery', 'minimal', 'editorial', 'botanical', 'modern', 'heritage', 'celestial']

function NewTemplate() {
  const templates = useLoad<AdminTemplate[]>('/admin/templates')
  const [selected, setSelected] = useState<AdminTemplate | null>(null)
  const [bulkSelected, setBulkSelected] = useState<Set<string>>(new Set())
  const call = useApi()
  const action = useAction()
  return (
    <div className="template-admin">
      <div className="template-list card">
        <div style={{ display: 'flex', justifyContent: 'space-between', gap: '1rem', alignItems: 'center' }}>
          <h2>Templates</h2>
          <button onClick={() => setSelected({ id: '', name: '', category: '', layout: 'classic', accent: '#5b4b3a', font: 'serif', tier: 1, active: true })}>New template</button>
        </div>
        {templates.error && <p className="error">{templates.error}</p>}
        {!templates.data && !templates.error && <p className="muted" role="status">Loading templates…</p>}
        {templates.data?.length === 0 && <div className="admin-empty"><strong>No templates yet</strong><p className="muted">Create a template to make a design available to families.</p></div>}
        <div className="bulk-actions">
          <button className="ghost" disabled={bulkSelected.size === 0} onClick={() => {
            if (!confirm(`Delete ${bulkSelected.size} selected template(s)?`)) return
            void action.run(async () => { await call('/admin/templates/bulk', 'DELETE', { ids: Array.from(bulkSelected) }); setBulkSelected(new Set()); await templates.reload() }, 'Selected templates processed')
          }}>Delete selected ({bulkSelected.size})</button>
        </div>
        {templates.data && templates.data.length > 0 && <div className="template-cards">
          {templates.data.map((template) => (
            <div className="template-card-wrap" key={template.id}>
              <label className="card-select"><input type="checkbox" checked={bulkSelected.has(template.id)} onChange={() => setBulkSelected((current) => {
                const next = new Set(current); if (next.has(template.id)) next.delete(template.id); else next.add(template.id); return next
              })} /> Select</label>
              <button type="button" className={`template-card ${selected?.id === template.id ? 'active' : ''}`} onClick={() => setSelected(template)}>
                <span className="template-preview" style={{ '--template-accent': template.accent } as React.CSSProperties}>
                  <i /><i /><i />
                </span>
                <span><strong>{template.name}</strong><small>{template.category} · {template.layout} · level {template.tier}</small></span>
                <span className={`badge ${template.active ? 'published' : ''}`}>{template.active ? 'Active' : 'Hidden'}</span>
              </button>
            </div>
          ))}
        </div>}
      </div>
      {selected && <TemplateEditor key={selected.id || 'new'} template={selected} onSaved={async () => { await templates.reload(); setSelected(null) }} />}
    </div>
  )
}

function TemplateEditor({ template, onSaved }: { template: AdminTemplate; onSaved: () => Promise<void> }) {
  const call = useApi()
  const action = useAction()
  const [form, setForm] = useState(template)
  useEffect(() => setForm(template), [template])
  const set = (key: keyof AdminTemplate, value: string | number | boolean) => setForm({ ...form, [key]: value })
  return (
    <form className="card template-editor" onSubmit={(e) => {
      e.preventDefault()
      void action.run(async () => {
        await call(template.id ? `/admin/templates/${template.id}` : '/admin/templates', template.id ? 'PUT' : 'POST', form)
        await onSaved()
      }, template.id ? 'Template updated' : 'Template published')
    }}>
      <p className="muted">{template.id ? 'Edit template' : 'Create template'}</p>
      <h2>{form.name || 'Untitled template'}</h2>
      <div className={`template-live-preview layout-${form.layout}`} style={{ '--template-accent': form.accent, fontFamily: form.font === 'serif' ? 'Georgia, serif' : 'Inter, sans-serif' } as React.CSSProperties}>
        <div className="template-live-cover" />
        <div>
          <p className="muted">In loving memory of</p>
          <h3>{form.name || 'Template name'}</h3>
          <p>1948 — 2026</p>
          <p className="muted">A short example life story appears here so administrators can judge the overall layout.</p>
        </div>
      </div>
      <label>Name<input required value={form.name} onChange={(e) => set('name', e.target.value)} /></label>
      <label>Category<input required value={form.category} onChange={(e) => set('category', e.target.value)} /></label>
      <label>Layout<select value={form.layout} onChange={(e) => set('layout', e.target.value)}>{layouts.map((layout) => <option key={layout} value={layout}>{layout}</option>)}</select></label>
      <label>Accent<input type="color" value={form.accent} onChange={(e) => set('accent', e.target.value)} /></label>
      <label>Font<select value={form.font} onChange={(e) => set('font', e.target.value)}><option value="serif">Serif</option><option value="sans">Sans</option></select></label>
      <label>Package level (1 to 3)<input type="number" min={1} max={3} value={form.tier} onChange={(e) => set('tier', Number(e.target.value))} /></label>
      <label className="check"><input type="checkbox" checked={form.active} onChange={(e) => set('active', e.target.checked)} />Active</label>
      {action.notice}
      <button disabled={action.busy}>{template.id ? 'Save changes' : 'Publish template'}</button>
      {template.id && confirmDeleteButton('template', async () => {
        await call(`/admin/templates/${template.id}`, 'DELETE')
        await onSaved()
      }, action)}
    </form>
  )
}
