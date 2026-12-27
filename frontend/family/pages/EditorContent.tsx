import { useState } from 'react'
import { useAction, useApi, useLoad } from '../../shared/api'
import type { Template } from '../../shared/types'
import type { TabProps } from './Editor'

export function DetailsTab({ detail, reload }: TabProps) {
  const m = detail.memorial
  const templates = useLoad<Template[]>('/templates')
  const call = useApi()
  const action = useAction()
  const [form, setForm] = useState({
    templateId: m.templateId, fullName: m.fullName, bornOn: m.bornOn ?? '', diedOn: m.diedOn ?? '',
    accent: m.accent ?? '', font: m.font ?? '', layout: m.layout ?? '',
  })
  const set = (key: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) =>
    setForm({ ...form, [key]: e.target.value })
  const save = (e: React.FormEvent) => {
    e.preventDefault()
    const body = Object.fromEntries(Object.entries(form).map(([k, v]) => [k, v === '' ? null : v]))
    void action.run(async () => { await call(`/memorials/${m.id}`, 'PUT', body); await reload() }, 'Saved')
  }
  const today = new Date().toISOString().slice(0, 10)
  return (
    <form className="card" onSubmit={save}>
      <label>Full name<input required value={form.fullName} onChange={set('fullName')} /></label>
      <label>Date of birth<input type="date" max={today} value={form.bornOn} onChange={set('bornOn')} /></label>
      <label>Date of death<input type="date" max={today} value={form.diedOn} onChange={set('diedOn')} /></label>
      <label>Design
        <select value={form.templateId} onChange={set('templateId')}>
          {templates.data?.map((t) => <option key={t.id} value={t.id}>{t.name} ({t.category}, level {t.tier})</option>)}
        </select>
      </label>
      {templates.data?.filter((t) => t.id === form.templateId).map((t) => (
        <div key={t.id} className="card preview" style={{ borderTopColor: form.accent || t.accent, fontFamily: t.font }} aria-label="Template preview">
          <h3 style={{ color: form.accent || t.accent }}>{form.fullName || 'Their name'}</h3>
          <p>{t.name} design, {t.layout.toLowerCase()} layout</p>
        </div>
      ))}
      <label>Accent colour<input type="color" value={form.accent || templates.data?.find((t) => t.id === form.templateId)?.accent || '#5b4b3a'} onChange={set('accent')} /></label>
      <label>Font<select value={form.font} onChange={set('font')}><option value="">Design default</option><option value="serif">Serif</option><option value="sans">Sans</option></select></label>
      <label>Layout<select value={form.layout} onChange={set('layout')}><option value="">Design default</option><option value="classic">Classic</option><option value="gallery">Gallery</option><option value="minimal">Minimal</option></select></label>
      {action.notice}
      <button disabled={action.busy}>Save</button>
    </form>
  )
}

const sections = [
  ['BIOGRAPHY', 'Biography (required)'], ['FAMILY', 'Family'], ['EDUCATION', 'Education'], ['CAREER', 'Career'],
  ['MILESTONES', 'Milestones'], ['FUNERAL', 'Funeral arrangements'], ['REMEMBRANCE', 'Remembrance messages'],
]

export function StoryTab({ detail, reload }: TabProps) {
  return <>{sections.map(([kind, title]) => <Section key={kind} kind={kind} title={title} detail={detail} reload={reload} />)}</>
}

function Section({ kind, title, detail, reload }: TabProps & { kind: string; title: string }) {
  const call = useApi()
  const action = useAction()
  const [content, setContent] = useState(detail.sections[kind] ?? '')
  return (
    <div className="card">
      <label>{title}<textarea rows={4} maxLength={20000} value={content} onChange={(e) => setContent(e.target.value)} /></label>
      {action.notice}
      <button disabled={action.busy || content === (detail.sections[kind] ?? '')}
        onClick={() => action.run(async () => { await call(`/memorials/${detail.memorial.id}/sections/${kind}`, 'PUT', { content }); await reload() }, 'Saved')}>
        Save
      </button>
    </div>
  )
}

export function PrivacyTab({ detail, reload }: TabProps) {
  const m = detail.memorial
  const call = useApi()
  const action = useAction()
  const [visibility, setVisibility] = useState(m.visibility)
  const [accessCode, setCode] = useState('')
  const [tributesEnabled, setEnabled] = useState(m.tributesEnabled)
  const [tributesModerated, setModerated] = useState(m.tributesModerated)
  const [email, setEmail] = useState('')
  const base = `/memorials/${m.id}`
  return (
    <>
      <div className="card">
        <label>Who can see it
          <select value={visibility} onChange={(e) => setVisibility(e.target.value)}>
            <option value="LINK_ONLY">Anyone with the link</option>
            <option value="PUBLIC">Public, search engines may list it</option>
            <option value="RESTRICTED">Only people with an access code</option>
          </select>
        </label>
        {visibility === 'RESTRICTED' && <label>New access code (6+ characters, blank keeps the current one)<input value={accessCode} onChange={(e) => setCode(e.target.value)} /></label>}
        <label><input type="checkbox" checked={tributesEnabled} onChange={(e) => setEnabled(e.target.checked)} />Accept tributes</label>
        <label><input type="checkbox" checked={tributesModerated} onChange={(e) => setModerated(e.target.checked)} />Review tributes before they appear</label>
        <button disabled={action.busy} onClick={() => action.run(async () => {
          await call(`${base}/settings`, 'PUT', { visibility, accessCode: accessCode || null, tributesEnabled, tributesModerated })
          await reload()
        }, 'Saved')}>Save</button>
      </div>
      <div className="card">
        <h3>Family contributors</h3>
        {detail.collaborators.map((c) => (
          <p key={c}>{c} <button className="ghost" onClick={() => action.run(async () => { await call(`${base}/collaborators?email=${encodeURIComponent(c)}`, 'DELETE'); await reload() })}>Remove</button></p>
        ))}
        <label>Invite by email<input type="email" value={email} onChange={(e) => setEmail(e.target.value)} /></label>
        <button disabled={action.busy || !email} onClick={() => action.run(async () => { await call(`${base}/collaborators`, 'POST', { email }); setEmail(''); await reload() }, 'Added. Ask them to sign up with this email.')}>Invite</button>
      </div>
      {action.notice}
    </>
  )
}
