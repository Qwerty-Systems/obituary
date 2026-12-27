import { useEffect, useState } from 'react'
import { useAction, useApi, useLoad } from '../shared/api'

type Values = { expiryReminderDays: number; archiveReminderDays: number; smsEnabled: boolean; paystackEnabled: boolean }

export default function Settings() {
  const { data, error } = useLoad<Values>('/admin/settings')
  const call = useApi()
  const action = useAction()
  const [form, setForm] = useState<Values>()
  useEffect(() => setForm(data), [data])
  if (error) return <p className="error">{error}</p>
  if (!form) return <p className="muted">Loading…</p>
  return (
    <div className="card">
      <h2>Reminders and messages</h2>
      <label>Remind families this many days before public access ends
        <input type="number" min={1} max={90} value={form.expiryReminderDays} onChange={(e) => setForm({ ...form, expiryReminderDays: Number(e.target.value) })} />
      </label>
      <label>Remind families this many days before an archive period ends
        <input type="number" min={1} max={180} value={form.archiveReminderDays} onChange={(e) => setForm({ ...form, archiveReminderDays: Number(e.target.value) })} />
      </label>
      <label className="check"><input type="checkbox" checked={form.smsEnabled} onChange={(e) => setForm({ ...form, smsEnabled: e.target.checked })} /> Also send important notices by SMS</label>
      <label className="check"><input type="checkbox" checked={form.paystackEnabled} onChange={(e) => setForm({ ...form, paystackEnabled: e.target.checked })} /> Offer bank and card payments (needs the Paystack key on the server)</label>
      <p className="muted">How long memorials stay public or archived is set per package, under Packages.</p>
      <button disabled={action.busy} onClick={() => void action.run(() => call('/admin/settings', 'PUT', form), 'Saved')}>Save</button>
      {action.notice}
    </div>
  )
}
