import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useLoad } from '../../shared/api'
import type { Detail } from '../../shared/types'
import { DetailsTab, PrivacyTab, StoryTab } from './EditorContent'
import { MediaTab } from './EditorMedia'
import { PreviewTab } from './EditorPreview'
import { PublishTab, ShareTab, TributesTab } from './EditorPublish'

const tabs = ['Details', 'Story', 'Photos and video', 'Preview', 'Publish', 'Share', 'Tributes', 'Privacy'] as const

export type TabProps = { detail: Detail; reload: () => Promise<void> }

export default function Editor() {
  const { id } = useParams()
  const { data, error, reload } = useLoad<Detail>(`/memorials/${id}`)
  const [tab, setTab] = useState<(typeof tabs)[number]>('Details')
  if (error) return <p className="error">{error}</p>
  if (!data) return <p>Loading…</p>
  const props = { detail: data, reload }
  // Contributors edit content; the other tabs are for the owner.
  const visible = data.owner ? tabs : tabs.slice(0, 4)
  return (
    <>
      <p><Link to="/">← All memorials</Link></p>
      <h1>{data.memorial.fullName}</h1>
      <p>
        <span className={`badge ${data.memorial.state.toLowerCase()}`}>{data.memorial.state.charAt(0) + data.memorial.state.slice(1).toLowerCase()}</span>
        {data.memorial.state === 'PUBLISHED' && <> · <a href={`/m/${data.memorial.slug}`} target="_blank" rel="noreferrer">View public page</a></>}
      </p>
      <div className="tabs">
        {visible.map((t) => <button key={t} className={t === tab ? '' : 'ghost'} aria-current={t === tab ? 'page' : undefined} onClick={() => setTab(t)}>{t}</button>)}
      </div>
      {tab === 'Details' && <DetailsTab {...props} />}
      {tab === 'Story' && <StoryTab {...props} />}
      {tab === 'Photos and video' && <MediaTab {...props} />}
      {tab === 'Preview' && <PreviewTab {...props} />}
      {tab === 'Publish' && <PublishTab {...props} />}
      {tab === 'Share' && <ShareTab {...props} />}
      {tab === 'Tributes' && <TributesTab {...props} />}
      {tab === 'Privacy' && <PrivacyTab {...props} />}
    </>
  )
}
