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
  return (
    <>
      <h1>Account</h1>
      <form className="card" onSubmit={(e) => { e.preventDefault(); void action.run(async () => { await call('/me', 'PUT', { fullName, mobile }); onSaved() }, 'Saved') }}>
        <p className="muted">{me.email}</p>
        <label>Full name<input required value={fullName} onChange={(e) => setName(e.target.value)} /></label>
        <label>Mobile number<input value={mobile} onChange={(e) => setMobile(e.target.value)} /></label>
        {action.notice}
        <button disabled={action.busy}>Save</button>
      </form>
      <h2>Notifications</h2>
      {notices.data?.length === 0 && <p className="muted">Nothing yet.</p>}
      {notices.data?.map((n) => (
        <div className="card" key={n.id}>
          <strong>{n.subject}</strong>
          <p>{n.body}</p>
          {n.status !== 'READ' && <button className="ghost" onClick={() => action.run(async () => { await call(`/me/notifications/${n.id}/read`, 'POST'); await notices.reload() })}>Mark as read</button>}
        </div>
      ))}
      <h2>Payments</h2>
      <div className="card scroll">
        <table>
          <thead><tr><th>Date</th><th>Amount</th><th>Status</th><th>Receipt</th></tr></thead>
          <tbody>{payments.data?.map((p) => <tr key={p.id}><td>{new Date(p.createdAt).toLocaleString()}</td><td>KES {p.amountKes}</td><td>{p.status}</td><td>{p.receipt}</td></tr>)}</tbody>
        </table>
      </div>
    </>
  )
}
