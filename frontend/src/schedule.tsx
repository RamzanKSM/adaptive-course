import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { api, post, remove } from './api'
import { Icon } from './fx'
import { groupsOf, groupTitle, groupValue, NO_GROUP, scheduleNow, useGroupFilter } from './groups'
import { currentLocale, tr } from './locale'
import type { CourseLanguage, Id } from './types'

type Request = <T>(action: () => Promise<T>) => Promise<T | undefined>

/** A class of the weekly schedule (GroupSchedule on the backend): Moscow time, the same every week. */
export interface ScheduleSlot { id: Id; weekday: number; start: string; end: string; language: CourseLanguage | null; groups: string[] }

/** The groups are picked this long before a class starts. */
const EARLY_MINUTES = 15
const DAYS: [string, string, string][] = [
  ['Пн', 'Lun', 'الإتنين'], ['Вт', 'Mar', 'التلات'], ['Ср', 'Mer', 'الأربعاء'], ['Чт', 'Jeu', 'الخميس'], ['Пт', 'Ven', 'الجمعة'], ['Сб', 'Sam', 'السبت'], ['Вс', 'Dim', 'الأحد'],
]
const dayName = (weekday: number) => { const [ru, fr, ar] = DAYS[(weekday - 1 + 7) % 7]; return tr(currentLocale(), ru, fr, ar) }
const minutes = (time: string) => { const [h, m] = time.split(':').map(Number); return h * 60 + m }

/** Moscow (UTC+3 all year): weekday 1–7, date and minutes of the day. */
function moscowNow(now = Date.now()) {
  const d = new Date(now + 3 * 3_600_000)
  return { weekday: d.getUTCDay() === 0 ? 7 : d.getUTCDay(), date: d.toISOString().slice(0, 10), minutes: d.getUTCHours() * 60 + d.getUTCMinutes() }
}

/** The class going on now, or starting within EARLY_MINUTES. */
export function currentSlot(slots: ScheduleSlot[], now = Date.now()) {
  const m = moscowNow(now)
  const slot = slots.find(s => s.weekday === m.weekday && minutes(s.start) - EARLY_MINUTES <= m.minutes && m.minutes < minutes(s.end))
  return slot ? { slot, key: `${slot.id}:${m.date}` } : null
}

/** «Вт 10:00–11:30 · ПИ-21/1 + ПИ-21/2 · Python». */
export const slotText = (slot: ScheduleSlot) =>
  [`${dayName(slot.weekday)} ${slot.start}–${slot.end}`, slot.groups.join(' + '), slot.language === 'PYTHON' ? 'Python' : slot.language === 'JAVA' ? 'Java' : ''].filter(Boolean).join(' · ')

/**
 * The schedule for the teacher's panel: loaded once, then each half minute the class going on now picks its groups for
 * every tab (once per class: the teacher's own choice during it stands).
 */
export const GROUPS_CHANGED = 'rmzn-groups-changed'

export function useSchedule(request: Request) {
  const [slots, setSlots] = useState<ScheduleSlot[] | null>(null)
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const load = () => { request(() => api<{ slots: ScheduleSlot[] }>('/admin/schedule')).then(v => { if (v) setSlots(v.slots) }) }
    load()
    // A renamed or merged group is renamed in the schedule on the server too: show it without a reload.
    window.addEventListener(GROUPS_CHANGED, load)
    return () => window.removeEventListener(GROUPS_CHANGED, load)
  }, [request])
  useEffect(() => { const timer = setInterval(() => setNow(Date.now()), 30_000); return () => clearInterval(timer) }, [])
  const current = slots ? currentSlot(slots, now) : null
  useEffect(() => { if (slots) scheduleNow(current?.key ?? '', current?.slot.groups ?? []) }, [slots, current?.key]) // eslint-disable-line react-hooks/exhaustive-deps
  return { slots, setSlots, current: current?.slot ?? null }
}

/** The one group choice above the teacher's tabs: everyone, a group, or the groups of a class of the schedule. */
export function GroupPicker({ groups, ungrouped, slots, current }: { groups: string[] | null; ungrouped?: boolean; slots: ScheduleSlot[] | null; current: ScheduleSlot | null }) {
  const [value, setValue] = useGroupFilter(groups)
  const locale = currentLocale()
  if (!groups?.length) return null
  const combined = [...new Set((slots ?? []).filter(s => s.groups.length > 1).map(s => groupValue(s.groups)))]
  if (groupsOf(value).length > 1 && !combined.includes(value)) combined.push(value)
  return <div className="group-picker enter">
    <label><Icon name="user" size={15} /> <span>{tr(locale, 'Группа', 'Groupe', 'المجموعة')}</span>
      <select value={value} onChange={e => setValue(e.target.value)}>
        <option value="">{tr(locale, 'Все группы', 'Tous les groupes', 'كل المجموعات')}</option>
        {groups.map(g => <option key={g} value={g}>{g}</option>)}
        {(ungrouped || value === NO_GROUP) && <option value={NO_GROUP}>{tr(locale, 'Без группы', 'Sans groupe', 'بدون مجموعة')}</option>}
        {combined.length > 0 && <optgroup label={tr(locale, 'Вся группа', 'Groupe entier', 'المجموعة كلها')}>{combined.map(v => <option key={v} value={v}>{groupTitle(v)}</option>)}</optgroup>}
      </select>
    </label>
    {current && <span className="schedule-now"><span className="live-dot" aria-hidden="true" />{tr(locale, 'По расписанию', 'Selon l’emploi du temps', 'حسب الجدول')}: {slotText(current)}
      {value !== groupValue(current.groups) && <button type="button" className="ghost small-button" onClick={() => setValue(groupValue(current.groups))}>{tr(locale, 'Выбрать', 'Choisir', 'اختار')}</button>}</span>}
  </div>
}

/** «Расписание пар» in «Студенты»: the weekly classes and their groups; a class of several groups is the whole group. */
export function ScheduleEditor({ request, groups, slots, onChange }: { request: Request; groups: string[]; slots: ScheduleSlot[] | null; onChange: (slots: ScheduleSlot[]) => void }) {
  const locale = currentLocale()
  const [form, setForm] = useState<{ weekday: number; start: string; end: string; language: CourseLanguage | ''; groups: string[] }>({ weekday: 1, start: '09:00', end: '10:30', language: '', groups: [] })
  const [busy, setBusy] = useState(false)
  // No classes yet: the card opens by itself once, so the form to add the first one is in view.
  const box = useRef<HTMLDetailsElement>(null), opened = useRef(false)
  useEffect(() => { if (slots && !opened.current) { opened.current = true; if (slots.length === 0 && box.current) box.current.open = true } }, [slots])
  const toggle = useCallback((g: string) => setForm(f => ({ ...f, groups: f.groups.includes(g) ? f.groups.filter(x => x !== g) : [...f.groups, g] })), [])
  async function add(e: FormEvent) {
    e.preventDefault(); setBusy(true)
    const value = await request(() => post<{ slots: ScheduleSlot[] }>('/admin/schedule', { ...form, language: form.language || null }))
    setBusy(false)
    if (value) { onChange(value.slots); setForm(f => ({ ...f, groups: [] })) }
  }
  async function drop(slot: ScheduleSlot) {
    if (!window.confirm(tr(locale, `Убрать из расписания «${slotText(slot)}»?`, `Retirer « ${slotText(slot)} » de l’emploi du temps ?`, `تشيل «${slotText(slot)}» من الجدول؟`))) return
    const value = await request(() => remove<{ slots: ScheduleSlot[] }>(`/admin/schedule/${slot.id}`))
    if (value) onChange(value.slots)
  }
  return <details ref={box} className="card schedule-card enter">
    <summary className="card-title"><span className="chip-icon"><Icon name="clock" size={16} /></span> {tr(locale, 'Расписание пар', 'Emploi du temps', 'جدول الحصص')}
      <small className="muted">{slots ? tr(locale, `пар в неделю: ${slots.length}`, `séances par semaine : ${slots.length}`, `حصص في الأسبوع: ${slots.length}`) : ''}</small></summary>
    <p className="muted small">{tr(locale, 'Каждую неделю одинаково, время московское. Во время пары и за 15 минут до неё группа выбирается во всех вкладках сама. Несколько групп — пара всей группой.', 'Identique chaque semaine, heure de Moscou. Pendant une séance et 15 minutes avant, le groupe est choisi tout seul dans tous les onglets. Plusieurs groupes : séance du groupe entier.', 'نفس الشي كل أسبوع، بتوقيت موسكو. أثناء الحصة وقبلها بربع ساعة المجموعة بتتختار براها في كل التبويبات. أكتر من مجموعة يعني حصة للمجموعة كلها.')}</p>
    {slots && slots.length > 0 && <ul className="schedule-list">{slots.map(s => <li key={s.id}><span>{slotText(s)}</span>
      <button type="button" className="ghost danger small-button" onClick={() => drop(s)} aria-label={tr(locale, 'Убрать пару', 'Retirer la séance', 'شيل الحصة')}><Icon name="x" size={14} /></button></li>)}</ul>}
    <form className="schedule-form" onSubmit={add}>
      <select aria-label={tr(locale, 'День недели', 'Jour', 'اليوم')} value={form.weekday} onChange={e => setForm({ ...form, weekday: Number(e.target.value) })}>{DAYS.map((_, i) => <option key={i} value={i + 1}>{dayName(i + 1)}</option>)}</select>
      <input type="time" aria-label={tr(locale, 'Начало', 'Début', 'البداية')} required value={form.start} onChange={e => setForm({ ...form, start: e.target.value })} />
      <input type="time" aria-label={tr(locale, 'Конец', 'Fin', 'النهاية')} required value={form.end} onChange={e => setForm({ ...form, end: e.target.value })} />
      <select aria-label={tr(locale, 'Курс', 'Cours', 'الكورس')} value={form.language} onChange={e => setForm({ ...form, language: e.target.value as CourseLanguage | '' })}>
        <option value="">{tr(locale, 'Курс — любой', 'Cours — tous', 'أي كورس')}</option><option value="JAVA">Java</option><option value="PYTHON">Python</option></select>
      <div className="topic-filters schedule-groups" role="group" aria-label={tr(locale, 'Группы пары', 'Groupes de la séance', 'مجموعات الحصة')}>
        {groups.map(g => <button key={g} type="button" className={form.groups.includes(g) ? 'active' : ''} aria-pressed={form.groups.includes(g)} onClick={() => toggle(g)}>{g}</button>)}</div>
      <button className="primary" disabled={busy || !form.groups.length}>{tr(locale, 'Добавить пару', 'Ajouter la séance', 'ضيف الحصة')}</button>
    </form>
  </details>
}
