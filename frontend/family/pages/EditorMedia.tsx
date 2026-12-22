import { useEffect, useState } from 'react'
import { useAction, useApi, useLoad } from '../../shared/api'
import type { Media } from '../../shared/types'
import type { TabProps } from './Editor'

type Listing = {
  items: Media[]
  usage: { photos: number; videos: number; bytes: number }
  limits: { maxPhotos: number; maxVideos: number; storageMb: number }
}

export function MediaTab({ detail }: TabProps) {
  const base = `/memorials/${detail.memorial.id}/media`
  const { data, reload } = useLoad<Listing>(base)
  const call = useApi()
  const action = useAction()
  const upload = (files: FileList) =>
    action.run(async () => {
      const failures: string[] = []
      for (const file of Array.from(files)) {
        const form = new FormData()
        form.append('file', file)
        await call(base, 'POST', form).catch((e: Error) => failures.push(`${file.name}: ${e.message}`))
      }
      await reload()
      if (failures.length) throw new Error(failures.join('. '))
    }, 'Uploaded')
  return (
    <>
      <div className="card">
        {data && <p className="muted">
          {data.usage.photos}/{data.limits.maxPhotos} photos · {data.usage.videos}/{data.limits.maxVideos} videos ·{' '}
          {(data.usage.bytes / 1048576).toFixed(1)}/{data.limits.storageMb} MB
        </p>}
        <label>Add JPEG, PNG, MP4 or WebM files
          <input type="file" multiple accept="image/jpeg,image/png,video/mp4,video/webm" disabled={action.busy}
            onChange={(e) => { if (e.target.files?.length) void upload(e.target.files); e.target.value = '' }} />
        </label>
        {action.busy && <p>Uploading…</p>}
        {action.notice}
      </div>
      <div className="grid">{data?.items.map((item) => <Item key={item.id} base={base} item={item} reload={reload} />)}</div>
    </>
  )
}

function Item({ base, item, reload }: { base: string; item: Media; reload: () => Promise<void> }) {
  const call = useApi()
  const action = useAction()
  const [url, setUrl] = useState('')
  const [caption, setCaption] = useState(item.caption)
  const [album, setAlbum] = useState(item.album)
  const [position, setPosition] = useState(item.position)

  // Files need the access token, so they are fetched and shown from memory.
  useEffect(() => {
    let created = ''
    let gone = false
    void call<Blob>(`${base}/${item.id}/file`).then((blob) => {
      if (!gone) setUrl((created = URL.createObjectURL(blob)))
    })
    return () => { gone = true; if (created) URL.revokeObjectURL(created) }
  }, [call, base, item.id])

  const save = (cover: boolean) =>
    action.run(async () => { await call(`${base}/${item.id}`, 'PUT', { caption, album, position, cover }); await reload() }, 'Saved')

  return (
    <div className="card">
      {url && (item.kind === 'PHOTO' ? <img className="thumb" src={url} alt={caption} /> : <video className="thumb" src={url} controls />)}
      <label>Caption<input maxLength={300} value={caption} onChange={(e) => setCaption(e.target.value)} /></label>
      <label>Album<input maxLength={80} value={album} onChange={(e) => setAlbum(e.target.value)} /></label>
      <label>Order<input type="number" value={position} onChange={(e) => setPosition(Number(e.target.value))} /></label>
      <button onClick={() => save(item.cover)}>Save</button>
      {item.kind === 'PHOTO' && !item.cover && <button className="ghost" onClick={() => save(true)}>Use as cover</button>}
      {item.cover && <strong>Cover </strong>}
      <button className="ghost" onClick={() => { if (confirm('Delete this file?')) void action.run(async () => { await call(`${base}/${item.id}`, 'DELETE'); await reload() }) }}>Delete</button>
      {action.notice}
    </div>
  )
}
