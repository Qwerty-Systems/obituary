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
  const [progress, setProgress] = useState('')
  const [over, setOver] = useState(false)
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set())
  const [albumFilter, setAlbumFilter] = useState('All')
  const [albumHistory] = useState<string[]>(() => {
    try { return JSON.parse(localStorage.getItem(`media-albums-${detail.memorial.id}`) ?? '[]') } catch { return [] }
  })
  const albums = Array.from(new Set([...(data?.items.map((item) => item.album).filter(Boolean) ?? []), ...albumHistory]))
  const visibleItems = data?.items.filter((item) => albumFilter === 'All' || (item.album || 'Unfiled') === albumFilter)
  const transcodesActive = data?.items.some((item) =>
    item.transcodeStatus === 'PENDING' || item.transcodeStatus === 'PROCESSING') ?? false
  useEffect(() => {
    if (!transcodesActive) return
    const timer = window.setInterval(() => { void reload() }, 5000)
    return () => window.clearInterval(timer)
  }, [transcodesActive, reload])
  useEffect(() => {
    if (!data) return
    const available = new Set(data.items.map((item) => item.id))
    setSelectedIds((current) => new Set(Array.from(current).filter((id) => available.has(id))))
  }, [data])
  const upload = (files: FileList) =>
    action.run(async () => {
      const failures: string[] = []
      const all = Array.from(files)
      for (const [i, file] of all.entries()) {
        setProgress(`Uploading ${i + 1} of ${all.length}: ${file.name}`)
        if (file.size > 200 * 1024 * 1024) {
          failures.push(`${file.name}: files must be 200 MB or smaller`)
          continue
        }
        const form = new FormData()
        form.append('file', file)
        await call(base, 'POST', form).catch((e: Error) => failures.push(`${file.name}: ${e.message}`))
      }
      setProgress('')
      await reload()
      if (failures.length) throw new Error(failures.join('. '))
    }, 'Uploaded')
  return (
    <>
      <div className="card">
        {data && <div className="meters">
          <Meter label="Photos" used={data.usage.photos} max={data.limits.maxPhotos} />
          <Meter label="Videos" used={data.usage.videos} max={data.limits.maxVideos} />
          <Meter label="Storage (MB)" used={Math.round(data.usage.bytes / 1048576)} max={data.limits.storageMb} />
        </div>}
        <button type="button" className="ghost" disabled={action.busy || selectedIds.size === 0} onClick={() => action.run(async () => {
          const query = encodeURIComponent(Array.from(selectedIds).join(','))
          const blob = await call<Blob>(`/memorials/${detail.memorial.id}/export?mediaIds=${query}`)
          const url = URL.createObjectURL(blob)
          Object.assign(document.createElement('a'), { href: url, download: 'memorial-selection.zip' }).click()
          setTimeout(() => URL.revokeObjectURL(url), 1000)
        }, 'Selected content downloaded')}>Download selected ({selectedIds.size})</button>
        <label className={`dropzone ${over ? 'over' : ''}`}
          onDragOver={(e) => { e.preventDefault(); setOver(true) }} onDragLeave={() => setOver(false)}
          onDrop={(e) => { e.preventDefault(); setOver(false); if (!action.busy && e.dataTransfer.files.length) void upload(e.dataTransfer.files) }}>
          Drop photos and videos here, or choose JPEG, PNG, MP4 or WebM files
          <input type="file" multiple accept="image/jpeg,image/png,video/mp4,video/webm" disabled={action.busy}
            onChange={(e) => { if (e.target.files?.length) void upload(e.target.files); e.target.value = '' }} />
        </label>
        {progress && <p role="status">{progress}</p>}
        {action.notice}
      </div>
      {data?.items.length === 0 && <p className="muted">No photos yet. The first photo you add becomes the cover.</p>}
      <div className="media-toolbar">
        <div className="pills" aria-label="Filter by album">
          {['All', ...albums].map((album) => (
            <button type="button" key={album} className={`pill ${albumFilter === album ? 'active' : ''}`} onClick={() => setAlbumFilter(album)}>
              {album || 'Unfiled'} {album !== 'All' && <span className="pill-count">{data?.items.filter((item) => (item.album || 'Unfiled') === album).length ?? 0}</span>}
            </button>
          ))}
        </div>
        <label className="compact-select">Album history
          <select value={albumFilter} onChange={(e) => setAlbumFilter(e.target.value)}>
            <option>All</option>
            {albums.map((album) => <option key={album}>{album}</option>)}
          </select>
        </label>
      </div>
      {visibleItems?.length === 0 && data?.items.length !== 0 && <p className="muted">Nothing in this album yet.</p>}
      <div className="media-grid">{visibleItems?.map((item) => <Item key={item.id} base={base} item={item} reload={reload} memorialId={detail.memorial.id}
        selected={selectedIds.has(item.id)} onToggle={() => setSelectedIds((current) => {
          const next = new Set(current)
          if (next.has(item.id)) next.delete(item.id); else next.add(item.id)
          return next
        })} />)}</div>
    </>
  )
}

function Meter({ label, used, max }: { label: string; used: number; max: number }) {
  return <label>{label}: {used} of {max}<meter min={0} max={max} value={used} high={max * 0.9} /></label>
}

function Item({ base, item, reload, memorialId, selected, onToggle }: {
  base: string
  item: Media
  reload: () => Promise<void>
  memorialId: string
  selected: boolean
  onToggle: () => void
}) {
  const call = useApi()
  const action = useAction()
  const [url, setUrl] = useState('')
  const [caption, setCaption] = useState(item.caption)
  const [album, setAlbum] = useState(item.album)
  const [description, setDescription] = useState(item.description)
  const [position, setPosition] = useState(item.position)

  // Files need the access token, so they are fetched and shown from memory.
  useEffect(() => {
    let created = ''
    let gone = false
    void call<Blob>(`${base}/${item.id}/file`).then((blob) => {
      if (!gone) setUrl((created = URL.createObjectURL(blob)))
    })
    return () => { gone = true; if (created) URL.revokeObjectURL(created) }
  }, [call, base, item.id, item.transcodeStatus])

  const save = (cover: boolean) =>
    action.run(async () => {
      await call(`${base}/${item.id}`, 'PUT', { caption, album, position, cover, description })
      if (album.trim()) {
        const key = `media-albums-${memorialId}`
        const previous: string[] = (() => { try { return JSON.parse(localStorage.getItem(key) ?? '[]') } catch { return [] } })()
        localStorage.setItem(key, JSON.stringify(Array.from(new Set([album.trim(), ...previous])).slice(0, 20)))
      }
      await reload()
    }, 'Saved')

  return (
    <div className="card">
      <label className="check"><input type="checkbox" checked={selected} onChange={onToggle} /> Include in download</label>
      {url && (item.kind === 'PHOTO' ? <img className="thumb" src={url} alt={caption} /> : <video className="thumb" src={url} controls />)}
      {item.transcodeStatus === 'PENDING' || item.transcodeStatus === 'PROCESSING'
        ? <p className="muted" role="status">Preparing an MP4 version in the background. The original remains available.</p>
        : item.transcodeStatus === 'FAILED'
          ? <p className="muted" role="status">Video optimization failed; the original remains available.</p>
          : null}
      <label>Caption<input maxLength={300} value={caption} onChange={(e) => setCaption(e.target.value)} /></label>
      <label>Description<textarea maxLength={2000} rows={3} value={description} onChange={(e) => setDescription(e.target.value)} /></label>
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
