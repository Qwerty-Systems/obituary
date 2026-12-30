import type { CSSProperties, ReactNode } from 'react'
import type { Template } from '../../shared/types'

type Props = {
  template?: Template
  fullName: string
  bornOn: string
  diedOn: string
  accent: string
  font: string
  layout: string
  children?: ReactNode
  className?: string
}

export function MemorialDesignPreview({
  template, fullName, bornOn, diedOn, accent, font, layout, children, className = '',
}: Props) {
  const activeLayout = layout || template?.layout || 'classic'
  const activeAccent = accent || template?.accent || '#5b4b3a'
  const activeFont = font || template?.font || 'sans'
  const dates = [bornOn, diedOn].filter(Boolean).join(' – ')
  const style = {
    '--template-accent': activeAccent,
    fontFamily: activeFont === 'serif' ? 'Georgia, "Times New Roman", serif' : 'Inter, sans-serif',
  } as CSSProperties
  return (
    <article className={`template-live-preview layout-${activeLayout} ${className}`} style={style}
      aria-label={`${template?.name ?? 'Memorial'} design preview`}>
      <div className="template-live-cover" aria-hidden="true" />
      <div className="template-live-content">
        <p className="muted">In loving memory of</p>
        <h3>{fullName || 'Their name'}</h3>
        {dates && <p className="muted">{dates}</p>}
        <p className="muted">{template?.name ?? 'Memorial design'} · {activeLayout}</p>
        {children}
      </div>
    </article>
  )
}
