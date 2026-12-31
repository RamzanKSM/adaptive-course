import { currentLocale, tr } from './locale'
import { uiText } from './uiText'
import { CSSProperties, FormEvent, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { api, post, remove } from './api'
import { useUnsaved } from './unsaved'
import { DrawSound } from './drawSound'
import { Burst, Icon, useToast } from './fx'
import { plural } from './session'
import type { Id, Pair } from './types'
import './wheel.css'

type Request = <T>(action: () => Promise<T>) => Promise<T | undefined>
type Mode = 'ARROW' | 'ELIMINATION'
export type DrawSettings = {
  spinSeconds: number; mode: Mode; eliminationSeconds: number; winners: number; autoNext: boolean; topPercent: number; minPoints: number
  boardMinGrade: number; defaultPrize: string; surprisePrize: boolean; sound: boolean; volume: number
  chances: 'POINTS' | 'EQUAL'; bonus5: number; bonus4: number; bonus3: number
}
type SettingsView = DrawSettings & { defaults: DrawSettings }
type Person = { userId: Id; login: string; displayName: string; attended: boolean; points: number; grade: string | null; weight: number; reason?: 'BOARD' | 'TOP'; group?: string | null; memberOf?: string | null }
type Win = { userId: Id; login: string; displayName: string; absent: boolean }
type Run = { id: Id; mode: Mode; winners: number; prize: string; names: Id[]; wheel: Id[]; outs: Id[]; wins: Win[]; replacing: boolean; finished: boolean; manualWeights: boolean; createdAt: string }
type Step = { pick: { userId: Id; kind: 'WIN' | 'OUT' } | null; won: Id[]; run: Run }
type Wheel = {
  pairId: Id; topPercent: number; minPoints: number; boardMinGrade: number; pool: number; topCount: number; threshold: number | null
  candidates: Person[]; called: Person[]; others: Person[]; runs: Run[]; prize: string; settings: SettingsView
}

const time = (iso: string) => new Date(iso).toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit', timeZone: 'Europe/Moscow' })
const pts = (n: number) => tr(currentLocale(), `${n} ${plural(n, 'балл', 'балла', 'баллов')}`, `${n} points`, `${n} نقطة`)
const decimal = (n: number) => String(n).replace('.', ',')
const reasonText = (p: Person) => p.reason === 'BOARD' ? tr(currentLocale(), `${p.grade} у доски`, `${p.grade} au tableau`, `${p.grade} عند السبورة`) : p.reason === 'TOP' ? tr(currentLocale(), `топ: ${pts(p.points)}`, `meilleurs : ${pts(p.points)}`, `الأعلى: ${pts(p.points)}`)
  : p.grade ? tr(currentLocale(), `у доски: ${p.grade}`, `au tableau : ${p.grade}`, `عند السبورة: ${p.grade}`) : !p.attended ? tr(currentLocale(), 'не был', 'absent', 'غائب') : pts(p.points)
const prizeIcon = (prize: string) => prize.toLowerCase().includes('шоколад') ? '🍫' : '🎁'
const MODES: [Mode, string][] = [['ARROW', 'Стрелка'], ['ELIMINATION', 'Выбывание']]
const GRADES: [number, string][] = [[5, 'только 5'], [4, '4 и 5'], [3, '3, 4 и 5'], [2, 'любая']]
const gradeRule = (min: number) => min >= 5 ? tr(currentLocale(), 'пятёркой', 'la note 5', 'درجة ٥') : tr(currentLocale(), `оценкой ${min} и выше`, `la note ${min} ou plus`, `درجة ${min} أو أكثر`)
/** A weight typed by hand: any number above 0, with a comma or a dot; null when it is not one. */
const parseWeight = (text: string) => { const v = Number(text.trim().replace(',', '.')); return text.trim() && Number.isFinite(v) && v > 0 ? v : null }
const groupName = (p: Person) => p.group || tr(currentLocale(), 'без группы', 'sans groupe', 'بدون مجموعة')

function Choice<T extends string | number | boolean>({ label, value, options, onChange }: { label: string; value: T; options: [T, string][]; onChange: (value: T) => void }) {
  return <div className="period" role="group" aria-label={label}>
    {options.map(([key, title]) => <button key={String(key)} type="button" className={key === value ? 'active' : ''} aria-pressed={key === value} onClick={() => onChange(key)}>{title}</button>)}
  </div>
}

/** The settings of «Жребий»: on the settings tab and inside the panel. No limits, only defaults (the owner's wish). */
export function DrawSettingsForm({ request, initial, onSaved }: { request: Request; initial?: SettingsView; onSaved?: (value: SettingsView) => void }) {
  const [saved, setSaved] = useState<SettingsView | null>(initial ?? null)
  const [draft, setDraft] = useState<DrawSettings | null>(initial ?? null)
  const [busy, setBusy] = useState(false)
  const toast = useToast()
  useEffect(() => {
    if (initial) return
    request(() => api<SettingsView>('/admin/draw/settings')).then(v => { if (v) { setSaved(v); setDraft(v) } })
  }, [request, initial])
  useUnsaved('draw-settings', !!saved && !!draft && JSON.stringify({ ...draft, defaults: undefined }) !== JSON.stringify({ ...saved, defaults: undefined }))
  if (!saved || !draft) return <div className="sk sk-card" />
  const { defaults } = saved
  const fields = (s: DrawSettings) => JSON.stringify({ ...s, defaults: undefined })
  const dirty = fields(draft) !== fields(saved)
  const set = <K extends keyof DrawSettings>(key: K, value: DrawSettings[K]) => setDraft(d => d && { ...d, [key]: value })
  const num = (key: 'spinSeconds' | 'eliminationSeconds' | 'topPercent', title: string, unit: string, hint: string, max?: number) =>
    <label className="setting-row" key={key}>
      <div><b>{title} <span className="muted">{unit}</span></b><small className="muted">{hint}</small></div>
      <div className="limit-input"><input type="number" min={0} max={max} step="any" value={draft[key]} onChange={e => set(key, Math.max(0, Number(e.target.value) || 0))} />
        <small className="muted">{uiText("по умолчанию")} {decimal(defaults[key])}</small></div>
    </label>
  const whole = (key: 'winners' | 'minPoints' | 'bonus5' | 'bonus4' | 'bonus3', title: string, hint: string, min: number) =>
    <label className="setting-row" key={key}>
      <div><b>{title}</b><small className="muted">{hint}</small></div>
      <div className="limit-input"><input type="number" min={min} step={1} inputMode="numeric" value={draft[key]} onChange={e => set(key, Math.max(min, Math.floor(Number(e.target.value) || 0)))} />
        <small className="muted">{uiText("по умолчанию")} {defaults[key]}</small></div>
    </label>
  async function save(e: FormEvent) {
    e.preventDefault(); if (!draft) return
    setBusy(true)
    const value = await request(() => api<SettingsView>('/admin/draw/settings', { method: 'PUT', body: JSON.stringify({ ...draft, defaults: undefined }) }))
    setBusy(false)
    if (!value) return
    setSaved(value); setDraft(value); onSaved?.(value)
    toast({ tone: 'info', icon: 'check', title: uiText("Настройки жребия сохранены"), text: uiText("Применяются к следующему запуску") })
  }
  function testSound() { const s = new DrawSound(true, draft!.volume); s.unlock(); setTimeout(() => s.win(), 60) }

  return <form className="draw-settings" onSubmit={save} noValidate>
    <div className="setting-rows">
      <div className="setting-row"><div><b>{uiText("Формат")}</b><small className="muted">{uiText("«Стрелка» — победитель там, где остановилась стрелка. «Выбывание» — имя под стрелкой выбывает, пока не останутся победители.")}</small></div>
        <Choice label={uiText("Формат")} value={draft.mode} options={MODES.map(([value, label]) => [value, value === 'ARROW' ? tr(currentLocale(), label, 'Flèche', 'السهم') : tr(currentLocale(), label, 'Élimination', 'الإقصاء')])} onChange={v => set('mode', v)} /></div>
      {num('spinSeconds', tr(currentLocale(), "Время прокрутки", "Durée de rotation", "مدة الدوران"), 'с', tr(currentLocale(), "Прокрутка, которая выбирает победителя, и решающее выбывание.", "Rotation qui choisit le gagnant et élimination finale.", "الدوران لاختيار الفائز والإقصاء النهائي."))}
      {num('eliminationSeconds', tr(currentLocale(), "Время одного выбывания", "Durée d’une élimination", "مدة الإقصاء الواحد"), 'с', tr(currentLocale(), "Только для «Выбывания»: все выбывания, кроме решающего.", "Pour le mode élimination, sauf l’élimination finale.", "للوضع بالإقصاء، عدا الإقصاء النهائي."))}
      {whole('winners', tr(currentLocale(), "Число победителей", "Nombre de gagnants", "عدد الفائزين"), tr(currentLocale(), "Каждый победитель уходит с колеса, следующего выбирает новая прокрутка.", "Chaque gagnant quitte la roue ; une nouvelle rotation choisit le suivant.", "كل فائز بيخرج من العجلة والدوران التالي بيختار الفائز الجاي."), 1)}
      <div className="setting-row"><div><b>{uiText("Следующая прокрутка")}</b><small className="muted">{uiText("Вручную — каждую прокрутку запускаешь кнопкой. Сама — следующая начинается через секунду.")}</small></div>
        <Choice label={uiText("Следующая прокрутка")} value={draft.autoNext} options={[[false, tr(currentLocale(), "вручную", "manuellement", "يدوياً")], [true, tr(currentLocale(), "сама", "automatiquement", "تلقائياً")]]} onChange={v => set('autoNext', v)} /></div>
      {num('topPercent', tr(currentLocale(), "Доля топа", "Part des meilleurs", "نسبة المتصدرين"), '%', tr(currentLocale(), "Сколько процентов пришедших и не вызванных к доске попадают на колесо по баллам за пару (с округлением вверх, при равенстве проходят все).", "Pourcentage des présents non convoqués au tableau admis selon leurs points (arrondi au supérieur, tous les ex æquo passent).", "نسبة الحاضرين غير المستدعين للسبورة المؤهلين حسب النقاط، بالتقريب للأعلى وقبول كل المتعادلين."), 100)}
      {whole('minPoints', tr(currentLocale(), "Минимум баллов для топа", "Points minimums pour les meilleurs", "الحد الأدنى لنقاط المتصدرين"), tr(currentLocale(), "Меньше этого за пару — в топ не попадает.", "En dessous de ce seuil, l’étudiant ne fait pas partie des meilleurs.", "الأقل من الحد ما بيدخل قائمة المتصدرين."), 0)}
      <div className="setting-row"><div><b>{uiText("Шансы")}</b><small className="muted">{uiText("По баллам — шанс растёт с баллами за пару и бонусом за оценку у доски или на аттестации, сектор на колесе тем шире. В «Выбывании» наоборот: шире сектор у того, кто скорее выбудет.")}</small></div>
        <Choice label={uiText("Шансы")} value={draft.chances} options={[['POINTS', tr(currentLocale(), "по баллам", "selon les points", "حسب النقاط")], ['EQUAL', tr(currentLocale(), "равные", "égales", "متساوية")]]} onChange={v => set('chances', v)} /></div>
      {draft.chances === 'POINTS' && <>
        {whole('bonus5', tr(currentLocale(), "Бонус за 5", "Bonus pour 5", "مكافأة الدرجة ٥"), tr(currentLocale(), "Сколько баллов к весу добавляет пятёрка у доски или на аттестации за эту пару.", "Points ajoutés au poids pour un 5 au tableau ou à l’évaluation pendant la séance.", "النقاط المضافة للوزن لدرجة ٥ في السبورة أو الامتحان خلال الحصة."), 0)}
        {whole('bonus4', tr(currentLocale(), "Бонус за 4", "Bonus pour 4", "مكافأة الدرجة ٤"), tr(currentLocale(), "То же за четвёрку.", "Même chose pour un 4.", "نفس الشي للدرجة ٤."), 0)}
        {whole('bonus3', tr(currentLocale(), "Бонус за 3", "Bonus pour 3", "مكافأة الدرجة ٣"), tr(currentLocale(), "То же за тройку.", "Même chose pour un 3.", "نفس الشي للدرجة ٣."), 0)}
      </>}
      <div className="setting-row"><div><b>{uiText("Оценка у доски")}</b><small className="muted">{uiText("Какая оценка у доски или на аттестации на этой паре даёт место на колесе.")}</small></div>
        <Choice label={uiText("Оценка у доски")} value={draft.boardMinGrade} options={GRADES.map(([value, label]) => [value, value === 5 ? tr(currentLocale(), label, '5 seulement', '٥ فقط') : value === 2 ? tr(currentLocale(), label, 'toute note', 'أي درجة') : label])} onChange={v => set('boardMinGrade', v)} /></div>
      <label className="setting-row"><div><b>{uiText("Приз по умолчанию")}</b><small className="muted">{uiText("Подставляется в панель жребия; перед запуском можно поменять.")}</small></div>
        <input className="draw-prize-input" type="text" value={draft.defaultPrize} placeholder={defaults.defaultPrize} onChange={e => set('defaultPrize', e.target.value)} /></label>
      <div className="setting-row"><div><b>{uiText("Приз-сюрприз")}</b><small className="muted">{uiText("На проекторе вместо приза «🎁 ???», пока не выявлены все победители.")}</small></div>
        <button type="button" role="switch" aria-checked={draft.surprisePrize} aria-label={uiText("Приз-сюрприз")} className={`switch ${draft.surprisePrize ? 'on' : ''}`} onClick={() => set('surprisePrize', !draft.surprisePrize)}><span /></button></div>
      <div className="setting-row"><div><b>{uiText("Звуки")}</b><small className="muted">{uiText("Трещотка при вращении, «поп» на выбывании, фанфары на победу.")}</small></div>
        <button type="button" role="switch" aria-checked={draft.sound} aria-label={uiText("Звуки")} className={`switch ${draft.sound ? 'on' : ''}`} onClick={() => set('sound', !draft.sound)}><span /></button></div>
      <label className="setting-row"><div><b>{uiText("Громкость")} <span className="muted">{draft.volume}%</span></b></div>
        <div className="draw-volume"><input type="range" min={0} max={100} step={5} value={draft.volume} disabled={!draft.sound} onChange={e => set('volume', Number(e.target.value))} />
          <button type="button" className="ghost" disabled={!draft.sound} onClick={testSound}>{uiText("Проверить")}</button></div></label>
    </div>
    <div className="pair-actions">
      <button className="primary" disabled={!dirty || busy}>{busy ? uiText("Сохраняем…") : uiText("Сохранить настройки жребия")}</button>
      <button type="button" className="ghost" onClick={() => window.confirm(uiText("Вернуть настройки жребия к значениям по умолчанию? Изменения применятся после «Сохранить настройки жребия».")) && setDraft({ ...defaults })}>{uiText("Значения по умолчанию")}</button>
    </div>
  </form>
}

/** The settings tab block. */
export function DrawSettingsView({ request }: { request: Request }) {
  return <section className="analytics settings-page draw-settings-page">
    <div className="card enter">
      <h2 className="card-title"><span className="chip-icon"><Icon name="sparkle" size={16} /></span> {uiText("Жребий")}</h2>
      <p className="muted small">{uiText("Приз на паре: колесо из отличившихся у доски и лучших по задачам. Настройки общие для всех групп.")}</p>
      <DrawSettingsForm request={request} />
    </div>
  </section>
}

/** Teacher: who is on the wheel of a saved pair and why; names can be added or removed, then the wheel opens full screen. */
export function WheelPanel({ pair, request, onClose }: { pair: Pair; request: Request; onClose: () => void }) {
  const [wheel, setWheel] = useState<Wheel | null>(null)
  const [chosen, setChosen] = useState<Id[]>([])
  const [stage, setStage] = useState(false)
  const [prize, setPrize] = useState('')
  const [settingsOpen, setSettingsOpen] = useState(false)
  const [deleting, setDeleting] = useState<Id | null>(null)
  /** The weights typed by hand, as typed; they stay while the panel is open. */
  const [typed, setTyped] = useState<Record<Id, string>>({})
  /** The students of other groups: loaded when the teacher asks for them. */
  const [outsiders, setOutsiders] = useState<Person[] | null>(null)
  const [outsidersOpen, setOutsidersOpen] = useState(false)
  const toast = useToast()

  const load = useCallback((keepChoice: boolean) => request(() => api<Wheel>(`/admin/pairs/${pair.id}/wheel`)).then(v => {
    if (!v) return
    setWheel(v); setPrize(p => keepChoice && p ? p : v.prize)
    if (!keepChoice) setChosen(v.candidates.map(c => c.userId))
  }), [pair.id, request])
  useEffect(() => { load(false) }, [load])
  const loadOutsiders = useCallback(() => request(() => api<{ students: Person[] }>(`/admin/pairs/${pair.id}/wheel/outsiders`)).then(v => { if (v) setOutsiders(v.students) }), [pair.id, request])

  if (!wheel) return <section className="card wheel-panel enter"><p className="muted">{uiText("Собираем претендентов…")}</p></section>
  const others = [...wheel.called, ...wheel.others]
  const everyone = [...wheel.candidates, ...others, ...(outsiders ?? [])]
  const byId = new Map(everyone.map(p => [p.userId, p]))
  const added = [...others, ...(outsiders ?? [])].filter(p => chosen.includes(p.userId))
  const addable = others.filter(p => !chosen.includes(p.userId))
  const outsiderGroups = [...new Set((outsiders ?? []).filter(p => !chosen.includes(p.userId)).map(groupName))]
  const toggle = (id: Id) => setChosen(c => c.includes(id) ? c.filter(x => x !== id) : [...c, id])
  const chosenPeople = chosen.map(id => byId.get(id)).filter((p): p is Person => !!p)
  /** The hand-set weights of the chosen names that differ from the computed ones. */
  const manual = (p: Person) => { const text = typed[p.userId]; if (text === undefined) return null; const v = parseWeight(text); return v === p.weight ? null : v }
  const badWeight = chosenPeople.some(p => typed[p.userId] !== undefined && parseWeight(typed[p.userId]) === null)
  const names = chosenPeople.map(p => ({ ...p, weight: manual(p) ?? Math.max(1, p.weight) }))
  const manualWeights = Object.fromEntries(chosenPeople.flatMap(p => { const v = manual(p); return v === null ? [] : [[p.userId, v]] })) as Record<Id, number>
  const prizeName = prize.trim().replace(/\s+/g, ' ') || wheel.settings.defaultPrize
  const s = wheel.settings
  const total = names.reduce((sum, p) => sum + p.weight, 0)
  /** With the arrow, a chosen student's chance to win the first spin. */
  const chance = (p: Person) => {
    const weight = names.find(n => n.userId === p.userId)?.weight
    if (s.mode !== 'ARROW' || weight === undefined || badWeight) return null
    const percent = weight * 100 / total
    return tr(currentLocale(), `шанс ${percent < 1 ? '<1' : Math.round(percent)}%`, `chance ${percent < 1 ? '<1' : Math.round(percent)}%`, `الفرصة ${percent < 1 ? '<1' : Math.round(percent)}%`)
  }
  const typeWeight = (p: Person, text: string) => setTyped(t => { const { [p.userId]: _, ...rest } = t; return text === String(p.weight) ? rest : { ...t, [p.userId]: text } })
  const updateRun = (run: Run) => setWheel(w => w && { ...w, runs: w.runs.some(r => r.id === run.id) ? w.runs.map(r => r.id === run.id ? run : r) : [...w.runs, run] })
  async function deleteRun(id: Id) {
    const value = await request(() => remove<{ runs: Run[] }>(`/admin/pairs/${pair.id}/wheel/runs/${id}`))
    setDeleting(null)
    if (value) { setWheel(w => w && { ...w, runs: value.runs }); toast({ tone: 'info', icon: 'x', title: uiText("Запуск жребия удалён") }) }
  }

  return <section className="card wheel-panel enter" aria-label={uiText("Жребий")}>
    <div className="chart-head">
      <div>
        <h2 className="card-title">{uiText("Кто крутится за приз")}</h2>
      </div>
      <button type="button" className="icon-button" aria-label={uiText("Закрыть")} title={uiText("Закрыть")} onClick={onClose}><Icon name="x" /></button>
    </div>
    <p className="muted small">{uiText("На колесе: все с")} {gradeRule(wheel.boardMinGrade)} {uiText("у доски за эту пару и топ‑")}{decimal(wheel.topPercent)}{uiText("% по баллам за пару среди тех, кого не вызывали (")}{wheel.pool} {tr(currentLocale(), plural(wheel.pool, 'студент', 'студента', 'студентов'), 'étudiants', 'طالب')} → {wheel.topCount}{wheel.threshold !== null ? tr(currentLocale(), `, порог ${pts(wheel.threshold)}, при равенстве проходят все`, `, seuil ${pts(wheel.threshold)}, tous les ex æquo sont retenus`, `، الحد ${pts(wheel.threshold)}، وعند التعادل الكل بتأهل`) : uiText(", никто не проходит")}{uiText("). На проекторе видны только имена и приз.")}</p>
    <p className="muted small draw-summary">
      {s.mode === 'ARROW' ? uiText("Стрелка") : uiText("Выбывание")} · {s.winners} {tr(currentLocale(), plural(s.winners, 'победитель', 'победителя', 'победителей'), 'gagnants', 'فائز')} {uiText("· прокрутка")} {decimal(s.spinSeconds)} {uiText("с")}
      {s.mode === 'ELIMINATION' ? tr(currentLocale(), `, выбывание ${decimal(s.eliminationSeconds)} с`, `, élimination ${decimal(s.eliminationSeconds)} s`, `، الاستبعاد ${decimal(s.eliminationSeconds)} ثانية`) : ''} · {s.autoNext ? uiText("следующая сама") : uiText("каждая прокрутка по кнопке")}
      {s.chances === 'POINTS' ? tr(currentLocale(), ` · шансы по баллам (+${s.bonus5}/${s.bonus4}/${s.bonus3} за 5/4/3)`, ` · chances selon les points (+${s.bonus5}/${s.bonus4}/${s.bonus3} pour 5/4/3)`, ` · الفرص حسب النقاط (+${s.bonus5}/${s.bonus4}/${s.bonus3} للدرجات 5/4/3)`) : uiText(" · равные шансы")}{s.surprisePrize ? uiText(" · приз-сюрприз") : ''} · {s.sound ? tr(currentLocale(), `звук ${s.volume}%`, `son ${s.volume}%`, `الصوت ${s.volume}%`) : uiText("без звука")}
      <button type="button" className="row-link" onClick={() => setSettingsOpen(o => !o)}>{settingsOpen ? uiText("Скрыть настройки") : uiText("Настройки")}</button>
    </p>
    {settingsOpen && <div className="draw-settings-inline"><DrawSettingsForm request={request} initial={wheel.settings} onSaved={() => { load(true); if (outsiders) loadOutsiders(); setSettingsOpen(false) }} /></div>}
    <label className="wheel-add">{uiText("Приз")}
      <input type="text" value={prize} placeholder={wheel.settings.defaultPrize} onChange={e => setPrize(e.target.value)} /></label>
    {!wheel.candidates.length && !added.length && <p className="muted">{uiText("Пока никто не заработал место на колесе. Можно добавить студента вручную.")}</p>}
    <ul className="wheel-people">
      {[...wheel.candidates, ...added].map(p => <li key={p.userId}>
        <label><input type="checkbox" checked={chosen.includes(p.userId)} onChange={() => toggle(p.userId)} />
          <b>{p.displayName}</b> <small className="muted">{p.login}</small>{p.memberOf && <span className="group-tag">{p.memberOf}</span>}</label>
        <span className="wheel-person-tags">
          {chosen.includes(p.userId) && <span className="wheel-weight">
            <label>{uiText("вес")} <input type="text" inputMode="decimal" className={`wheel-weight-input ${typed[p.userId] !== undefined ? 'changed' : ''}`} aria-label={tr(currentLocale(), `Вес: ${p.displayName}`, `Poids : ${p.displayName}`, `الوزن: ${p.displayName}`)}
              aria-invalid={typed[p.userId] !== undefined && parseWeight(typed[p.userId]) === null} value={typed[p.userId] ?? String(p.weight)} onChange={e => typeWeight(p, e.target.value)} /></label>
            {typed[p.userId] !== undefined && <button type="button" className="wheel-weight-reset" aria-label={tr(currentLocale(), `Вернуть расчётный вес ${p.weight}`, `Rétablir le poids calculé ${p.weight}`, `استعادة الوزن المحسوب ${p.weight}`)} title={tr(currentLocale(), `Вернуть расчётный вес ${p.weight}`, `Rétablir le poids calculé ${p.weight}`, `استعادة الوزن المحسوب ${p.weight}`)} onClick={() => typeWeight(p, String(p.weight))}>↺</button>}
            {chance(p) && <small className="muted tabular">{chance(p)}</small>}
          </span>}
          <span className={`pill ${p.reason === 'BOARD' ? 'wheel-board' : p.reason === 'TOP' ? 'wheel-top' : ''}`}>{p.reason ? reasonText(p) : `${p.group !== undefined ? tr(currentLocale(), `другая группа · ${groupName(p)}`, `autre groupe · ${groupName(p)}`, `مجموعة أخرى · ${groupName(p)}`) : uiText("вручную")} · ${reasonText(p)}`}</span></span>
      </li>)}
    </ul>
    {addable.length > 0 && <label className="wheel-add">{uiText("Добавить вручную")}
      <select value="" onChange={e => { const id = Number(e.target.value); if (id) setChosen(c => [...c, id]) }}>
        <option value="">{uiText("Выбери студента…")}</option>
        {addable.map(p => <option key={p.userId} value={p.userId}>{p.displayName}{p.memberOf ? ` · ${p.memberOf}` : ''} — {reasonText(p)}</option>)}
      </select></label>}
    <div className="wheel-outsiders">
      <button type="button" className="row-link" aria-expanded={outsidersOpen} onClick={() => { setOutsidersOpen(o => !o); if (!outsiders) loadOutsiders() }}>{outsidersOpen ? uiText("Скрыть другие группы") : uiText("Из другой группы")}</button>
      {outsidersOpen && (!outsiders ? <p className="muted small">{uiText("Загружаем…")}</p> : !outsiderGroups.length ? <p className="muted small">{uiText("Больше добавить некого.")}</p> : <label className="wheel-add">{uiText("Студент другой группы")}
        <select value="" onChange={e => { const id = Number(e.target.value); if (id) setChosen(c => [...c, id]) }}>
          <option value="">{uiText("Выбери студента…")}</option>
          {outsiderGroups.map(g => <optgroup key={g} label={g}>
            {outsiders.filter(p => groupName(p) === g && !chosen.includes(p.userId)).map(p => <option key={p.userId} value={p.userId}>{p.displayName} — {reasonText(p)}</option>)}
          </optgroup>)}
        </select></label>)}
    </div>
    {wheel.runs.length > 0 && <div className="draw-history"><span className="control-label">{uiText("Запуски этой пары")}</span>
      {wheel.runs.map(r => <div key={r.id} className="draw-run">
        <span className="pill wheel-winner-pill">{prizeIcon(r.prize)} {r.prize}</span>
        <span className="draw-run-winners">{r.wins.length ? r.wins.map(w => <span key={w.userId} className={w.absent ? 'absent' : ''} title={w.absent ? uiText("Не было на паре") : undefined}>{w.displayName}</span>) : <span className="muted">{uiText("без победителя")}</span>}</span>
        <small className="muted">{time(r.createdAt)} · {r.mode === 'ARROW' ? uiText("стрелка") : uiText("выбывание")}{r.manualWeights ? uiText(" · веса вручную") : ''}{r.finished ? '' : uiText(" · не завершён")}</small>
        {deleting === r.id ? <span className="draw-run-confirm">{uiText("Удалить запуск?")}
          <button type="button" className="danger-solid" onClick={() => deleteRun(r.id)}>{uiText("Удалить")}</button>
          <button type="button" className="ghost" onClick={() => setDeleting(null)}>{uiText("Нет")}</button></span>
          : <button type="button" className="icon-button" aria-label={uiText("Удалить запуск")} title={uiText("Удалить запуск")} onClick={() => setDeleting(r.id)}><Icon name="x" size={16} /></button>}
      </div>)}</div>}
    <div className="pair-actions">
      <button type="button" className="primary" disabled={!names.length || badWeight} onClick={() => setStage(true)}><Icon name="sparkle" size={16} /> {uiText("Открыть колесо ·")} {names.length}</button>
      {badWeight && <small className="form-error">{uiText("Вес — число больше нуля")}</small>}
    </div>
    {stage && <WheelStage pairId={pair.id!} people={names} manualWeights={manualWeights} prize={prizeName} settings={wheel.settings} request={request} onRun={updateRun} onClose={() => setStage(false)} />}
  </section>
}

const COLORS = ['#5b3df5', '#ff6bd6', '#ffb224', '#10a067', '#2f6fde', '#ff6b2c', '#7cf2c8', '#c6f24e', '#e5484d', '#9b6dff']
const INK = new Set(['#ffb224', '#7cf2c8', '#c6f24e'])
/** A student's colour by place in the first wheel order, kept for the whole draw; the last skips the first one's colour. */
const colorOf = (i: number, n: number) => COLORS[(n > 1 && i === n - 1 && i % COLORS.length === 0 ? 1 : i) % COLORS.length]
/** Segments in proportion to the weights (or their inverse: the chance to drop out); start and size in degrees. */
function layout(ids: Id[], weightOf: (id: Id) => number, inverse: boolean) {
  const shares = ids.map(id => inverse ? 1 / weightOf(id) : weightOf(id)), total = shares.reduce((a, b) => a + b, 0) || 1
  const size = shares.map(x => x * 360 / total), start: number[] = []
  size.reduce((at, sz) => { start.push(at); return at + sz }, 0)
  return { start, size }
}
const C = 300, R = 290
/** Room for a name along the radius: from the rim's inner margin (22) to past the hub (r 34 + 14). */
const NAME_SPACE = R - 22 - 48
/** Pauses: how long a picked name stays on the wheel before it leaves; before an automatic next spin. */
const LEAVE_MS = 900, AUTO_NEXT_MS = 1200

function shuffle<T>(items: T[]) { const a = [...items]; for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1));[a[i], a[j]] = [a[j], a[i]] } return a }
const point = (deg: number, r = R) => { const a = deg * Math.PI / 180; return `${C + r * Math.sin(a)} ${C - r * Math.cos(a)}` }
const short = (name: string, max: number) => name.length <= max ? name : name.slice(0, max - 1) + '…'
/** A name too long for one large line goes on two (surname, then the rest), each at most 20 characters. */
function nameLines(name: string, fits: (lines: string[]) => boolean) {
  const words = name.trim().split(/\s+/), one = [short(name, 24)]
  return words.length < 2 || fits(one) ? one : [short(words[0], 20), short(words.slice(1).join(' '), 20)]
}
/** The rotation of an element now, in degrees, read from its computed transform (also during a CSS transition). */
function angleOf(el: Element) {
  const t = getComputedStyle(el).transform
  if (!t || t === 'none') return 0
  const m = new DOMMatrixReadOnly(t)
  return Math.atan2(m.b, m.a) * 180 / Math.PI
}

type Phase = 'ready' | 'spinning' | 'between' | 'done'

/**
 * The projected wheel: names and the prize only. Each spin is a step the server picks; the disc lands on it. ARROW: the
 * name under the arrow wins and leaves the wheel; ELIMINATION: it drops out until the winners are left. A winner not in
 * class is marked absent and a replacement is drawn.
 */
function WheelStage({ pairId, people, manualWeights, prize, settings, request, onRun, onClose }: {
  pairId: Id; people: Person[]; manualWeights: Record<Id, number>; prize: string; settings: DrawSettings; request: Request; onRun: (run: Run) => void; onClose: () => void
}) {
  const names = useMemo(() => new Map(people.map(p => [p.userId, p.displayName])), [people])
  const [order] = useState<Id[]>(() => shuffle(people.map(p => p.userId)))
  const [wheelIds, setWheelIds] = useState<Id[]>(order)
  const colorIndex = useMemo(() => new Map(order.map((id, i) => [id, i])), [order])
  const colorFor = (id: Id) => colorOf(colorIndex.get(id) ?? 0, order.length)
  const weights = useMemo(() => new Map(people.map(p => [p.userId, p.weight || 1])), [people])
  const weightOf = useCallback((id: Id) => weights.get(id) ?? 1, [weights])
  const [run, setRun] = useState<Run | null>(null)
  const [rotation, setRotation] = useState(0)
  const [duration, setDuration] = useState(0)
  const [phase, setPhase] = useState<Phase>('ready')
  const [last, setLast] = useState<Step['pick']>(null)
  const [leaving, setLeaving] = useState<Id | null>(null)
  const [burst, setBurst] = useState(0)
  const [revealed, setRevealed] = useState(!settings.surprisePrize)
  const [full, setFull] = useState(false)
  const ref = useRef<HTMLDivElement>(null), disc = useRef<HTMLDivElement>(null)
  const pending = useRef<Step | null>(null), before = useRef<Id[]>([]), runRef = useRef<Run | null>(null), timer = useRef(0), alive = useRef(true), nextRef = useRef<() => void>(() => undefined)
  const sound = useMemo(() => new DrawSound(settings.sound, settings.volume), [settings.sound, settings.volume])
  const reduced = useMemo(() => window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false, [])

  useEffect(() => {
    alive.current = true
    ref.current?.requestFullscreen?.().catch(() => undefined)
    const key = (e: KeyboardEvent) => { if (e.key === 'Escape' && !document.fullscreenElement) close() }
    const fs = () => setFull(!!document.fullscreenElement)
    window.addEventListener('keydown', key); document.addEventListener('fullscreenchange', fs)
    return () => {
      alive.current = false; window.clearTimeout(timer.current)
      window.removeEventListener('keydown', key); document.removeEventListener('fullscreenchange', fs)
      if (document.fullscreenElement) document.exitFullscreen().catch(() => undefined)
    }
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  // The ratchet: a click whenever another segment passes the arrow while the disc turns.
  const n = wheelIds.length
  const inverse = (run?.mode ?? settings.mode) === 'ELIMINATION' && !run?.replacing
  const segs = useMemo(() => layout(wheelIds, weightOf, inverse), [wheelIds, weightOf, inverse])
  useEffect(() => {
    if (phase !== 'spinning' || !disc.current || reduced) return
    let frame = 0, lastIndex = -1
    const loop = () => {
      if (!disc.current) return
      const pointer = ((-angleOf(disc.current) % 360) + 360) % 360
      let index = segs.start.length - 1
      while (index > 0 && segs.start[index] > pointer) index--
      if (index !== lastIndex) { if (lastIndex !== -1) sound.tick(); lastIndex = index }
      frame = requestAnimationFrame(loop)
    }
    frame = requestAnimationFrame(loop)
    return () => cancelAnimationFrame(frame)
  }, [phase, segs, sound, reduced])

  function close() { if (document.fullscreenElement) document.exitFullscreen().catch(() => undefined); onClose() }
  function enterFull() { ref.current?.requestFullscreen?.().catch(() => undefined) }
  const remember = (r: Run) => { runRef.current = r; setRun(r); onRun(r) }

  async function next() {
    if (phase === 'spinning') return
    sound.unlock(); window.clearTimeout(timer.current)
    setPhase('spinning'); setLast(null)
    let r = runRef.current
    if (!r) {
      const created = await request(() => post<{ run: Run }>(`/admin/pairs/${pairId}/wheel/runs`, { userIds: wheelIds, prize, weights: manualWeights }))
      if (!created) { setPhase('ready'); return }
      r = created.run; remember(r)
    }
    const wheel = r.wheel
    before.current = wheel; setWheelIds(wheel)
    const step = await request(() => post<Step>(`/admin/pairs/${pairId}/wheel/runs/${r!.id}/step`))
    if (!alive.current) return
    if (!step) { setPhase(r.wins.length || r.outs.length ? 'between' : 'ready'); return }
    if (!step.pick) { pending.current = step; land(); return }
    const at = layout(wheel, weightOf, r.mode === 'ELIMINATION' && !r.replacing), index = wheel.indexOf(step.pick.userId)
    const size = at.size[index]
    const decisive = step.pick.kind === 'WIN' || step.won.length > 0
    const seconds = decisive ? settings.spinSeconds : settings.eliminationSeconds
    const target = at.start[index] + size * (0.5 + (Math.random() - 0.5) * 0.6)
    const now = ((rotation % 360) + 360) % 360
    const delta = ((360 - target - now) % 360 + 360) % 360
    const turns = Math.max(1, Math.round(seconds * 1.1))
    pending.current = step
    setDuration(reduced ? 0 : seconds * 1000)
    setRotation(rotation + 360 * turns + delta)
    if (reduced || seconds <= 0) land()
  }
  nextRef.current = next

  function land() {
    const step = pending.current
    if (!step) return
    pending.current = null
    setLast(step.pick)
    if (step.pick?.kind === 'OUT') sound.pop()
    if (step.won.length) { sound.win(); setBurst(b => b + 1) }
    if (step.pick) setLeaving(step.pick.userId)
    timer.current = window.setTimeout(() => {
      if (!alive.current) return
      setLeaving(null); remember(step.run)
      if (step.run.finished) {
        // The finished wheel keeps its winners (an elimination's survivors, the arrow's last pick) so the class sees them.
        const out = step.pick?.kind === 'OUT' ? step.pick.userId : null
        setWheelIds(before.current.filter(id => id !== out))
        setPhase('done')
        if (!revealed) { setRevealed(true); sound.reveal(); setBurst(b => b + 1) }
      } else {
        setWheelIds(step.run.wheel); setPhase('between')
        if (settings.autoNext) timer.current = window.setTimeout(() => { if (alive.current) nextRef.current() }, AUTO_NEXT_MS)
      }
    }, step.pick ? LEAVE_MS : 0)
  }

  async function absent(userId: Id) {
    const r = runRef.current
    if (!r) return
    const value = await request(() => post<{ run: Run }>(`/admin/pairs/${pairId}/wheel/runs/${r.id}/absent`, { userId }))
    if (!value) return
    remember(value.run); setWheelIds(value.run.wheel); setLast(null); setPhase(value.run.finished ? 'done' : 'between')
  }

  const winners = (run?.wins ?? []).filter(w => !w.absent)
  const winnerIds = new Set(winners.map(w => w.userId))
  const segClass = (id: Id) => leaving === id ? 'wheel-seg-leaving' : phase !== 'done' ? '' : winnerIds.has(id) ? 'wheel-seg-win' : 'wheel-seg-dim'
  const wanted = run?.winners ?? settings.winners
  const fontOf = (lines: string[], seg: number) => Math.max(11, Math.min(30, Math.floor(seg * 1.6 / lines.length), Math.floor(NAME_SPACE / (0.62 * Math.max(...lines.map(l => l.length), 4)))))
  const pickName = last ? names.get(last.userId) ?? '' : ''
  const message = !last ? null : last.kind === 'OUT' ? <>{uiText("Выбывает:")} <b>{pickName}</b></>
    : <>{wanted > 1 ? tr(currentLocale(), `Победитель ${winners.length} из ${wanted}`, `Gagnant ${winners.length} sur ${wanted}`, `الفائز ${winners.length} من ${wanted}`) : uiText("Победитель")}: <b>{pickName}</b></>
  const nextLabel = !run ? tr(currentLocale(), "Крутить!", "Tourner !", "لف!") : run.replacing && !run.finished ? tr(currentLocale(), "Крутить замену", "Tirer un remplaçant", "اختار بديل") : tr(currentLocale(), "Крутить дальше", "Continuer à tourner", "واصل اللف")

  return <div ref={ref} className="wheel-stage" role="dialog" aria-modal="true" aria-label={uiText("Жребий")}>
    {!full && document.fullscreenEnabled && <button type="button" className="wheel-full" onClick={enterFull}>{uiText("⛶ На весь экран")}</button>}
    <button type="button" className="wheel-close" aria-label={uiText("Закрыть колесо")} onClick={close}><Icon name="x" size={22} /></button>
    <div className="wheel-head">
      <h2 className="wheel-title">{uiText("Жребий")} <span>{revealed ? prizeIcon(prize) : '🎁'}</span></h2>
      <p className={`wheel-prize ${revealed && settings.surprisePrize ? 'revealed' : ''}`}>{uiText("Разыгрываем:")} <b>{revealed ? prize : '???'}</b></p>
    </div>
    <div className="wheel-area">
      <div className="wheel-pointer" aria-hidden="true" />
      <div ref={disc} className="wheel-disc" style={{ transform: `rotate(${rotation}deg)`, transitionDuration: `${duration}ms` } as CSSProperties}
        onTransitionEnd={e => { if (e.target === disc.current) land() }}>
        <svg viewBox="0 0 600 600" role="img" aria-label={tr(currentLocale(), `На колесе ${n} ${plural(n, 'имя', 'имени', 'имён')}`, `${n} noms sur la roue`, `${n} اسم في العجلة`)}>
          {n === 1 ? <circle cx={C} cy={C} r={R} fill={colorFor(wheelIds[0])} className={segClass(wheelIds[0])} />
            : wheelIds.map((id, i) => { const a = segs.start[i], sz = segs.size[i]
              return <path key={`s${id}`} d={`M ${C} ${C} L ${point(a)} A ${R} ${R} 0 ${sz > 180 ? 1 : 0} 1 ${point(a + sz)} Z`}
                fill={colorFor(id)} stroke="#1b1830" strokeWidth="2" className={segClass(id)} /> })}
          {wheelIds.map((id, i) => {
            const sz = n === 1 ? 360 : segs.size[i], color = colorFor(id)
            const lines = nameLines(names.get(id) ?? '', one => fontOf(one, sz) >= 22), size = fontOf(lines, sz)
            return <g key={`n${id}`} transform={`rotate(${segs.start[i] + sz / 2 - 90} ${C} ${C})`} className={segClass(id) === 'wheel-seg-dim' ? 'wheel-seg-dim' : ''}>
              <text x={C + R - 22} y={C} textAnchor="end" dominantBaseline="middle" fontSize={size} fill={INK.has(color) ? '#15141a' : '#fff'} className="wheel-name">
                {lines.map((line, k) => <tspan key={k} x={C + R - 22} dy={k === 0 ? `${-(lines.length - 1) * 0.55}em` : '1.1em'}>{line}</tspan>)}</text>
            </g>
          })}
          <circle cx={C} cy={C} r={34} fill="#1b1830" stroke="#fff" strokeWidth="4" />
        </svg>
      </div>
    </div>
    <div className="wheel-bottom" aria-live="polite">
      <Burst trigger={burst} count={40} />
      {phase === 'done' ? <div className="wheel-result">
        {winners.length > 0 && <span className="wheel-result-label">{winners.length > 1 ? uiText("Приз получают") : uiText("Приз получает")}{revealed ? <> — <b className="wheel-result-prize">{prize}</b></> : ''}</span>}
        <div className="wheel-winners">{winners.map(w => <span key={w.userId} className="wheel-winner">
          <b className={`wheel-result-name ${winners.length > 1 ? 'small' : ''}`}>{w.displayName}</b>
          <button type="button" className="wheel-absent" onClick={() => absent(w.userId)} title={uiText("Победителя нет в аудитории: разыграть замену")}>{uiText("Нет на паре")}</button>
        </span>)}</div>
        {!winners.length && <span className="wheel-result-label">{uiText("Победителей не осталось")}</span>}
        <div className="wheel-buttons"><button type="button" className="primary" onClick={close}>{uiText("Готово")}</button></div>
      </div> : <div className="wheel-progress">
        {message && <p className="wheel-message">{message}</p>}
        {winners.length > 0 && <p className="wheel-so-far">{winners.length > 1 ? uiText("Победители") : uiText("Победитель")}: {winners.map(w => w.displayName).join(', ')}</p>}
        {phase !== 'spinning' && <button type="button" className="primary wheel-spin" disabled={!n} onClick={next}>{nextLabel}</button>}
        {phase === 'between' && settings.autoNext && <small className="wheel-auto">{uiText("Следующая прокрутка сейчас начнётся…")}</small>}
      </div>}
    </div>
  </div>
}
