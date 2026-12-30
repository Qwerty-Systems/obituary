import { useEffect, useState } from 'react'
import { useAction, useApi, useLoad } from '../shared/api'

type Values = {
  expiryReminderDays: number
  archiveReminderDays: number
  smsEnabled: boolean
  paystackEnabled: boolean
  retentionDays: number
  archiveRestoreMode: 'ADMIN_APPROVAL' | 'IMMEDIATE'
}
type NotificationTemplate = {
  event: string
  name: string
  subject: string
  body: string
  smsBody: string
  emailEnabled: boolean
  inAppEnabled: boolean
  smsEnabled: boolean
}
type Tab = 'Reminders' | 'Messages' | 'Archives' | 'Payments'

export default function Settings() {
  const { data, error, reload } = useLoad<Values>('/admin/settings')
  const call = useApi()
  const action = useAction()
  const [form, setForm] = useState<Values>()
  const [tab, setTab] = useState<Tab>('Reminders')
  useEffect(() => setForm(data), [data])
  if (error) return <p className="error">{error}</p>
  if (!form || !data) return <p className="muted" role="status">Loading platform settings…</p>

  const changed = form.expiryReminderDays !== data.expiryReminderDays
    || form.archiveReminderDays !== data.archiveReminderDays
    || form.smsEnabled !== data.smsEnabled
    || form.paystackEnabled !== data.paystackEnabled
    || form.retentionDays !== data.retentionDays
    || form.archiveRestoreMode !== data.archiveRestoreMode

  return (
    <section className="settings-page">
      <header className="settings-page-heading">
        <div><p className="admin-kicker">PLATFORM CONFIGURATION</p><h2>Settings</h2></div>
        <p className="muted">Configure family reminders, delivery channels, and available checkout options.</p>
      </header>
      <div className="pills settings-tabs" aria-label="Settings sections">
        {(['Reminders', 'Messages', 'Archives', 'Payments'] as const).map((item) => <button type="button" key={item} aria-pressed={tab === item} className={`pill ${tab === item ? 'active' : ''}`} onClick={() => setTab(item)}>{item}</button>)}
      </div>
      <form className="card settings-panel" onSubmit={(e) => {
        e.preventDefault()
        if (!changed) return
        void action.run(async () => { await call('/admin/settings', 'PUT', form); await reload() }, 'Settings saved')
      }}>
        <div className="settings-panel-heading">
          <div>
            <p className="page-kicker">{tab === 'Reminders' ? 'AUTOMATED COMMUNICATIONS' : tab === 'Messages' ? 'DELIVERY CHANNELS' : tab === 'Archives' ? 'RETENTION AND RECOVERY' : 'CHECKOUT'}</p>
            <h2>{tab === 'Reminders' ? 'Expiry reminders' : tab === 'Messages' ? 'Message delivery' : tab === 'Archives' ? 'Archive policy' : 'Payment options'}</h2>
          </div>
          <span className={`settings-change-state ${changed ? 'changed' : ''}`}>{changed ? 'Unsaved changes' : 'All changes saved'}</span>
        </div>
        {tab === 'Reminders' && <>
          <p className="muted">Choose when families are notified before their memorial access or archive period ends.</p>
          <label>Days before public access ends
            <input type="number" min={1} max={90} step={1} required value={form.expiryReminderDays} onChange={(e) => setForm({ ...form, expiryReminderDays: Number(e.target.value) })} />
            <small>Families receive a reminder this many days before public access expires (1–90 days).</small>
          </label>
          <label>Days before archive period ends
            <input type="number" min={1} max={180} step={1} required value={form.archiveReminderDays} onChange={(e) => setForm({ ...form, archiveReminderDays: Number(e.target.value) })} />
            <small>Families receive a reminder before preservation or archive retention expires (1–180 days).</small>
          </label>
        </>}
        {tab === 'Messages' && <>
          <p className="muted">Choose which notification channels are available. Providers must be configured on the server. Edit message wording in the Notifications section.</p>
          <label className="check setting-toggle"><input type="checkbox" checked={form.smsEnabled} onChange={(e) => setForm({ ...form, smsEnabled: e.target.checked })} /><span><strong>Send important notices by SMS</strong><small>Requires an SMS provider configured on the server.</small></span></label>
          <NotificationSettings />
        </>}
        {tab === 'Archives' && <>
          <p className="muted">Retention starts after public access or a paid archive period ends. A value of zero keeps content until an owner or administrator removes it.</p>
          <label>Retain memorial content for
            <input type="number" min={0} max={3650} step={1} required value={form.retentionDays} onChange={(e) => setForm({ ...form, retentionDays: Number(e.target.value) })} />
            <small>Days after the last access/archive period ends before automatic removal (0–3650).</small>
          </label>
          <label>Archive restoration requests
            <select value={form.archiveRestoreMode} onChange={(e) => setForm({ ...form, archiveRestoreMode: e.target.value as Values['archiveRestoreMode'] })}>
              <option value="ADMIN_APPROVAL">Require administrator approval</option>
              <option value="IMMEDIATE">Restore immediately while content is retained</option>
            </select>
            <small>Requests are rejected after content has been removed by the retention policy.</small>
          </label>
        </>}
        {tab === 'Payments' && <>
          <p className="muted">Enable or disable the Paystack option shown to families at checkout.</p>
          <label className="check setting-toggle"><input type="checkbox" checked={form.paystackEnabled} onChange={(e) => setForm({ ...form, paystackEnabled: e.target.checked })} /><span><strong>Offer Paystack checkout</strong><small>Requires a valid Paystack secret key and webhook/callback configuration on the server.</small></span></label>
        </>}
        <p className="muted settings-package-note">Public access and archive durations are managed per package under Packages.</p>
        {action.notice}
        <footer className="settings-form-footer">
          <button type="button" className="ghost" disabled={!changed || action.busy} onClick={() => setForm(data)}>Discard changes</button>
          <button disabled={action.busy || !changed}>{action.busy ? 'Saving…' : 'Save settings'}</button>
        </footer>
      </form>
    </section>
  )
}

function NotificationSettings() {
  const { data, error, reload } = useLoad<NotificationTemplate[]>('/admin/settings/notifications')
  const call = useApi()
  const action = useAction()
  const [event, setEvent] = useState('')
  const [form, setForm] = useState<NotificationTemplate>()
  useEffect(() => {
    if (!data?.length) return
    const selected = data.find((item) => item.event === event) ?? data[0]
    setEvent(selected.event)
    setForm(selected)
  }, [data, event])

  if (error) return <p className="error">{error}</p>
  if (!data || !form) return <p className="muted" role="status">Loading notification templates…</p>

  const changed = data.find((item) => item.event === event)
  const isDirty = !changed || changed.subject !== form.subject || changed.body !== form.body
    || changed.smsBody !== form.smsBody || changed.emailEnabled !== form.emailEnabled
    || changed.inAppEnabled !== form.inAppEnabled || changed.smsEnabled !== form.smsEnabled
  return (
    <div className="notification-template-editor">
      <p className="muted">Only events raised by the application are delivered. Editing a template does not add its event trigger.</p>
      <label>Notification
        <select value={event} onChange={(e) => {
          const next = data.find((item) => item.event === e.target.value)
          if (next) { setEvent(next.event); setForm(next) }
        }}>
          {data.map((item) => <option key={item.event} value={item.event}>{item.name} ({item.event})</option>)}
        </select>
      </label>
      <label>Email subject<input maxLength={160} value={form.subject} onChange={(e) => setForm({ ...form, subject: e.target.value })} /></label>
      <label>Email and in-app message<textarea maxLength={4000} rows={5} value={form.body} onChange={(e) => setForm({ ...form, body: e.target.value })} /></label>
      <label>SMS message<textarea maxLength={1000} rows={3} value={form.smsBody} onChange={(e) => setForm({ ...form, smsBody: e.target.value })} /></label>
      <p className="muted">Use placeholders such as {'{{name}}'}, {'{{date}}'}, {'{{amount}}'}, and {'{{url}}'}.</p>
      <div className="inline-actions">
        <label className="check"><input type="checkbox" checked={form.emailEnabled} onChange={(e) => setForm({ ...form, emailEnabled: e.target.checked })} /> Email</label>
        <label className="check"><input type="checkbox" checked={form.inAppEnabled} onChange={(e) => setForm({ ...form, inAppEnabled: e.target.checked })} /> In-app</label>
        <label className="check"><input type="checkbox" checked={form.smsEnabled} onChange={(e) => setForm({ ...form, smsEnabled: e.target.checked })} /> SMS</label>
      </div>
      {action.notice}
      <button type="button" disabled={action.busy || !isDirty} onClick={() => void action.run(async () => {
        await call(`/admin/settings/notifications/${event}`, 'PUT', {
          subject: form.subject, body: form.body, smsBody: form.smsBody,
          emailEnabled: form.emailEnabled, inAppEnabled: form.inAppEnabled, smsEnabled: form.smsEnabled,
        })
        await reload()
      }, 'Notification template saved')}>{action.busy ? 'Saving…' : 'Save notification'}</button>
    </div>
  )
}
