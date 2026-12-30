import { useEffect, useState } from 'react'
import { useAction, useApi, useLoad } from '../../shared/api'
import type { Package, Payment } from '../../shared/types'
import type { TabProps } from './Editor'

type Quote = { packageId: string; listPriceKes: number; creditKes: number; amountDueKes: number; currentPackageId: string | null }
type RestoreRequest = { id: string; status: string; requestedAt: string; message: string }

export function PublishTab({ detail, reload }: TabProps) {
  const m = detail.memorial
  const base = `/memorials/${m.id}`
  const packages = useLoad<Package[]>('/packages')
  const call = useApi()
  const action = useAction()
  const [phone, setPhone] = useState('')
  const live = m.slug !== null
  const options = useLoad<{ online: boolean }>('/payment-options')
  const restoreRequests = useLoad<RestoreRequest[]>(`${base}/restore-requests`)
  const [paying, setPaying] = useState<string>()
  const [selectedPackage, setSelectedPackage] = useState('')
  const [quote, setQuote] = useState<Quote>()
  const [quoteError, setQuoteError] = useState('')
  const number = phone.replace(/[\s-]/g, '')
  const phoneOk = /^(\+?254|0)[17]\d{8}$/.test(number)
  const offered = packages.data?.filter((p) => p.kind === 'PUBLICATION' || live) ?? []
  const selected = offered.find((p) => p.id === selectedPackage) ?? offered[0]
  useEffect(() => {
    let active = true
    setQuote(undefined)
    setQuoteError('')
    if (selected) {
      void call<Quote>(`${base}/upgrade-quote?packageId=${encodeURIComponent(selected.id)}`)
        .then((result) => { if (active) setQuote(result) })
        .catch((e: unknown) => { if (active) setQuoteError(e instanceof Error ? e.message : 'Could not calculate package price.') })
    }
    return () => { active = false }
  }, [call, base, selected?.id])
  const checks = [
    { label: 'Date of death added', done: Boolean(m.diedOn) },
    { label: 'Biography written', done: Boolean(detail.sections.BIOGRAPHY?.trim()) },
    { label: 'Package paid for', done: Boolean(m.packageId) },
  ]
  const step = (path: string, success: string) =>
    action.run(async () => { await call(`${base}/${path}`, 'POST'); await reload() }, success)

  const pay = (p: Package) =>
    action.run(async () => {
      const currentQuote = quote?.packageId === p.id
        ? quote
        : await call<Quote>(`${base}/upgrade-quote?packageId=${encodeURIComponent(p.id)}`)
      let payment = await call<Payment>(`${base}/payments`, 'POST', {
        packageId: p.id, phone: currentQuote.amountDueKes === 0 ? undefined : number,
      })
      if (payment.status === 'SUCCEEDED') {
        await reload()
        return
      }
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

  const canRestore = (m.state === 'EXPIRED' || m.preservation === 'ARCHIVED') && m.state !== 'PURGED'
  const pendingRestore = restoreRequests.data?.some((request) => request.status === 'PENDING')
  return (
    <>
      {!live && (
        <div className="card">
          <p className="page-kicker">PUBLISH CHECKLIST</p>
          <h2>Before you publish</h2>
          <ul className="checklist">
            {checks.map((c) => <li key={c.label} className={c.done ? 'done' : ''}>{c.label}<span className="sr-only">{c.done ? ' (done)' : ' (not done)'}</span></li>)}
          </ul>
        </div>
      )}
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
      {canRestore && <section className="card">
        <p className="page-kicker">ARCHIVE</p>
        <h2>Restore this memorial</h2>
        {restoreRequests.error && <p className="error">{restoreRequests.error}</p>}
        {pendingRestore
          ? <p className="muted">Your restoration request is waiting for an administrator.</p>
          : <><p className="muted">Restoring returns the memorial to your private workspace. Republish it with an active package when you are ready.</p>
            <button disabled={action.busy} onClick={() => action.run(async () => {
              await call(`${base}/restore-requests`, 'POST', { message: '' })
              await restoreRequests.reload()
              await reload()
            }, 'Restoration request submitted')}>Request restoration</button></>}
      </section>}
      <div className="card">
        <label>M-Pesa number<input placeholder="07XXXXXXXX" type="tel" inputMode="tel" value={phone} onChange={(e) => setPhone(e.target.value)} /></label>
        {quote && quote.amountDueKes > 0 && phone && !phoneOk && <p className="muted">Enter a Safaricom number such as 0712 345 678.</p>}
        {paying && <p role="status">Check your phone and enter your M-Pesa PIN.</p>}
        {live && <p className="muted">A higher-priced active package receives credit for unused value when you upgrade.</p>}
      </div>
      <section className="card package-picker">
        {packages.error && <p className="error">{packages.error}</p>}
        {!packages.data && !packages.error && <p className="muted" role="status">Loading available packages…</p>}
        {packages.data?.length === 0 && <div className="account-empty"><h3>No packages available</h3><p className="muted">Please check back later or contact support.</p></div>}
        {packages.data && packages.data.length > 0 && offered.length === 0 && <p className="muted">There are no packages available for this memorial right now.</p>}
        {options.error && <p className="error">{options.error}</p>}
        {quoteError && <p className="error">{quoteError}</p>}
        <div className="pills" aria-label="Choose a package">
          {offered.map((p) => (
            <button type="button" key={p.id} className={`pill ${selected?.id === p.id ? 'active' : ''}`} onClick={() => setSelectedPackage(p.id)}>
              {p.name} · KES {p.priceKes.toLocaleString()}
            </button>
          ))}
        </div>
        <label className="compact-select">Package
          <select value={selected?.id ?? ''} onChange={(e) => setSelectedPackage(e.target.value)}>
            {offered.map((p) => <option key={p.id} value={p.id}>{p.name} · KES {p.priceKes.toLocaleString()}</option>)}
          </select>
        </label>
        {selected && (
          <div className="package-summary">
            <div>
              <p className="muted" style={{ marginBottom: '.15rem' }}>Selected package</p>
              <h3>{selected.name}</h3>
              <p>{selected.description}</p>
              <p className="muted">{selected.kind === 'ARCHIVE' ? `Preserved ${selected.archiveDays} days` : `${selected.maxPhotos} photos, ${selected.maxVideos} videos, public ${selected.accessDays} days`}</p>
            </div>
            <div className="package-price">
              <p>Package price: KES {selected.priceKes.toLocaleString()}</p>
              {quote && quote.creditKes > 0 && <p className="muted">Unused package credit: − KES {quote.creditKes.toLocaleString()}</p>}
              <strong>Due: KES {(quote?.amountDueKes ?? selected.priceKes).toLocaleString()}</strong>
            </div>
            <div className="inline-actions">
              <button disabled={action.busy || !quote || (quote.amountDueKes > 0 && !phoneOk)} onClick={() => { setPaying(selected.id); void Promise.resolve(pay(selected)).finally(() => setPaying(undefined)) }}>{paying === selected.id ? 'Waiting…' : quote?.amountDueKes === 0 ? 'Apply package' : 'Pay with M-Pesa'}</button>
              {options.data?.online && quote && quote.amountDueKes > 0 && (
                <button className="ghost" disabled={action.busy} onClick={() => void action.run(async () => {
                  const { url } = await call<{ url: string }>(`${base}/checkout`, 'POST', { packageId: selected.id })
                  window.location.assign(url)
                })}>Pay by bank or card</button>
              )}
            </div>
          </div>
        )}
      </section>
    </>
  )
}

export function ShareTab({ detail }: TabProps) {
  const m = detail.memorial
  if (!m.slug) return <div className="account-empty"><span aria-hidden="true">↗</span><h3>Ready to share when you are</h3><p className="muted">Publish this memorial to create a public link and QR code for family and friends.</p></div>
  return <Sharing id={m.id} slug={m.slug} name={m.fullName} />
}

function Sharing({ id, slug, name }: { id: string; slug: string; name: string }) {
  const base = `/memorials/${id}`
  const link = `${window.location.origin}/m/${slug}`
  const stats = useLoad<{ visits: number; shares: { channel: string; total: number }[] }>(`${base}/stats`)
  const call = useApi()
  const action = useAction()
  const [emails, setEmails] = useState('')
  const [qr, setQr] = useState('')
  const [qrError, setQrError] = useState('')
  useEffect(() => {
    let created = ''
    let gone = false
    void call<Blob>(`${base}/qr`)
      .then((blob) => { if (!gone) setQr((created = URL.createObjectURL(blob))) })
      .catch((e: unknown) => { if (!gone) setQrError(e instanceof Error ? e.message : 'Could not load the QR code.') })
    return () => { gone = true; if (created) URL.revokeObjectURL(created) }
  }, [call, base])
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
        <p className="page-kicker">SHARE MEMORIAL</p>
        <h2>Invite others to remember</h2>
        <p><a href={link} target="_blank" rel="noreferrer">{link}</a></p>
        {qr && <img className="qr" src={qr} alt="QR code that opens this memorial" />}
        {qrError && <p className="error">{qrError}</p>}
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
        <p className="page-kicker">ENGAGEMENT</p>
        <h2>Memorial activity</h2>
        {stats.error && <p className="error">{stats.error}</p>}
        {!stats.data && !stats.error && <p className="muted" role="status">Loading activity…</p>}
        {stats.data && <><p><strong>{stats.data.visits.toLocaleString()}</strong> visits</p>
          {stats.data.shares.length === 0 ? <p className="muted">No shares recorded yet.</p> : stats.data.shares.map((s) => <p key={s.channel} className="muted">{s.channel}: {s.total.toLocaleString()}</p>)}
        </>}
      </div>
    </>
  )
}

type Tribute = { id: string; name: string; message: string; status: string; reported: boolean }

export function TributesTab({ detail }: TabProps) {
  const base = `/memorials/${detail.memorial.id}/tributes`
  const { data, error, reload } = useLoad<Tribute[]>(base)
  const call = useApi()
  const action = useAction()
  const [filter, setFilter] = useState<'ALL' | 'PENDING' | 'APPROVED' | 'REJECTED'>('ALL')
  const decide = (id: string, decision: string) => action.run(async () => { await call(`${base}/${id}/${decision}`, 'POST'); await reload() })
  const filtered = [...(data ?? [])].filter((t) => filter === 'ALL' || t.status === filter)
  return (
    <>
      {action.notice}
      {error && <p className="error">{error}</p>}
      {!data && !error && <p className="muted" role="status">Loading tributes…</p>}
      {data?.length === 0 && <div className="account-empty"><span aria-hidden="true">♡</span><h3>No tributes yet</h3><p className="muted">Messages from visitors will appear here for review.</p></div>}
      {Boolean(data?.length) && <p className="muted">{data?.filter((t) => t.status === 'PENDING').length} waiting for your approval</p>}
      {Boolean(data?.length) && <div className="pills" aria-label="Filter tributes">
        {(['ALL', 'PENDING', 'APPROVED', 'REJECTED'] as const).map((status) => (
          <button type="button" key={status} className={`pill ${filter === status ? 'active' : ''}`} onClick={() => setFilter(status)}>
            {status === 'ALL' ? 'All' : status.charAt(0) + status.slice(1).toLowerCase()}
            <span className="pill-count">{status === 'ALL' ? data?.length ?? 0 : data?.filter((t) => t.status === status).length ?? 0}</span>
          </button>
        ))}
      </div>}
      {data && data.length > 0 && filtered.length === 0 && <div className="admin-empty"><strong>No tributes match this filter</strong><p className="muted">Choose another filter to see more messages.</p></div>}
      {filtered.sort((a, b) => Number(b.status === 'PENDING') - Number(a.status === 'PENDING')).map((t) => (
        <div className="card" key={t.id}>
          <p style={{ fontSize: '1.05rem' }}>{t.message}</p>
          <p className="muted"><span className={`status-pill ${t.status.toLowerCase()}`}>{t.status}</span> {t.name}{t.reported && ' · reported'}</p>
          <div className="inline-actions">
            {t.status !== 'APPROVED' && <button onClick={() => decide(t.id, 'approve')}>Approve</button>}
            {t.status !== 'REJECTED' && <button className="ghost" onClick={() => decide(t.id, 'reject')}>Reject</button>}
          </div>
        </div>
      ))}
    </>
  )
}
