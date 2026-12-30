import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useLoad } from '../../shared/api'
import type { Detail, Memorial } from '../../shared/types'
import { DetailsTab, PrivacyTab, StoryTab } from './EditorContent'
import { MediaTab } from './EditorMedia'
import { PreviewTab } from './EditorPreview'
import { PublishTab, ShareTab, TributesTab } from './EditorPublish'

const tabs = ['Details', 'Story', 'Photos and video', 'Preview', 'Publish', 'Share', 'Tributes', 'Privacy'] as const

export type MemorialDraft = {
  templateId: string
  fullName: string
  bornOn: string
  diedOn: string
  accent: string
  font: string
  layout: string
}

export type TabProps = {
  detail: Detail
  reload: () => Promise<void>
  memorialDraft?: MemorialDraft
  onMemorialDraftChange?: (draft: MemorialDraft) => void
}

const draftFrom = (memorial: Memorial): MemorialDraft => ({
  templateId: memorial.templateId,
  fullName: memorial.fullName,
  bornOn: memorial.bornOn ?? '',
  diedOn: memorial.diedOn ?? '',
  accent: memorial.accent ?? '',
  font: memorial.font ?? '',
  layout: memorial.layout ?? '',
})

export default function Editor() {
  const { id } = useParams()
  const { data, error, reload } = useLoad<Detail>(`/memorials/${id}`)
  const [tab, setTab] = useState<(typeof tabs)[number]>('Details')
  const [draftState, setDraftState] = useState<{ memorialId: string; draft: MemorialDraft } | null>(null)
  if (error) return <p className="error">{error}</p>
  if (!data) return <p className="muted" role="status">Loading memorial editor…</p>
  const memorialDraft = draftState?.memorialId === data.memorial.id ? draftState.draft : draftFrom(data.memorial)
  const props: TabProps = {
    detail: data,
    reload,
    memorialDraft,
    onMemorialDraftChange: (draft) => setDraftState({ memorialId: data.memorial.id, draft }),
  }
  // Contributors edit content; the other tabs are for the owner.
  const visible = data.owner ? tabs : tabs.slice(0, 4)
  return (
    <div className="editor-shell">
      <Link className="editor-back-link" to="/">← All memorials</Link>
      <header className="editor-heading">
        <div>
          <p className="page-kicker">MEMORIAL WORKSPACE</p>
          <h1>{data.memorial.fullName}</h1>
        </div>
        <div className="editor-heading-actions">
          <span className={`badge ${data.memorial.state.toLowerCase()}`}>{data.memorial.state.charAt(0) + data.memorial.state.slice(1).toLowerCase()}</span>
          {data.memorial.state === 'PUBLISHED' && <a href={`/m/${data.memorial.slug}`} target="_blank" rel="noreferrer">View public page <span aria-hidden="true">↗</span></a>}
        </div>
      </header>
      <div className="editor-layout">
        <aside className="editor-nav" aria-label="Editor sections">
          {visible.map((t) => (
            <button type="button" key={t} className={t === tab ? 'pill active' : 'pill'} aria-current={t === tab ? 'page' : undefined} onClick={() => setTab(t)}>{t}</button>
          ))}
        </aside>
        <label className="editor-mobile-nav">Go to
          <select aria-label="Editor section" value={tab} onChange={(e) => setTab(e.target.value as typeof tab)}>{visible.map((t) => <option key={t}>{t}</option>)}</select>
        </label>
        <section className="editor-content" aria-live="polite">
          {tab === 'Details' && <DetailsTab {...props} />}
          {tab === 'Story' && <StoryTab {...props} />}
          {tab === 'Photos and video' && <MediaTab {...props} />}
          {tab === 'Preview' && <PreviewTab {...props} />}
          {tab === 'Publish' && <PublishTab {...props} />}
          {tab === 'Share' && <ShareTab {...props} />}
          {tab === 'Tributes' && <TributesTab {...props} />}
          {tab === 'Privacy' && <PrivacyTab {...props} />}
        </section>
      </div>
    </div>
  )
}
