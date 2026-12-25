import { currentLocale, LocaleSwitch, tr, useLocale, type Locale } from './locale'
import { uiText } from './uiText'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { api, ApiError, post } from './api'
import { attestationMinutes, BoardTestScreen, canonical, clock, isAttestation, KIND, kindLabel, minutesOf, minutesText, ms, STATION_BOARD_API, useNow } from './board'
import { Icon, initials } from './fx'
import { RouteMark } from './header'
import { plural } from './session'
import type { BoardStudentTest, Id, StationCall, StationCurrent } from './types'

const POLL_MS = 3_000, ACTIVE_POLL_MS = 1_000, DONE_SECONDS = 8
const OWN_LOCALE = 'rmzn-station-locale'
const COURSE: Record<string, string> = { JAVA: 'Java', PYTHON: 'Python' }

/**
 * «Компьютер у доски»: a browser the teacher turned into the board station. Nobody is signed in here: it shows the active
 * calls, the called student presses «Начать тест» next to their name and takes the test on this screen; afterwards
 * «Тест сдан» and back to the calls. onGone — the station was switched off (401);
 * onTeacherLogin — the usual login form.
 */
export function StationScreen({ onTeacherLogin, onGone }: { onTeacherLogin: () => void; onGone: () => void }) {
  const { locale, setLocale } = useLocale()
  const [current, setCurrent] = useState<StationCurrent | null>(null)
  const [failed, setFailed] = useState(false)
  const [done, setDone] = useState(false)
  const seq = useRef(0), polling = useRef(false)
  const running = useRef<Id | null>(null)
  /** The running test was an attestation: «Работа сдана» instead of «Тест сдан». */
  const attestation = useRef(false)
  const cancelled = useRef(false)
  const period = current?.test ? ACTIVE_POLL_MS : POLL_MS
  useEffect(() => {
    if (done) return
    let alive = true
    let timer: ReturnType<typeof setTimeout> | undefined
    const tick = async () => {
      if (polling.current) { timer = setTimeout(tick, period); return }
      polling.current = true
      const id = ++seq.current
      try {
        const value = await api<StationCurrent>('/station/current')
        if (alive && id === seq.current) { setCurrent(value); setFailed(false) }
      } catch (e) {
        if (alive) { if (e instanceof ApiError && e.status === 401) onGone(); else setFailed(true) }
      } finally { polling.current = false }
      if (alive) timer = setTimeout(tick, period)
    }
    void tick()
    return () => { alive = false; clearTimeout(timer) }
  }, [done, onGone, period, locale])
  // The running test disappeared (the teacher finished or removed it, the time ran out): it is over for this screen too.
  useEffect(() => {
    if (current?.test) { running.current = current.test.id; attestation.current = isAttestation(current.test) }
    else if (current && running.current !== null) { cancelled.current = current.cancelledTestId != null && current.cancelledTestId === running.current; running.current = null; setDone(true) }
  }, [current])
  // A test runs in the language of its student's profile; the screen returns to the station's own language afterwards.
  const testLocale = current?.test?.contentLocale as Locale | undefined, idle = !!current && !current.test && !done
  useEffect(() => {
    try {
      if (testLocale && testLocale !== currentLocale()) { if (sessionStorage.getItem(OWN_LOCALE) === null) sessionStorage.setItem(OWN_LOCALE, currentLocale()); setLocale(testLocale, true) }
      else if (idle) { const own = sessionStorage.getItem(OWN_LOCALE); sessionStorage.removeItem(OWN_LOCALE); if (own && own !== currentLocale()) setLocale(own as Locale, true) }
    } catch { /* private mode: the station keeps its language */ }
  }, [testLocale, idle, setLocale])
  /** Drops the state and the responses on the way, so the finished test never comes back from an older poll. */
  const finished = useCallback(() => { running.current = null; seq.current++; setCurrent(null); setDone(true) }, [])
  const started = useCallback((test: BoardStudentTest) => { seq.current++; setCurrent(c => c && { ...c, test: { ...test, format: test.format ?? c.calls.find(call => call.id === test.id)?.format } }) }, [])

  if (done) return <StationDone attestation={attestation.current} cancelled={cancelled.current} onBack={() => { cancelled.current = false; setDone(false) }} />
  if (current?.test) return <BoardTestScreen key={current.test.id} test={current.test} name={current.test.displayName ?? ''} onFinished={finished} endpoints={STATION_BOARD_API} />
  return <StationWaiting current={current} failed={failed} onStarted={started} onTeacherLogin={onTeacherLogin} />
}

function StationWaiting({ current, failed, onStarted, onTeacherLogin }: { current: StationCurrent | null; failed: boolean; onStarted: (test: BoardStudentTest) => void; onTeacherLogin: () => void }) {
  const offset = useMemo(() => { const server = ms(current?.now); return Number.isNaN(server) ? 0 : server - Date.now() }, [current?.now])
  const now = useNow() + offset
  const [confirm, setConfirm] = useState<StationCall | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const calls = current?.calls ?? []
  // A call that left the list (expired, cancelled, started elsewhere) closes its confirmation.
  useEffect(() => { if (confirm && current && !current.calls.some(c => c.id === confirm.id)) setConfirm(null) }, [current, confirm])
  async function start(call: StationCall) {
    setBusy(true); setError('')
    try { onStarted(await post<BoardStudentTest>(`/station/tests/${call.id}/start`)) }
    catch (e) { setError(e instanceof Error ? e.message : 'Не удалось начать тест'); setConfirm(null) }
    finally { setBusy(false) }
  }
  return <main className="board-screen station-screen">
    <header className="station-bar">
      <div className="brand"><RouteMark /><b>Rmzn Tutor</b></div>
      <span className="station-name">{current?.station.name ?? ''}</span>
      <LocaleSwitch preserveState />
      <button type="button" className="ghost small-button" onClick={onTeacherLogin}><Icon name="user" size={15} /> {uiText("Войти как преподаватель")}</button>
    </header>
    <section className="station-body">
      <h1 className="display">{uiText("Компьютер у доски")}</h1>
      {error && <p className="board-error" role="alert">{error}</p>}
      {failed && <p className="board-error" role="alert">{uiText("Нет связи с сервером — пробуем снова…")}</p>}
      {!current ? <p className="loading-note"><span className="spinner" aria-hidden="true" /> {uiText("Загружаем вызовы…")}</p>
        : !calls.length ? <div className="station-empty">
          <span className="board-call-icon"><Icon name="clock" size={30} /></span>
          <h2 className="title">{uiText("Ждём вызова преподавателя")}</h2>
          <p>{uiText("Когда преподаватель вызовет тебя к доске, здесь появится твоё имя и кнопка «Начать тест».")}</p>
        </div>
          : <ul className="station-calls" aria-label={uiText("Вызваны к доске")}>{calls.map(call => {
            const kinds = canonical(call.kinds), left = ms(call.expiresAt) - now, attest = isAttestation(call)
            return <li key={call.id} className="station-call">
              <span className="avatar" aria-hidden="true">{initials(call.displayName)}</span>
              <span className="station-call-meta">
                <b>{call.displayName}</b>
                <small>{[call.group, COURSE[call.language] ?? call.language].filter(Boolean).join(' · ')}</small>
                <small>{attest ? <><span className="attest-tag">{uiText("аттестация")}</span> {KIND.code.title} · {minutesText(attestationMinutes(call.durationSeconds))}</>
                  : <>{kinds.map(k => kindLabel(k)).join(' · ')} · {minutesText(minutesOf(kinds, call.durationSeconds))}</>}</small>
              </span>
              <span className={`board-countdown ${left < 60_000 ? 'low' : ''}`} title={uiText("Вызов действует ещё")}>
                <Icon name="clock" size={18} /><b className="tabular">{clock(left)}</b><small>{left > 0 ? uiText("вызов действует") : uiText("вызов истёк")}</small>
              </span>
              <button type="button" className="primary big" disabled={busy || left <= 0 || call.canStart === false} onClick={() => setConfirm(call)}>{attest ? uiText("Начать аттестацию") : uiText("Начать тест")} <Icon name="arrow" /></button>
            </li>
          })}</ul>}
    </section>
    {confirm && <div className="board-call-backdrop" role="dialog" aria-modal="true" aria-labelledby="station-confirm-title">
      <div className="board-call">
        <span className="board-call-icon"><Icon name="flag" size={30} /></span>
        <h2 id="station-confirm-title" className="display small">{confirm.displayName}{uiText(", начинаем?")}</h2>
        <p>{isAttestation(confirm) ? tr(currentLocale(), `Аттестация: одна задача на ${minutesText(attestationMinutes(confirm.durationSeconds))}.`, `Évaluation : un exercice pendant ${minutesText(attestationMinutes(confirm.durationSeconds))}.`, `الامتحان: تمرين واحد لمدة ${minutesText(attestationMinutes(confirm.durationSeconds))}.`)
          : tr(currentLocale(), `Тест на ${minutesText(minutesOf(canonical(confirm.kinds), confirm.durationSeconds))}: ${canonical(confirm.kinds).map(k => kindLabel(k, true)).join(', ')}.`, `Test de ${minutesText(minutesOf(canonical(confirm.kinds), confirm.durationSeconds))} : ${canonical(confirm.kinds).map(k => kindLabel(k, true)).join(', ')}.`, `اختبار لمدة ${minutesText(minutesOf(canonical(confirm.kinds), confirm.durationSeconds))}: ${canonical(confirm.kinds).map(k => kindLabel(k, true)).join('، ')}.`)} {uiText("Таймер запустится сразу.")}</p>
        <div className="board-confirm-actions">
          <button type="button" className="ghost big" disabled={busy} onClick={() => setConfirm(null)}>{uiText("Это не я")}</button>
          <button type="button" className="primary big" disabled={busy} onClick={() => start(confirm)} autoFocus>{busy ? <><span className="spinner" aria-hidden="true" /> {uiText("Начинаем…")}</> : <>{isAttestation(confirm) ? uiText("Начать аттестацию") : uiText("Начать тест")} <Icon name="arrow" /></>}</button>
        </div>
      </div>
    </div>}
  </main>
}

/** After the test: no grade here; back to the calls after a short countdown. */
function StationDone({ attestation, cancelled, onBack }: { attestation: boolean; cancelled: boolean; onBack: () => void }) {
  const [left, setLeft] = useState(DONE_SECONDS)
  useEffect(() => { const timer = setInterval(() => setLeft(s => Math.max(0, s - 1)), 1000); return () => clearInterval(timer) }, [])
  useEffect(() => { if (left === 0) onBack() }, [left, onBack])
  return <main className="board-screen board-done">
    <div className="board-done-card">
      <span className="board-done-icon"><Icon name={cancelled ? 'flag' : 'check'} size={44} /></span>
      <h1 className="display">{cancelled ? tr(currentLocale(), 'Тест отменён', 'Test annulé', 'الاختبار اتلغى') : attestation ? uiText("Работа сдана") : uiText("Тест сдан")}</h1>
      <p>{cancelled ? tr(currentLocale(), 'Преподаватель отменил тест.', 'L’enseignant a annulé le test.', 'المدرّس لغى الاختبار.') : attestation ? uiText("Преподаватель посмотрит и поставит оценку.") : uiText("Преподаватель посмотрит ответы и скажет оценку.")}</p>
      <p className="board-done-count">{uiText("К списку вызовов через")} <b className="tabular">{left}</b> {plural(left, 'секунду', 'секунды', 'секунд')}</p>
      <button type="button" className="ghost big" onClick={onBack}><Icon name="back" size={18} /> {uiText("К списку вызовов")}</button>
    </div>
  </main>
}
