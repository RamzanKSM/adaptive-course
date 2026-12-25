import { BoardTaskBank } from './boardTaskBank'
import { AttestationPulse, CheckpointBanner, checkpointEndedText } from './attestationCheckpoint'
import './board-controls.css'
import { checkText, currentLocale, LocaleSwitch, tr, useLocale } from './locale'
import { saveLocale } from './profile'
import { splitStatement, withoutShownCode } from './lecture'
import { uiText } from './uiText'
import { CSSProperties, DragEvent, FormEvent, KeyboardEvent, ReactNode, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import CodeMirror from '@uiw/react-codemirror'
import { api, ApiError, patch, post, remove, setStationToken, stationToken } from './api'
import { ConsolePanel } from './console'
import { checkCodeStyle } from './codeStyle'
import { CodeStyleWarnings } from './CodeStyleWarnings'
import { EDITOR_EXTENSIONS, FALLBACK_CODE, Markdown } from './editor'
import { Icon, initials, useToast } from './fx'
import { parseDate } from './game'
import { groupCourse, moscow } from './pairs'
import { groupsOf, groupTitle, groupValue, NO_GROUP, useGroupFilter, useOneGroup } from './groups'
import { dayNumber, dayString, lagText, plural, shortDay, StatusChip } from './session'
import type {
  BoardAdminItem, BoardAdminTest, BoardAnswers, BoardAssessment, BoardAttestationPool, BoardCheck, BoardCoverage, BoardCurrent, BoardFormat, BoardGrade, BoardItemKind, BoardJournal, BoardLine,
  BoardMember, BoardOverview, BoardPacePlan, BoardReportItem, BoardRun, BoardScore, BoardSettings, BoardStation, BoardStatus, BoardStudentGrade, BoardStudentItem,
  BoardCheckpoint, BoardStudentTest, BoardTestSummary, ConsoleRun, CourseLanguage, Id, StationCurrent,
} from './types'

type Request = <T>(action: () => Promise<T>) => Promise<T | undefined>

const COURSES: [CourseLanguage, string][] = [['JAVA', 'Java'], ['PYTHON', 'Python']]
const courseTitle = (language: CourseLanguage) => COURSES.find(c => c[0] === language)?.[1] ?? language
const GRADES: BoardGrade[] = ['2', '3', '4', '5']
const STUDENT_POLL_MS = 5_000, BOARD_ACTIVE_POLL_MS = 1_000, ADMIN_POLL_MS = 2_000, AUTOSAVE_MS = 5_000, AUTOSAVE_DEBOUNCE_MS = 1_200, LOGOUT_SECONDS = 10

/** The kinds of items in their fixed order: title, the phrase of the call dialog, minutes and weight (as the backend). */
const KINDS: BoardItemKind[] = ['parsons', 'fix', 'code']
export const KIND: Record<BoardItemKind, { title: string; phrase: string; minutes: number; weight: number }> = {
  parsons: { title: 'Собери программу', phrase: 'собери программу', minutes: 2, weight: 1 },
  fix: { title: 'Исправь ошибку', phrase: 'исправь ошибку', minutes: 2, weight: 2 },
  code: { title: 'Напиши код', phrase: 'напиши код', minutes: 3, weight: 3 },
}
export function kindLabel(kind: BoardItemKind, phrase = false): string {
  const ru = phrase ? KIND[kind].phrase : KIND[kind].title
  const fr = { parsons: 'Assembler le programme', fix: 'Corriger l’erreur', code: 'Écrire le code' }[kind]
  const ar = { parsons: 'رتب البرنامج', fix: 'صحح الخطأ', code: 'اكتب الكود' }[kind]
  return tr(currentLocale(), ru, phrase ? fr.toLowerCase() : fr, ar)
}
/** Known kinds in the canonical order; missing or empty → all three (as the backend's default). */
export const canonical = (kinds: readonly string[] | null | undefined) => { const known = KINDS.filter(k => kinds?.includes(k)); return known.length ? known : [...KINDS] }
export const minutesOf = (kinds: BoardItemKind[], durationSeconds?: number | null) => durationSeconds ? Math.round(durationSeconds / 60) : kinds.reduce((sum, k) => sum + KIND[k].minutes, 0)
/** «1», «0,5», «0». */
const decimal = (n: number) => String(Math.round(n * 100) / 100).replace('.', ',')
/** «7 минут», «7,5 минуты» (an attestation's time may be fractional). */
export const minutesText = (n: number) => tr(currentLocale(), Number.isInteger(n) ? `${n} ${plural(n, 'минуту', 'минуты', 'минут')}` : `${decimal(n)} минуты`, `${decimal(n)} min`, `${decimal(n)} دقيقة`)

/** An attestation (one «Напиши код» over the plan, at the student's own computer) rather than the test at the board. */
export const isAttestation = (t: { format?: BoardFormat | null } | null | undefined) => t?.format === 'ATTESTATION'
const ATTESTATION_MINUTES = 15
/** The attestation's time in minutes, fractions kept; without a duration — the default 15. */
export const attestationMinutes = (durationSeconds?: number | null) => durationSeconds ? Math.round(durationSeconds / 60 * 100) / 100 : ATTESTATION_MINUTES

export const ms = (value: string | null | undefined) => value ? parseDate(value).getTime() : NaN
/** «5:07», never negative. */
export const clock = (left: number) => { const s = Math.max(0, Math.ceil(left / 1000)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}` }
/** «15 окт · 11:20» in Moscow time. */
const dayTime = (value: string | null | undefined) => { if (!value) return '—'; const m = moscow(value); return `${shortDay(dayNumber(m.date))} · ${m.time}` }
const dayOnly = (value: string | null | undefined) => value ? shortDay(dayNumber(moscow(value).date)) : '—'

/** Re-renders every `step` ms and returns the client clock. */
export function useNow(step = 1000) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => { const timer = setInterval(() => setNow(Date.now()), step); return () => clearInterval(timer) }, [step])
  return now
}

export function GradeChip({ grade, small }: { grade: BoardGrade | string | null | undefined; small?: boolean }) {
  if (!grade) return <span className="muted">—</span>
  return <span className={`grade-chip g${grade} ${small ? 'small' : ''}`}>{grade}</span>
}

/** A line of code with its indentation kept and marked by guides (Python needs it). */
function CodeText({ text }: { text: string }) {
  const indent = /^[ \t]*/.exec(text)?.[0] ?? ''
  return <code className="parsons-code">{indent && <span className="parsons-indent">{indent}</span>}{text.slice(indent.length) || ' '}</code>
}

// ═════════ Student ═════════

/**
 * This browser's token for the test at the board (X-Board-Device): the browser that starts the test owns it, the
 * student's other open sessions see «Тест идёт на другом компьютере» and cannot save, run or finish it.
 */
let memoryDevice = ''
function boardDevice() {
  const fresh = () => globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(36).slice(2)}`
  try { let value = localStorage.getItem('rmzn-board-device'); if (!value) { value = fresh(); localStorage.setItem('rmzn-board-device', value) } return value }
  catch { return memoryDevice ||= fresh() }
}
const deviceHeaders = () => ({ 'X-Board-Device': boardDevice() })
const boardPost = <T,>(path: string, body?: unknown) => api<T>(path, { method: 'POST', headers: deviceHeaders(), body: body === undefined ? undefined : JSON.stringify(body) })

/** Where the test screen saves answers, runs and finishes: the student's own account (this browser's device token) or the board station. */
export interface BoardTestApi { base: string; headers: () => Record<string, string> }
export const STUDENT_BOARD_API: BoardTestApi = { base: '/board/tests', headers: deviceHeaders }
export const STATION_BOARD_API: BoardTestApi = { base: '/station/tests', headers: () => ({}) }

/** Polls GET /board/current while a student is signed in. set() replaces the state at once and drops answers already on the way. */
export function useBoardCurrent(enabled: boolean) {
  const { locale } = useLocale()
  const [current, setCurrent] = useState<BoardCurrent | null>(null)
  const seq = useRef(0), polling = useRef(false)
  const period = current?.test ? BOARD_ACTIVE_POLL_MS : STUDENT_POLL_MS
  useEffect(() => {
    if (!enabled) { seq.current++; setCurrent(null); return }
    let alive = true
    let timer: ReturnType<typeof setTimeout> | undefined
    const tick = async () => {
      if (polling.current) { timer = setTimeout(tick, period); return }
      polling.current = true
      const id = ++seq.current
      try {
        const value = await api<BoardCurrent>('/board/current', { headers: deviceHeaders() })
        if (alive && id === seq.current) setCurrent(value)
      } catch { /* Retry after the normal interval. */ }
      finally { polling.current = false }
      if (alive) timer = setTimeout(tick, period)
    }
    void tick()
    return () => { alive = false; clearTimeout(timer) }
  }, [enabled, period, locale])
  const set = useCallback((value: BoardCurrent | null) => { seq.current++; setCurrent(value) }, [])
  return [current, set] as const
}

/** «Тебя вызвали к доске» (or «на аттестацию»): over any page while the call is active. */
export function BoardCallDialog({ call, onStarted }: { call: NonNullable<BoardCurrent['call']>; onStarted: (test: BoardStudentTest) => void }) {
  useLocale()
  const now = useNow()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const left = ms(call.expiresAt) - now
  const kinds = canonical(call.kinds)
  const attest = isAttestation(call)
  const test = tr(currentLocale(), `Тест на ${minutesText(minutesOf(kinds, call.durationSeconds))}: ${kinds.map(k => kindLabel(k, true)).join(', ')}.`, `Test de ${minutesText(minutesOf(kinds, call.durationSeconds))} : ${kinds.map(k => kindLabel(k, true)).join(', ')}.`, `اختبار لمدة ${minutesText(minutesOf(kinds, call.durationSeconds))}: ${kinds.map(k => kindLabel(k, true)).join('، ')}.`)
  // The test starts at the board station: this browser only tells the student to go there. An attestation always starts here.
  if (call.canStart === false && !attest) return <div className="board-call-backdrop" role="dialog" aria-modal="true" aria-labelledby="board-call-title">
    <div className="board-call">
      <div className="board-call-locale"><LocaleSwitch preserveState save={saveLocale} /></div>
      <span className="board-call-icon"><Icon name="flag" size={30} /></span>
      <h2 id="board-call-title" className="display small">{uiText("Тебя вызывают к доске")}</h2>
      <p>{uiText("Подойди к компьютеру у доски и нажми «Начать тест» рядом со своим именем.")} {test}</p>
      <p className="muted small">{tr(currentLocale(), "Здесь ничего нажимать не нужно — твой урок на этом устройстве останется открытым.", "Tu n’as rien à faire ici : ta leçon restera ouverte sur cet appareil.", "ما محتاج تضغط أي حاجة هنا — درسك حيظل مفتوح في الجهاز ده.")}</p>
      {left > 0 && <small className="muted tabular">{uiText("Вызов действует ещё")} {clock(left)}</small>}
    </div>
  </div>
  async function start() {
    setBusy(true); setError('')
    try { const test = await boardPost<BoardStudentTest>(`/board/tests/${call.id}/start`); onStarted({ ...test, format: test.format ?? call.format }) }
    catch (e) { setError(e instanceof Error ? e.message : attest ? tr(currentLocale(), "Не удалось начать аттестацию", "Impossible de commencer l’évaluation", "تعذر بدء الامتحان") : tr(currentLocale(), "Не удалось начать тест", "Impossible de commencer le test", "تعذر بدء الاختبار")); setBusy(false) }
  }
  if (attest) return <div className="board-call-backdrop" role="dialog" aria-modal="true" aria-labelledby="board-call-title">
    <div className="board-call">
      <div className="board-call-locale"><LocaleSwitch preserveState save={saveLocale} /></div>
      <span className="board-call-icon"><Icon name="award" size={30} /></span>
      <h2 id="board-call-title" className="display small">{uiText("Тебя вызвали на аттестацию")}</h2>
      <p>{uiText("Одна задача на")} {minutesText(attestationMinutes(call.durationSeconds))}{uiText(". Отвечай за своим компьютером. Пока идёт аттестация, уроки и помощник закрыты.")}</p>
      {error && <p className="form-error" role="alert">{error}</p>}
      <button type="button" className="primary big" disabled={busy} onClick={start} autoFocus>{busy ? <><span className="spinner" aria-hidden="true" /> {uiText("Начинаем…")}</> : <>{uiText("Начать аттестацию")} <Icon name="arrow" /></>}</button>
      {left > 0 && <small className="muted tabular">{uiText("Вызов действует ещё")} {clock(left)}</small>}
    </div>
  </div>
  return <div className="board-call-backdrop" role="dialog" aria-modal="true" aria-labelledby="board-call-title">
    <div className="board-call">
      <div className="board-call-locale"><LocaleSwitch preserveState save={saveLocale} /></div>
      <span className="board-call-icon"><Icon name="flag" size={30} /></span>
      <h2 id="board-call-title" className="display small">{uiText("Тебя вызвали к доске")}</h2>
      <p>{test} {uiText("Таймер запустится, когда нажмёшь «Начать тест».")}</p>
      {error && <p className="form-error" role="alert">{error}</p>}
      <button type="button" className="primary big" disabled={busy} onClick={start} autoFocus>{busy ? <><span className="spinner" aria-hidden="true" /> {uiText("Начинаем…")}</> : <>{uiText("Начать тест")} <Icon name="arrow" /></>}</button>
      {left > 0 && <small className="muted tabular">{uiText("Вызов действует ещё")} {clock(left)}</small>}
    </div>
  </div>
}

/** The code font on the projector (editor, console, «Собери программу»): A− / A+, remembered in this browser. */
const CODE_KEY = 'rmzn-board-code-size', CODE_MIN = 16, CODE_MAX = 32, CODE_DEFAULT = 21
function useCodeSize() {
  const [size, setSize] = useState(() => {
    try { const stored = Number(localStorage.getItem(CODE_KEY)); return stored >= CODE_MIN && stored <= CODE_MAX ? stored : CODE_DEFAULT } catch { return CODE_DEFAULT }
  })
  const zoom = useCallback((delta: number) => setSize(current => {
    const next = Math.max(CODE_MIN, Math.min(CODE_MAX, current + delta))
    try { localStorage.setItem(CODE_KEY, String(next)) } catch { /* private mode: not remembered */ }
    return next
  }), [])
  return [size, zoom] as const
}

type SaveState = 'saved' | 'dirty' | 'saving' | 'error'
type ParsonsItem = Extract<BoardStudentItem, { kind: 'parsons' }>
type FixItem = Extract<BoardStudentItem, { kind: 'fix' }>
type CodeItem = Extract<BoardStudentItem, { kind: 'code' }>
type RunKind = 'code' | 'fix'

/**
 * The test on the classroom PC (projector): one timer for the chosen items, shown one at a time with steps, autosave,
 * «Завершить тест». At 0 the answers lock and are submitted; the server would finish the test with the last autosave anyway.
 * Nothing here shows the solution, the checks or a grade.
 */
export function BoardTestScreen({ test, name, onFinished, endpoints = STUDENT_BOARD_API }: { test: BoardStudentTest; name: string; onFinished: () => void; endpoints?: BoardTestApi }) {
  const { locale } = useLocale() // Re-render translated labels as the selected language and catalog change.
  const [items, setItems] = useState(test.items)
  // Polls can provide translated text while the assignment revision stays the same.
  const displayedItems = useMemo(() => new Map(test.items.map(item => [itemKey(item), item])), [test.items])
  const initialAnswer = (item: BoardStudentItem, answers: BoardAnswers) => {
    const saved = answers[itemKey(item)]
    return item.kind === 'parsons' ? placedOf(item, Array.isArray(saved) ? saved : undefined)
      : typeof saved === 'string' ? saved : item.kind === 'fix' ? item.program : starterOf(item)
  }
  const [answers, setAnswers] = useState<BoardAnswers>(() => Object.fromEntries(test.items.map(item => [itemKey(item), initialAnswer(item, test.answers)])))
  const latest = useRef(answers)
  latest.current = answers
  const touched = (item: BoardStudentItem) => {
    const answer = answers[itemKey(item)]
    return item.kind === 'parsons' ? Array.isArray(answer) && answer.length > 0 : answer !== (item.kind === 'fix' ? item.program : starterOf(item))
  }
  const setAnswer = (key: string, value: string | string[]) => {
    setAnswers(current => ({ ...current, [key]: value }))
    setStyleRuns(current => { const next = { ...current }; delete next[key]; return next })
    edited(key)
  }
  const [step, setStep] = useState(0)
  const active = items[Math.min(step, items.length - 1)]

  // The server clock decides: endsAt is compared with the client clock shifted by the server's «now» of the last poll.
  const offset = useMemo(() => { const server = ms(test.now); return Number.isNaN(server) ? 0 : server - Date.now() }, [test.now])
  const now = useNow(250)
  const left = ms(test.endsAt) - (test.pausedAt ? ms(test.pausedAt) : now + offset)
  const over = !test.pausedAt && left <= 0
  const [finishing, setFinishing] = useState(false)
  const [finishRevision, setFinishRevision] = useState<number | null>(null)
  const [finishStyle, setFinishStyle] = useState<{ key: string; title: string; warnings: ReturnType<typeof checkCodeStyle> }[]>([])
  const [styleRuns, setStyleRuns] = useState<Record<string, { source: string; warnings: ReturnType<typeof checkCodeStyle> }>>({})
  const [error, setError] = useState('')
  const locked = over || finishing || !!test.pausedAt
  const done = useRef(false)
  /** An attestation: the same screen, its own words («Сдать работу»). */
  const attest = isAttestation(test)
  const finishText = attest ? tr(currentLocale(), "Сдать работу", "Remettre le travail", "تسليم الحل") : tr(currentLocale(), "Завершить тест", "Terminer le test", "إنهاء الاختبار")

  /** The revision of the test this screen shows; saves carry it, so the server drops answers typed for a replaced item. */
  const revision = useRef(test.revision ?? 0)
  const send = <T,>(action: string, method: string, body?: unknown) =>
    api<T>(`${endpoints.base}/${test.id}/${action}`, { method, headers: endpoints.headers(), body: body === undefined ? undefined : JSON.stringify(body) })

  // ───── autosave: shortly after an edit stops and every few seconds while something is unsaved ─────
  const [save, setSave] = useState<SaveState>('saved')
  const dirty = useRef(false), saving = useRef(false)
  const persist = useCallback(async () => {
    if (!dirty.current || saving.current || done.current) return
    dirty.current = false; saving.current = true; setSave('saving')
    try {
      await send<{ savedAt: string }>('answers', 'PUT', { ...changedAnswers(), revision: revision.current })
      setSave(dirty.current ? 'dirty' : 'saved')
    } catch { dirty.current = true; setSave('error') }
    finally { saving.current = false }
  }, [test.id])
  /** Only the items edited on this screen go to the server; the rest keep what is saved there. */
  const changed = useRef(new Set<string>())
  const changedAnswers = (): BoardAnswers => Object.fromEntries(Object.entries(latest.current).filter(([kind]) => changed.current.has(kind)))
  const edited = (kind: string) => { changed.current.add(kind); dirty.current = true; setSave('dirty') }
  useEffect(() => {
    if (!dirty.current) return
    const timer = setTimeout(persist, AUTOSAVE_DEBOUNCE_MS)
    return () => clearTimeout(timer)
  }, [answers, persist])
  useEffect(() => { const timer = setInterval(persist, AUTOSAVE_MS); return () => clearInterval(timer) }, [persist])

  const finish = useCallback(async (confirmedRevision: number) => {
    if (done.current || confirmedRevision !== revision.current) return
    done.current = true; setFinishing(true); setFinishRevision(null); setError('')
    try { await send<{ finished: boolean }>('finish', 'POST', { ...changedAnswers(), revision: confirmedRevision }); onFinished() }
    catch (e) {
      // Time is up or the server already closed the test (e.g. the teacher finished it): the answers are on the server.
      if (e instanceof ApiError && e.code === 'BOARD_TEST_OVER') { onFinished(); return }
      if (e instanceof ApiError) { done.current = false; setFinishing(false); setError(e.message); return }
      done.current = false; setFinishing(false); setError(tr(currentLocale(), `Нет связи с сервером — нажми «${finishText}» ещё раз.`, `Connexion au serveur perdue — appuie à nouveau sur « ${finishText} ».`, `الاتصال بالسيرفر انقطع — اضغط «${finishText}» تاني.`))
    }
  }, [test.id, onFinished]) // eslint-disable-line react-hooks/exhaustive-deps
  // A stale local deadline must never submit a test just extended by the teacher.
  useEffect(() => { if (over) void persist() }, [over, persist])

  // ───── «Запустить» (code and fix; each item keeps its own console) ─────
  const [stdin, setStdin] = useState('')
  const [runs, setRuns] = useState<Record<string, { console: ConsoleRun; n: number }>>({})
  const [running, setRunning] = useState<string | null>(null)
  const [checkpointMessage, setCheckpointMessage] = useState<string | null>(null)
  async function runItem(item: FixItem | CodeItem, text: string) {
    const key = itemKey(item)
    setStyleRuns(current => ({ ...current, [key]: { source: text, warnings: checkCodeStyle(item.language, text) } }))
    setRunning(key); setError('')
    try {
      const result = await send<{ console: ConsoleRun; checkpoint?: BoardCheckpoint | null }>('run', 'POST', { item: key, code: text, revision: revision.current, stdin })
      setRuns(r => ({ ...r, [key]: { console: result.console, n: (r[key]?.n ?? 0) + 1 } }))
      setCheckpointMessage(result.checkpoint?.message ?? null)
    }
    catch (e) { setError(e instanceof Error ? e.message : tr(currentLocale(), "Не удалось запустить программу", "Impossible d’exécuter le programme", "تعذر تشغيل البرنامج")) }
    finally { setRunning(null) }
  }

  // ───── the teacher replaced an item: a new revision; the replaced items start over, the others keep the local answers ─────
  const [replaced, setReplaced] = useState<{ kinds: BoardItemKind[]; n: number } | null>(null)
  const [addedNotice, setAddedNotice] = useState<{ kinds: BoardItemKind[]; n: number } | null>(null)
  const [removedNotice, setRemovedNotice] = useState<{ kinds: BoardItemKind[]; n: number } | null>(null)
  const seenItems = useRef<typeof items | null>(null)
  useEffect(() => { if (!addedNotice) return; const timer = setTimeout(() => setAddedNotice(null), 10_000); return () => clearTimeout(timer) }, [addedNotice])
  useEffect(() => { if (!removedNotice) return; const timer = setTimeout(() => setRemovedNotice(null), 10_000); return () => clearTimeout(timer) }, [removedNotice])
  useEffect(() => {
    const next = test.revision ?? 0
    if (next === revision.current || !test.items?.length) return
    const previousRevision = revision.current
    revision.current = next
    setFinishRevision(null)
    setFinishStyle([])
    setStyleRuns({})
    // Compared with the items of the previous revision (a ref): the state captured here could lag behind and report
    // the same added item again on every later revision (autosave, polling) — the notices piled up on the board.
    const before = new Set((seenItems.current ?? items).map(itemKey))
    seenItems.current = test.items
    const replacedItems = test.items.filter(i => before.has(itemKey(i)) && (i.replacedRevision ?? 0) > previousRevision)
    const added = test.items.filter(i => !before.has(itemKey(i)))
    const after = new Set(test.items.map(itemKey))
    const removedItems = items.filter(i => !after.has(itemKey(i)))
    // The teacher removed an item: the step stays on the item the student looks at (or the nearest one).
    const activeKey = active ? itemKey(active) : null
    const at = test.items.findIndex(i => itemKey(i) === activeKey)
    if (at >= 0) setStep(at); else setStep(s => Math.max(0, Math.min(s, test.items.length - 1)))
    for (const item of removedItems) changed.current.delete(itemKey(item))
    if (removedItems.length) {
      setRuns(r => Object.fromEntries(Object.entries(r).filter(([key]) => after.has(key))))
      setRemovedNotice(current => ({ kinds: removedItems.map(i => i.kind), n: (current?.n ?? 0) + 1 }))
    }
    setItems(test.items)
    setAnswers(current => {
      const updated = { ...current }
      for (const item of [...replacedItems, ...added]) updated[itemKey(item)] = initialAnswer(item, test.answers)
      return updated
    })
    for (const item of replacedItems) changed.current.delete(itemKey(item))
    if (added.length) setAddedNotice(current => ({ kinds: added.map(i => i.kind), n: (current?.n ?? 0) + 1 }))
    if (!replacedItems.length) return
    setRuns(r => Object.fromEntries(Object.entries(r).filter(([key]) => !replacedItems.some(i => itemKey(i) === key))))
    setReplaced(current => ({ kinds: replacedItems.map(i => i.kind), n: (current?.n ?? 0) + 1 }))
  }, [test.revision]) // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => { if (!replaced) return; const timer = setTimeout(() => setReplaced(null), 10_000); return () => clearTimeout(timer) }, [replaced])

  useEffect(() => { if (!addedNotice) return; const timer = setTimeout(() => setAddedNotice(null), 10_000); return () => clearTimeout(timer) }, [addedNotice])
  useEffect(() => { if (!removedNotice) return; const timer = setTimeout(() => setRemovedNotice(null), 10_000); return () => clearTimeout(timer) }, [removedNotice])

  // Steps: ← → between the tabs (WAI-ARIA tabs pattern).
  const tabs = useRef<(HTMLButtonElement | null)[]>([])
  const onTabKey = (e: KeyboardEvent<HTMLButtonElement>, i: number) => {
    const to = e.key === 'ArrowRight' ? (i + 1) % items.length : e.key === 'ArrowLeft' ? (i - 1 + items.length) % items.length
      : e.key === 'Home' ? 0 : e.key === 'End' ? items.length - 1 : null
    if (to === null) return
    e.preventDefault(); setStep(to); tabs.current[to]?.focus()
  }

  const low = left < 60_000
  const [codeSize, zoom] = useCodeSize()
  const toolbar = (item: BoardStudentItem, run?: ReactNode) => <div className="board-toolbar">
    <span className="board-file">{item.language === 'PYTHON' ? 'main.py' : 'Solution.java'}</span>
    <span className="board-zoom" role="group" aria-label={uiText("Размер шрифта кода")}>
      <button type="button" disabled={codeSize <= CODE_MIN} onClick={() => zoom(-2)} aria-label={uiText("Уменьшить шрифт кода")} title={uiText("Мельче")}>A−</button>
      <button type="button" disabled={codeSize >= CODE_MAX} onClick={() => zoom(2)} aria-label={uiText("Увеличить шрифт кода")} title={uiText("Крупнее")}>A+</button>
    </span>
    {run}
  </div>
  const askFinish = () => {
          setFinishStyle(items.flatMap((item, index) => {
            const source = answers[itemKey(item)]
            if (item.kind === 'parsons' || typeof source !== 'string' || !touched(item)) return []
            const warnings = checkCodeStyle(item.language, source)
            return warnings.length ? [{ key: itemKey(item), title: `${index + 1}. ${displayedItems.get(itemKey(item))?.title || item.title || kindLabel(item.kind)}`, warnings }] : []
          }))
          setFinishRevision(revision.current)
  }
  /** Under the work: run, the previous and the next item; «Завершить» only on the last one. */
  const actions = (i: number, run?: ReactNode) => {
    const next = items[i + 1], prev = items[i - 1]
    return <nav className="board-actions-row" aria-label={uiText("Переход между заданиями")}>
      {run}
      {prev && <button type="button" className="ghost big board-prev" onClick={() => setStep(i - 1)}><Icon name="back" size={18} /> {kindLabel(prev.kind)}</button>}
      {next ? <button type="button" className="primary big board-next" onClick={() => setStep(i + 1)}>{tr(currentLocale(), 'Дальше', 'Suivant', 'التالي')}: {kindLabel(next.kind)} <Icon name="arrow" size={18} /></button>
        : <button type="button" className="primary big board-next" disabled={locked} onClick={askFinish}><Icon name="flag" size={18} /> {finishText}</button>}
    </nav>
  }
  return <main className="board-screen board-split" style={{ '--board-code': `${codeSize}px` } as CSSProperties}>
    <header className="board-bar">
      <div className="board-who">
        <span className="avatar" aria-hidden="true">{initials(name)}</span>
        <span><small>{attest ? uiText("Аттестация") : uiText("Ответ у доски")}</small><b>{name}</b></span>
      </div>
      {items.length > 1 ? <div className="board-steps" role="tablist" aria-label={uiText("Задания теста")}>
        {items.map((item, i) => <button key={itemKey(item)} ref={el => { tabs.current[i] = el }} type="button" role="tab" id={`board-tab-${itemKey(item)}`}
          aria-selected={item === active} aria-controls={`board-panel-${itemKey(item)}`} tabIndex={item === active ? 0 : -1}
          className={`board-step ${item === active ? 'active' : ''} ${touched(item) ? 'touched' : ''}`} onClick={() => setStep(i)} onKeyDown={e => onTabKey(e, i)}>
          <span className="board-num">{i + 1}</span>
          <span className="board-step-title">{kindLabel(item.kind)}</span>
          {touched(item) && <span className="board-step-mark" title={uiText("Ты уже начал это задание")}><Icon name="check" size={15} /><span className="sr-only">{uiText("начато")}</span></span>}
        </button>)}
      </div> : <span />}
      <div className={`board-timer ${low ? 'low' : ''} ${over ? 'over' : ''}`} role="timer" aria-live="off" aria-label={tr(currentLocale(), `Осталось ${clock(left)}`, `Temps restant : ${clock(left)}`, `المتبقي ${clock(left)}`)}>
        <Icon name="clock" size={20} /><span className="tabular">{clock(left)}</span>{test.pausedAt && <small>{tr(currentLocale(), 'Пауза', 'Pause', 'إيقاف مؤقت')}</small>}
      </div>
      <div className="board-bar-actions">
        <SaveBadge state={locked ? 'saved' : save} />
      </div>
    </header>
    {error && <p className="board-error" role="alert">{error}</p>}
    {attest && <CheckpointBanner checkpoint={test.checkpoint} message={test.checkpoint?.status ? null : checkpointMessage} />}
    {replaced && <p key={replaced.n} className="board-notice" role="status"><Icon name="refresh" size={20} /> {uiText("Задание заменено:")} {replaced.kinds.map(k => `«${kindLabel(k)}»`).join(', ')}{uiText(". Начни его заново — таймер идёт дальше.")}</p>}
    {addedNotice && <p key={addedNotice.n} className="board-notice" role="status"><Icon name="flag" size={20} /> {uiText("Добавлено задание:")} {addedNotice.kinds.map(k => `«${kindLabel(k)}»`).join(', ')}</p>}
    {removedNotice && <p key={removedNotice.n} className="board-notice" role="status"><Icon name="x" size={20} /> {tr(currentLocale(), "Преподаватель убрал задание:", "L’enseignant a retiré l’exercice :", "المعلم شال التمرين:")} {removedNotice.kinds.map(k => `«${kindLabel(k)}»`).join(', ')}</p>}
    <div className="board-body">
      {items.map((item, i) => {
        const displayed = displayedItems.get(itemKey(item)) ?? item
        const { title, statement } = displayed
        const parts = statement ? splitStatement(withoutShownCode(statement, item.kind === 'parsons' ? [item.before, ...item.lines.map(l => l.text), item.after].join('\n') : item.kind === 'fix' ? item.program : starterOf(item))) : null
        const awaitingLocale = test.contentLocale != null && test.contentLocale !== locale
        const translating = awaitingLocale || displayed.translationStatus === 'pending'
        const unavailable = !awaitingLocale && displayed.translationStatus === 'unavailable'
        const head = <>
          <p className="board-item-eyebrow">{items.length > 1 && tr(currentLocale(), `${i + 1} из ${items.length} · `, `${i + 1} sur ${items.length} · `, `${i + 1} من ${items.length} · `)}{kindLabel(item.kind)}</p>
          {item === active && (translating || unavailable) && <p className="board-translation-status" role="status">{translating ? <><span className="spinner" aria-hidden="true" /> {tr(locale, 'Переводим задание…', 'Traduction de l’exercice…', 'جاري ترجمة السؤال…')}</> : tr(locale, 'Перевод пока недоступен. Показан исходный текст.', 'Traduction indisponible pour le moment. Le texte original est affiché.', 'الترجمة غير متاحة حالياً. النص الأصلي ظاهر.')}</p>}
          {title && <h2 className="board-task-title">{title}</h2>}
          {item.kind === 'fix' && <p className="board-callout"><Icon name="target" size={22} /> {uiText("В программе есть ошибка: она работает не так, как требует условие. Найди и исправь её.")}</p>}
          {parts && <div className="board-statement"><Markdown>{parts.text}</Markdown>
            {parts.expected && <div className="expected"><h3>{tr(currentLocale(), 'Должно получиться', 'Résultat attendu', 'المفروض يطلع')}</h3>{parts.expected.before && <Markdown>{parts.expected.before}</Markdown>}<pre className="output-box">{parts.expected.output || ' '}</pre>{parts.expected.after && <Markdown>{parts.expected.after}</Markdown>}</div>}
            {parts.hint && <Markdown>{`## ${tr(currentLocale(), 'Подсказка', 'Indice', 'تلميح')}\n\n${parts.hint}`}</Markdown>}</div>}
        </>
        return <section key={itemKey(item)} id={`board-panel-${itemKey(item)}`} className="board-item" hidden={item !== active}
          role={items.length > 1 ? 'tabpanel' : undefined} aria-labelledby={items.length > 1 ? `board-tab-${itemKey(item)}` : undefined} aria-label={items.length > 1 ? undefined : kindLabel(item.kind)}>
          {item.kind === 'parsons' ? <Parsons item={item} placed={Array.isArray(answers[itemKey(item)]) ? answers[itemKey(item)] as string[] : []} locked={locked} head={head} toolbar={toolbar(item)} actions={actions(i)} onChange={ids => setAnswer(itemKey(item), ids)} />
            : <>
              <div className="board-task">{head}</div>
              <div className="board-work">
                {toolbar(item)}
                <CodeMirror className="code-editor board-editor" value={typeof answers[itemKey(item)] === 'string' ? answers[itemKey(item)] as string : ''} extensions={EDITOR_EXTENSIONS[item.language]} editable={!locked} readOnly={locked}
                  onChange={value => setAnswer(itemKey(item), value)}
                  aria-label={item.kind === 'fix' ? tr(currentLocale(), `Программа с ошибкой на ${courseTitle(item.language)}`, `Programme erroné en ${courseTitle(item.language)}`, `برنامج فيه خطأ بلغة ${courseTitle(item.language)}`) : tr(currentLocale(), `Редактор решения на ${courseTitle(item.language)}`, `Éditeur de solution ${courseTitle(item.language)}`, `محرر الحل بلغة ${courseTitle(item.language)}`)} />
                {styleRuns[itemKey(item)]?.source === answers[itemKey(item)] && <CodeStyleWarnings warnings={styleRuns[itemKey(item)].warnings} />}
                {item.kind === 'code' && item.bankTask && <label className="board-stdin">{tr(currentLocale(), "Входные данные", "Données d’entrée", "بيانات الإدخال")}<textarea rows={3} maxLength={10000} disabled={locked} value={stdin} onChange={e => setStdin(e.target.value)} /></label>}
                {runs[itemKey(item)] && <ConsolePanel key={runs[itemKey(item)]!.n} run={runs[itemKey(item)]!.console} origin="run" language={item.language} onHide={() => setRuns(r => { const rest = { ...r }; delete rest[itemKey(item)]; return rest })} />}
                {actions(i, <button type="button" className="ghost board-run-button" disabled={locked || running !== null || !(typeof answers[itemKey(item)] === 'string' ? answers[itemKey(item)] as string : '').trim()} onClick={() => runItem(item, typeof answers[itemKey(item)] === 'string' ? answers[itemKey(item)] as string : '')}>
                  {running === itemKey(item) ? <><span className="spinner" aria-hidden="true" /> {uiText("Запускаем…")}</> : <><Icon name="terminal" size={18} /> {uiText("Запустить")}</>}</button>)}
              </div>
            </>}
        </section>
      })}
    </div>
    {finishRevision !== null && finishRevision === (test.revision ?? 0) && !locked && <div className="board-call-backdrop" role="dialog" aria-modal="true" aria-labelledby="board-confirm-title">
      <div className="board-call board-finish-confirm">
        <h2 id="board-confirm-title" className="title">{finishText}?</h2>
        <p>{attest ? uiText("Работа отправится преподавателю, изменить её") : uiText("Ответы отправятся преподавателю, изменить их")} {uiText("будет нельзя. Осталось")} {clock(left)}.</p>
        {items.some(i => !touched(i)) && <p className="board-confirm-warn">{uiText("Не начато:")} {items.filter(i => !touched(i)).map(i => `«${kindLabel(i.kind)}»`).join(', ')}.</p>}
        {finishStyle.length > 0 && <div className="board-finish-style">{finishStyle.map(({ key, title, warnings }) => <div key={key}><b>{title}</b><CodeStyleWarnings warnings={warnings} /></div>)}</div>}
        <div className="board-confirm-actions">
          <button type="button" className="ghost big" onClick={() => setFinishRevision(null)} autoFocus>{attest ? uiText("Продолжить") : uiText("Продолжить тест")}</button>
          <button type="button" className="primary big" onClick={() => finish(finishRevision)}>{attest ? uiText("Сдать") : uiText("Завершить")}</button>
        </div>
      </div>
    </div>}
    {finishing && <div className="board-call-backdrop" role="status"><div className="board-call"><span className="spinner big-spinner" aria-hidden="true" /><h2 className="title">{over ? tr(currentLocale(), `Время вышло — сдаём ${attest ? uiText("работу") : uiText("тест")}…`, `Temps écoulé — envoi en cours…`, `الزمن انتهى — جاري التسليم…`) : attest ? uiText("Сдаём работу…") : uiText("Сдаём тест…")}</h2></div></div>}
  </main>
}

const itemKey = (item: { itemKey?: string | null; kind: BoardItemKind }) => item.itemKey || item.kind
const starterOf = (item: CodeItem) => item.starterCode || FALLBACK_CODE[item.language]
/** The saved order of «Собери программу» without unknown or repeated ids. */
const placedOf = (item: ParsonsItem | undefined, saved: string[] | null | undefined) => {
  const known = new Set(item?.lines.map(l => l.id))
  return [...new Set(saved ?? [])].filter(id => known.has(id))
}

/**
 * «Собери программу»: the statement in the left pane; in the right one the sheet (the fixed code before and after, the
 * student's program between them) and the pool of lines right under it; the root has no box of its own, so both panes are columns of the item.
 * Click a pool line to append it; ↑ ↓ ✕ in the program; native drag & drop to reorder and to move between pool and program.
 * Every control is a focusable button, and focus follows the line it acted on.
 */
function Parsons({ item, placed, locked, head, toolbar, actions, onChange }: { actions: ReactNode; item: ParsonsItem; placed: string[]; locked: boolean; head: ReactNode; toolbar: ReactNode; onChange: (ids: string[]) => void }) {
  const byId = useMemo(() => new Map(item.lines.map(l => [l.id, l])), [item.lines])
  const program = placed.map(id => byId.get(id)).filter((l): l is BoardLine => !!l)
  const pool = item.lines.filter(l => !placed.includes(l.id))
  const root = useRef<HTMLDivElement>(null)
  const list = useRef<HTMLOListElement>(null)
  const focus = useRef<string | null>(null)
  useLayoutEffect(() => { if (focus.current) { root.current?.querySelector<HTMLElement>(focus.current)?.focus(); focus.current = null } })
  const [drag, setDrag] = useState<string | null>(null)
  const [dropAt, setDropAt] = useState<number | null>(null)
  const [overPool, setOverPool] = useState(false)
  const [said, setSaid] = useState('')
  const text = (id: string) => byId.get(id)?.text.trim() ?? ''

  function add(id: string) {
    const i = pool.findIndex(l => l.id === id), other = pool[i + 1] ?? pool[i - 1]
    focus.current = other ? `[data-pool="${other.id}"]` : `[data-placed="${id}"] [data-act="remove"]`
    onChange([...placed, id]); setSaid(tr(currentLocale(), `Строка добавлена в программу: ${text(id)}`, `Ligne ajoutée au programme : ${text(id)}`, `السطر اتضاف للبرنامج: ${text(id)}`))
  }
  function move(index: number, delta: -1 | 1) {
    const to = index + delta
    if (to < 0 || to >= placed.length) return
    const ids = [...placed]; [ids[index], ids[to]] = [ids[to], ids[index]]
    const id = placed[index]
    // A button at the edge becomes disabled: keep focus on the line by moving it to the other arrow.
    focus.current = `[data-placed="${id}"] [data-act="${to === 0 ? 'down' : to === placed.length - 1 ? 'up' : delta < 0 ? 'up' : 'down'}"]`
    onChange(ids); setSaid(tr(currentLocale(), `Строка ${to + 1} из ${placed.length}: ${text(id)}`, `Ligne ${to + 1} sur ${placed.length} : ${text(id)}`, `السطر ${to + 1} من ${placed.length}: ${text(id)}`))
  }
  function back(index: number) {
    const id = placed[index], other = placed[index + 1] ?? placed[index - 1]
    focus.current = other ? `[data-placed="${other}"] [data-act="remove"]` : `[data-pool="${id}"]`
    onChange(placed.filter(x => x !== id)); setSaid(tr(currentLocale(), `Строка убрана из программы: ${text(id)}`, `Ligne retirée du programme : ${text(id)}`, `السطر اتشال من البرنامج: ${text(id)}`))
  }
  function dropInto(at: number, id: string) {
    const from = placed.indexOf(id)
    const ids = placed.filter(x => x !== id)
    ids.splice(from >= 0 && from < at ? at - 1 : at, 0, id)
    if (ids.join() !== placed.join()) onChange(ids)
  }

  // ───── drag & drop: the insertion point is found by the pointer against the rows' middles ─────
  const reset = () => { setDrag(null); setDropAt(null); setOverPool(false) }
  const start = (e: DragEvent, id: string) => {
    if (locked) { e.preventDefault(); return }
    e.dataTransfer.setData('text/plain', id); e.dataTransfer.effectAllowed = 'move'; setDrag(id)
  }
  const dragged = (e: DragEvent) => { const id = drag ?? e.dataTransfer.getData('text/plain'); return byId.has(id) ? id : null }
  function overProgram(e: DragEvent<HTMLOListElement>) {
    if (!drag) return
    e.preventDefault(); e.dataTransfer.dropEffect = 'move'
    const rows = [...(list.current?.querySelectorAll<HTMLElement>('[data-placed]') ?? [])]
    const at = rows.findIndex(row => { const r = row.getBoundingClientRect(); return e.clientY < r.top + r.height / 2 })
    setDropAt(at < 0 ? rows.length : at)
  }
  function dropProgram(e: DragEvent<HTMLOListElement>) {
    e.preventDefault()
    const id = dragged(e)
    if (id) dropInto(dropAt ?? placed.length, id)
    reset()
  }
  const leave = (e: DragEvent, clear: () => void) => { if (!e.currentTarget.contains(e.relatedTarget as Node | null)) clear() }

  const fixed = (code: string, where: string) => code ? <div className="parsons-fixed" aria-label={where}>
    {code.split('\n').map((line, i) => <div key={i} className="parsons-row"><span className="parsons-grip" aria-hidden="true" /><CodeText text={line} /></div>)}
  </div> : null

  return <div ref={root} className={`parsons ${locked ? 'locked' : ''} ${drag ? 'dragging' : ''}`}>
    <div className="board-task">
      {head}
    </div>
    <div className="board-work">
      {toolbar}
      <div className="parsons-sheet">
        {fixed(item.before, tr(currentLocale(), "Код до твоей программы — менять не нужно", "Code avant ton programme — aucune modification nécessaire", "الكود قبل برنامجك — ما محتاج تعديل"))}
        <div className="parsons-zone">
          <div className="parsons-zone-head"><b>{uiText("Твоя программа")}</b><small>{program.length ? `${program.length} ${tr(currentLocale(), plural(program.length, 'строка', 'строки', 'строк'), program.length === 1 ? 'ligne' : 'lignes', 'سطر')}` : uiText("пока пусто")}</small></div>
          <ol ref={list} className={`parsons-program ${dropAt !== null ? 'drop-target' : ''}`} aria-label={uiText("Твоя программа")}
            onDragOver={overProgram} onDrop={dropProgram} onDragLeave={e => leave(e, () => setDropAt(null))}>
            {program.map((line, i) => <li key={line.id} data-placed={line.id} draggable={!locked} onDragStart={e => start(e, line.id)} onDragEnd={reset}
              className={`parsons-row placed ${drag === line.id ? 'is-dragged' : ''} ${dropAt === i ? 'drop-before' : ''} ${dropAt === program.length && i === program.length - 1 ? 'drop-after' : ''}`}>
              <span className="parsons-grip" aria-hidden="true">⋮⋮</span>
              <CodeText text={line.text} />
              <span className="parsons-tools">
                <button type="button" data-act="up" disabled={locked || i === 0} onClick={() => move(i, -1)} aria-label={tr(currentLocale(), `Поднять строку ${i + 1}`, `Monter la ligne ${i + 1}`, `ارفع السطر ${i + 1}`)} title={uiText("Поднять")}>↑</button>
                <button type="button" data-act="down" disabled={locked || i === program.length - 1} onClick={() => move(i, 1)} aria-label={tr(currentLocale(), `Опустить строку ${i + 1}`, `Descendre la ligne ${i + 1}`, `نزل السطر ${i + 1}`)} title={uiText("Опустить")}>↓</button>
                <button type="button" data-act="remove" className="parsons-remove" disabled={locked} onClick={() => back(i)} aria-label={tr(currentLocale(), `Убрать строку ${i + 1} обратно в «Строки»`, `Renvoyer la ligne ${i + 1} dans « Lignes »`, `رجع السطر ${i + 1} لقائمة السطور`)} title={uiText("Убрать в «Строки»")}>✕</button>
              </span>
            </li>)}
            {!program.length && <li className={`parsons-empty ${dropAt !== null ? 'drop-before' : ''}`}>{uiText("Нажми на строку ниже или перетащи её сюда")}</li>}
          </ol>
        </div>
        {fixed(item.after, tr(currentLocale(), "Код после твоей программы — менять не нужно", "Code après ton programme — aucune modification nécessaire", "الكود بعد برنامجك — ما محتاج تعديل"))}
      </div>
      <div className={`parsons-pool ${overPool ? 'drop-target' : ''}`}
        onDragOver={e => { if (drag && placed.includes(drag)) { e.preventDefault(); e.dataTransfer.dropEffect = 'move'; setOverPool(true) } }}
        onDragLeave={e => leave(e, () => setOverPool(false))}
        onDrop={e => { e.preventDefault(); const id = dragged(e); if (id && placed.includes(id)) onChange(placed.filter(x => x !== id)); reset() }}>
        <div className="parsons-zone-head"><b>{uiText("Строки")}</b><small>{pool.length ? uiText("нажми, чтобы добавить в конец программы") : uiText("все строки в программе")}</small></div>
        {item.extraLines > 0 && <p className="parsons-extra-note"><Icon name="x" size={18} /> {uiText("Одна строка лишняя — её не используй.")}</p>}
        <ul className="parsons-pool-list" aria-label={uiText("Строки")}>
          {pool.map(line => <li key={line.id}>
            <div role="button" tabIndex={locked ? -1 : 0} aria-disabled={locked} data-pool={line.id} className="parsons-row pooled" draggable={!locked}
              onDragStart={e => start(e, line.id)} onDragEnd={reset} aria-label={tr(currentLocale(), `Добавить строку: ${line.text.trim()}`, `Ajouter la ligne : ${line.text.trim()}`, `أضف السطر: ${line.text.trim()}`)}
              onClick={() => !locked && add(line.id)} onKeyDown={e => { if (!locked && (e.key === 'Enter' || e.key === ' ')) { e.preventDefault(); add(line.id) } }}>
              <span className="parsons-grip" aria-hidden="true">⋮⋮</span>
              <CodeText text={line.text} />
              <span className="parsons-add" aria-hidden="true"><Icon name="plus" size={18} /></span>
            </div>
          </li>)}
        </ul>
      </div>
      {actions}
    </div>
    <p className="sr-only" aria-live="polite">{said}</p>
  </div>
}

function SaveBadge({ state }: { state: SaveState }) {
  const text = state === 'saved' ? tr(currentLocale(), 'Сохранено', 'Enregistré', 'اتحفظ') : state === 'error' ? tr(currentLocale(), 'Не сохранено — повторим', 'Non enregistré — nouvel essai', 'ما اتحفظ — حنحاول تاني') : tr(currentLocale(), 'Сохраняем…', 'Enregistrement…', 'جاري الحفظ…')
  return <span className={`board-save ${state}`} aria-live="polite">{state === 'saved' ? <Icon name="check" size={16} /> : state === 'error' ? <Icon name="x" size={16} /> : <span className="spinner" aria-hidden="true" />}{text}</span>
}

/** The student's other open session while the test runs on the board PC: nothing to edit, it goes back once the test is over. */
export function BoardElsewhere({ test, name }: { test: BoardStudentTest; name: string }) {
  const offset = useMemo(() => { const server = ms(test.now); return Number.isNaN(server) ? 0 : server - Date.now() }, [test.now])
  const left = ms(test.endsAt) - (useNow() + offset)
  if (isAttestation(test)) return <main className="board-screen board-done">
    <div className="board-done-card">
      <span className="board-call-icon"><Icon name="award" size={30} /></span>
      <h1 className="display small">{uiText("Аттестация идёт на другом компьютере")}</h1>
      <p className="muted">{name}</p>
      <p>{uiText("Здесь ничего делать не нужно — отвечай там, где начал аттестацию. Уроки и помощник откроются, когда сдашь работу.")}</p>
      {left > 0 && <p className="board-done-count">{uiText("Осталось")} <b className="tabular">{clock(left)}</b></p>}
    </div>
  </main>
  return <main className="board-screen board-done">
    <div className="board-done-card">
      <span className="board-call-icon"><Icon name="flag" size={30} /></span>
      <h1 className="display small">{uiText("Тест идёт на компьютере у доски")}</h1>
      <p className="muted">{name}</p>
      <p>{uiText("Здесь ничего делать не нужно — отвечай за компьютером у доски. Эта страница вернётся к уроку, когда тест закончится.")}</p>
      {left > 0 && <p className="board-done-count">{uiText("Осталось")} <b className="tabular">{clock(left)}</b></p>}
    </div>
  </main>
}

/** After the test: no grade on this screen; the student is signed out after a short countdown. */
export function BoardDone({ onLogout }: { onLogout: () => void }) {
  const [left, setLeft] = useState(LOGOUT_SECONDS)
  const fired = useRef(false)
  useEffect(() => { const timer = setInterval(() => setLeft(s => Math.max(0, s - 1)), 1000); return () => clearInterval(timer) }, [])
  useEffect(() => { if (left === 0 && !fired.current) { fired.current = true; onLogout() } }, [left, onLogout])
  return <main className="board-screen board-done">
    <div className="board-done-card">
      <span className="board-done-icon"><Icon name="check" size={44} /></span>
      <h1 className="display">{uiText("Тест сдан")}</h1>
      <p>{uiText("Преподаватель посмотрит ответы и скажет оценку.")}</p>
      <p className="board-done-count">{uiText("Выход из аккаунта через")} <b className="tabular">{left}</b> {tr(currentLocale(), plural(left, 'секунду', 'секунды', 'секунд'), left === 1 ? 'seconde' : 'secondes', 'ثانية')}</p>
      <button type="button" className="ghost big" onClick={() => { if (!fired.current) { fired.current = true; onLogout() } }}><Icon name="logout" size={18} /> {uiText("Выйти сейчас")}</button>
    </div>
  </main>
}

/** After an attestation from the student's own account: nobody is signed out, «Вернуться к урокам» leaves this screen. */
export function AttestationDone({ onBack, checkpointFailed, cancelled }: { onBack: () => void; checkpointFailed?: boolean; cancelled?: boolean }) {
  const l = currentLocale()
  return <main className="board-screen board-done">
    <div className="board-done-card">
      <span className="board-done-icon"><Icon name={checkpointFailed || cancelled ? 'flag' : 'check'} size={44} /></span>
      <h1 className="display">{cancelled ? tr(l, 'Тест отменён', 'Test annulé', 'الاختبار اتلغى') : checkpointFailed ? tr(l, 'Аттестация завершена', 'Évaluation terminée', 'الامتحان انتهى') : uiText("Работа сдана")}</h1>
      <p>{cancelled ? tr(l, 'Преподаватель отменил тест, оценки за него не будет.', 'L’enseignant a annulé le test, il ne sera pas noté.', 'المدرّس لغى الاختبار، ومش هيتحط عليه درجة.') : checkpointFailed ? checkpointEndedText() : uiText("Преподаватель посмотрит и поставит оценку.")}</p>
      <button type="button" className="primary big" onClick={onBack} autoFocus>{uiText("Вернуться к урокам")} <Icon name="arrow" size={18} /></button>
    </div>
  </main>
}

/** «Оценки и план»: the student's own answers at the board — date, grade and the teacher's comment. Reloaded each time the tab is shown. */
export function StudentBoardGrades({ language, visible, hideEmpty }: { language: CourseLanguage; visible: boolean; hideEmpty?: boolean }) {
  const [grades, setGrades] = useState<BoardStudentGrade[] | null>(null)
  useEffect(() => { setGrades(null) }, [language])
  useEffect(() => {
    if (!visible) return
    let alive = true
    api<{ grades: BoardStudentGrade[] }>(`/board/grades?language=${language}`).then(v => { if (alive) setGrades(v.grades) }, () => {})
    return () => { alive = false }
  }, [language, visible])
  if (!grades || (hideEmpty && !grades.length)) return null
  if (!grades.length) return <section className="card student-grades enter" aria-label={uiText("Ответы у доски")}>
    <h2 className="card-title">{uiText("Ответы у доски")}</h2>
    <p className="muted">{uiText("Оценок пока нет. Когда преподаватель вызовет тебя к доске и поставит оценку, она появится здесь вместе с разбором.")}</p>
  </section>
  return <section className="card student-grades enter" aria-label={uiText("Ответы у доски")}>
    <h2 className="card-title">{uiText("Ответы у доски")}{grades.some(isAttestation) && uiText(" и аттестации")}</h2>
    <ul className="board-grades">{grades.map((g, i) => <StudentGrade key={g.id ?? `${g.date}-${i}`} grade={g} open={i === 0} />)}</ul>
  </section>
}

const VERDICT_TONE: Record<BoardReportItem['verdict'], string> = { 'верно': 'ok', 'частично верно': 'warn', 'неверно': 'bad' }
const VERDICT_TEXT: Record<BoardReportItem['verdict'], string> = { 'верно': 'верно', 'частично верно': 'частично верно', 'неверно': 'не верно' }

/** One graded test: date, grade, comment and, when the teacher shows it, the report by item (the latest one opened). */
function StudentGrade({ grade: g, open: initiallyOpen }: { grade: BoardStudentGrade; open: boolean }) {
  const report = g.report?.length ? g.report : null
  const [open, setOpen] = useState(initiallyOpen && !!report)
  const id = `board-report-${g.id}`
  return <li className="board-grade-row">
    <div className="board-grade-head">
      <span className="muted">{shortDay(dayNumber(g.date))}</span>{isAttestation(g) && <span className="attest-tag">{uiText("Аттестация")}</span>}<GradeChip grade={g.grade} />
      {g.comment && <span className="board-grade-comment">{g.comment}</span>}
      {report && <button type="button" className="ghost small-button board-report-button" aria-expanded={open} aria-controls={id} onClick={() => setOpen(o => !o)}>
        {open ? uiText("Свернуть") : uiText("Разбор")} <Icon name={open ? 'back' : 'arrow'} size={14} /></button>}
    </div>
    {report && open && <div className="board-report" id={id}>
      {report.map((item, i) => <div key={itemKey(item)} className="board-report-item">
        <div className="board-report-item-head">
          <h3><span className="board-num small">{i + 1}</span> {KIND[item.kind] ? kindLabel(item.kind) : item.kind}{item.title && <span className="muted"> · {item.title}</span>}</h3>
          <span className={`check-tag ${VERDICT_TONE[item.verdict] ?? ''}`}><Icon name={item.verdict === 'верно' ? 'check' : 'x'} size={14} />{item.verdict === 'верно' ? tr(currentLocale(), 'верно', 'correct', 'صحيح') : item.verdict === 'частично верно' ? tr(currentLocale(), 'частично верно', 'partiellement correct', 'صحيح جزئياً') : tr(currentLocale(), 'не верно', 'incorrect', 'غير صحيح')}</span>
        </div>
        {item.statement && <details className="board-report-statement"><summary>{uiText("Условие задачи")}</summary><Markdown>{item.statement}</Markdown></details>}
        <div className="board-code"><small>{item.kind === 'parsons' ? uiText("Твоя программа") : item.kind === 'fix' ? uiText("Твой исправленный код") : uiText("Твой код")}</small>
          <pre>{item.answer ?? (item.kind === 'parsons' ? tr(currentLocale(), "(программа не собрана)", "(programme non assemblé)", "(البرنامج ما اتجمع)") : tr(currentLocale(), "(пусто)", "(vide)", "(فارغ)"))}</pre></div>
        {item.extraUsed && <p className="board-report-hint bad">{uiText("В программе есть лишняя строка — та, которую не нужно было использовать.")}</p>}
        {item.passed ? <p className="board-report-hint ok">{uiText("Все проверки пройдены.")}</p>
          : <>{item.accepted && <p className="board-report-hint ok">{tr(currentLocale(), "Проверка не прошла, но преподаватель засчитал ответ.", "La vérification a échoué, mais l’enseignant a validé la réponse.", "الفحص ما نجح، لكن الأستاذ أجاز الإجابة.")}</p>}
            {item.check && <div className="board-code"><small>{uiText("Проверка")}</small><pre>{checkText(item.check)}</pre></div>}</>}
      </div>)}
      <p className="muted small">{isAttestation(g) ? uiText("Правильное решение здесь не показывается — разбери задачу с преподавателем.")
        : uiText("Правильные решения здесь не показываются — эти задачи ещё могут встретиться тебе на уроках. Разбери их с преподавателем или в чате с помощником.")}</p>
    </div>}
  </li>
}

// ═════════ Teacher ═════════

const STATUS: Record<BoardStatus, { text: string; tone: string }> = {
  CALLED: { text: 'Вызван', tone: 'warn' },
  STARTED: { text: 'Идёт тест', tone: 'ok' },
  FINISHED: { text: 'Сдан', tone: 'done' },
  CANCELLED: { text: 'Отменён', tone: '' },
  EXPIRED: { text: 'Не пришёл', tone: 'bad' },
}
function BoardStatusTag({ status }: { status: BoardStatus }) {
  return <span className={`status-chip ${STATUS[status]?.tone ?? ''}`}><i aria-hidden="true" />{status === 'CALLED' ? tr(currentLocale(), 'Вызван', 'Convoqué', 'تم الاستدعاء') : status === 'STARTED' ? tr(currentLocale(), 'Идёт тест', 'Test en cours', 'الاختبار جاري') : status === 'FINISHED' ? tr(currentLocale(), 'Сдан', 'Remis', 'تم التسليم') : status === 'CANCELLED' ? tr(currentLocale(), 'Отменён', 'Annulé', 'اتلغى') : tr(currentLocale(), 'Не пришёл', 'Absent', 'ما حضر')}</span>
}
const live = (t: BoardTestSummary) => t.status === 'CALLED' || t.status === 'STARTED'

/** The kinds the teacher calls with, remembered in this browser (default: all three, never empty). */
const KINDS_KEY = 'rmzn-board-kinds'

/** The kinds with one switched on or off, in the canonical order; the last one cannot be switched off. */
const toggled = (current: BoardItemKind[], kind: BoardItemKind) => {
  const next = current.includes(kind) ? current.filter(k => k !== kind) : KINDS.filter(k => k === kind || current.includes(k))
  return next.length ? next : current
}

function useBoardKinds() {
  const [kinds, setKinds] = useState<BoardItemKind[]>(() => {
    try { const stored = JSON.parse(localStorage.getItem(KINDS_KEY) ?? 'null'); return Array.isArray(stored) ? canonical(stored) : [...KINDS] } catch { return [...KINDS] }
  })
  const toggle = useCallback((kind: BoardItemKind) => setKinds(current => {
    const next = toggled(current, kind)
    try { localStorage.setItem(KINDS_KEY, JSON.stringify(next)) } catch { /* private mode: not remembered */ }
    return next
  }), [])
  return [kinds, toggle] as const
}

/** «Тест / Аттестация» and the attestation's minutes, remembered in this browser like the kinds. */
const FORMAT_KEY = 'rmzn-board-format', MINUTES_KEY = 'rmzn-board-attestation-minutes'
function useBoardFormat() {
  const [format, setFormat] = useState<BoardFormat>(() => { try { return localStorage.getItem(FORMAT_KEY) === 'ATTESTATION' ? 'ATTESTATION' : 'TEST' } catch { return 'TEST' } })
  const choose = useCallback((next: BoardFormat) => {
    setFormat(next)
    try { localStorage.setItem(FORMAT_KEY, next) } catch { /* private mode: not remembered */ }
  }, [])
  return [format, choose] as const
}
/** Minutes > 0, fractions allowed, no upper limit; null — empty or not a number. */
const parseMinutes = (value: string) => { const n = Number(value.replace(',', '.')); return value.trim() && Number.isFinite(n) && n > 0 ? n : null }
/** The minutes as typed (may be a draft that is not a number yet); only a valid value is remembered. null — never set: the server's default. */
function useAttestationMinutes() {
  const [text, setText] = useState<string | null>(() => { try { return localStorage.getItem(MINUTES_KEY) } catch { return null } })
  const change = useCallback((value: string) => {
    setText(value)
    const n = parseMinutes(value)
    if (n !== null) try { localStorage.setItem(MINUTES_KEY, String(n)) } catch { /* private mode: not remembered */ }
  }, [])
  return [text, change] as const
}

function FormatSwitch({ format, onChange }: { format: BoardFormat; onChange: (format: BoardFormat) => void }) {
  return <div className="period board-format" role="group" aria-label={uiText("Формат вызова")}>
    {([['TEST', 'Тест'], ['ATTESTATION', 'Аттестация']] as const).map(([key, title]) =>
      <button key={key} type="button" className={key === format ? 'active' : ''} aria-pressed={key === format} onClick={() => key !== format && onChange(key)}>{uiText(title)}</button>)}
  </div>
}

/** The attestation's time in minutes: any number above 0, no maximum (the teacher sets what he needs). */
function MinutesInput({ value, onChange, legend }: { value: string; onChange: (value: string) => void; legend: string }) {
  const minutes = parseMinutes(value)
  return <fieldset className="board-kinds board-attest">
    <legend>{legend}</legend>
    <label className="board-minutes">{uiText("Время")}
      <input type="number" inputMode="decimal" min={0.01} step="any" value={value} aria-invalid={minutes === null} onChange={e => onChange(e.target.value)} />
      <span>{uiText("мин")}</span></label>
    <span className="board-kinds-total">{uiText("«Напиши код» ·")} <b className="tabular">{minutes === null ? '—' : minutesText(minutes)}</b></span>
    {minutes === null && <small className="form-error board-kinds-note" role="alert">{uiText("Укажи время больше 0 минут")}</small>}
  </fieldset>
}

/**
 * What the attestation takes: all topics of the group's plan on the set day (or on the day of the attestation; the whole
 * course without a plan) and how many pool tasks fit.
 */
function AttestationNote({ pace, pool, loaded }: { pace: BoardPacePlan | null; pool: BoardAttestationPool | null; loaded: boolean }) {
  if (!loaded) return null
  if (pool?.variant === 'zachet') return <p className="board-kinds-note board-range-note">
    {tr(currentLocale(), "Зачёт: одна сквозная задача «Напиши код» по всем темам курса, план группы не важен.", "Examen final : un exercice « Écris le code » sur toutes les notions du cours, quel que soit le plan du groupe.", "الامتحان النهائي: تمرين واحد «اكتب الكود» على كل مواضيع الكورس، بغض النظر عن خطة المجموعة.")}
    {' '}{uiText("Задач аттестации в курсе")}: <b className="tabular">{pool.tasks}</b>.
    {!pool.tasks && <b className="board-attest-warn"> {uiText("Нет задач аттестации на этот план — вызвать не получится.")}</b>}
  </p>
  const topics = pool?.planTopics ?? pace?.topics, last = pool?.planTopics != null ? pool.planLastTopic : pace?.lastTopic
  const when = pool?.planDate ? tr(currentLocale(), `на ${shortDay(dayNumber(pool.planDate))}`, `au ${shortDay(dayNumber(pool.planDate))}`, `في ${shortDay(dayNumber(pool.planDate))}`) : tr(currentLocale(), "на сегодня", "pour aujourd’hui", "لليوم")
  return <p className="board-kinds-note board-range-note">
    {pace && topics != null ? <>{uiText("Одна сквозная задача «Напиши код» по всем темам плана")} {when}: {topics} {tr(currentLocale(), plural(topics, 'тема', 'темы', 'тем'), 'notions', 'موضوع')} {uiText("из")} {pace.total}{last ? tr(currentLocale(), `, до «${last}»`, `, jusqu’à « ${last} »`, `، حتى «${last}»`) : ''}.</>
      : <>{uiText("Одна сквозная задача «Напиши код» по всему курсу — плана нет (нужна дата сессии во вкладке «Прогресс» и уроки группы).")}</>}
    {pool && <> {pace ? uiText("Задач аттестации на этот план") : uiText("Задач аттестации в курсе")}: <b className="tabular">{pool.tasks}</b>{pool.tasks !== pool.total && tr(currentLocale(), ` из ${pool.total}`, ` sur ${pool.total}`, ` من ${pool.total}`)}.</>}
    {pool && !pool.tasks && <b className="board-attest-warn"> {uiText("Нет задач аттестации на этот план — вызвать не получится.")}</b>}
  </p>
}

/**
 * Which attestation is held (owner, 2026-12-13: a choice of the few attestations instead of a plan date), for every group:
 * a dated one takes its tasks for the group's plan on that day, «Зачёт» — all topics; empty — by the plan of the day.
 */
function AttestationVariantSelect({ value, variants, onSave }: { value: string | null; variants: { id: string; title: string }[]; onSave: (value: string | null) => void }) {
  return <label className="board-minutes board-plan-date">{tr(currentLocale(), "Какая аттестация", "Quelle évaluation", "أي امتحان")}
    <select value={value ?? ''} onChange={e => onSave(e.target.value || null)}>
      <option value="">{tr(currentLocale(), "по плану на день аттестации", "selon le plan du jour", "حسب خطة يوم الامتحان")}</option>
      {variants.map(v => <option key={v.id} value={v.id}>{v.id === 'zachet' ? tr(currentLocale(), "Зачёт — все темы", "Examen final — toutes les notions", "الامتحان النهائي — كل المواضيع") : tr(currentLocale(), `Аттестация ${v.title}`, `Évaluation du ${v.title}`, `امتحان ${v.title}`)}</option>)}
    </select>
    <small className="muted">{uiText("для всех групп")}</small>
  </label>
}

/** The member's latest attestation under the name: «аттестация 27 окт · 4», «аттестация идёт», «без аттестации». */
function AttestationState({ member }: { member: BoardMember }) {
  const a = member.attestation
  if (!a) return <>{uiText("без аттестации")}</>
  if (a.status === 'STARTED') return <span className="board-lag ok">{uiText("аттестация идёт")}</span>
  if (a.status === 'CALLED') return <span className="board-lag warn">{uiText("вызван на аттестацию")}</span>
  return <>{uiText("аттестация")} {dayOnly(a.at)} · {a.grade ? <GradeChip grade={a.grade} small /> : uiText("без оценки")}</>
}

/** «Задания теста»: the kinds of items as chips, each with its minutes and weight. */
function KindPicker({ kinds, onToggle }: { kinds: BoardItemKind[]; onToggle: (kind: BoardItemKind) => void }) {
  return <div className="board-kind-chips" role="group" aria-label={uiText("Задания теста")}>
    {KINDS.map(k => { const on = kinds.includes(k), last = on && kinds.length === 1
      return <label key={k} className="board-kind" title={last ? uiText("Нужно хотя бы одно задание") : undefined}>
        <input type="checkbox" checked={on} disabled={last} onChange={() => onToggle(k)} />{kindLabel(k)}
        <small>{tr(currentLocale(), `${KIND[k].minutes} мин, вес ${KIND[k].weight}`, `${KIND[k].minutes} min, coef. ${KIND[k].weight}`, `${KIND[k].minutes} دقائق، الوزن ${KIND[k].weight}`)}</small></label> })}
  </div>
}

/** «Темы заданий»: one rule — from the minimum for today (the group's plan line) to the student's farthest topic. */
function RangeNote({ pace, loaded }: { pace: BoardPacePlan | null; loaded: boolean }) {
  if (!loaded) return null
  return <>{pace
      ? <>{uiText("от минимума на сегодня (")}{pace.topics} {tr(currentLocale(), plural(pace.topics, 'тема', 'темы', 'тем'), 'notions', 'موضوع')} {uiText("из")} {pace.total}{pace.lastTopic ? tr(currentLocale(), `, до «${pace.lastTopic}»`, `, jusqu’à « ${pace.lastTopic} »`, `، حتى «${pace.lastTopic}»`) : ''}{uiText(") до самой дальней темы студента. «Собери программу» — из минимума; кто впереди и сделал минимум, получает не ниже 4.")}</>
      : <>{uiText("пройденные студентом — минимума на сегодня нет: нужна дата сессии (вкладка «Прогресс») и уроки группы в курсе.")}</>}
  </>
}

/** «Изменить» on a call that has not started: the same kinds as the call panel (an attestation — its minutes); the expiry stays. */
function CallEditor({ test, onSave, onClose }: { test: BoardTestSummary; onSave: (change: CallChange) => Promise<string | null>; onClose: () => void }) {
  const [kinds, setKinds] = useState(() => canonical(test.kinds))
  const attest = isAttestation(test)
  const [minutesValue, setMinutesValue] = useState(() => String(attestationMinutes(test.durationSeconds)))
  const minutes = parseMinutes(minutesValue)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  async function save() {
    if (attest && minutes === null) return
    setSaving(true); setError('')
    const message = await onSave(attest ? { minutes: minutes! } : { kinds })
    setSaving(false)
    if (message) setError(message); else onClose()
  }
  return <div className="board-call-editor">
    <b>{uiText("Изменить вызов —")} {test.displayName}</b>
    {attest ? <MinutesInput legend={uiText("Аттестация")} value={minutesValue} onChange={setMinutesValue} />
      : <KindPicker kinds={kinds} onToggle={kind => setKinds(current => toggled(current, kind))} />}
    {error && <p className="form-error" role="alert">{error}</p>}
    <div className="password-row">
      <button type="button" className="primary small-button" disabled={saving || (attest && minutes === null)} onClick={save}>{saving ? <><span className="spinner" aria-hidden="true" /> {uiText("Сохраняем…")}</> : <><Icon name="check" size={15} />{uiText("Сохранить")}</>}</button>
      <button type="button" className="ghost small-button" disabled={saving} onClick={onClose}>{uiText("Отмена")}</button>
      <small className="muted">{uiText("Время вызова не меняется — для этого «+1 мин».")}</small>
    </div>
  </div>
}

/** «Собери программу · Исправь ошибку · 7 мин» for a call or test, «Аттестация · 15 мин»; nothing for tests without kinds. */
function KindsNote({ test, items }: { test: Pick<BoardTestSummary, 'kinds' | 'durationSeconds' | 'source' | 'format'>; items?: { kind: BoardItemKind }[] | null }) {
  if (isAttestation(test)) return <small className="board-kinds-note board-attest-note">{uiText("Аттестация ·")} {decimal(attestationMinutes(test.durationSeconds))} {uiText("мин")}</small>
  // A running test: its items as they are now (the teacher may have added or removed some), else the call's kinds.
  const kinds = items?.length ? items.map(i => i.kind) : test.kinds?.length ? canonical(test.kinds) : null
  if (!kinds) return null
  return <small className="board-kinds-note">{kinds.map(k => kindLabel(k)).join(' · ')} · {minutesOf(kinds, test.durationSeconds)} {uiText("мин")}{test.source === 'PACE' && uiText(" · по темпу")}</small>
}

/** What is counting down: the call's expiry or the end of the test. */
function Countdown({ test, now }: { test: BoardTestSummary; now: number }) {
  const target = test.status === 'CALLED' ? ms(test.expiresAt) : test.status === 'STARTED' ? ms(test.endsAt) : NaN
  if (Number.isNaN(target)) return null
  const left = target - (test.pausedAt ? ms(test.pausedAt) : now)
  return <span className={`board-countdown ${left < 60_000 ? 'low' : ''}`} title={test.status === 'CALLED' ? uiText("Вызов истекает через") : uiText("До конца теста")}>
    <Icon name="clock" size={15} /><b className="tabular">{left > 0 ? clock(left) : '0:00'}</b><small>{test.status === 'CALLED' ? (left > 0 ? uiText("ждём начала") : uiText("вызов истёк")) : (test.pausedAt ? tr(currentLocale(), 'пауза', 'pause', 'توقف مؤقت') : left > 0 ? uiText("до конца") : uiText("время вышло"))}</small>
  </span>
}

type Act = 'pause' | 'resume' | 'cancel' | 'recall' | 'extend' | 'finish' | 'delete' | 'assess' | 'release'

/** A call's change: the kinds of a test, the minutes of an attestation. */
type CallChange = { kinds: BoardItemKind[] } | { minutes: number }
type EditCall = (test: BoardTestSummary, change: CallChange) => Promise<string | null>

/** Every action the teacher may take on a call or test; nothing is hidden behind the status except what has no meaning. */
function BoardActions({ test, busy, onAct, onEdit }: { test: BoardTestSummary; busy: string | null; onAct: (act: Act, test: BoardTestSummary) => void; onEdit: EditCall }) {
  const [confirm, setConfirm] = useState<'delete' | 'finish' | null>(null)
  const [editing, setEditing] = useState(false)
  const editable = test.status === 'CALLED' || test.status === 'EXPIRED'
  if (editing && editable) return <CallEditor test={test} onSave={change => onEdit(test, change)} onClose={() => setEditing(false)} />
  const mine = busy?.endsWith(`:${test.id}`) ? busy.split(':')[0] : null
  const button = (act: Act, icon: Parameters<typeof Icon>[0]['name'], text: string, className = 'ghost') =>
    <button type="button" className={`${className} small-button`} disabled={!!mine} onClick={() => act === 'delete' || act === 'finish' ? setConfirm(act) : onAct(act, test)}>
      {mine === act ? <span className="spinner" aria-hidden="true" /> : <Icon name={icon} size={15} />}{text}</button>
  if (confirm === 'finish') return <div className="board-action-confirm" role="group">
    <b>{tr(currentLocale(), 'Завершить тест сейчас?', 'Terminer le test maintenant ?', 'إنهاء الاختبار الآن؟')}</b>
    <div className="board-actions">
      <button type="button" className="danger-solid small-button" disabled={!!mine} onClick={() => onAct('finish', test)}>{mine === 'finish' && <span className="spinner" aria-hidden="true" />}{tr(currentLocale(), 'Завершить', 'Terminer', 'إنهاء')}</button>
      <button type="button" className="ghost small-button" disabled={!!mine} onClick={() => setConfirm(null)}>{uiText('Отмена')}</button>
    </div>
  </div>
  if (confirm === 'delete') return <div className="danger-zone open board-delete">
    <b>{uiText("Удалить")} {test.status === 'CALLED' ? uiText("вызов") : isAttestation(test) ? uiText("аттестацию") : uiText("тест")} — {test.displayName}?</b>
    <p className="muted small">{uiText("Ответы, проверки, оценка LLM и итоговая оценка будут удалены. Восстановить нельзя.")}</p>
    <div className="password-row">
      <button type="button" className="danger-solid" disabled={mine === 'delete'} onClick={() => onAct('delete', test)}>{mine === 'delete' ? <><span className="spinner" aria-hidden="true" /> {uiText("Удаляем…")}</> : uiText("Удалить")}</button>
      <button type="button" className="ghost" onClick={() => setConfirm(null)}>{uiText("Отмена")}</button>
    </div>
  </div>
  const edit = editable && !test.bankTask && <button type="button" className="ghost small-button" disabled={!!mine} onClick={() => setEditing(true)}><Icon name="target" size={15} />{uiText("Изменить")}</button>
  const again = <>{button('recall', 'refresh', tr(currentLocale(), "Вызвать снова", "Convoquer à nouveau", "استدعي تاني"))}
    {button('delete', 'x', tr(currentLocale(), "Удалить", "Supprimer", "حذف"), 'ghost danger')}</>
  return <div className="board-actions">
    {test.status === 'STARTED' && button(test.pausedAt ? 'resume' : 'pause', 'clock', test.pausedAt ? uiText('Продолжить') : tr(currentLocale(), 'Пауза', 'Pause', 'إيقاف مؤقت'))}
    {live(test) && button('extend', 'plus', tr(currentLocale(), "+1 мин", "+1 min", "+١ دقيقة"))}
    {edit}
    {test.status === 'CALLED' && button('cancel', 'x', tr(currentLocale(), "Отменить", "Annuler", "إلغاء"))}
    {test.status === 'STARTED' && button('finish', 'flag', tr(currentLocale(), "Завершить сейчас", "Terminer maintenant", "أنهي الآن"))}
    {test.status === 'STARTED' && test.stationId == null && button('release', 'refresh', tr(currentLocale(), "Отвязать от компьютера", "Libérer l’appareil", "فك الربط بالجهاز"))}
    {live(test) ? <details className="board-more-actions">
      <summary>{tr(currentLocale(), 'Другие действия', 'Autres actions', 'إجراءات أخرى')}</summary>
      <div className="board-more-actions-list">{again}</div>
    </details> : again}
  </div>
}

interface BoardTopic { code: string; title: string; blockNo?: number }

/** Teacher: «К доске» — call a student to the board, follow the test live, read the checks and the LLM assessment, set the grade. */
export function BoardAdmin({ request, groups, onBecomeStation }: { request: Request; groups: string[] | null; onBecomeStation: () => void }) {
  /** One group at a time: the teacher's choice in every tab, or one subgroup of a whole-group choice. */
  const [group, setGroup, subgroups] = useOneGroup(groups)
  const [groupChoice] = useGroupFilter(groups)
  const [course, setCourse] = useState<{ group: string; language: CourseLanguage } | null>(null)
  const language = course && course.group === group ? course.language : null
  const [overview, setOverview] = useState<BoardOverview | null>(null)
  const [journal, setJournal] = useState<BoardJournal | null>(null)
  const [openId, setOpenId] = useState<Id | null>(null)
  const [view, setView] = useState<'call' | 'journal' | 'station'>('call')
  /** The student the call is prepared for; until the teacher picks one — the suggested one. */
  const [memberId, setMemberId] = useState<Id | null>(null)
  const [busy, setBusy] = useState<string | null>(null)
  const [reload, setReload] = useState(0)
  const t = (ru: string, fr: string, ar: string) => tr(currentLocale(), ru, fr, ar)
  const [source, setSource] = useState<'auto' | 'date' | 'topics' | 'bank'>('auto')
  const [bankTask, setBankTask] = useState<{ id: Id; title: string } | null>(null)
  const [topicFilter, setTopicFilter] = useState('')
  const [memberFilter, setMemberFilter] = useState('')
  const [topicsError, setTopicsError] = useState(false)
  const [topicRetry, setTopicRetry] = useState(0)
  const [planDate, setPlanDate] = useState(() => moscow(Date.now()).date)
  const [selectedTopics, setSelectedTopics] = useState<Set<string>>(() => new Set())
  const [planTopics, setPlanTopics] = useState<{ topics: BoardTopic[]; planTopics: string[] | null } | null>(null)
  const [kinds, toggleKind] = useBoardKinds()
  const [format, setFormat] = useBoardFormat()
  const attest = format === 'ATTESTATION'
  const [minutesDraft, setMinutes] = useAttestationMinutes()
  const minutesValue = minutesDraft ?? String(overview?.attestation?.minutes ?? ATTESTATION_MINUTES)
  const minutes = parseMinutes(minutesValue)
  /** Students ticked for «Вызвать на аттестацию». */
  const [picked, setPicked] = useState<Set<Id>>(() => new Set())
  const [callError, setCallError] = useState('')
  const toast = useToast()
  const now = useNow()
  /** The detail view registers here to receive the test an action returns. */
  const detailUpdate = useRef<((test: BoardAdminTest) => void) | null>(null)
  const register = useCallback((update: ((test: BoardAdminTest) => void) | null) => { detailUpdate.current = update }, [])
  const query = group && language ? `group=${encodeURIComponent(group)}&language=${language}` : ''

  useEffect(() => {
    if (!group || course?.group === group) return
    let alive = true
    groupCourse(group).then(found => { if (alive) setCourse({ group, language: found ?? 'JAVA' }) })
    return () => { alive = false }
  }, [group, course?.group])

  useEffect(() => {
    if (!query) return
    let alive = true
    setPlanTopics(null); setTopicsError(false)
    api<{ topics: BoardTopic[]; planTopics: string[] | null }>(`/admin/board/topics?${query}${planDate ? `&date=${encodeURIComponent(planDate)}` : ''}`)
      .then(v => { if (alive) setPlanTopics(v) }, () => { if (alive) setTopicsError(true) })
    return () => { alive = false }
  }, [query, planDate, topicRetry])

  // Members and active calls/tests, every 2 s: the first load reports errors, the polls stay quiet.
  useEffect(() => {
    if (!query) return
    let alive = true
    request(() => api<BoardOverview>(`/admin/board?${query}`)).then(v => { if (alive && v) setOverview(v) })
    const timer = setInterval(() => api<BoardOverview>(`/admin/board?${query}`).then(v => { if (alive) setOverview(v) }, () => {}), ADMIN_POLL_MS)
    return () => { alive = false; clearInterval(timer) }
  }, [query, reload, request])
  // The journal follows the active list: a finished or graded test shows up there.
  const activeKey = overview?.active.map(t => `${t.id}:${t.status}:${t.finalGrade ?? ''}:${t.suggestedGrade ?? ''}`).join() ?? ''
  useEffect(() => {
    if (!query) return
    let alive = true
    api<BoardJournal>(`/admin/board/journal?${query}`).then(v => { if (alive) setJournal(v) }, () => {})
    return () => { alive = false }
  }, [query, activeKey, reload])

  function chooseGroup(value: string) { if (value === group) return; setMemberFilter(''); setBankTask(null); setTopicFilter(''); setSelectedTopics(new Set()); setMemberId(null); setGroup(value); setOverview(null); setJournal(null); setOpenId(null); setPicked(new Set()) }
  function chooseCourse(value: CourseLanguage) { setMemberFilter(''); setBankTask(null); setTopicFilter(''); setSelectedTopics(new Set()); setMemberId(null); setCourse({ group, language: value }); setOverview(null); setJournal(null); setOpenId(null); setPicked(new Set()) }
  /** An opened test, the journal and the board PC are pages of their own; «Назад» returns to where the test was opened. */
  const top = () => window.scrollTo({ top: 0 })
  const open = (id: Id) => { setOpenId(id); top() }
  const show = (next: typeof view) => { setView(next); setOpenId(null); top() }

  /** The call with the current format: a test with the chosen kinds, an attestation with the minutes. */
  const ready = attest ? minutes !== null : source === 'date' ? !!planDate && !!planTopics?.planTopics?.length : source === 'topics' ? selectedTopics.size > 0 : source !== 'bank' || !!bankTask
  const callBody = (member: BoardMember) => attest ? { userId: member.userId, language, format: 'ATTESTATION', minutes }  : source === 'bank'
    ? { userId: member.userId, language, taskId: bankTask?.id }
    : { userId: member.userId, language, kinds, planDate: source === 'date' ? planDate : null, topicCodes: source === 'topics' ? [...selectedTopics] : null }
  async function call(member: BoardMember) {
    if (!language || !ready) return
    setBusy(`call:${member.userId}`)
    const test = await request(() => post<BoardTestSummary>('/admin/board/call', callBody(member)))
    setBusy(null)
    if (!test) return
    // The called student is in «Сейчас»; the bar returns to the suggestion so a second click can't call him again.
    setReload(n => n + 1); setMemberId(null)
    // A bank story is for one student: the next call picks again (it was just shown to the whole class).
    if (source === 'bank') setBankTask(null)
    if (attest) { toast({ tone: 'info', icon: 'award', title: tr(currentLocale(), `Вызван на аттестацию: ${member.displayName}`, `Convoqué à l’évaluation : ${member.displayName}`, `تم استدعاء ${member.displayName} للامتحان`), text: uiText("Пусть нажмёт «Начать аттестацию» в своём аккаунте") }); return }
    toast({ tone: 'info', icon: 'flag', title: tr(currentLocale(), `Вызван к доске: ${member.displayName}`, `Convoqué au tableau : ${member.displayName}`, `تم استدعاء ${member.displayName} للسبورة`), text: overview?.settings?.studentStart
      ? tr(currentLocale(), "Пусть нажмёт «Начать тест» на компьютере у доски или в своём аккаунте — вызов действует 5 минут", "Demandez-lui de lancer le test au tableau ou dans son compte : la convocation dure 5 minutes.", "خليه يبدأ الاختبار في كمبيوتر السبورة أو حسابه — الاستدعاء صالح ٥ دقائق.")
      : tr(currentLocale(), "Пусть подойдёт к компьютеру у доски и нажмёт «Начать тест» — вызов действует 5 минут", "Demandez-lui de lancer le test sur l’ordinateur du tableau : la convocation dure 5 minutes.", "خليه يمشي كمبيوتر السبورة ويبدأ الاختبار — الاستدعاء صالح ٥ دقائق.") })
  }
  /** «Вызвать на аттестацию (n)»: one request per ticked student, one after another; those that failed stay ticked. */
  async function callPicked(chosen: BoardMember[]) {
    if (!language || minutes === null || !chosen.length) return
    setBusy('call:picked'); setCallError('')
    const failed: string[] = [], left = new Set<Id>()
    for (const member of chosen) {
      try { await post<BoardTestSummary>('/admin/board/call', callBody(member)) }
      catch (e) { failed.push(`${member.displayName} — ${e instanceof Error ? e.message : 'ошибка'}`); left.add(member.userId) }
    }
    setBusy(null); setPicked(left); setReload(n => n + 1)
    const called = chosen.length - failed.length
    if (failed.length) setCallError(tr(currentLocale(), `Не удалось вызвать: ${failed.join('; ')}`, `Échec des convocations : ${failed.join('; ')}`, `تعذر الاستدعاء: ${failed.join('; ')}`))
    if (called) toast({ tone: 'info', icon: 'award', title: tr(currentLocale(), `На аттестацию ${plural(called, 'вызван', 'вызваны', 'вызваны')} ${called} ${plural(called, 'студент', 'студента', 'студентов')}`, `${called} étudiants convoqués à l’évaluation`, `تم استدعاء ${called} طالب للامتحان`),
      text: failed.length ? tr(currentLocale(), `Не удалось: ${failed.length} — причина под кнопкой`, `Échecs : ${failed.length} — motif sous le bouton`, `تعذر: ${failed.length} — السبب تحت الزر`) : tr(currentLocale(), "Пусть каждый нажмёт «Начать аттестацию» в своём аккаунте", "Chaque étudiant doit lancer l’évaluation depuis son compte.", "كل طالب يبدأ الامتحان من حسابه.") })
  }
  const pick = (id: Id) => setPicked(current => { const next = new Set(current); if (!next.delete(id)) next.add(id); return next })
  /** Which attestation is held (a board setting for every group); the overview reloads with its tasks. */
  async function saveVariant(value: string | null) {
    const saved = await request(() => api<BoardSettings>('/admin/board/settings', { method: 'PUT', body: JSON.stringify({ attestationVariant: value }) }))
    if (saved) setReload(n => n + 1)
  }
  const editCall = useCallback<EditCall>(async (test, change) => {
    try {
      const view = await patch<BoardAdminTest>(`/admin/board/tests/${test.id}/call`, change)
      setReload(n => n + 1)
      if (view?.id === openId) detailUpdate.current?.(view)
      toast({ tone: 'info', icon: 'check', title: tr(currentLocale(), `Вызов изменён: ${test.displayName}`, `Convocation modifiée : ${test.displayName}`, `تم تعديل استدعاء ${test.displayName}`), text: 'kinds' in change ? change.kinds.map(k => kindLabel(k)).join(' · ') : tr(currentLocale(), `Аттестация · ${minutesText(change.minutes)}`, `Évaluation · ${minutesText(change.minutes)}`, `الامتحان · ${minutesText(change.minutes)}`) })
      return null
    } catch (e) { return e instanceof Error ? e.message : tr(currentLocale(), "Не удалось изменить вызов", "Impossible de modifier la convocation", "تعذر تعديل الاستدعاء") }
  }, [openId, toast])
  const act = useCallback(async (action: Act, test: BoardTestSummary) => {
    setBusy(`${action}:${test.id}`)
    const path = `/admin/board/tests/${test.id}`
    const result = await request<BoardAdminTest | { deleted?: boolean } | undefined>(() =>
      action === 'delete' ? remove(path) : post(`${path}/${action}`, action === 'extend' ? { seconds: 60 } : undefined))
    setBusy(null)
    if (result === undefined && action !== 'delete') return
    setReload(n => n + 1)
    if (action === 'delete') {
      if (openId === test.id) setOpenId(null)
      toast({ tone: 'info', icon: 'x', title: uiText("Удалено"), text: test.displayName }); return
    }
    const view = result as BoardAdminTest
    if (action === 'recall' && view?.id) { if (openId !== null) open(view.id); toast({ tone: 'info', icon: 'flag', title: tr(currentLocale(), `Снова вызван: ${test.displayName}`, `Convoqué à nouveau : ${test.displayName}`, `تم استدعاء ${test.displayName} تاني`), text: uiText("Новый вызов на 5 минут") }); return }
    if (view?.id === openId) detailUpdate.current?.(view)
    if (action === 'extend') toast({ tone: 'info', icon: 'clock', title: uiText("+1 минута"), text: test.displayName })
    if (action === 'release') toast({ tone: 'info', icon: 'refresh', title: tr(currentLocale(), 'Тест отвязан от компьютера', 'Test libéré de l’appareil', 'الاختبار اتفك من الجهاز'), text: tr(currentLocale(), `${test.displayName ?? ''} может продолжить на другом компьютере — ответы сохранены`, `${test.displayName ?? ''} peut continuer sur un autre appareil, les réponses sont gardées`, `${test.displayName ?? ''} يقدر يكمل على جهاز تاني — الإجابات محفوظة`) })
  }, [request, openId, toast]) // eslint-disable-line react-hooks/exhaustive-deps

  const members = useMemo(() => {
    if (!overview) return null
    const suggested = overview.suggested
    return [...overview.members].sort((a, b) => Number(b.userId === suggested) - Number(a.userId === suggested) || Number(b.present) - Number(a.present)
      || (a.lastTestAt ? ms(a.lastTestAt) : -Infinity) - (b.lastTestAt ? ms(b.lastTestAt) : -Infinity) || a.displayName.localeCompare(b.displayName, 'ru'))
  }, [overview])
  const visibleMembers = members?.filter(m => (m.displayName + ' ' + m.login).toLocaleLowerCase().includes(memberFilter.trim().toLocaleLowerCase()))
  const activeOf = (userId: Id) => overview?.active.find(t => t.userId === userId && live(t))
  const chosen = members?.filter(m => picked.has(m.userId)) ?? []

  if (groups && !groups.length) return <section className="analytics board-admin">
    <h1 className="display small">{uiText("К доске")}</h1>
    <div className="card empty-task"><span className="empty-icon"><Icon name="user" size={26} /></span><p className="muted">{uiText("К доске вызывают студентов группы. Сначала укажи группы студентам во вкладке «Студенты».")}</p></div>
  </section>

  const present = overview?.members.filter(m => m.present).length ?? 0
  const pace = overview?.pace ?? null
  // Calls and running tests first, then those waiting for a grade.
  const activeRank = (x: BoardTestSummary) => live(x) ? 0 : x.status === 'FINISHED' && !x.finalGrade ? 1 : 2
  const active = [...overview?.active ?? []].sort((a, b) => activeRank(a) - activeRank(b))
  const chosenMember = members?.find(m => m.userId === memberId) ?? members?.find(m => m.userId === overview?.suggested) ?? members?.[0] ?? null
  if (openId !== null) return <section className="analytics board-admin">
    <BoardTestDetail key={openId} id={openId} request={request} busy={busy} onAct={act} onEdit={editCall} onClose={() => { setOpenId(null); top() }} register={register} onSaved={() => setReload(n => n + 1)} />
  </section>
  if (view === 'journal') return <section className="analytics board-admin">
    <DeskBar title={uiText("Журнал")} note={[group, language && courseTitle(language)].filter(Boolean).join(' · ')} onBack={() => show('call')} />
    <BoardJournalCard key={query} journal={journal} openId={openId} onOpen={open} />
  </section>
  if (view === 'station') return <section className="analytics board-admin">
    <DeskBar title={uiText("Компьютер у доски")} onBack={() => show('call')} />
    <BoardStations request={request} onBecomeStation={onBecomeStation} />
  </section>

  const sources = [
    ['auto', t('По уровню', 'Selon le niveau', 'حسب المستوى')],
    ['date', t('По дате', 'Par date', 'حسب التاريخ')],
    ['topics', t('По темам', 'Par thème', 'حسب المواضيع')],
    ['bank', t('Из банка', 'Dans la banque', 'من بنك التمارين')],
  ] as const
  const topicQuery = topicFilter.trim().toLocaleLowerCase()
  const topicBlocks = [...new Set(planTopics?.topics.map(x => x.blockNo ?? 0))].map(no => {
    const all = planTopics!.topics.filter(x => (x.blockNo ?? 0) === no)
    return { no, all, shown: all.filter(x => x.title.toLocaleLowerCase().includes(topicQuery)) }
  }).filter(block => block.shown.length)
  const toggleTopics = (codes: string[], on: boolean) => setSelectedTopics(old => { const next = new Set(old); codes.forEach(code => on ? next.add(code) : next.delete(code)); return next })
  const pickedTitles = planTopics?.topics.filter(x => selectedTopics.has(x.code)).map(x => x.title) ?? []
  /** What the call takes, in a few words beside the button; until it can be made — what is missing. */
  const callNote = source === 'bank' ? bankTask ? t(`задача «${bankTask.title}»`, `exercice « ${bankTask.title} »`, `التمرين «${bankTask.title}»`) : t('Выбери задачу из банка.', 'Choisis un exercice dans la banque.', 'اختار تمرين من البنك.')
    : source === 'topics' ? pickedTitles.length ? t('темы: ', 'thèmes : ', 'المواضيع: ') + pickedTitles.slice(0, 2).join(', ') + (pickedTitles.length > 2 ? t(` и ещё ${pickedTitles.length - 2}`, ` et ${pickedTitles.length - 2} de plus`, ` و${pickedTitles.length - 2} كمان`) : '') : t('Отметь хотя бы одну тему.', 'Coche au moins un thème.', 'علّم موضوع واحد على الأقل.')
    : source === 'date' ? ready ? t(`темы плана на ${shortDay(dayNumber(planDate))}`, `thèmes prévus au ${shortDay(dayNumber(planDate))}`, `مواضيع الخطة في ${shortDay(dayNumber(planDate))}`) : t('Выбери дату, на которую есть план.', 'Choisis une date couverte par le plan.', 'اختار تاريخ عنده خطة.')
    : t('по уровню студента', 'selon le niveau de l’étudiant', 'حسب مستوى الطالب')
  const activeList = <ul className="board-active-list">{active.map(x => <li key={x.id}>
    <div className="board-active-head">
      <button type="button" className="row-link" onClick={() => open(x.id)}>{x.displayName}</button>
      {isAttestation(x) && <span className="attest-tag">{uiText("Аттестация")}</span>}
      <BoardStatusTag status={x.status} />
      <Countdown test={x} now={now} />
      {isAttestation(x) && <AttestationPulse test={x} now={now} busy={busy === `finish:${x.id}`} onFinish={() => act('finish', x)} />}
      {x.stationName && <small className="board-kinds-note board-station-note" title={x.stationName}><Icon name="flag" size={13} /> {uiText("на компьютере у доски")}</small>}
      {x.status === 'FINISHED' && <span className="board-active-grade">{x.assessmentStatus === 'PENDING' ? <><span className="spinner" aria-hidden="true" /> {uiText("LLM оценивает")}</> : <>{uiText("предложено")} <GradeChip grade={x.suggestedGrade} small /></>}{x.finalGrade && <> {uiText("· итог")} <GradeChip grade={x.finalGrade} small /></>}</span>}
      <span className="board-active-buttons">
        {live(x) && <button type="button" className="ghost small-button" disabled={busy === `extend:${x.id}`} onClick={() => act('extend', x)}>{tr(currentLocale(), "+1 мин", "+1 min", "+١ دقيقة")}</button>}
        {(x.status === 'EXPIRED' || x.status === 'CANCELLED') && <button type="button" className="ghost small-button" disabled={busy === `recall:${x.id}`} onClick={() => act('recall', x)}>{tr(currentLocale(), "Вызвать снова", "Convoquer à nouveau", "استدعي تاني")}</button>}
        <button type="button" className={`${x.status === 'FINISHED' && !x.finalGrade ? 'primary' : 'ghost'} small-button`} onClick={() => open(x.id)}>{x.status === 'FINISHED' && !x.finalGrade ? t('Оценить', 'Noter', 'قيّم') : t('Открыть', 'Ouvrir', 'افتح')}</button>
      </span>
    </div>
  </li>)}</ul>
  const activeChosen = chosenMember && activeOf(chosenMember.userId)

  return <section className="analytics board-admin">
    <header className="desk-bar">
      <h1 className="display small">{uiText("К доске")}</h1>
      {/* The choice above the tab is everyone or several groups: here one of them is worked with. */}
      {groupsOf(groupChoice).length !== 1 && (groups?.length ?? 0) > 1 && <label>{tr(currentLocale(), 'Сейчас группа', 'Groupe actuel', 'المجموعة الآن')} <select value={group} onChange={e => chooseGroup(e.target.value)}>{groups?.map(g => <option key={g}>{g}</option>)}</select></label>}
      {subgroups.length > 0 && <span className="muted small subgroup-note">{tr(currentLocale(), `вся группа ${groupTitle(groupValue(subgroups))}: по подгруппам`, `groupe entier ${groupTitle(groupValue(subgroups))} : par sous-groupe`, `المجموعة كلها ${groupTitle(groupValue(subgroups))}: كل مجموعة فرعية براها`)}</span>}
      <div className="period" role="group" aria-label={uiText("Курс")}>
        {COURSES.map(([key, title]) => <button key={key} type="button" disabled={!language} className={key === language ? 'active' : ''} aria-pressed={key === language} onClick={() => key !== language && chooseCourse(key)}>{title}</button>)}
      </div>
      <FormatSwitch format={format} onChange={setFormat} />
      <div className="desk-bar-end">
        <button type="button" className="ghost small-button" onClick={() => show('journal')}>{uiText("Журнал")}</button>
        <button type="button" className="ghost small-button" onClick={() => show('station')}>{uiText("Компьютер у доски")}</button>
      </div>
    </header>
    <div className="desk board-call-desk">
      <section className="board-call-col" aria-labelledby="board-call-who">
        <div className="board-call-head">
          <h2 id="board-call-who" className="card-title">{t('Кого', 'Qui', 'منو')}{overview && <span className="muted small">{uiText("на месте")} {present} {uiText("из")} {overview.members.length}</span>}</h2>
          {!!members && members.length > 5 && <input className="board-member-filter" type="search" aria-label={t('Найти студента', 'Rechercher un étudiant', 'بحث عن طالب')} placeholder={t('Имя или логин студента', 'Nom ou identifiant', 'الاسم أو اسم المستخدم')} value={memberFilter} onChange={e => setMemberFilter(e.target.value)} />}
        </div>
        <div className="board-call-scroll board-call-members">
          {!members ? <p className="muted">{uiText("Загружаем…")}</p> : !members.length ? <p className="muted">{uiText("В группе нет участников курса")} {language ? courseTitle(language) : ''}.</p>
            : !visibleMembers?.length ? <p className="muted">{t('Студенты не найдены', 'Aucun étudiant trouvé', 'لم يتم العثور على طلاب')}</p>
            : <ul className="board-member-list">{visibleMembers.map(m => {
              const suggested = !attest && m.userId === overview?.suggested, running = activeOf(m.userId)
              const on = attest ? picked.has(m.userId) : m.userId === chosenMember?.userId
              return <li key={m.userId} className={on ? 'picked' : ''}>
                <label>
                  <input type={attest ? 'checkbox' : 'radio'} name={attest ? undefined : 'board-member'} className="board-pick" checked={on} onChange={() => attest ? pick(m.userId) : setMemberId(m.userId)} />
                  <span className={`presence ${m.present ? 'on' : ''}`} title={m.present ? uiText("На месте: занимается сейчас или был активен последний час") : uiText("Не активен последний час")}><span className="sr-only">{m.present ? uiText("на месте") : uiText("не на месте")}</span></span>
                  <span className="board-member-meta">
                    <b>{m.displayName}{suggested && <span className="suggest-tag">{uiText("предлагаем")}</span>}</b>
                    <small>{attest ? <AttestationState member={m} /> : m.lastTestAt ? tr(currentLocale(), `у доски ${dayOnly(m.lastTestAt)} · ${m.tests} ${plural(m.tests, 'раз', 'раза', 'раз')}`, `au tableau ${dayOnly(m.lastTestAt)} · ${m.tests} fois`, `عند السبورة ${dayOnly(m.lastTestAt)} · ${m.tests} مرة`) : uiText("ещё не был у доски")}
                      {m.status === 'DONE' ? <> · <span className="board-lag ok">{uiText("курс закрыт")}</span></>
                        : m.lag != null && <> · <span className={`board-lag ${m.status === 'BEHIND' ? 'bad' : m.status === 'BORDERLINE' ? 'warn' : 'ok'}`} title={uiText("План к сегодня минус пройдено, как в «Прогрессе»")}>{lagText(m.lag)}</span></>}</small>
                    {m.farthest && <small className="board-member-topic" title={m.farthest}>{m.farthest}</small>}
                  </span>
                </label>
                {running ? <button type="button" className="row-link board-member-state" onClick={() => open(running.id)}><BoardStatusTag status={running.status} /></button>
                  : !attest && m.lastGrade && <span title={uiText("Последняя оценка у доски")}><GradeChip grade={m.lastGrade} small /></span>}
              </li>
            })}</ul>}
        </div>
      </section>
      <section className="board-call-col" aria-labelledby="board-call-what">
        <div className="board-call-head">
          <h2 id="board-call-what" className="card-title">{attest ? uiText("Аттестация") : t('Что', 'Quoi', 'شنو')}</h2>
          {!attest && <div className="period board-source" role="group" aria-label={t('Откуда задания', 'Source des exercices', 'مصدر التمارين')}>
            {sources.map(([key, label]) => <button key={key} type="button" className={source === key ? 'active' : ''} aria-pressed={source === key} onClick={() => setSource(key)}>{label}</button>)}
          </div>}
        </div>
        <div className="board-call-scroll board-setup">
          {attest ? <>
            <div className="board-attest-form">
              {overview && <AttestationVariantSelect value={overview.settings?.attestationVariant ?? null} variants={overview.settings?.attestationVariants ?? []} onSave={saveVariant} />}
              <MinutesInput legend="" value={minutesValue} onChange={setMinutes} />
            </div>
            <AttestationNote pace={pace} pool={overview?.attestation ?? null} loaded={!!overview} />
            <p className="muted small">{t('Каждый решает одну задачу за своим компьютером. Урок и помощник на это время закрыты.', 'Chacun résout un exercice sur son ordinateur. La leçon et l’assistant sont fermés pendant ce temps.', 'كل واحد بيحل تمرين واحد في كمبيوتره. الدرس والمساعد مقفولين في الوقت ده.')}</p>
          </> : <>
            {source !== 'bank' && <KindPicker kinds={kinds} onToggle={toggleKind} />}
            {source === 'auto' && overview && <p className="muted small">{t('Темы: ', 'Notions : ', 'المواضيع: ')}<RangeNote pace={pace} loaded /></p>}
            {source === 'bank' && language && <BoardTaskBank key={query} language={language} selected={bankTask} onSelect={setBankTask} />}
            {topicsError && (source === 'date' || source === 'topics') && <p role="alert">{t('Не удалось загрузить темы.', 'Impossible de charger les thèmes.', 'تعذّر تحميل المواضيع.')} <button type="button" className="ghost small-button" onClick={() => setTopicRetry(n => n + 1)}>{uiText("Повторить")}</button></p>}
            {source === 'date' && <>
              <label className="board-call-date">{t('Дата занятия', 'Date du cours', 'تاريخ الحصة')}
                <input type="date" value={planDate} onChange={e => { setPlanTopics(null); setPlanDate(e.target.value) }} /></label>
              {planDate && !topicsError && (planTopics?.planTopics ? <div><h3>{t('Темы плана', 'Thèmes prévus', 'مواضيع الخطة')} · {planTopics.planTopics.length}</h3>
                <ol className="board-plan-topics">{planTopics.topics.filter(topic => planTopics.planTopics?.includes(topic.code)).map(topic => <li key={topic.code}>{topic.title}</li>)}</ol></div>
                : <p role="status">{planTopics ? t('Для группы нет календарного плана', 'Aucun calendrier pour ce groupe', 'لا توجد خطة لهذه المجموعة') : uiText('Загружаем…')}</p>)}
            </>}
            {source === 'topics' && <>
              <div className="board-topic-tools">
                <input type="search" value={topicFilter} aria-label={t('Найти тему', 'Rechercher un thème', 'بحث عن موضوع')} placeholder={t('Найти тему', 'Rechercher un thème', 'بحث عن موضوع')} onChange={e => setTopicFilter(e.target.value)} />
                <span>{t('Отмечено', 'Cochés', 'المختار')}: <b className="tabular">{selectedTopics.size}</b></span>
                {selectedTopics.size > 0 && <button type="button" className="row-link" onClick={() => setSelectedTopics(new Set())}>{t('Снять все', 'Tout décocher', 'شيل الكل')}</button>}
              </div>
              <div className="board-topic-blocks">{topicBlocks.map(block => { const codes = block.all.map(x => x.code), every = codes.every(code => selectedTopics.has(code))
                return <div key={block.no} role="group" aria-labelledby={`board-block-${block.no}`}>
                  <h3><span id={`board-block-${block.no}`}>{t(`Блок ${block.no}`, `Bloc ${block.no}`, `القسم ${block.no}`)}</span>
                    <button type="button" className="row-link" aria-label={t(`${every ? 'Снять' : 'Отметить'} блок ${block.no}`, `${every ? 'Décocher' : 'Cocher'} le bloc ${block.no}`, `${every ? 'شيل' : 'علّم'} القسم ${block.no}`)} onClick={() => toggleTopics(codes, !every)}>{every ? t('снять блок', 'tout décocher', 'شيل القسم') : t('весь блок', 'tout le bloc', 'كل القسم')}</button></h3>
                  {block.shown.map(topic => <label key={topic.code}><input type="checkbox" checked={selectedTopics.has(topic.code)} onChange={() => toggleTopics([topic.code], !selectedTopics.has(topic.code))} />{topic.title}</label>)}
                </div> })}
              </div>
              {!planTopics && !topicsError && <p className="muted">{uiText('Загружаем…')}</p>}
              {planTopics && !topicBlocks.length && <p className="muted">{t('Темы не найдены', 'Aucun thème trouvé', 'لم يتم العثور على مواضيع')}</p>}
            </>}
          </>}
        </div>
      </section>
      <section className="board-call-col" aria-labelledby="board-call-now">
        <div className="board-call-head"><h2 id="board-call-now" className="card-title">{t('Сейчас', 'En ce moment', 'الآن')}</h2></div>
        <div className="board-call-scroll">
          {!overview ? <p className="muted">{uiText("Загружаем…")}</p> : active.length ? activeList : <p className="muted small">{t('Никто не вызван.', 'Personne n’est convoqué.', 'ما في زول مستدعى.')}</p>}
        </div>
      </section>
    </div>
    <div className="board-call-bar">
      {attest ? <>
        <span>{chosen.length ? <>{t('Отмечено студентов', 'Étudiants cochés', 'الطلاب المختارين')}: <b className="tabular">{chosen.length}</b></> : t('Отметь студентов в списке', 'Coche des étudiants dans la liste', 'علّم الطلاب في القائمة')}{minutes !== null && <> · {minutesText(minutes)}</>}</span>
        {chosen.length > 0 && <button type="button" className="row-link" disabled={busy === 'call:picked'} onClick={() => setPicked(new Set())}>{uiText("Снять отметки")}</button>}
        <button type="button" className="primary big" disabled={!chosen.length || minutes === null || busy === 'call:picked'} onClick={() => callPicked(chosen)}>
          {busy === 'call:picked' ? <span className="spinner" aria-hidden="true" /> : <Icon name="award" size={18} />}{uiText("Вызвать на аттестацию (")}{chosen.length})</button>
        {callError && <p className="form-error" role="alert">{callError}</p>}
      </> : chosenMember ? <>
        <b className="board-call-name">{chosenMember.displayName}</b>
        <span className="board-call-note">{activeChosen ? <BoardStatusTag status={activeChosen.status} /> : <>{callNote}{source !== 'bank' && ready && <> · {kinds.length} {tr(currentLocale(), plural(kinds.length, 'задание', 'задания', 'заданий'), kinds.length === 1 ? 'exercice' : 'exercices', 'تمرين')}, <b>{minutesText(minutesOf(kinds))}</b></>}</>}</span>
        {activeChosen ? <button type="button" className="primary big" onClick={() => open(activeChosen.id)}>{t('Открыть идущий тест', 'Ouvrir le test en cours', 'افتح الاختبار الجاري')}</button>
          : <button type="button" className="primary big" disabled={busy === `call:${chosenMember.userId}` || !ready} onClick={() => call(chosenMember)}>
            {busy === `call:${chosenMember.userId}` ? <span className="spinner" aria-hidden="true" /> : <Icon name="flag" size={18} />}{t('Вызвать к доске', 'Convoquer au tableau', 'استدعي للسبورة')}</button>}
      </> : <span className="muted">{members ? t('Вызывать некого.', 'Personne à convoquer.', 'ما في زول تستدعيه.') : uiText("Загружаем…")}</span>}
    </div>
  </section>
}

/** The bar over a page of the teacher's desk: back, what is open, its actions. */
function DeskBar({ title, note, onBack, children }: { title: ReactNode; note?: ReactNode; onBack: () => void; children?: ReactNode }) {
  return <header className="desk-bar">
    <button type="button" className="ghost small-button" onClick={onBack}><Icon name="back" size={15} />{tr(currentLocale(), 'Назад', 'Retour', 'رجوع')}</button>
    <h1 className="title">{title}</h1>{note && <span className="muted small">{note}</span>}
    {children && <div className="desk-bar-end">{children}</div>}
  </header>
}

const STATIONS_POLL_MS = 30_000

/**
 * «Компьютер у доски»: turns this tab into the board station until it is closed (it then shows only the calls and the
 * running test, the teacher is signed out here), lists the stations online to switch them off, and the setting «Студент может начать тест из своего аккаунта».
 */
function BoardStations({ request, onBecomeStation }: { request: Request; onBecomeStation: () => void }) {
  const [stations, setStations] = useState<BoardStation[] | null>(null)
  const [settings, setSettings] = useState<BoardSettings | null>(null)
  /** This tab holds a station's token. */
  const [here, setHere] = useState<StationCurrent['station'] | null>(null)
  const [confirm, setConfirm] = useState(false)
  const [busy, setBusy] = useState<string | null>(null)
  const [reload, setReload] = useState(0)
  const toast = useToast()
  useEffect(() => {
    let alive = true
    request(() => api<{ stations: BoardStation[] }>('/admin/board/stations')).then(v => { if (alive && v) setStations(v.stations) })
    if (stationToken()) api<StationCurrent>('/station/current').then(v => { if (alive) setHere(v.station) }, () => { if (alive) setHere(null) })
    else setHere(null)
    // A closed station drops off the list by itself.
    const timer = setInterval(() => { api<{ stations: BoardStation[] }>('/admin/board/stations').then(v => { if (alive) setStations(v.stations) }, () => {}) }, STATIONS_POLL_MS)
    return () => { alive = false; clearInterval(timer) }
  }, [request, reload])
  useEffect(() => {
    let alive = true
    request(() => api<BoardSettings>('/admin/board/settings')).then(v => { if (alive && v) setSettings(v) })
    return () => { alive = false }
  }, [request])

  async function become() {
    setBusy('create')
    const created = await request(() => post<BoardStation>('/admin/board/stations'))
    setBusy(null)
    if (created?.token) { setStationToken(created.token); onBecomeStation() }
  }
  async function revoke(station: BoardStation) {
    setBusy(`revoke:${station.id}`)
    const done = await request(() => remove<{ revoked: boolean }>(`/admin/board/stations/${station.id}`))
    setBusy(null)
    if (done) { setReload(n => n + 1); toast({ tone: 'info', icon: 'x', title: uiText("Компьютер у доски отключён"), text: station.name }) }
  }
  async function leave() {
    setBusy('leave')
    const done = await request(() => remove<void>('/station').then(() => true))
    setBusy(null)
    if (done) { setStationToken(null); setHere(null); setReload(n => n + 1); toast({ tone: 'info', icon: 'x', title: uiText("Этот компьютер больше не у доски"), text: uiText("Вызовы и тесты здесь больше не показываются") }) }
  }
  async function toggleStart() {
    if (!settings) return
    setBusy('settings')
    const value = await request(() => api<BoardSettings>('/admin/board/settings', { method: 'PUT', body: JSON.stringify({ studentStart: !settings.studentStart }) }))
    setBusy(null)
    if (value) setSettings(value)
  }

  return <div className="desk board-stations">
    <p className="muted small">{tr(currentLocale(), "Браузер компьютера у доски показывает только вызовы и идущий тест: студент подходит, нажимает «Начать тест» рядом со своим именем — без логина и пароля, его уроки на своём компьютере остаются открытыми. Станция работает, пока открыта её вкладка: закрыл — и компьютер больше не у доски.", "L’ordinateur du tableau affiche uniquement les appels et le test en cours. L’étudiant lance son test à côté de son nom sans se connecter ; ses leçons restent ouvertes sur son ordinateur. La station fonctionne tant que son onglet reste ouvert.", "كمبيوتر السبورة يعرض الاستدعاءات والاختبار الجاري فقط. الطالب يبدأ الاختبار بجانب اسمه بدون تسجيل دخول، ودروسه في جهازه تظل مفتوحة. المحطة تعمل ما دامت علامة التبويب مفتوحة.")}</p>
    {here ? <div className="board-station-here">
      <span><Icon name="check" size={16} /> {uiText("Эта вкладка —")} <b>{here.name}</b>{uiText(". Выйди из аккаунта, чтобы снова показать вызовы.")}</span>
      <button type="button" className="ghost small-button danger" disabled={busy === 'leave'} onClick={leave}>{busy === 'leave' ? <span className="spinner" aria-hidden="true" /> : <Icon name="x" size={15} />}{uiText("Отключить этот компьютер")}</button>
    </div>
      : confirm ? <div className="danger-zone open board-station-confirm">
        <b>{uiText("Сделать этот компьютер компьютером у доски?")}</b>
        <p className="muted small">{uiText("Эта вкладка будет показывать только вызовы и тесты, пока её не закроешь. Вы выйдете из аккаунта преподавателя на этом компьютере.")}</p>
        <div className="password-row">
          <button type="button" className="primary" disabled={busy === 'create'} onClick={become}>{busy === 'create' ? <><span className="spinner" aria-hidden="true" /> {uiText("Настраиваем…")}</> : uiText("Сделать и выйти")}</button>
          <button type="button" className="ghost" onClick={() => setConfirm(false)}>{uiText("Отмена")}</button>
        </div>
      </div>
        : <button type="button" className="secondary small-button" onClick={() => setConfirm(true)}><Icon name="flag" size={15} />{uiText("Сделать этот компьютер компьютером у доски")}</button>}
    {stations && stations.length > 0 && <ul className="board-station-list">{stations.map(st => <li key={st.id}>
      <span className="board-member-meta"><b>{st.name}{here?.id === st.id && <span className="suggest-tag">{uiText("эта вкладка")}</span>}</b>
        <small>{uiText("подключён")} {dayTime(st.createdAt)}{st.lastSeenAt && tr(currentLocale(), ` · на связи ${dayTime(st.lastSeenAt)}`, ` · connecté ${dayTime(st.lastSeenAt)}`, ` · متصل ${dayTime(st.lastSeenAt)}`)}</small></span>
      <button type="button" className="ghost small-button danger" disabled={busy === `revoke:${st.id}`} onClick={() => revoke(st)}>
        {busy === `revoke:${st.id}` ? <span className="spinner" aria-hidden="true" /> : <Icon name="x" size={15} />}{uiText("Отключить")}</button>
    </li>)}</ul>}
    {stations && !stations.length && <p className="muted small">{uiText("Сейчас компьютеров у доски нет.")}</p>}
    <div className="board-station-setting">
      <div><b>{uiText("Студент может начать тест из своего аккаунта")}</b>
        <small className="muted">{settings?.studentStart ? uiText("Вызванный студент видит «Начать тест» и в своём аккаунте — например, если он сам вошёл на компьютере у доски.") : uiText("Выключено: тест начинается только на компьютере у доски, в своём аккаунте студент видит «подойди к компьютеру у доски».")}</small></div>
      <button type="button" role="switch" aria-checked={!!settings?.studentStart} aria-label={uiText("Студент может начать тест из своего аккаунта")} className={`switch ${settings?.studentStart ? 'on' : ''}`}
        disabled={!settings || busy === 'settings'} onClick={toggleStart}><span /></button>
    </div>
  </div>
}

/** Results of one item, whether the backend sends them aligned with items or keyed by kind. */
function checkOf(test: BoardAdminTest, item: BoardAdminItem, index: number): BoardCheck | null {
  const results = test.results
  const key = itemKey(item)
  if (!results) return null
  if (Array.isArray(results)) return results.find(r => r?.itemKey === key) ?? results[index] ?? null
  return results[key] ?? null
}
/** The centre of an opened test: its items as tabs, one at a time, then the points and the runs. */
/** The student has put something of his own into this item: lines, or code other than what the item started with. */
function answered(test: BoardAdminTest, item: BoardAdminItem) {
  const value = test.answers?.[itemKey(item)]
  if (Array.isArray(value)) return value.length > 0
  const start = item.kind === 'fix' ? item.program : item.starterCode
  return !!value?.trim() && value.trim() !== (start ?? '').trim()
}

function BoardTestItems({ test, onReplace, onRemove, onAccept }: { test: BoardAdminTest; onReplace?: (key: string, kind: BoardItemKind) => Promise<boolean>; onRemove?: (key: string, kind: BoardItemKind) => Promise<boolean>; onAccept?: (key: string, accepted: boolean) => Promise<boolean> }) {
  const items = test.items ?? []
  const accepted = new Set(test.acceptedItems ?? [])
  const explanation = (item: BoardAdminItem) => test.assessment?.status === 'DONE' ? test.assessment.items?.find(i => (i.itemKey || i.item) === itemKey(item)) : undefined
  const [tab, setTab] = useState(0)
  const tabs = useRef<(HTMLButtonElement | null)[]>([])
  const onTabKey = (e: KeyboardEvent<HTMLButtonElement>, i: number) => {
    const to = e.key === 'ArrowRight' ? (i + 1) % items.length : e.key === 'ArrowLeft' ? (i - 1 + items.length) % items.length
      : e.key === 'Home' ? 0 : e.key === 'End' ? items.length - 1 : null
    if (to === null) return
    e.preventDefault(); setTab(to); tabs.current[to]?.focus()
  }
  const shown = Math.min(tab, items.length - 1)
  return <>
    {items.length > 0 && <div className="board-item-tabs" role="tablist" aria-label={uiText("Задания теста")}>
      {items.map((item, i) => <button key={itemKey(item)} ref={el => { tabs.current[i] = el }} type="button" role="tab" id={`board-review-tab-${test.id}-${itemKey(item)}`}
        aria-selected={i === shown} aria-controls={`board-review-${test.id}-${itemKey(item)}`} tabIndex={i === shown ? 0 : -1}
        className={`board-item-tab ${i === shown ? 'active' : ''}`} onClick={() => setTab(i)} onKeyDown={e => onTabKey(e, i)}>
        <span className="board-num small">{i + 1}</span>{KIND[item.kind] ? kindLabel(item.kind) : item.kind}{test.status === 'STARTED' ? <span className={`check-tag ${answered(test, item) ? 'ok' : ''}`}>{answered(test, item) ? tr(currentLocale(), 'есть ответ', 'réponse saisie', 'في إجابة') : tr(currentLocale(), 'не начато', 'pas commencé', 'ما بدأ')}</span>
          : <CheckTag check={checkOf(test, item, i)} accepted={accepted.has(itemKey(item))} />}
      </button>)}
    </div>}
    {items.map((item, i) => {
      const check = checkOf(test, item, i)
      return <BoardItemBlock key={itemKey(item)} id={`board-review-${test.id}-${itemKey(item)}`} labelledBy={`board-review-tab-${test.id}-${itemKey(item)}`} hidden={i !== shown}
        item={item} check={check} explanation={explanation(item)} attestation={isAttestation(test)}>
        {onReplace && <ItemActions key={`${itemKey(item)}:${item.taskId ?? ''}`} kind={item.kind}
          onReplace={test.bankTask && !item.itemKey ? undefined : kind => onReplace(itemKey(item), kind)}
          onRemove={onRemove && items.length > 1 && !isAttestation(test) ? kind => onRemove(itemKey(item), kind) : undefined} />}
        {onAccept && check && !check.passed && <AcceptItem accepted={accepted.has(itemKey(item))} onChange={value => onAccept(itemKey(item), value)} />}
        {item.statement && <details className="board-statement-small"><summary>{uiText("Условие")}</summary><Markdown>{item.statement}</Markdown></details>}
        {item.kind === 'parsons' ? <ParsonsReview item={item} placed={(Array.isArray(test.answers?.[itemKey(item)]) ? test.answers?.[itemKey(item)] as string[] : null)} assembled={check?.program ?? null} />
          : item.kind === 'fix' ? <>
            <div className="compare-grid">
              <div><small>{uiText("Исправленный код студента")}</small><pre>{test.answers?.[itemKey(item)] || tr(currentLocale(), "(пусто)", "(vide)", "(فارغ)")}</pre></div>
              <div><small>{item.reference ? uiText("Эталонное решение") : uiText("Программа с ошибкой")}</small><pre>{item.reference || item.program || '—'}</pre></div>
            </div>
            {item.bugDescription && <p className="board-bug"><b>{uiText("Ошибка:")}</b> {item.bugDescription}</p>}
            {item.reference && item.program && <details className="board-statement-small"><summary>{uiText("Программа с ошибкой")}</summary><pre>{item.program}</pre></details>}
          </>
            : item.attestation ? <>
              <AttestationCovers item={item} />
              <div className="compare-grid">
                <div><small>{uiText("Код студента")}</small><pre>{test.answers?.[itemKey(item)] || tr(currentLocale(), "(пусто)", "(vide)", "(فارغ)")}</pre></div>
                <div><small>{uiText("Эталонное решение")}</small><pre>{item.reference || '—'}</pre></div>
              </div>
              <div className="board-code"><small>{uiText("Проверка")}</small><pre>{check ? checkText(check.feedback || check.output) || (check.passed ? tr(currentLocale(), "Все проверки пройдены.", "Toutes les vérifications sont réussies.", "كل الفحوصات نجحت.") : '—') : tr(currentLocale(), "Ещё не проверено.", "Pas encore vérifié.", "لسه ما اتفحص.")}</pre></div>
            </>
            : <div className="compare-grid">
              <div><small>{uiText("Код студента")}</small><pre>{test.answers?.[itemKey(item)] || tr(currentLocale(), "(пусто)", "(vide)", "(فارغ)")}</pre></div>
              <div><small>{uiText("Проверка")}</small><pre>{check ? checkText(check.feedback || check.output) || (check.passed ? tr(currentLocale(), "Все проверки пройдены.", "Toutes les vérifications sont réussies.", "كل الفحوصات نجحت.") : '—') : tr(currentLocale(), "Ещё не проверено.", "Pas encore vérifié.", "لسه ما اتفحص.")}</pre></div>
            </div>}
      </BoardItemBlock>
    })}
    {test.coverage && <CoverageTable coverage={test.coverage} answered={!!test.answers?.code?.trim()} />}

    <Runs items={items} runs={test.runs ?? []} language={test.language ?? items[0]?.language ?? 'JAVA'} />
  </>
}

/** «Задача охватывает темы 1–7 (до «Циклы»), план — 9 тем». */
function AttestationCovers({ item }: { item: BoardAdminItem }) {
  if (item.covers == null) return null
  return <p className="board-attest-covers"><Icon name="target" size={16} /> {uiText("Задача охватывает темы 1–")}{item.covers}{item.coversTitle && tr(currentLocale(), ` (до «${item.coversTitle}»)`, ` (jusqu’à « ${item.coversTitle} »)`, ` (حتى «${item.coversTitle}»)`)}{uiText(", план —")} {item.planTopics != null
    ? `${item.planTopics} ${plural(item.planTopics, 'тема', 'темы', 'тем')}` : uiText("нет (весь курс)")}</p>
}

/** The constructs of the covered topics: in the reference ✓, in the student's code ✓ / ✗ / — (no answer). */
function CoverageTable({ coverage, answered }: { coverage: BoardCoverage[]; answered: boolean }) {
  if (!coverage.length) return null
  const mark = (value: boolean | null, expected: boolean) => value == null ? <span className="muted" aria-label={uiText("нет ответа")}>—</span>
    : value ? <span className="check-tag ok" aria-label={uiText("есть")}><Icon name="check" size={14} /></span>
      : <span className={`check-tag ${expected ? 'bad' : ''}`} aria-label={uiText("нет")}><Icon name="x" size={14} /></span>
  return <div className="board-score board-coverage">
    <h3 className="card-title"><span className="chip-icon"><Icon name="target" size={16} /></span> {uiText("Конструкции тем")}</h3>
    <div className="table-scroll"><table className="data-table board-coverage-table">
      <thead><tr><th className="text">{uiText("Конструкция")}</th><th className="text">{uiText("Тема")}</th><th>{uiText("В эталоне")}</th><th>{uiText("В коде студента")}</th></tr></thead>
      <tbody>{coverage.map(c => <tr key={c.construct}>
        <td className="text">{c.title}</td>
        <td className="text">{c.topicTitle ?? <span className="muted">—</span>}</td>
        <td>{c.expected ? <span className="check-tag ok" aria-label={uiText("есть")}><Icon name="check" size={14} /></span> : <span className="muted" aria-label={uiText("нет")}>—</span>}</td>
        <td>{mark(c.used, c.expected)}</td>
      </tr>)}</tbody>
    </table></div>
    <p className="muted small table-note">{answered ? uiText("Отмечено по тексту программы: конструкция есть в коде — ещё не значит, что применена верно.") : uiText("Ответа нет — сравнивать не с чем.")}</p>
  </div>
}

/** «Как прошёл тест»: the figures of a finished test in one strip and what the neural net says about it. */
function BoardOutcome({ test, duration }: { test: BoardAdminTest; duration: number | null }) {
  const attest = isAttestation(test)
  const status = test.assessment?.status ?? test.assessmentStatus
  const score = attest && !test.assessment?.criteria?.length ? null : test.score
  const right = test.score?.items.filter(i => i.score >= 1).length ?? 0, partly = test.score?.items.filter(i => i.score > 0 && i.score < 1).length ?? 0
  const t = (ru: string, fr: string, ar: string) => tr(currentLocale(), ru, fr, ar)
  return <section>
    <h2 className="title">{attest ? t('Как прошла аттестация', 'Déroulement de l’évaluation', 'كيف مشى الامتحان') : t('Как прошёл тест', 'Déroulement du test', 'كيف مشى الاختبار')}</h2>
    <dl className="outcome-facts">
      <div><dd>{score ? `${decimal(score.points)} ${uiText("из")} ${decimal(score.max)}` : '—'}</dd><dt>{score ? `${t('баллов', 'points', 'نقطة')}, ${Math.round(score.percent)}%` : uiText("баллы — после проверки")}</dt></div>
      {!attest && test.score && <div><dd>{right} {uiText("из")} {test.score.items.length}</dd><dt>{t('заданий верно', 'exercices justes', 'تمارين صحيحة')}{partly > 0 && t(`, частично: ${partly}`, `, en partie : ${partly}`, `، جزئياً: ${partly}`)}</dt></div>}
      {duration !== null && <div><dd>{clock(duration * 1000)}</dd><dt>{test.startedAt && test.endsAt ? t(`из ${clock(ms(test.endsAt) - ms(test.startedAt))}`, `sur ${clock(ms(test.endsAt) - ms(test.startedAt))}`, `من ${clock(ms(test.endsAt) - ms(test.startedAt))}`) : t('время', 'durée', 'الوقت')}</dt></div>}
      <div><dd>{test.runs?.length ?? 0}</dd><dt>{t(plural(test.runs?.length ?? 0, 'запуск кода', 'запуска кода', 'запусков кода'), 'exécutions', 'مرات تشغيل')}</dt></div>
      {!attest && <div><dd><GradeChip grade={test.ruleGrade} small /></dd><dt>{uiText("по проверкам (без LLM)")}</dt></div>}
      <div><dd><StatusChip status={test.paceStatus} /></dd><dt>{test.floor ? (test.floor.met == null ? tr(currentLocale(), `впереди минимума · минимум верно → не ниже ${test.floor.grade}`, `au-delà du minimum · minimum correct → au moins ${test.floor.grade}`, `متقدم على الحد الأدنى · الحد صحيح ← الدرجة ${test.floor.grade} على الأقل`)
        : test.floor.met ? tr(currentLocale(), `минимум сделан · не ниже ${test.floor.grade}`, `minimum atteint · au moins ${test.floor.grade}`, `الحد الأدنى مكتمل · ${test.floor.grade} على الأقل`) : uiText("впереди минимума · минимум не сделан")) : uiText("темп к сессии · на оценку не влияет")}</dt></div>
    </dl>
    <Assessment assessment={test.assessment} status={status} attestation={attest} />
  </section>
}

/** The side column of a finished test: the proposed and the final grade, the points, the comment. */
function BoardGrading({ test, assess, saveGrade }: { test: BoardAdminTest; assess: () => Promise<void>; saveGrade: (grade: BoardGrade | null, comment: string, reportVisible: boolean) => Promise<boolean> }) {
  const status = test.assessment?.status ?? test.assessmentStatus
  const [busy, setBusy] = useState(false)
  return <aside className="desk-aside" aria-label={tr(currentLocale(), `Итог: ${test.displayName}`, `Bilan : ${test.displayName}`, `النتيجة: ${test.displayName}`)}>
    <GradeForm key={`${test.id}:${test.gradedAt ?? ''}:${test.finalGrade ?? ''}:${test.reportVisible !== false}`} test={test} onSave={saveGrade}>
      {test.score && !isAttestation(test) && <ScoreTable items={test.items ?? []} score={test.score} />}
    </GradeForm>
    <button type="button" className="ghost small-button" disabled={busy || status === 'PENDING'} onClick={async () => { setBusy(true); await assess(); setBusy(false) }}>
      {busy ? <span className="spinner" aria-hidden="true" /> : <Icon name="refresh" size={15} />}{uiText("Оценить заново")}</button>
  </aside>
}

/** «Засчитать»: the teacher counts an item the checks rejected as right; the score and the suggested grade follow. */
function AcceptItem({ accepted, onChange }: { accepted: boolean; onChange: (accepted: boolean) => Promise<boolean> }) {
  const [busy, setBusy] = useState(false)
  const toggle = async () => { setBusy(true); await onChange(!accepted); setBusy(false) }
  return <p className="board-accept-item">
    {accepted && <span className="check-tag ok"><Icon name="check" size={14} />{tr(currentLocale(), "засчитано преподавателем", "validé par l’enseignant", "أجازه الأستاذ")}</span>}
    <button type="button" className="ghost small-button" disabled={busy} onClick={toggle}
      title={accepted ? undefined : tr(currentLocale(), "Проверка отклонила ответ, но ты считаешь его верным: баллы и предлагаемая оценка пересчитаются", "La vérification a rejeté la réponse, mais tu la considères correcte : les points et la note proposée seront recalculés", "الفحص رفض الإجابة، لكن انت شايفها صحيحة: النقاط والدرجة المقترحة حتتحسب من جديد")}>
      {accepted ? <><Icon name="x" size={14} /> {tr(currentLocale(), "Не засчитывать", "Ne plus valider", "إلغاء الإجازة")}</> : <><Icon name="check" size={14} /> {tr(currentLocale(), "Засчитать", "Valider", "أجِز")}</>}
    </button>
  </p>
}

function CheckTag({ check, accepted }: { check: BoardCheck | null; accepted?: boolean }) {
  if (check && !check.passed && accepted) return <span className="check-tag ok" title={tr(currentLocale(), "засчитано преподавателем", "validé par l’enseignant", "أجازه الأستاذ")}><Icon name="check" size={14} />{tr(currentLocale(), "засчитано", "validé", "اتجاز")}</span>
  return !check ? <span className="check-tag">{uiText("не проверено")}</span>
    : check.unavailable ? <span className="check-tag warn" title={uiText("Проверка не запускалась")}><Icon name="x" size={14} />{uiText("проверка недоступна")}</span>
      : <span className={`check-tag ${check.passed ? 'ok' : 'bad'}`}><Icon name={check.passed ? 'check' : 'x'} size={14} />{check.passed ? uiText("верно") : uiText("не верно")}</span>
}

/**
 * While the test runs: «Заменить задание» (another task of the same kind; the student's answer to it starts over) and
 * «Убрать задание» (the item leaves the test: no check, no points; the last item stays).
 */
function ItemActions({ kind, onReplace, onRemove }: { kind: BoardItemKind; onReplace?: (kind: BoardItemKind) => Promise<boolean>; onRemove?: (kind: BoardItemKind) => Promise<boolean> }) {
  const [confirm, setConfirm] = useState<'replace' | 'remove' | null>(null)
  const [busy, setBusy] = useState(false)
  if (!onReplace && !onRemove) return null
  if (!confirm) return <div className="board-item-actions">
    {onReplace && <button type="button" className="ghost small-button board-replace-button" onClick={() => setConfirm('replace')}><Icon name="refresh" size={15} />{uiText("Заменить задание")}</button>}
    {onRemove && <button type="button" className="ghost small-button board-replace-button" onClick={() => setConfirm('remove')}><Icon name="x" size={15} />{tr(currentLocale(), "Убрать задание", "Retirer l’exercice", "شيل التمرين")}</button>}
  </div>
  const remove = confirm === 'remove'
  const act = remove ? onRemove : onReplace
  return <div className="danger-zone open board-replace">
    <b>{remove ? tr(currentLocale(), `Убрать «${kindLabel(kind)}» из теста?`, `Retirer « ${kindLabel(kind)} » du test ?`, `تشيل «${kindLabel(kind)}» من الاختبار؟`) : <>{uiText("Заменить «")}{kindLabel(kind)}»?</>}</b>
    <p className="muted small">{remove ? tr(currentLocale(), "Задание пропадёт у студента и не войдёт в проверку и баллы, таймер идёт дальше.", "L’exercice disparaît pour l’étudiant et ne compte ni dans la vérification ni dans les points ; le chronomètre continue.", "التمرين حيختفي عند الطالب وما حيدخل في التصحيح ولا النقاط، والعداد مستمر.") : uiText("Ответ на это задание сбросится, таймер идёт дальше.")}</p>
    <div className="password-row">
      <button type="button" className="danger-solid" disabled={busy || !act} onClick={async () => { if (!act) return; setBusy(true); const ok = await act(kind); setBusy(false); if (ok) setConfirm(null) }}>
        {busy ? <><span className="spinner" aria-hidden="true" /> {remove ? tr(currentLocale(), "Убираем…", "Retrait…", "بنشيل…") : uiText("Заменяем…")}</> : remove ? tr(currentLocale(), "Убрать", "Retirer", "شيل") : uiText("Заменить")}</button>
      <button type="button" className="ghost" disabled={busy} onClick={() => setConfirm(null)}>{uiText("Отмена")}</button>
    </div>
  </div>
}

function BoardItemBlock({ id, labelledBy, hidden, item, check, explanation, attestation, children }: {
  id: string; labelledBy: string; hidden: boolean; item: BoardAdminItem; check: BoardCheck | null; attestation: boolean; explanation?: { verdict: string; explanation: string }; children: ReactNode
}) {
  const topic = item.skillTitle ?? item.skillCode
  return <div className="board-detail-item" id={id} role="tabpanel" aria-labelledby={labelledBy} hidden={hidden}>
    <p className="muted small board-item-ref">{item.title && <><b>{item.title}</b> · </>}{[!attestation && tr(currentLocale(), `вес ${KIND[item.kind]?.weight ?? '—'}`, `poids ${KIND[item.kind]?.weight ?? '—'}`, `الوزن ${KIND[item.kind]?.weight ?? '—'}`), topic && tr(currentLocale(), `тема: ${topic}${item.zone === 'minimum' ? uiText(" (минимум)") : item.zone === 'above' ? uiText(" (выше минимума)") : ''}`, `notion : ${topic}${item.zone === 'minimum' ? uiText(" (минимум)") : item.zone === 'above' ? uiText(" (выше минимума)") : ''}`, `الموضوع: ${topic}${item.zone === 'minimum' ? uiText(" (минимум)") : item.zone === 'above' ? uiText(" (выше минимума)") : ''}`), item.difficulty != null && tr(currentLocale(), `сложность ${item.difficulty}`, `difficulté ${item.difficulty}`, `الصعوبة ${item.difficulty}`),
      item.externalKey ?? (item.taskId != null ? tr(currentLocale(), `задача #${item.taskId}`, `exercice #${item.taskId}`, `التمرين #${item.taskId}`) : null), item.replacedTaskIds?.length && tr(currentLocale(), `заменено: ${item.replacedTaskIds.length}`, `remplacés : ${item.replacedTaskIds.length}`, `اتبدل: ${item.replacedTaskIds.length}`)].filter(Boolean).join(' · ')}</p>
    {children}
    {item.kind !== 'code' && check && (check.feedback || check.output) && <div className="board-code"><small>{uiText("Проверка")}</small><pre>{checkText(check.feedback || check.output)}</pre></div>}
    {check?.console && <ConsolePanel run={check.console} origin="attempt" language={item.language ?? 'JAVA'} />}
    {explanation && <div className={`board-llm-item ${verdictTone(explanation.verdict)}`}><b><Icon name="sparkle" size={14} /> {explanation.verdict}</b><p>{explanation.explanation}</p></div>}
  </div>
}
const verdictTone = (verdict: string) => verdict === 'верно' ? 'ok' : verdict === 'частично верно' ? 'partly' : verdict === 'неверно' ? 'bad' : ''

/** «Собери программу» for the teacher: the correct program next to the student's assembled one, the extra line marked. */
function ParsonsReview({ item, placed, assembled }: { item: BoardAdminItem; placed: string[] | null; assembled: string | null }) {
  const lines = new Map((item.lines ?? []).map(l => [l.id, l]))
  const solution = (item.solution ?? []).map(id => lines.get(id)?.text).filter((t): t is string => t != null)
  const correct = item.reference || [item.before, ...solution, item.after].filter(part => part).join('\n')
  const ids = placed ?? []
  const extra = item.extraLineId ? lines.get(item.extraLineId) : null
  const usedExtra = !!item.extraLineId && ids.includes(item.extraLineId)
  const fixedLines = (code: string | null | undefined) => code ? code.split('\n').map((line, i) => <span key={i} className="parsons-review-fixed">{line}{'\n'}</span>) : null
  return <>
    <div className="compare-grid">
      <div><small>{uiText("Собрал студент")}</small>
        {!ids.length ? <pre>{assembled || tr(currentLocale(), "(программа не собрана)", "(programme non assemblé)", "(البرنامج ما اتجمع)")}</pre>
          : lines.size ? <pre>{fixedLines(item.before)}{ids.map((id, i) => {
            const text = lines.get(id)?.text ?? tr(currentLocale(), `(строка ${id})`, `(ligne ${id})`, `(السطر ${id})`)
            return id === item.extraLineId ? <mark key={i} className="parsons-review-extra">{text}  ← лишняя{'\n'}</mark> : <span key={i}>{text}{'\n'}</span>
          })}{fixedLines(item.after)}</pre>
            : <pre>{assembled}</pre>}
      </div>
      <div><small>{uiText("Правильная программа")}</small><pre>{correct || '—'}</pre></div>
    </div>
    <p className="muted small">{ids.length ? tr(currentLocale(), `Использовано строк: ${ids.length} из ${lines.size}`, `Lignes utilisées : ${ids.length} sur ${lines.size}`, `السطور المستخدمة: ${ids.length} من ${lines.size}`) : uiText("Студент не поставил ни одной строки.")}
      {extra && <> {uiText("· лишняя строка")} <code>{extra.text.trim()}</code> — {usedExtra ? <b className="board-extra-used">{uiText("использована")}</b> : uiText("не использована")}</>}
      {!item.extraLineId && uiText(" · лишней строки не было")}</p>
  </>
}

function boardItemTitle(items: BoardAdminItem[], key: string) {
  const index = items.findIndex(item => itemKey(item) === key)
  if (index < 0) return key
  const item = items[index]
  return `${index + 1}. ${item.title || kindLabel(item.kind)}`
}

function ScoreTable({ score, items }: { items: BoardAdminItem[]; score: BoardScore }) {
  return <div className="board-score">
    <div className="table-scroll"><table className="data-table board-score-table">
      <thead><tr><th className="text">{uiText("Задание")}</th><th>{uiText("Вес")}</th><th>{uiText("Оценка")}</th><th>{uiText("Баллы")}</th></tr></thead>
      <tbody>{score.items.map((s, i) => <tr key={s.itemKey ?? `${s.kind}:${i}`}>
        <td className="text">{boardItemTitle(items, s.itemKey ?? s.kind)}</td>
        <td>{s.weight}</td>
        <td><span className={`check-tag ${s.score >= 1 ? 'ok' : s.score > 0 ? 'warn' : 'bad'}`}>{decimal(s.score)}</span></td>
        <td>{decimal(s.weight * s.score)}</td>
      </tr>)}</tbody>
      <tfoot><tr><td className="text"><b>{uiText("Итого")}</b></td><td>{decimal(score.max)}</td><td /><td><b>{decimal(score.points)} {uiText("из")} {decimal(score.max)} · {Math.round(score.percent)}%</b></td></tr></tfoot>
    </table></div>
    <p className="muted small table-note">{uiText("Прошло проверку или «верно» по LLM (например, расходится только формат вывода) — 1, «частично верно» по LLM — 0,5, иначе 0. Оценка по проценту: ≥ 90 — 5, ≥ 75 — 4, ≥ 50 — 3, ниже — 2.")}</p>
  </div>
}

function Runs({ runs, language, items }: { items: BoardAdminItem[]; runs: BoardRun[]; language: CourseLanguage }) {
  if (!runs.length) return <p className="muted small board-runs-none">{uiText("«Запустить» во время теста не нажимали.")}</p>
  return <details className="board-runs">
    <summary>{uiText("Запуски во время теста ·")} {runs.length}</summary>
    {runs.map((r, i) => <details key={i} className="board-run">
      <summary><span className={`check-tag ${r.console.status === 'OK' ? 'ok' : 'bad'}`}>{r.console.status}</span> {uiText("запуск")} {i + 1}{r.item && <span> · {boardItemTitle(items, r.item)}</span>}{(r.at ?? r.createdAt) && <span className="muted"> · {moscow(r.at ?? r.createdAt ?? '').time}</span>}</summary>
      <pre>{r.code}</pre>
      <ConsolePanel run={r.console} origin="run" language={language} />
    </details>)}
  </details>
}

function Assessment({ assessment, status, attestation }: { assessment: BoardAssessment | null; status: BoardAssessment['status'] | null | undefined; attestation: boolean }) {
  if (status === 'PENDING') return <p className="loading-note"><span className="spinner" aria-hidden="true" /> {uiText("LLM разбирает ответы…")}</p>
  if (status !== 'DONE' || !assessment) return <p className="board-unavailable"><Icon name="x" size={15} /> {uiText("LLM недоступна")}{assessment?.error ? `: ${assessment.error}` : ''}{uiText(". Оцени сам — проверки и код во вкладках заданий.")}</p>
  return <>
    {assessment.summary && <p className="board-assessment-summary">{assessment.summary} <span className="muted small">{tr(currentLocale(), 'Вывод нейросети', 'Conclusion de l’IA', 'خلاصة الذكاء الاصطناعي')}</span></p>}
    {attestation && (assessment.criteria?.length ? <AttestationCriteria criteria={assessment.criteria} total={assessment.attestationPoints} />
      : <p className="muted small">{tr(currentLocale(), "В этой оценке нет разбора по критериям. Нажмите «Оценить заново», чтобы получить его.", "Cette évaluation ne contient pas de détail par critère. Relancez l’évaluation pour l’obtenir.", "هذا التقييم لا يحتوي على تفاصيل المعايير. أعد التقييم للحصول عليها.")}</p>)}
  </>
}

/** 1–2 questions to ask the student aloud. */
function OralQuestions({ assessment }: { assessment: BoardAssessment | null }) {
  const questions = assessment?.status === 'DONE' ? assessment.questions?.filter(q => q?.trim()) ?? [] : []
  if (!questions.length) return null
  return <section className="board-questions"><h2 className="card-title">{uiText("Вопросы для устного разбора")}</h2>
    <ol>{questions.map((q, i) => <li key={i}>{q}</li>)}</ol></section>
}


function AttestationCriteria({ criteria, total }: { criteria: NonNullable<BoardAssessment['criteria']>; total?: number }) {
  const labels: Record<string, string> = {
    understanding: tr(currentLocale(), 'Понимание задачи', 'Compréhension du problème', 'فهم المسألة'),
    constructs: tr(currentLocale(), 'Конструкции языка', 'Constructions du langage', 'تراكيب اللغة'),
    algorithm: tr(currentLocale(), 'Алгоритм', 'Algorithme', 'الخوارزمية'),
    completeness: tr(currentLocale(), 'Полнота решения', 'Solution complète', 'اكتمال الحل'),
    execution: tr(currentLocale(), 'Работоспособность', 'Exécution', 'التنفيذ'),
  }
  const rawTotal = criteria.reduce((sum, criterion) => sum + criterion.points, 0)
  const capped = total != null && total < rawTotal
  return <div className="board-score">
    <h4>{tr(currentLocale(), 'Баллы по критериям', 'Points par critère', 'النقاط حسب المعايير')}</h4>
    <div className="table-scroll"><table className="data-table board-score-table"><tbody>
      {criteria.map(c => <tr key={c.key}><td className="text"><b>{labels[c.key] ?? c.key}</b><p>{c.explanation}</p></td><td>{decimal(c.points)} / {decimal(c.max)}</td></tr>)}
      <tr><td className="text"><b>{uiText('Итого')}</b></td><td><b>{decimal(total ?? rawTotal)} / 100</b></td></tr>
    </tbody></table></div>
    {capped && <p className="muted small">{tr(currentLocale(), 'За работоспособность выставлено 0, поэтому итог ограничен 84 баллами.', 'L’exécution vaut 0 : le total est donc limité à 84 points.', 'نقاط التنفيذ صفر، لذلك المجموع محدد بـ 84 نقطة.')}</p>}
    <p className="muted small">{tr(currentLocale(), 'Оценка: от 85 — 5, от 60 — 4, от 20 — 3, ниже 20 — 2.', 'Note : dès 85 — 5, dès 60 — 4, dès 20 — 3, moins de 20 — 2.', 'الدرجة: من 85 — 5، من 60 — 4، من 20 — 3، أقل من 20 — 2.')}</p>
  </div>
}


function AddBoardItem({ test, onAdded }: { test: BoardAdminTest; onAdded: (value: BoardAdminTest) => void }) {
  const [topics, setTopics] = useState<{ code: string; title: string }[]>([])
  const [topic, setTopic] = useState('')
  const [kind, setKind] = useState<BoardItemKind>('code')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const t = (ru: string, fr: string, ar: string) => tr(currentLocale(), ru, fr, ar)
  useEffect(() => {
    let alive = true
    const query = new URLSearchParams({ group: test.group || NO_GROUP, language: test.language! })
    api<{ topics: { code: string; title: string }[] }>(`/admin/board/topics?${query}`)
      .then(value => { if (alive) setTopics(value.topics) })
      .catch(e => { if (alive) setError(e.message) })
    return () => { alive = false }
  }, [test.group, test.language])
  async function add(event: FormEvent) {
    event.preventDefault()
    if (busy) return
    setBusy(true); setError('')
    try {
      onAdded(await post<BoardAdminTest>(`/admin/board/tests/${test.id}/items`, { topic: topic || undefined, kind }))
      setTopic('')
    } catch (e) { setError(e instanceof Error ? e.message : uiText('Не удалось добавить задачу')) }
    finally { setBusy(false) }
  }
  return <form className="board-add" onSubmit={add}>
    <h3 className="card-title">{t('Добавить задание', 'Ajouter un exercice', 'إضافة تمرين')}</h3>
    <div className="board-add-fields">
      <label>{uiText('Формат')}<select value={kind} onChange={e => setKind(e.target.value as BoardItemKind)}>
        {KINDS.map(k => <option key={k} value={k}>{kindLabel(k)}</option>)}
      </select></label>
      <label>{uiText('Тема')}<select value={topic} onChange={e => setTopic(e.target.value)}>
        <option value="">{t('Как при вызове к доске', 'Comme lors de la convocation', 'كما في الاستدعاء إلى السبورة')}</option>
        {topics.map(x => <option key={x.code} value={x.code}>{x.title}</option>)}
      </select></label>
      <button className="primary" disabled={busy}>{busy ? <span className="spinner" aria-hidden="true" /> : <Icon name="plus" size={16} />}{t('Добавить', 'Ajouter', 'أضف')}</button>
    </div>
    {error && <p className="form-error" role="alert">{error}</p>}
    <p className="muted small">{t('Общее время от этого не меняется: если нужно больше, нажми «+1 мин».', 'La durée totale ne change pas : utilise « +1 min » si besoin.', 'الوقت الكلي ما بيتغير: لو محتاج زيادة اضغط «+١ دقيقة».')}</p>
  </form>
}

function BoardTestDetail({ id, request, busy, onAct, onEdit, onClose, register, onSaved }: {
  id: Id; request: Request; busy: string | null; onAct: (act: Act, test: BoardTestSummary) => void
  onEdit: EditCall; onClose: () => void
  register: (update: ((test: BoardAdminTest) => void) | null) => void; onSaved: () => void
}) {
  const [test, setTest] = useState<BoardAdminTest | null>(null)
  const [failed, setFailed] = useState(false)
  const toast = useToast()
  useEffect(() => { register(setTest); return () => register(null) }, [register])
  const polling = !test || live(test) || test.assessment?.status === 'PENDING' || test.assessmentStatus === 'PENDING'
  useEffect(() => {
    let alive = true
    const load = () => api<BoardAdminTest>(`/admin/board/tests/${id}`).then(v => { if (alive) { setTest(v); setFailed(false) } }, e => { if (alive && e instanceof ApiError && e.status === 404) setFailed(true) })
    load()
    if (!polling) return () => { alive = false }
    const timer = setInterval(load, ADMIN_POLL_MS)
    return () => { alive = false; clearInterval(timer) }
  }, [id, polling])
  const now = useNow()

  async function assess() {
    if (!test) return
    const value = await request(() => post<BoardAdminTest>(`/admin/board/tests/${test.id}/assess`))
    if (value) setTest(value)
  }
  async function saveGrade(finalGrade: BoardGrade | null, comment: string, reportVisible: boolean) {
    if (!test) return false
    const value = await request(() => patch<BoardAdminTest>(`/admin/board/tests/${test.id}`, { finalGrade, comment: comment.trim() || null, reportVisible }))
    if (!value) return false
    setTest(value); onSaved()
    toast({ tone: 'info', icon: 'award', title: finalGrade ? tr(currentLocale(), `Оценка ${finalGrade} сохранена`, `Note ${finalGrade} enregistrée`, `تم حفظ الدرجة ${finalGrade}`) : tr(currentLocale(), "Оценка снята", "Note retirée", "الدرجة اتشالت"), text: tr(currentLocale(), `${value.displayName} · студент увидит её во вкладке «Оценки и план»`, `${value.displayName} · l’étudiant la verra dans « Notes et plan »`, `${value.displayName} · الطالب حيشوفها في «الدرجات والخطة»`) })
    return true
  }
  async function accept(key: string, accepted: boolean) {
    if (!test) return false
    const value = await request(() => post<BoardAdminTest>(`/admin/board/tests/${test.id}/items/${encodeURIComponent(key)}/accept`, { accepted }))
    if (!value) return false
    setTest(value); onSaved()
    return true
  }
  async function replace(key: string, kind: BoardItemKind) {
    if (!test) return false
    const value = await request(() => post<BoardAdminTest>(`/admin/board/tests/${test.id}/items/${encodeURIComponent(key)}/replace`))
    if (!value) return false
    setTest(value)
    toast({ tone: 'info', icon: 'refresh', title: tr(currentLocale(), `Задание заменено: ${kindLabel(kind)}`, `Exercice remplacé : ${kindLabel(kind)}`, `التمرين اتبدل: ${kindLabel(kind)}`), text: tr(currentLocale(), `${value.displayName} увидит новое задание, таймер идёт дальше`, `${value.displayName} verra le nouvel exercice, le chronomètre continue`, `${value.displayName} حيشوف التمرين الجديد، والعداد مستمر`) })
    return true
  }

  async function remove(key: string, kind: BoardItemKind) {
    if (!test) return false
    const value = await request(() => post<BoardAdminTest>(`/admin/board/tests/${test.id}/items/${encodeURIComponent(key)}/remove`))
    if (!value) return false
    setTest(value); onSaved()
    toast({ tone: 'info', icon: 'x', title: tr(currentLocale(), `Задание убрано: ${kindLabel(kind)}`, `Exercice retiré : ${kindLabel(kind)}`, `التمرين اتشال: ${kindLabel(kind)}`), text: tr(currentLocale(), `У ${value.displayName} оно пропадёт с экрана, таймер идёт дальше`, `Il disparaît de l’écran de ${value.displayName}, le chronomètre continue`, `حيختفي من شاشة ${value.displayName}، والعداد مستمر`) })
    return true
  }

  if (failed) return <><DeskBar title={uiText("Тест не найден")} onBack={onClose} /><p className="muted">{uiText("Возможно, его удалили.")}</p></>
  if (!test) return <><DeskBar title="" onBack={onClose} /><p className="loading-note"><span className="spinner" aria-hidden="true" /> {uiText("Загружаем тест…")}</p></>

  const duration = test.startedAt && test.finishedAt ? Math.round((ms(test.finishedAt) - ms(test.startedAt)) / 1000) : null
  const finished = test.status === 'FINISHED', started = test.status === 'STARTED'
  return <>
    <DeskBar onBack={onClose} title={<>{test.displayName} <BoardStatusTag status={test.status} /></>}
      note={<>{isAttestation(test) ? uiText("Аттестация") : uiText("Ответ у доски")} · {uiText("Вызван")} {dayTime(test.calledAt)}{test.login && ` · ${test.login}`}{test.language && ` · ${courseTitle(test.language)}`}{test.stationName && uiText(" · на компьютере у доски")}</>} />
    <div className={`desk ${finished ? 'board-report-desk' : 'board-run-desk'}`}>
      <div className="desk-main">
        {finished ? <BoardOutcome test={test} duration={duration} /> : <section className="board-running">
          {live(test) && <Countdown test={test} now={now} />}
          <KindsNote test={test} items={'items' in test ? (test as { items?: { kind: BoardItemKind }[] | null }).items : null} />
          <BoardActions test={test} busy={busy} onAct={onAct} onEdit={onEdit} />
        </section>}
        {!started && !finished ? <section><p className="muted">{test.status === 'CALLED' ? (isAttestation(test) ? uiText("Студент ещё не начал аттестацию: задача выбирается, когда он нажмёт «Начать аттестацию».") : uiText("Студент ещё не начал тест: задания выбираются, когда он нажмёт «Начать тест»."))
          : isAttestation(test) ? uiText("Аттестация не проводилась.") : uiText("Тест не проводился.")}</p></section>
          : <section className="board-detail"><BoardTestItems test={test} onReplace={started ? replace : undefined} onRemove={started ? remove : undefined} onAccept={finished && test.results ? accept : undefined} /></section>}
        {started && ms(test.endsAt) > (test.pausedAt ? ms(test.pausedAt) : now) && !isAttestation(test) && test.language && <section><AddBoardItem test={test} onAdded={value => { setTest(value); onSaved() }} /></section>}
        {finished && <OralQuestions assessment={test.assessment} />}
        {finished && <section><BoardActions test={test} busy={busy} onAct={onAct} onEdit={onEdit} /></section>}
      </div>
      {finished && <BoardGrading test={test} assess={assess} saveGrade={saveGrade} />}
    </div>
  </>
}


function GradeForm({ test, onSave, children }: { children?: ReactNode; test: BoardAdminTest; onSave: (grade: BoardGrade | null, comment: string, reportVisible: boolean) => Promise<boolean> }) {
  const [grade, setGrade] = useState<BoardGrade | null>(test.finalGrade)
  // The LLM's draft for the student fills the comment until the teacher grades for the first time; later it can be inserted.
  const draft = test.assessment?.status === 'DONE' ? test.assessment.studentComment?.trim() ?? '' : ''
  const fresh = !test.finalGrade && !test.comment
  const [comment, setComment] = useState(test.comment ?? (fresh ? draft : ''))
  useEffect(() => { if (fresh && draft) setComment(current => current.trim() ? current : draft) }, [fresh, draft])
  const [report, setReport] = useState(test.reportVisible !== false)
  const [wish, setWish] = useState('')
  const [generating, setGenerating] = useState(false)
  const [proposal, setProposal] = useState('')
  const [draftError, setDraftError] = useState('')
  async function generateDraft() {
    setGenerating(true); setDraftError(''); setProposal('')
    try {
      const result = await post<{ comment: string }>(`/admin/board/tests/${test.id}/comment-draft`, { wish })
      setProposal(result.comment)
    } catch (e) { setDraftError(e instanceof Error ? e.message : String(e)) }
    finally { setGenerating(false) }
  }
  const [saving, setSaving] = useState(false)
  const changed = grade !== test.finalGrade || comment.trim() !== (test.comment ?? '').trim() || report !== (test.reportVisible !== false)
  async function submit(e: FormEvent) {
    e.preventDefault(); setSaving(true)
    await onSave(grade, comment, report)
    setSaving(false)
  }
  return <form className="board-grade-form" onSubmit={submit}>
    <h2 className="card-title">{uiText("Итоговая оценка")}</h2>
    <p className="muted small board-grade-hint">{test.suggestedGrade ? <>{tr(currentLocale(), 'Предлагаем', 'Note proposée', 'نقترح')} {test.suggestedGrade}. </> : null}{uiText("Только для преподавателя — на экране у доски этого нет.")}</p>
    <div className="board-grade-picks" role="radiogroup" aria-label={uiText("Итоговая оценка")}>
      {GRADES.map(g => <button key={g} type="button" role="radio" aria-checked={grade === g} className={`board-grade-pick ${grade === g ? 'active' : ''} ${test.suggestedGrade === g ? 'suggested' : ''}`} onClick={() => setGrade(grade === g ? null : g)}>
        {g}{test.suggestedGrade === g && <span className="sr-only">{uiText("предложено")}</span>}</button>)}
    </div>
    {children}
    <label>{uiText("Комментарий для студента")}<textarea rows={6} maxLength={1000} value={comment} onChange={e => setComment(e.target.value)} placeholder="Что получилось и что подтянуть — студент увидит это в разделе «Оценки и план»" /></label>
    {draft && comment.trim() === draft && comment.trim() !== (test.comment ?? '').trim()
      ? <p className="muted small board-comment-draft"><Icon name="sparkle" size={14} /> {uiText("Черновик от нейросети — поправь, если нужно. Студент увидит комментарий только после сохранения.")}</p>
      : draft && comment.trim() !== draft && <button type="button" className="ghost small-button board-comment-draft" onClick={() => setComment(draft)}><Icon name="sparkle" size={14} /> {uiText("Вставить черновик нейросети")}</button>}
    {test.status === 'FINISHED' && <div className="board-draft-tools">
      <label>{tr(currentLocale(), 'Пожелание нейросети', 'Consigne pour l’IA', 'توجيه للذكاء الاصطناعي')}
        <textarea rows={2} maxLength={1000} value={wish} onChange={e => setWish(e.target.value)}
          placeholder={tr(currentLocale(), 'Например, посоветуй ещё раз повторить циклы', 'Par exemple, conseille de revoir les boucles', 'مثلاً: انصح بمراجعة الحلقات')} /></label>
      <button type="button" className="ghost small-button" disabled={generating || !wish.trim()} onClick={generateDraft}>
        {generating && <span className="spinner" />} {tr(currentLocale(), 'Переписать комментарий', 'Réécrire le commentaire', 'أعد كتابة التعليق')}</button>
      {draftError && <p role="alert">{draftError}</p>}
      {proposal && <div className="board-draft-proposal"><p>{proposal}</p><button type="button" className="ghost small-button" onClick={() => { setComment(proposal); setProposal('') }}>
        {tr(currentLocale(), 'Вставить этот комментарий', 'Utiliser ce commentaire', 'استخدم التعليق ده')}</button></div>}
    </div>}
    <label className="board-report-toggle"><input type="checkbox" checked={report} onChange={e => setReport(e.target.checked)} />
      <span><b>{uiText("Показать студенту разбор")}</b><small>{uiText("Во вкладке студента «Оценки и план»: по каждому заданию условие, его код, «верно / частично / не верно» и сообщение проверки. Без эталона, описания ошибки, баллов и пояснений LLM.")}</small></span></label>
    <div className="pair-form-actions">
      <button className="primary" disabled={saving || !changed || (!grade && !test.finalGrade)} title={!grade && !test.finalGrade ? tr(currentLocale(), "Сначала выбери оценку", "Choisis d’abord une note", "اختار الدرجة أولاً") : undefined}>{saving ? <><span className="spinner" aria-hidden="true" /> {uiText("Сохраняем…")}</> : test.finalGrade ? uiText("Сохранить изменения") : uiText("Поставить оценку")}</button>
      <span className="muted small">{test.finalGrade ? tr(currentLocale(), `Сейчас: ${test.finalGrade}${test.gradedAt ? ` · ${dayTime(test.gradedAt)}` : ''}`, `Actuellement : ${test.finalGrade}${test.gradedAt ? ` · ${dayTime(test.gradedAt)}` : ''}`, `حالياً: ${test.finalGrade}${test.gradedAt ? ` · ${dayTime(test.gradedAt)}` : ''}`) : uiText("Оценка пока не выставлена — студент ничего не видит.")}</span>
    </div>
  </form>
}

/** Journal entries may be bare grades or objects with a grade. */
const gradeOf = (value: unknown): string | null => value && typeof value === 'object' ? (value as { grade?: string | null }).grade ?? null : (value as string | null) ?? null

/** The journal's period: Moscow days, inclusive; an empty end is open. */
function periodOf(tests: BoardJournal['tests'], students: BoardJournal['students'], from: string, to: string) {
  const inPeriod = tests.filter(t => { const day = moscow(t.calledAt).date; return (!from || day >= from) && (!to || day <= to) })
  if (!from && !to) return { tests, students }
  // tests are newest first, grades in the table oldest first; as on the server, only finished tests count, a student without any in the period is left out.
  const finished = inPeriod.filter(t => t.status === 'FINISHED').reverse()
  return {
    tests: inPeriod,
    students: students.flatMap(s => {
      const own = finished.filter(t => t.userId === s.userId), plain = own.filter(t => !isAttestation(t))
      return own.length ? [{ ...s, grades: plain.map(t => t.finalGrade), attestations: own.filter(isAttestation).map(t => t.finalGrade), lastTestAt: plain[plain.length - 1]?.calledAt ?? null }] : []
    }),
  }
}

function BoardJournalCard({ journal, openId, onOpen }: { journal: BoardJournal | null; openId: Id | null; onOpen: (id: Id) => void }) {
  const [all, setAll] = useState(false)
  const [{ from, to }, setRange] = useState({ from: '', to: '' })
  const today = moscow(Date.now()).date, weekAgo = dayString(dayNumber(today) - 6)
  const valid = !from || !to || from <= to
  const whole = !from && !to
  const { tests, students } = useMemo(() => periodOf(journal?.tests ?? [], journal?.students ?? [], from, to), [journal, from, to])
  const shown = all ? tests : tests.slice(0, 12)
  const presets: [string, string, string][] = [['Сегодня', today, today], ['7 дн.', weekAgo, today], ['Весь курс', '', '']]
  return <div className="list-stack board-journal">
    <div className="card">
      <h2 className="card-title">{tr(currentLocale(), 'Оценки группы', 'Notes du groupe', 'درجات المجموعة')}</h2>
      {!!journal?.tests.length && <div className="control-row board-journal-period">
        <span className="control-label">{uiText("Период")}</span>
        <div className="period" role="group" aria-label={uiText("Период")}>
          {presets.map(([title, a, b]) => <button key={title} type="button" className={from === a && to === b ? 'active' : ''} aria-pressed={from === a && to === b} onClick={() => setRange({ from: a, to: b })}>{title}</button>)}
        </div>
        <div className="date-range" role="group" aria-label={uiText("Свой период")}>
          <input type="date" aria-label={uiText("С")} value={from} max={to || today} aria-invalid={!valid} onChange={e => setRange({ from: e.target.value, to })} />
          <span aria-hidden="true">—</span>
          <input type="date" aria-label={uiText("По")} value={to} min={from} max={today} aria-invalid={!valid} onChange={e => setRange({ from, to: e.target.value })} />
        </div>
      </div>}
      {!journal ? <p className="muted">{uiText("Загружаем…")}</p> : !students.length ? <p className="muted">{whole ? uiText("Пока никого не вызывали.") : uiText("За этот период оценок нет.")}</p>
        : <div className="table-scroll"><table className="data-table board-journal-table">
          <thead><tr><th className="text">{uiText("Студент")}</th><th className="text">{uiText("Оценки у доски")}</th><th className="text">{uiText("Аттестация")}</th><th>{uiText("Последний раз")}</th></tr></thead>
          <tbody>{students.map(s => <tr key={s.userId}>
            <td className="text"><b>{s.displayName}</b></td>
            <td className="text"><span className="board-journal-grades">{s.grades.length ? s.grades.map((g, i) => <GradeChip key={i} grade={gradeOf(g)} small />) : <span className="muted">—</span>}</span></td>
            <td className="text"><span className="board-journal-grades">{s.attestations?.length ? s.attestations.map((g, i) => <GradeChip key={i} grade={gradeOf(g)} small />) : <span className="muted">—</span>}</span></td>
            <td>{dayOnly(s.lastTestAt)}</td>
          </tr>)}</tbody>
        </table></div>}
    </div>
    {tests.length > 0 && <div className="card">
      <h2 className="card-title">{uiText("Все вызовы")}<span className="muted small">{tests.length}</span></h2>
      <div className="table-scroll"><table className="data-table pair-list">
        <thead><tr><th className="text">{uiText("Когда, МСК")}</th><th className="text">{uiText("Студент")}</th><th className="text">{uiText("Статус")}</th><th>{uiText("Предложено")}</th><th>{uiText("Итог")}</th></tr></thead>
        <tbody>{shown.map(t => <tr key={t.id} className={openId === t.id ? 'selected' : ''} onClick={() => onOpen(t.id)}>
          <td className="text"><button type="button" className="row-link" onClick={e => { e.stopPropagation(); onOpen(t.id) }}>{dayTime(t.calledAt)}</button></td>
          <td className="text">{t.displayName}{isAttestation(t) && <> <span className="attest-tag">{uiText("Аттестация")}</span></>}</td>
          <td className="text"><BoardStatusTag status={t.status} /></td>
          <td><GradeChip grade={t.suggestedGrade} small /></td>
          <td><GradeChip grade={t.finalGrade} small /></td>
        </tr>)}</tbody>
      </table></div>
      {tests.length > shown.length && <button type="button" className="ghost small-button" onClick={() => setAll(true)}>{uiText("Показать все (")}{tests.length})</button>}
    </div>}
  </div>
}
