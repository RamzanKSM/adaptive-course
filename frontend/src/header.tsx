import { createContext, useContext } from 'react'
import { createPortal } from 'react-dom'
import { uiText } from './uiText'

/** The band's place for tabs: pages keep their own tab state and draw the tabs into the header. overlay — the profile is open over the page. */
export const HeaderContext = createContext<{ slot: HTMLElement | null; overlay: boolean; closeOverlay: () => void }>({ slot: null, overlay: false, closeOverlay: () => {} })

export type HeaderTab<T extends string> = { id: T; title: string; short: string }
export function HeaderTabs<T extends string>({ tabs, active, onSelect }: { tabs: readonly HeaderTab<T>[]; active: T; onSelect: (id: T) => void }) {
  const { slot, overlay, closeOverlay } = useContext(HeaderContext)
  if (!slot) return null
  return createPortal(<nav className="band-tabs" role="tablist">{tabs.map(tab => {
    const on = tab.id === active && !overlay
    return <button key={tab.id} type="button" role="tab" aria-label={uiText(tab.title)} aria-selected={on} className={on ? 'active' : ''} onClick={() => { closeOverlay(); onSelect(tab.id) }}>
      <span className="tab-long">{uiText(tab.title)}</span><span className="tab-short">{uiText(tab.short)}</span></button>
  })}</nav>, slot)
}

/** Three stops on a line: the topic's repetitions. done — finished ones, current — the one under way (null — none). */
export function Route({ total, done, current, label }: { total: number; done: number; current: number | null; label: string }) {
  return <span className="route" role="img" aria-label={label}>{Array.from({ length: total }, (_, i) => <i key={i} className={i < done ? 'done' : i === current ? 'current' : ''} />)}</span>
}

export const RouteMark = () => <svg className="route-mark" viewBox="0 0 34 14" aria-hidden="true"><path d="M3 7h28" stroke="currentColor" strokeWidth="2.5" fill="none" /><circle cx="4" cy="7" r="3.5" fill="currentColor" /><circle cx="15" cy="7" r="3.5" fill="currentColor" /><circle cx="30" cy="7" r="3" fill="var(--band, var(--brand))" stroke="currentColor" strokeWidth="2" /></svg>
