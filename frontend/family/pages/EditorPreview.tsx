import { useEffect, useState } from 'react'
import { useApi, useLoad } from '../../shared/api'
import type { Media, Template } from '../../shared/types'
import type { TabProps } from './Editor'
import { MemorialDesignPreview } from './MemorialDesignPreview'

const titles: [string, string][] = [
  ['BIOGRAPHY', 'Biography'], ['FAMILY', 'Family'], ['EDUCATION', 'Education'], ['CAREER', 'Career'],
  ['MILESTONES', 'Milestones'], ['FUNERAL', 'Funeral details'], ['REMEMBRANCE', 'Remembrance'],
]

/** What visitors will see, drawn from the saved draft. Nothing here is public. */
export function PreviewTab({ detail, memorialDraft }: TabProps) {
  const saved = detail.memorial
  const m = {
    ...saved,
    templateId: memorialDraft?.templateId ?? saved.templateId,
    fullName: memorialDraft?.fullName ?? saved.fullName,
    bornOn: memorialDraft ? memorialDraft.bornOn || null : saved.bornOn,
    diedOn: memorialDraft ? memorialDraft.diedOn || null : saved.diedOn,
    accent: memorialDraft ? memorialDraft.accent || null : saved.accent,
    font: memorialDraft ? memorialDraft.font || null : saved.font,
    layout: memorialDraft ? memorialDraft.layout || null : saved.layout,
  }
  const templates = useLoad<Template[]>('/templates')
  const media = useLoad<{ items: Media[] }>(`/memorials/${m.id}/media`)
  const template = templates.data?.find((t) => t.id === m.templateId)
  return (
    <>
      <p className="muted">Live preview of your current design and saved content. Unsaved details appear here; save them on Details to keep the changes.</p>
      <MemorialDesignPreview template={template} fullName={m.fullName}
        bornOn={m.bornOn ?? ''} diedOn={m.diedOn ?? ''} accent={m.accent ?? ''}
        font={m.font ?? ''} layout={m.layout ?? ''} className="preview">
        {titles.filter(([k]) => detail.sections[k]?.trim()).map(([k, title]) => (
          <section key={k}><h3>{title}</h3><p className="prose">{detail.sections[k]}</p></section>
        ))}
        <div className="grid">{media.data?.items.map((item) => <Shown key={item.id} memorial={m.id} item={item} />)}</div>
      </MemorialDesignPreview>
    </>
  )
}

function Shown({ memorial, item }: { memorial: string; item: Media }) {
  const call = useApi()
  const [url, setUrl] = useState('')
  useEffect(() => {
    let created = ''
    let gone = false
    void call<Blob>(`/memorials/${memorial}/media/${item.id}/file`)
      .then((blob) => { if (!gone) setUrl((created = URL.createObjectURL(blob))) }).catch(() => {})
    return () => { gone = true; if (created) URL.revokeObjectURL(created) }
  }, [call, memorial, item.id, item.transcodeStatus])
  if (!url) return <p className="muted">Loading…</p>
  return (
    <figure>
      {item.kind === 'PHOTO' ? <img className="thumb" src={url} alt={item.caption} /> : <video className="thumb" src={url} controls />}
      {item.kind === 'VIDEO' && (item.transcodeStatus === 'PENDING' || item.transcodeStatus === 'PROCESSING')
        && <p className="muted" role="status">Preparing an MP4 version in the background.</p>}
      {item.kind === 'VIDEO' && item.transcodeStatus === 'FAILED'
        && <p className="muted" role="status">Video optimization failed; the original remains available.</p>}
      <figcaption>{item.caption}</figcaption>
    </figure>
  )
}
