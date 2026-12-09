import { useCallback, useState, useSyncExternalStore } from 'react'
import { tr, useLocale } from './locale'

/** Filter value: '' — everyone, NO_GROUP — students without a group, otherwise a group name or several (SEPARATOR-joined:
 * a class of the whole group, both subgroups). */
export const NO_GROUP = '\u0000no-group'
export type GroupFilterValue = string
const SEPARATOR = '\u0001'
/** The groups of a value: [] for everyone and for NO_GROUP. */
export const groupsOf = (value: GroupFilterValue) => value && value !== NO_GROUP ? value.split(SEPARATOR) : []
export const groupValue = (groups: string[]) => groups.join(SEPARATOR)
/** «ПИ-21/1 + ПИ-21/2». */
export const groupTitle = (value: GroupFilterValue) => groupsOf(value).join(' + ')

const collator = new Intl.Collator('ru', { numeric: true, sensitivity: 'base' })

/** Group names with their sizes, in natural order (ИВТ-2 before ИВТ-10). */
export function groupCounts<T>(items: T[], groupOf: (item: T) => string | null | undefined) {
  const counts = new Map<string, number>()
  let ungrouped = 0
  for (const item of items) { const group = groupOf(item); if (group) counts.set(group, (counts.get(group) ?? 0) + 1); else ungrouped++ }
  return { groups: [...counts].sort(([a], [b]) => collator.compare(a, b)).map(([name, count]) => ({ name, count })), ungrouped }
}

export const inGroup = (filter: GroupFilterValue, group: string | null | undefined) =>
  filter === '' || (filter === NO_GROUP ? !group : !!group && groupsOf(filter).includes(group))

// ───────── One group choice for every teacher tab (owner, 2026-12-08) ─────────
// Remembered in this browser. While a class of the schedule goes on, the panel picks its groups once (see useSchedulePick);
// a choice of the teacher during that class stands until it ends.
const STORE_KEY = 'rmzn-group'
const PICKED_KEY = 'rmzn-group-slot'
const load = (key: string, fallback = '') => { try { return localStorage.getItem(key) ?? fallback } catch { return fallback } }
const keep = (key: string, value: string) => { try { localStorage.setItem(key, value) } catch { /* private mode: for this page only */ } }
let chosen = load(STORE_KEY, load('rmzn-admin-group'))
/** The class of the schedule going on now («<slot id>:<date>»), '' — none; set by useSchedulePick. */
let currentSlot = ''
const listeners = new Set<() => void>()
const subscribe = (listener: () => void) => { listeners.add(listener); return () => { listeners.delete(listener) } }
function setChosen(value: GroupFilterValue, bySchedule = false) {
  chosen = value; keep(STORE_KEY, value)
  // The teacher's own choice during a class: the schedule does not take it back until the class ends.
  if (!bySchedule && currentSlot) keep(PICKED_KEY, currentSlot)
  listeners.forEach(l => l())
}
/** The schedule found the class going on now: picks its groups, once per class. */
export function scheduleNow(slotKey: string, groups: string[]) {
  currentSlot = slotKey
  if (!slotKey || load(PICKED_KEY) === slotKey) return
  keep(PICKED_KEY, slotKey); setChosen(groupValue(groups), true)
}

/** The teacher's group choice, shared by every tab; groups that no longer exist are left out (none left — everyone). */
export function useGroupFilter(known: string[] | null) {
  const value = useSyncExternalStore(subscribe, () => chosen)
  const groups = groupsOf(value)
  const kept = known ? groups.filter(g => known.includes(g)) : groups
  const effective = value === NO_GROUP ? value : groupValue(kept)
  return [effective, useCallback((next: GroupFilterValue) => setChosen(next), [])] as const
}

/**
 * A tab that works with one group at a time («К доске», «Работа на паре», «Эстафета»): the chosen group, or, when the
 * choice is the whole group, one of its subgroups (the first until the teacher picks another). members — the subgroups
 * of such a choice, empty otherwise. Picking a group outside the choice makes it the choice of every tab.
 */
export function useOneGroup(groups: string[] | null) {
  const [value, setValue] = useGroupFilter(groups)
  const members = groupsOf(value)
  const [sub, setSub] = useState('')
  const group = members.length > 1 ? (members.includes(sub) ? sub : members[0]) : members[0] ?? groups?.[0] ?? ''
  const choose = useCallback((next: string) => { if (members.length > 1 && members.includes(next)) setSub(next); else setValue(next) }, [members.join(SEPARATOR), setValue]) // eslint-disable-line react-hooks/exhaustive-deps
  return [group, choose, members.length > 1 ? members : []] as const
}

/** «Все · 12», «ИВТ-1 · 5», «Без группы · 3». Hidden while nobody has a group: there is nothing to filter yet. */
export function GroupFilter({ total, groups, ungrouped, value, onChange, label, allLabel }: {
  total: number; groups: { name: string; count: number }[]; ungrouped: number; value: GroupFilterValue; onChange: (value: GroupFilterValue) => void; label?: string; allLabel?: string
}) {
  const { locale } = useLocale()
  if (!groups.length) return null
  const chip = (key: GroupFilterValue, title: string, count: number) =>
    <button key={key || 'all'} type="button" className={value === key || (!!key && groupsOf(value).length > 1 && groupsOf(value).includes(key)) ? 'active' : ''} aria-pressed={value === key} onClick={() => onChange(key)}>{title}<span>{count}</span></button>
  return <div className="topic-filters group-filters" role="group" aria-label={label ?? tr(locale, "Группа", "Groupe", "المجموعة")}>
    {chip('', allLabel ?? tr(locale, 'Все', 'Tous', 'الكل'), total)}
    {groups.map(g => chip(g.name, g.name, g.count))}
    {ungrouped > 0 && chip(NO_GROUP, tr(locale, 'Без группы', 'Sans groupe', 'بدون مجموعة'), ungrouped)}
  </div>
}

/** Suggestions for a group field, so an existing group is picked rather than retyped. */
export function GroupOptions({ id, groups }: { id: string; groups: string[] }) {
  return <datalist id={id}>{groups.map(g => <option key={g} value={g} />)}</datalist>
}
