import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useAction, useApi, useLoad } from '../../shared/api'
import type { Memorial, Template } from '../../shared/types'

export default function Dashboard() {
  const memorials = useLoad<Memorial[]>('/memorials')
  const templates = useLoad<Template[]>('/templates')
  const call = useApi()
  const action = useAction()
  const navigate = useNavigate()
  const [fullName, setName] = useState('')
  const [templateId, setTemplate] = useState('')

  const create = (e: React.FormEvent) => {
    e.preventDefault()
    const defaultTemplate = templates.data?.[0]
    if (!defaultTemplate) return
    void action.run(async () => {
      const m = await call<Memorial>('/memorials', 'POST', { templateId: templateId || defaultTemplate.id, fullName })
      navigate(`/memorials/${m.id}`)
    })
  }

  return (
    <>
      <header className="dashboard-heading">
        <div>
          <p className="page-kicker">FAMILY WORKSPACE</p>
          <h1>Your memorials</h1>
          <p className="muted">{memorials.data?.length ? 'Continue shaping and sharing the stories you care about.' : 'A private place to preserve the stories, photos, and memories of someone you love.'}</p>
        </div>
        <a className="button-link" href="#start">Create a memorial <span aria-hidden="true">↓</span></a>
      </header>
      {memorials.error && <p className="error">{memorials.error}</p>}
      {templates.error && <p className="error">{templates.error}</p>}
      {!memorials.data && !memorials.error && <p className="muted" role="status">Loading your memorials…</p>}
      {memorials.data?.length === 0 && templates.data && templates.data.length > 0 && (
        <section className="dashboard-empty">
          <div className="dashboard-empty-copy">
            <p className="page-kicker">A PLACE FOR THEIR STORY</p>
            <h2>Begin with a story.</h2>
            <p className="muted">Start a draft for free, then add life stories, photos, and family memories at your own pace.</p>
            <a className="button-link" href="#start">Start a free draft</a>
          </div>
          <ol className="dashboard-steps">
            <li><span>01</span><strong>Start a draft</strong></li>
            <li><span>02</span><strong>Add stories and photos</strong></li>
            <li><span>03</span><strong>Share when you're ready</strong></li>
          </ol>
        </section>
      )}
      {memorials.data && memorials.data.length > 0 && (
        <section className="dashboard-list-section">
          <div className="dashboard-section-heading"><h2>Your memorials</h2><span className="record-count">{memorials.data.length} {memorials.data.length === 1 ? 'memorial' : 'memorials'}</span></div>
          <div className="grid memorial-grid">
            {memorials.data.map((m) => (
              <Link className="card memorial-card" key={m.id} to={`/memorials/${m.id}`}>
                <div className="memorial-card-top"><span className="page-kicker">MEMORIAL</span><span className={`badge ${m.state.toLowerCase()}`}>{m.state.charAt(0) + m.state.slice(1).toLowerCase()}</span></div>
                <h3>{m.fullName}</h3>
                <p className="muted">{m.visits === 1 ? '1 visit' : `${m.visits} visits`}</p>
                <span className="memorial-card-link">Open editor <span aria-hidden="true">→</span></span>
              </Link>
            ))}
          </div>
        </section>
      )}
      <section id="start" className="card dashboard-create-card">
        <div className="dashboard-create-heading">
          <p className="page-kicker">NEW MEMORIAL</p>
          <h2>Start a memorial</h2>
          <p className="muted">Drafting is free. Add details now and come back to finish whenever you're ready.</p>
        </div>
        <form className="dashboard-create-form" onSubmit={create}>
          <label>Full name of your loved one<input required maxLength={160} autoComplete="off" value={fullName} onChange={(e) => setName(e.target.value)} placeholder="Enter their full name" /></label>
          <label>Choose a design
            <select value={templateId || templates.data?.[0]?.id || ''} onChange={(e) => setTemplate(e.target.value)} disabled={!templates.data?.length}>
              {templates.data?.map((t) => <option key={t.id} value={t.id}>{t.name} · {t.category}</option>)}
            </select>
          </label>
          {!templates.data && !templates.error && <p className="muted dashboard-template-note" role="status">Loading available designs…</p>}
          {templates.data?.length === 0 && <p className="muted dashboard-template-note">No designs are available right now. Please try again later.</p>}
          {action.notice}
          <button disabled={action.busy || !templates.data?.length}>{action.busy ? 'Creating draft…' : 'Create free draft'}</button>
        </form>
      </section>
    </>
  )
}
