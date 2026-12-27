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
    void action.run(async () => {
      const m = await call<Memorial>('/memorials', 'POST', { templateId: templateId || templates.data?.[0].id, fullName })
      navigate(`/memorials/${m.id}`)
    })
  }

  return (
    <>
      <h1>Your memorials</h1>
      {memorials.error && <p className="error">{memorials.error}</p>}
      {!memorials.data && !memorials.error && <p className="muted">Loading your memorials…</p>}
      {memorials.data?.length === 0 && <p>You have no memorials yet. Start one below and save it as you go.</p>}
      <div className="grid">
        {memorials.data?.map((m) => (
          <Link className="card" key={m.id} to={`/memorials/${m.id}`}>
            <h3>{m.fullName}</h3>
            <p><span className={`badge ${m.state.toLowerCase()}`}>{m.state.charAt(0) + m.state.slice(1).toLowerCase()}</span></p>
            <p className="muted">{m.visits === 1 ? '1 visit' : `${m.visits} visits`}</p>
          </Link>
        ))}
      </div>
      <form className="card" onSubmit={create}>
        <h2>Start a memorial</h2>
        <label>Full name of your loved one<input required maxLength={160} value={fullName} onChange={(e) => setName(e.target.value)} /></label>
        <label>Design
          <select value={templateId} onChange={(e) => setTemplate(e.target.value)}>
            {templates.data?.map((t) => <option key={t.id} value={t.id}>{t.name} ({t.category})</option>)}
          </select>
        </label>
        {action.notice}
        <button disabled={action.busy || !templates.data}>Create draft</button>
        <p className="muted">Drafting is free. You pay when you publish.</p>
      </form>
    </>
  )
}
