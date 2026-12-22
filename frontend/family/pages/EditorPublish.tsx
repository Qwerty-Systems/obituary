import { useState } from 'react'
import { useAction, useApi, useLoad } from '../../shared/api'
import type { Package, Payment } from '../../shared/types'
import type { TabProps } from './Editor'

export function PublishTab({ detail, reload }: TabProps) {
  const m = detail.memorial
  const base = `/memorials/${m.id}`
  const packages = useLoad<Package[]>('/packages')
  const call = useApi()
  const action = useAction()
  const [phone, setPhone] = useState('')
  const live = m.slug !== null
  const step = (path: string, success: string) =>
    action.run(async () => { await call(`${base}/${path}`, 'POST'); await reload() }, success)

  const pay = (p: Package) =>
    action.run(async () => {
      let payment = await call<Payment>(`${base}/payments`, 'POST', { packageId: p.id, phone })
      // Wait up to a minute for the customer to enter their M-Pesa PIN.
      for (let i = 0; i < 12 && payment.status === 'PENDING'; i++) {
        await new Promise((r) => setTimeout(r, 5000))
        payment = await call<Payment>(`/payments/${payment.id}/verify`, 'POST')
      }
      await reload()
      if (payment.status !== 'SUCCEEDED') {
        throw new Error(payment.status === 'PENDING' ? 'Still waiting for M-Pesa. Check Account later.' : 'The payment did not go through.')
      }
    }, 'Payment received')

  const offered = packages.data?.filter((p) => p.kind === 'PUBLICATION' || live) ?? []
  return (
    <>
      <div className="card">
        <p>Status: <strong>{m.state}</strong>{m.accessEndsAt && ` · public until ${new Date(m.accessEndsAt).toLocaleDateString()}`}
          {m.archiveEndsAt && ` · archived until ${new Date(m.archiveEndsAt).toLocaleDateString()}`}</p>
        {m.state === 'DRAFT' && <button onClick={() => step('ready', 'Marked as ready')}>Mark as ready</button>}
        {(m.state === 'READY' || m.state === 'UNPUBLISHED') && <button disabled={!m.packageId || action.busy} onClick={() => step('publish', 'Published')}>Publish</button>}
        {m.state === 'READY' && !m.packageId && <p className="muted">Pay for a package below, then publish.</p>}
        {m.state === 'PUBLISHED' && <>
          <button className="ghost" onClick={() => step('suspend', 'Suspended')}>Suspend</button>
          <button className="ghost" onClick={() => { if (confirm('Take this memorial offline?')) void step('unpublish', 'Unpublished') }}>Unpublish</button>
        </>}
        {m.state === 'SUSPENDED' && <button onClick={() => step('reactivate', 'Reactivated')}>Reactivate</button>}
        {action.notice}
      </div>
      <div className="card">
        <label>M-Pesa number<input placeholder="07XXXXXXXX" value={phone} onChange={(e) => setPhone(e.target.value)} /></label>
        {live && <p className="muted">Buying a package again extends public access or the archive.</p>}
      </div>
      <div className="grid">
        {offered.map((p) => (
          <div className="card" key={p.id}>
            <h3>{p.name}</h3>
            <p><strong>KES {p.priceKes.toLocaleString()}</strong></p>
            <p className="muted">{p.kind === 'ARCHIVE' ? `Preserved ${p.archiveDays} days` : `${p.maxPhotos} photos, ${p.maxVideos} videos, public ${p.accessDays} days`}</p>
            <button disabled={action.busy || !phone} onClick={() => pay(p)}>{action.busy ? 'Waiting…' : 'Pay'}</button>
          </div>
        ))}
      </div>
    </>
  )
}

export function ShareTab({ detail }: TabProps) {
  const m = detail.memorial
  if (!m.slug) return <p className="muted">Publish the memorial to get its link and QR code.</p>
  return <Sharing id={m.id} slug={m.slug} name={m.fullName} />
}

function Sharing({ id, slug, name }: { id: string; slug: string; name: string }) {
  const base = `/memorials/${id}`
  const link = `${window.location.origin}/m/${slug}`
  const stats = useLoad<{ visits: number; shares: { channel: string; total: number }[] }>(`${base}/stats`)
  const call = useApi()
  const action = useAction()
  const [emails, setEmails] = useState('')
  const [message, setMessage] = useState(`In loving memory of ${name}.`)
  const record = (channel: string) => call(`${base}/share`, 'POST', { channel }).then(() => stats.reload())

  const downloadQr = () => action.run(async () => {
    const url = URL.createObjectURL(await call<Blob>(`${base}/qr`))
    Object.assign(document.createElement('a'), { href: url, download: 'memorial-qr.png' }).click()
    URL.revokeObjectURL(url)
  })

  return (
    <>
      <div className="card">
        <p><a href={link} target="_blank" rel="noreferrer">{link}</a></p>
        <label>Message<textarea maxLength={500} value={message} onChange={(e) => setMessage(e.target.value)} /></label>
        <button onClick={() => action.run(async () => { await navigator.clipboard.writeText(link); await record('COPY') }, 'Link copied')}>Copy link</button>
        <a href={`https://wa.me/?text=${encodeURIComponent(`${message} ${link}`)}`} target="_blank" rel="noreferrer" onClick={() => void record('WHATSAPP')}><button>WhatsApp</button></a>
        <a href={`sms:?&body=${encodeURIComponent(`${message} ${link}`)}`} onClick={() => void record('SMS')}><button>SMS</button></a>
        <button className="ghost" onClick={downloadQr}>Download QR code</button>
        <label>Email to (separate with commas)<input value={emails} onChange={(e) => setEmails(e.target.value)} /></label>
        <button disabled={action.busy || !emails.trim()} onClick={() => action.run(async () => {
          await call(`${base}/share`, 'POST', { channel: 'EMAIL', message, recipients: emails.split(',').map((s) => s.trim()).filter(Boolean) })
          setEmails(''); await stats.reload()
        }, 'Queued for sending')}>Send email</button>
        {action.notice}
      </div>
      <div className="card">
        <p><strong>{stats.data?.visits ?? 0}</strong> visits</p>
        {stats.data?.shares.map((s) => <p key={s.channel} className="muted">{s.channel}: {s.total}</p>)}
      </div>
    </>
  )
}

type Tribute = { id: string; name: string; message: string; status: string; reported: boolean }

export function TributesTab({ detail }: TabProps) {
  const base = `/memorials/${detail.memorial.id}/tributes`
  const { data, reload } = useLoad<Tribute[]>(base)
  const call = useApi()
  const action = useAction()
  const decide = (id: string, decision: string) => action.run(async () => { await call(`${base}/${id}/${decision}`, 'POST'); await reload() })
  return (
    <>
      {action.notice}
      {data?.length === 0 && <p className="muted">No tributes yet.</p>}
      {data?.map((t) => (
        <div className="card" key={t.id}>
          <p>{t.message}</p>
          <p className="muted">{t.name} · {t.status}{t.reported && ' · reported'}</p>
          {t.status !== 'APPROVED' && <button onClick={() => decide(t.id, 'approve')}>Approve</button>}
          {t.status !== 'REJECTED' && <button className="ghost" onClick={() => decide(t.id, 'reject')}>Reject</button>}
        </div>
      ))}
    </>
  )
}
