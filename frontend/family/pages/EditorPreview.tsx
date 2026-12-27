import { useEffect, useState } from 'react'
import { useApi, useLoad } from '../../shared/api'
import type { Media, Template } from '../../shared/types'
import type { TabProps } from './Editor'

const titles: [string, string][] = [
  ['BIOGRAPHY', 'Biography'], ['FAMILY', 'Family'], ['EDUCATION', 'Education'], ['CAREER', 'Career'],
  ['MILESTONES', 'Milestones'], ['FUNERAL', 'Funeral details'], ['REMEMBRANCE', 'Remembrance'],
]

/** What visitors will see, drawn from the saved draft. Nothing here is public. */
export function PreviewTab({ detail }: TabProps) {
  const m = detail.memorial
  const templates = useLoad<Template[]>('/templates')
  const media = useLoad<{ items: Media[] }>(`/memorials/${m.id}/media`)
  const template = templates.data?.find((t) => t.id === m.templateId)
  return (
    <>
      <p className="muted">Preview of your saved draft. Only you and your contributors can see it. The published layout may differ slightly.</p>
      <article className="card preview" style={{ borderTopColor: m.accent || template?.accent, fontFamily: m.font || template?.font }}>
        <h2 style={{ color: m.accent || template?.accent }}>{m.fullName}</h2>
        <p>{m.bornOn ?? '?'} to {m.diedOn ?? '?'}</p>
        {titles.filter(([k]) => detail.sections[k]?.trim()).map(([k, title]) => (
          <section key={k}><h3>{title}</h3><p className="prose">{detail.sections[k]}</p></section>
        ))}
        <div className="grid">{media.data?.items.map((item) => <Shown key={item.id} memorial={m.id} item={item} />)}</div>
      </article>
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
  }, [call, memorial, item.id])
  if (!url) return <p className="muted">Loading…</p>
  return (
    <figure>
      {item.kind === 'PHOTO' ? <img className="thumb" src={url} alt={item.caption} /> : <video className="thumb" src={url} controls />}
      <figcaption>{item.caption}</figcaption>
    </figure>
  )
}
