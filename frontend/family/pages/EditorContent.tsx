import { useEffect, useState } from 'react'
import { useAction, useApi, useLoad } from '../../shared/api'
import type { Template } from '../../shared/types'
import type { MemorialDraft, TabProps } from './Editor'
import { MemorialDesignPreview } from './MemorialDesignPreview'

export function DetailsTab({ detail, reload, memorialDraft, onMemorialDraftChange }: TabProps) {
  const m = detail.memorial
  const templates = useLoad<Template[]>('/templates')
  const call = useApi()
  const action = useAction()
  const [form, setForm] = useState<MemorialDraft>(() => memorialDraft ?? {
    templateId: m.templateId, fullName: m.fullName, bornOn: m.bornOn ?? '', diedOn: m.diedOn ?? '',
    accent: m.accent ?? '', font: m.font ?? '', layout: m.layout ?? '',
  })
  useEffect(() => {
    if (memorialDraft) setForm(memorialDraft)
  }, [memorialDraft])
  const set = (key: keyof MemorialDraft) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => {
    const updated = { ...form, [key]: e.target.value }
    setForm(updated)
    onMemorialDraftChange?.(updated)
  }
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
      <MemorialDesignPreview template={templates.data?.find((t) => t.id === form.templateId)}
        fullName={form.fullName} bornOn={form.bornOn} diedOn={form.diedOn}
        accent={form.accent} font={form.font} layout={form.layout} />
      <label>Accent colour<input type="color" value={form.accent || templates.data?.find((t) => t.id === form.templateId)?.accent || '#5b4b3a'} onChange={set('accent')} /></label>
      <label>Font<select value={form.font} onChange={set('font')}><option value="">Design default</option><option value="serif">Serif</option><option value="sans">Sans</option></select></label>
      <label>Layout<select value={form.layout} onChange={set('layout')}>
        <option value="">Design default</option>
        <option value="classic">Classic portrait</option>
        <option value="gallery">Photo gallery</option>
        <option value="minimal">Quiet minimal</option>
        <option value="editorial">Editorial</option>
        <option value="botanical">Botanical garden</option>
        <option value="modern">Modern celebration</option>
        <option value="heritage">Ancestral heritage</option>
        <option value="celestial">Night sky</option>
      </select></label>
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
  const [active, setActive] = useState(sections[0][0])
  const current = sections.find(([kind]) => kind === active) ?? sections[0]
  return (
    <div className="story-workspace">
      <div className="pills" aria-label="Story sections">
        {sections.map(([kind, title]) => (
          <button type="button" key={kind} className={`pill ${active === kind ? 'active' : ''}`} onClick={() => setActive(kind)}>
            {title}{detail.sections[kind]?.trim() ? ' · saved' : ''}
          </button>
        ))}
      </div>
      <label className="compact-select">Jump to section
        <select value={active} onChange={(e) => setActive(e.target.value)}>{sections.map(([kind, title]) => <option key={kind} value={kind}>{title}</option>)}</select>
      </label>
      <Section key={current[0]} kind={current[0]} title={current[1]} detail={detail} reload={reload} />
    </div>
  )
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
