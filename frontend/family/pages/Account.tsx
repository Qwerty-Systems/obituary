import { useState } from 'react'
import { useAction, useApi, useLoad } from '../../shared/api'
import type { Me, Payment } from '../../shared/types'

type Notice = { id: string; subject: string; body: string; status: string; createdAt: string }

export default function Account({ me, onSaved }: { me: Me; onSaved: () => void }) {
  const call = useApi()
  const action = useAction()
  const notices = useLoad<Notice[]>('/me/notifications')
  const payments = useLoad<Payment[]>('/payments')
  const [fullName, setName] = useState(me.fullName)
  const [mobile, setMobile] = useState(me.mobile ?? '')
  const [section, setSection] = useState<'Profile' | 'Notifications' | 'Payments'>('Profile')
  const unreadCount = notices.data?.filter((n) => n.status !== 'READ').length ?? 0
  const profileChanged = fullName !== me.fullName || mobile !== (me.mobile ?? '')
  return (
    <section className="account-page">
      <header className="account-heading">
        <p className="page-kicker">YOUR SPACE</p>
        <h1>Account</h1>
        <p className="muted">Manage your profile, notifications, and payment history.</p>
      </header>
      <div className="pills account-tabs" aria-label="Account sections">
        {(['Profile', 'Notifications', 'Payments'] as const).map((item) => (
          <button type="button" key={item} className={`pill ${section === item ? 'active' : ''}`} aria-pressed={section === item} onClick={() => setSection(item)}>
            {item}{item === 'Notifications' && unreadCount > 0 && <span className="pill-count">{unreadCount}</span>}
          </button>
        ))}
      </div>
      {section === 'Profile' && <form className="card account-panel account-profile" onSubmit={(e) => { e.preventDefault(); void action.run(async () => { await call('/me', 'PUT', { fullName, mobile }); onSaved() }, 'Profile saved') }}>
        <div className="account-profile-heading">
          <span className="account-avatar" aria-hidden="true">{fullName.trim().split(/\s+/).slice(0, 2).map((part) => part[0]).join('').toUpperCase() || 'U'}</span>
          <div><h2>Profile details</h2><p className="muted">Signed in as <strong>{me.email}</strong></p></div>
        </div>
        <div className="account-form-fields">
          <label>Full name<input required maxLength={300} autoComplete="name" value={fullName} onChange={(e) => setName(e.target.value)} /></label>
          <label>Mobile number <span className="muted">(optional)</span><input type="tel" inputMode="tel" autoComplete="tel" value={mobile} onChange={(e) => setMobile(e.target.value)} placeholder="+254 7XX XXX XXX" /></label>
        </div>
        {action.notice}
        <div className="account-form-footer">
          <p className="muted">Your email is managed securely by Auth0.</p>
          <button disabled={action.busy || !profileChanged}>{action.busy ? 'Saving…' : 'Save changes'}</button>
        </div>
      </form>}
      {section === 'Notifications' && <>
        <div className="account-section-heading"><div><p className="page-kicker">ACTIVITY</p><h2>Notifications</h2></div><p className="muted">{unreadCount} unread</p></div>
        {notices.error && <p className="error">{notices.error}</p>}
        {!notices.data && !notices.error && <p className="muted" role="status">Loading notifications…</p>}
        {notices.data?.length === 0 && <div className="account-empty"><span aria-hidden="true">✓</span><h3>You're all caught up</h3><p className="muted">New account and memorial updates will appear here.</p></div>}
        {notices.data?.map((n) => (
          <article className={`card account-notice ${n.status !== 'READ' ? 'unread' : ''}`} key={n.id}>
            <div className="account-notice-heading"><strong>{n.subject}</strong><span className={`account-notice-status ${n.status.toLowerCase()}`}>{n.status === 'READ' ? 'Read' : 'New'}</span></div>
            <p>{n.body}</p>
            <div className="account-notice-footer">
              <time className="muted" dateTime={n.createdAt}>{new Date(n.createdAt).toLocaleString()}</time>
              {n.status !== 'READ' && <button type="button" className="ghost" disabled={action.busy} onClick={() => void action.run(async () => { await call(`/me/notifications/${n.id}/read`, 'POST'); await notices.reload() }, 'Marked as read')}>Mark as read</button>}
            </div>
          </article>
        ))}
        {action.notice}
      </>}
      {section === 'Payments' && <>
        <div className="account-section-heading"><div><p className="page-kicker">TRANSACTIONS</p><h2>Payment history</h2></div><p className="muted">{payments.data?.length ?? 0} records</p></div>
        {payments.error && <p className="error">{payments.error}</p>}
        {!payments.data && !payments.error && <p className="muted" role="status">Loading payment history…</p>}
        {payments.data?.length === 0 && <div className="account-empty"><span aria-hidden="true">KES</span><h3>No payments yet</h3><p className="muted">When you purchase a memorial package, the receipt will be listed here.</p></div>}
        {payments.data && payments.data.length > 0 && <div className="card scroll account-payment-table">
          <table>
            <thead><tr><th>Date</th><th>Amount</th><th>Package credit</th><th>Status</th><th>Receipt</th></tr></thead>
            <tbody>{payments.data.map((p) => <tr key={p.id}>
              <td><time dateTime={p.createdAt}>{new Date(p.createdAt).toLocaleString()}</time></td>
              <td><strong>KES {p.amountKes.toLocaleString()}</strong></td>
              <td>{p.creditKes ? `KES ${p.creditKes.toLocaleString()}` : '—'}</td>
              <td><span className={`payment-status ${p.status.toLowerCase()}`}>{p.status.toLowerCase().replaceAll('_', ' ')}</span></td>
              <td>{p.receipt || '—'}</td>
            </tr>)}</tbody>
          </table>
        </div>}
      </>}
    </section>
  )
}
