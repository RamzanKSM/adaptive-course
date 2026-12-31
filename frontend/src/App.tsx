import { uiText } from './uiText'
import { PracticeDraftHistory } from './PracticeDraftHistory'
import { checkCodeStyle, type StyleWarning } from './codeStyle'
import { CodeStyleWarnings } from './CodeStyleWarnings'
import { lessonEditActivity } from './lessonEditActivity'
import { createContext, FormEvent, KeyboardEvent, ReactNode, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { checkText, currentLocale, LocaleSwitch, tr, useLocale } from './locale'
import CodeMirror from '@uiw/react-codemirror'
import { EDITOR_EXTENSIONS, FALLBACK_CODE, Markdown } from './editor'
import { HeaderContext, HeaderTabs, Route, RouteMark } from './header'
import { boldStepVerbs, LecturePage, LecturePanel, splitStatement, withoutShownCode } from './lecture'
import { ProfileView, saveLocale } from './profile'
import { api, ApiError, humanize, onUnauthorized, patch, post, remove, stationToken } from './api'
import { metrikaRunning, metrikaScreen, startMetrika } from './metrika'
import { achievements, commonAchievements, experience, skillState, type SkillState, ITERATIONS, iterationTasks, parseDate, skillClosed, skillPercent, skillStarted, streak, XP } from './game'
import { Burst, Icon, initials, ToastProvider, useCountUp, useToast } from './fx'
import { LlmAnalytics } from './analytics'
import { ProgressAnalytics } from './progress'
import { PairWork } from './pairs'
import { AttestationDone, BoardAdmin, BoardCallDialog, BoardDone, BoardElsewhere, BoardTestScreen, clock, StudentBoardGrades, useBoardCurrent, useNow } from './board'
import { StudentSessionCard } from './session'
import { StationScreen } from './station'
import { LlmSettingsView, PracticeSettingsView } from './settings'
import { DrawSettingsView } from './wheel'
import { useTopicVideos, VideoLecturesAdmin, VideoOffer } from './videos'
import { ConsolePanel, consoleText, type ConsoleOrigin } from './console'
import { HardModeDialog, HardModeSwitch, WarningTape } from './hardmode'
import { GroupOptions, groupCounts, groupsOf, inGroup, useGroupFilter } from './groups'
import { GROUPS_CHANGED, GroupPicker, ScheduleEditor, useSchedule } from './schedule'
import { confirmLeave } from './unsaved'
import { checkHints, hintText, parseMismatch } from './checkHints'
import type { ActiveLesson, Attempt, LessonDetailTask, AttestationPractice, BoardFormat, ChatMessage, ChatQuota, ConsoleRun, CourseLanguage, Diagnostic, Id, LearningNext, Lesson, LessonDetail, LessonOutlineTask, LlmStatus, MeResponse, Practice, PracticeAttempt, PracticeByLanguage, Progress, Retake, RetakeHistory, SkillProgress, Student, Task, User, Review, OutputMismatch } from './types'

const UNKNOWN = 'Не знаю'
const fmt = (value?: string | null) => {
  if (!value) return ''
  const date = parseDate(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString(currentLocale())
}

/** «завершён …» for the teacher's lesson history: says how the lesson was closed when it was not the student's own button. */
const finishedLabel = (lesson: Lesson) => { const reason = lesson.finishReason; const label = reason === 'IDLE' ? tr(currentLocale(), 'завершён по бездействию', 'terminé pour inactivité', 'انتهى بسبب عدم النشاط') : reason === 'LOGOUT' ? tr(currentLocale(), 'завершён при выходе', 'terminé à la déconnexion', 'انتهى عند الخروج') : reason === 'TEACHER' ? tr(currentLocale(), 'завершён преподавателем', 'terminé par l’enseignant', 'الأستاذ أنهى الدرس') : tr(currentLocale(), 'завершён', 'terminé', 'انتهى'); return `${label} ${fmt(lesson.finishedAt)}` }
/** 20 минут, 21 минуту, 22 минуты. */
const minutesText = (n: number) => { const locale = currentLocale(); if (locale === 'fr') return `${n} min`; if (locale === 'ar-SD') return `${n} دقيقة`; const d = n % 10, h = n % 100; return `${n} ${d === 1 && h !== 11 ? 'минуту' : d >= 2 && d <= 4 && (h < 12 || h > 14) ? 'минуты' : 'минут'}` }

const COURSES = {
  JAVA: {
    id: 'JAVA', key: 'java', title: 'Java', logo: 'J',
    fallback: FALLBACK_CODE.JAVA,
    pitch: 'Строгая типизация и классический ООП. Язык бэкенда, Android и больших систем.', tags: ['ООП', 'Бэкенд', 'Android'],
  },
  PYTHON: {
    id: 'PYTHON', key: 'python', title: 'Python', logo: 'Py',
    fallback: FALLBACK_CODE.PYTHON,
    pitch: 'Короткий понятный синтаксис. Автоматизация, анализ данных, бэкенд и машинное обучение.', tags: ['Простой синтаксис', 'Данные', 'Автоматизация'],
  },
} as const
type Course = (typeof COURSES)[CourseLanguage]
const LANGUAGES = Object.keys(COURSES) as CourseLanguage[]
const CourseContext = createContext<Course>(COURSES.JAVA)
const useCourse = () => useContext(CourseContext)
/** Reports a run, submission or chat message to the lesson page: success restarts the inactivity countdown, a failure re-checks the lesson. */
const LessonActivity = createContext<(ok: boolean) => void>(() => {})
const LessonEdit = createContext<() => void>(() => {})
const IDLE_WARNING_MS = 3 * 60_000, IDLE_GRACE_MS = 70_000, IDLE_TICK_MS = 10_000
type LessonEnd = { reason: Lesson['finishReason']; minutes: number }
const lessonEndText = ({ reason, minutes }: LessonEnd) => {
  const locale = currentLocale()
  if (locale === 'fr') return `${reason === 'IDLE' ? `Le cours s’est terminé automatiquement après ${minutesText(minutes)} d’inactivité.` : reason === 'TEACHER' ? 'L’enseignant a terminé le cours.' : reason === 'LOGOUT' ? 'Le cours s’est terminé lors de la déconnexion.' : 'Le cours est déjà terminé, peut-être dans un autre onglet.'} Commence un nouveau cours quand tu seras prêt.`
  if (locale === 'ar-SD') return `${reason === 'IDLE' ? `الدرس انتهى تلقائياً بعد ${minutesText(minutes)} بدون نشاط.` : reason === 'TEACHER' ? 'الأستاذ أنهى الدرس.' : reason === 'LOGOUT' ? 'الدرس انتهى عند تسجيل الخروج.' : 'الدرس انتهى بالفعل، يمكن في علامة تبويب تانية.'} ابدأ درس جديد لما تكون جاهز.`
  return `${reason === 'IDLE' ? `Урок завершён автоматически: ${minutesText(minutes)} без активности.` : reason === 'TEACHER' ? 'Урок завершил преподаватель.' : reason === 'LOGOUT' ? 'Урок завершён: был выход из аккаунта.' : 'Урок уже завершён — например, в другой вкладке.'} Начни новый урок, когда будешь готов.`
}
/** Adds the course to a student API path; the backend treats a missing value as Java. */
const withCourse = (path: string, language: CourseLanguage) => `${path}${path.includes('?') ? '&' : '?'}language=${language}`
const LANGUAGE_KEY = 'rmzn.language'
// Per user: on a shared classroom PC a new student must get «Что будем учить?», not the previous student's course.
const storedLanguage = (userId?: Id | null): CourseLanguage | null => {
  if (userId == null) return null
  try { const value = localStorage.getItem(`${LANGUAGE_KEY}:${userId}`); return value === 'JAVA' || value === 'PYTHON' ? value : null } catch { return null }
}
const storeLanguage = (userId: Id | null | undefined, language: CourseLanguage) => { if (userId == null) return; try { localStorage.setItem(`${LANGUAGE_KEY}:${userId}`, language) } catch { /* private mode: choice lasts for this page only */ } }

const Spinner = () => <span className="spinner" aria-hidden="true" />

/** The signed-in user's id, for what this browser keeps per user (drafts of the lesson code). */
const UserContext = createContext<Id | null>(null)

// ───────── Drafts of the lesson code: localStorage «rmzn-draft:<userId>:<taskId>» → { code, savedAt } ─────────
const DRAFT_PREFIX = 'rmzn-draft:', DRAFT_DAYS = 30
type Draft = { code: string; savedAt: string }
const draftKey = (userId: Id, taskId: Id) => `${DRAFT_PREFIX}${userId}:${taskId}`
function readDraft(key: string): Draft | null {
  try { const value = JSON.parse(localStorage.getItem(key) ?? 'null'); return value && typeof value.code === 'string' ? value : null } catch { return null }
}
const writeDraft = (key: string, code: string) => { try { localStorage.setItem(key, JSON.stringify({ code, savedAt: new Date().toISOString() })) } catch { /* full or private mode: no draft */ } }
const dropDraft = (key: string) => { try { localStorage.removeItem(key) } catch { /* private mode */ } }
/** Drafts older than 30 days (or unreadable) are removed when the app starts. */
function pruneDrafts() {
  try {
    const oldest = Date.now() - DRAFT_DAYS * 86_400_000
    const keys = Array.from({ length: localStorage.length }, (_, i) => localStorage.key(i)).filter((k): k is string => !!k?.startsWith(DRAFT_PREFIX))
    for (const key of keys) { const saved = Date.parse(readDraft(key)?.savedAt ?? ''); if (!(saved >= oldest)) localStorage.removeItem(key) }
  } catch { /* private mode: nothing stored */ }
}

type Request = <T>(action: () => Promise<T>) => Promise<T | undefined>

export default function App() {
  useLocale().revision // Re-render the tree as background translation batches arrive.
  return <ToastProvider><Shell /></ToastProvider>
}

function Shell() {
  const { locale, setLocale } = useLocale()
  const [me, setMe] = useState<User | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  /** This tab is the board station (it holds a token that /station/current accepts): without a signed-in user it shows the station screen. */
  const [station, setStation] = useState(false)
  /** «Войти как преподаватель» on the station: the usual login form instead of the station screen. */
  const [stationLogin, setStationLogin] = useState(false)
  /** The session expired (a 401): the re-login form over the current screen, nothing unmounted. */
  const [expired, setExpired] = useState(false)
  /** Bumped when another user signs in through the re-login form: the pages mount afresh. */
  const [epoch, setEpoch] = useState(0)
  const detectStation = useCallback(() => (stationToken() ? api<unknown>('/station/current').then(() => true, () => false) : Promise.resolve(false)).then(found => { setStation(found); setStationLogin(false); return found }), [])
  const [picked, setPicked] = useState<{ user: Id | null; language: CourseLanguage } | null>(null)
  const language = picked && picked.user === (me?.id ?? null) ? picked.language : storedLanguage(me?.id)
  const chooseLanguage = (value: CourseLanguage) => { storeLanguage(me?.id, value); setPicked({ user: me?.id ?? null, language: value }); window.scrollTo({ top: 0 }) }
  const isStudent = me?.role === 'STUDENT'
  // The accent palette follows the course; the login screen and the teacher view keep the default one.
  useEffect(() => {
    const root = document.documentElement
    if (isStudent && language) root.dataset.lang = COURSES[language].key; else delete root.dataset.lang
  }, [isStudent, language])
  const request = useCallback<Request>(async action => {
    setError('')
    try { return await action() } catch (e) { setError(e instanceof Error ? e.message : tr(currentLocale(), "Не удалось выполнить запрос", "Échec de la requête", "تعذر تنفيذ الطلب")); return undefined }
  }, [])
  useEffect(() => {
    pruneDrafts()
    api<MeResponse>('/auth/me')
      .then(value => { startMetrika(value.metrikaCounter, value.user.id); setMe(value.user) })
      .catch(async err => {
        if (!(err instanceof ApiError && err.status === 401)) setError(err instanceof Error ? err.message : tr(currentLocale(), "Не удалось проверить сессию", "Impossible de vérifier la session", "تعذر التحقق من الجلسة"))
        else await detectStation()
      })
      .finally(() => setLoading(false))
  }, [detectStation])
  const signedIn = !!me
  // The language lives in the profile: a stored one wins over this browser's, an account without one takes the browser's.
  const storedLocale = me ? me.uiLocale ?? null : undefined
  useEffect(() => {
    if (storedLocale === undefined) return
    if (storedLocale === null) { saveLocale(currentLocale()).then(saved => setMe(m => m && { ...m, uiLocale: saved.uiLocale }), () => {}); return }
    if (storedLocale !== currentLocale()) setLocale(storedLocale)
  }, [storedLocale, setLocale])
  const [tabSlot, setTabSlot] = useState<HTMLElement | null>(null)
  const [profile, setProfile] = useState(false)
  const closeProfile = useCallback(() => setProfile(false), [])
  useEffect(() => { if (profile) metrikaScreen('profile', 'Профиль') }, [profile])
  const headerContext = useMemo(() => ({ slot: tabSlot, overlay: profile, closeOverlay: closeProfile }), [tabSlot, profile, closeProfile])
  useEffect(() => {
    if (!signedIn) return
    onUnauthorized(() => setExpired(true))
    return () => onUnauthorized(null)
  }, [signedIn])
  // The header stays on top; sticky panels below it (chat, student card, messages) are offset by its real height.
  const header = useRef<HTMLElement>(null)
  useEffect(() => {
    const element = header.current
    if (!element) return
    const root = document.documentElement
    const observer = new ResizeObserver(() => root.style.setProperty('--topbar-h', `${element.offsetHeight}px`))
    observer.observe(element)
    return () => observer.disconnect()
  }, [me])
  // Hard mode: the teacher allows it, the student switches it on; it works only in a course passed once. The whole screen shows it.
  const hardReady = !!(language && me?.hardModeCourses?.[language]?.ready)
  const hardOn = isStudent && !!me?.hardModeOn && hardReady
  const [hardDialog, setHardDialog] = useState(false); const [hardBusy, setHardBusy] = useState(false)
  /** Bumped after a hard-mode switch: the lesson loads again, since the server may have replaced the current task. */
  const [lessonReload, setLessonReload] = useState(0)
  const toast = useToast()
  /** Re-reads the user quietly (readiness changes as the student learns); null on failure. */
  const refreshMe = useCallback(() => api<MeResponse>('/auth/me').then(value => { setMe(value.user); return value.user }).catch(() => null), [])
  const shownLanguage = useRef(language)
  useEffect(() => {
    if (shownLanguage.current === language) return
    shownLanguage.current = language
    if (isStudent && language) refreshMe()
  }, [isStudent, language, refreshMe])
  useEffect(() => {
    const root = document.documentElement
    if (hardOn) root.dataset.hard = 'on'; else delete root.dataset.hard
    return () => { delete root.dataset.hard }
  }, [hardOn])
  async function setHardMode(enabled: boolean) {
    setHardDialog(false); setHardBusy(true)
    const result = await request(() => patch<{ hardModeOn: boolean; replacedTask?: boolean }>('/me/hard-mode', { enabled, language }))
    setHardBusy(false)
    if (!result) { if (enabled) refreshMe(); return } // e.g. HARD_MODE_NOT_READY: the switch falls back to locked
    setMe(m => m && { ...m, hardModeOn: result.hardModeOn })
    setLessonReload(n => n + 1)
    toast(result.hardModeOn
      ? { tone: 'reward', icon: 'flame', title: uiText("Hard mode включён"), text: tr(currentLocale(), `${result.replacedTask ? 'Текущая задача заменена на hard-задачу. ' : ''}Следующие задачи — алгоритмические, +${XP.hardTask} XP за каждую`, `${result.replacedTask ? 'L’exercice actuel a été remplacé par un exercice difficile. ' : ''}Les prochains exercices sont algorithmiques, +${XP.hardTask} XP chacun`, `${result.replacedTask ? 'التمرين الحالي اتبدل بتمرين صعب. ' : ''}التمارين الجاية خوارزمية، +${XP.hardTask} XP لكل تمرين`) }
      : { tone: 'info', icon: 'check', title: uiText("Hard mode выключен"), text: result.replacedTask ? tr(currentLocale(), "Текущая задача заменена на обычную задачу", "L’exercice actuel a été remplacé par un exercice ordinaire", "التمرين الحالي اتبدل بتمرين عادي") : tr(currentLocale(), "Следующие задачи будут обычными", "Les prochains exercices seront ordinaires", "التمارين الجاية حتكون عادية") })
  }
  /** A locked switch: the course may have become ready meanwhile — otherwise explain what is left. */
  async function unlockHardMode() {
    if (!language) return
    setHardBusy(true)
    const fresh = await refreshMe()
    setHardBusy(false)
    const course = (fresh ?? me)?.hardModeCourses?.[language]
    if (course?.ready) { if (!fresh?.hardModeOn) setHardDialog(true); return }
    const left = course ? tr(currentLocale(), `: осталось тем — ${course.remaining}`, ` : notions restantes — ${course.remaining}`, `: الموضوعات المتبقية — ${course.remaining}`) : ''
    toast({ tone: 'info', icon: 'lock', title: uiText("Hard mode пока закрыт"), text: tr(currentLocale(), `Пройди хотя бы одну итерацию по каждой теме курса ${COURSES[language].title}${left}. Темы, подтверждённые диагностикой, уже засчитаны.`, `Termine au moins une étape de chaque notion du cours ${COURSES[language].title}${left}. Les notions validées par le diagnostic sont déjà comptées.`, `أكمل مرحلة واحدة على الأقل في كل موضوع من كورس ${COURSES[language].title}${left}. الموضوعات المؤكدة بالتشخيص محسوبة بالفعل.`) })
  }
  const login = (user: User) => { setError(''); setStationLogin(false); setMe(user) }
  /** After a sign-out the station screen comes back on a station browser. */
  const signedOut = useCallback(() => { if (metrikaRunning()) { window.location.reload(); return } setExpired(false); setProfile(false); setError(''); setMe(null); detectStation() }, [detectStation])
  // A mis-tap next to the course switch must not end the session; a teacher is asked only about unsaved settings.
  const logout = async () => {
    if (me?.role === 'STUDENT' ? !window.confirm(tr(currentLocale(), 'Выйти из аккаунта? Код текущей задачи сохранится.', 'Se déconnecter ? Le code de l’exercice en cours sera conservé.', 'تطلع من الحساب؟ كود المسألة الحالية حيتحفظ.')) : !confirmLeave()) return
    await request(() => post<void>('/auth/logout')); signedOut()
  }
  /** The re-login form: the same user — just close it (the screen keeps its state); another user — the pages start afresh. */
  const relogin = (user: User) => {
    setExpired(false); setError('')
    if (user.id === me?.id) { setMe(user); return }
    if (metrikaRunning()) { window.location.reload(); return } // another account: the recording of the first one stops here
    setMe(user); setEpoch(n => n + 1); setBoardDone(null); setBoard(null); boardTest.current = null
  }
  /** «Сделать этот компьютер компьютером у доски»: the station's token is in this tab; the teacher signs out here and the station screen shows. */
  const becomeStation = useCallback(async () => {
    await post<void>('/auth/logout').catch(() => {})
    setError(''); setMe(null); setStation(true); setStationLogin(false)
  }, [])
  // Test at the board: the called student sees the call on any page; the test and its «Тест сдан» replace the whole screen.
  // boardDone — the format of the test that just finished here (null — none): a TEST ends in the sign-out, an ATTESTATION back in the lessons.
  const [boardDone, setBoardDone] = useState<BoardFormat | null>(null)
  const [board, setBoard] = useBoardCurrent(isStudent && !boardDone)
  const boardTest = useRef<Id | null>(null)
  const boardFormat = useRef<BoardFormat>('TEST')
  /** The running test the teacher cancelled or deleted: «Тест отменён», back to the lessons, nobody is signed out. */
  const [boardCancelled, setBoardCancelled] = useState(false)
  useEffect(() => {
    // Only the test this browser runs ends in «Тест сдан» and the sign-out; another session simply goes back.
    if (board?.test && !board.test.elsewhere) { boardTest.current = board.test.id; boardFormat.current = board.test.format ?? 'TEST' }
    // The running test disappeared (the teacher finished or removed it, the server closed it): it is over for this screen too.
    // The teacher released the test from this browser (another computer of the student took it): «идёт на другом компьютере», not «сдано».
    else if (board?.test?.elsewhere && boardTest.current !== null) { boardTest.current = null }
    else if (board && boardTest.current !== null && board.cancelledTestId != null && board.cancelledTestId === boardTest.current) { boardTest.current = null; setBoardCancelled(true); setBoardDone('ATTESTATION') }
    else if (board && boardTest.current !== null) { boardTest.current = null; setBoardDone(boardFormat.current) }
  }, [board])
  const boardFinished = useCallback(() => { boardTest.current = null; setBoardDone(boardFormat.current) }, [])
  // After a test taken from the student's own account on the classroom PC: signed out, the lessons stay open (they may be on the student's PC).
  const boardLogout = useCallback(async () => {
    await post<void>('/auth/logout?keepLessons=true').catch(() => {})
    boardTest.current = null; setBoardDone(null); signedOut()
  }, [signedOut])
  // After an attestation (taken at the student's own computer): nobody is signed out, back to the lessons.
  const attestationBack = useCallback(() => { boardTest.current = null; setBoardCancelled(false); setBoardDone(null) }, [])
  const leaveStation = useCallback(() => { setStation(false); setStationLogin(false) }, [])
  const openStationLogin = useCallback(() => { setError(''); setStationLogin(true) }, [])
  if (loading) return <div className="center"><Spinner /><span>{tr(locale, "Загружаем…", "Chargement…", "جاري التحميل…")}</span></div>
  if (!me) return station && !stationLogin ? <StationScreen onTeacherLogin={openStationLogin} onGone={leaveStation} />
    : <Login onLogin={login} onError={setError} error={error} onBack={station ? () => { setError(''); setStationLogin(false) } : undefined} />
  const reloginForm = expired && <Relogin user={me} onLogin={relogin} onLogout={logout} />
  if (isStudent && boardDone === 'ATTESTATION') return <>{reloginForm}<AttestationDone onBack={attestationBack} cancelled={boardCancelled} /></>
  if (isStudent && boardDone) return <>{reloginForm}<BoardDone onLogout={boardLogout} /></>
  if (isStudent && board?.test?.elsewhere) return <>{reloginForm}<BoardElsewhere test={board.test} name={me.displayName} /></>
  if (isStudent && board?.test) return <>{reloginForm}<BoardTestScreen key={board.test.id} test={board.test} name={me.displayName} onFinished={boardFinished} /></>
  const homeCourse = isStudent ? language : null
  return <UserContext.Provider value={me.id}><HeaderContext.Provider value={headerContext}><main className="app">
    {reloginForm}
    {isStudent && board?.call && <BoardCallDialog key={board.call.id} call={board.call} onStarted={test => setBoard({ call: null, test })} />}
    {hardDialog && <HardModeDialog onConfirm={() => setHardMode(true)} onCancel={() => setHardDialog(false)} />}
    <header ref={header} className="band">
      <div className="band-row">
        <span className="brand"><RouteMark /><b>Rmzn Tutor</b></span>
        {homeCourse && <LanguageSwitch value={homeCourse} onChange={value => { closeProfile(); chooseLanguage(value) }} />}
        <div className="band-slot" ref={setTabSlot} />
        <div className="band-user">
          {isStudent && me.hardModeAllowed && language && <HardModeSwitch on={hardOn} locked={!hardReady} busy={hardBusy} onToggle={() => !hardReady ? unlockHardMode() : hardOn ? setHardMode(false) : setHardDialog(true)} />}
          <button type="button" className={`band-profile ${profile ? 'active' : ''}`} aria-expanded={profile} onClick={() => setProfile(open => !open)} title={tr(locale, 'Профиль и язык', 'Profil et langue', 'الملف الشخصي واللغة')}><Icon name="user" size={18} /><span>{me.displayName}</span></button>
          <button className="band-out" onClick={logout} aria-label={tr(locale, "Выйти", "Se déconnecter", "خروج")} title={tr(locale, "Выйти", "Se déconnecter", "خروج")}><Icon name="logout" /></button>
        </div>
      </div>
      {hardOn && <WarningTape />}
    </header>
    <div className="page">
    {error && <div className="flash error" role="alert"><span>{error}</span><button className="flash-close" aria-label={uiText("Скрыть сообщение")} onClick={() => setError('')}><Icon name="x" size={16} /></button></div>}
    {profile && <ProfileView user={me} request={request} onClose={closeProfile} onLogout={logout} onPickCourse={value => { closeProfile(); chooseLanguage(value) }} />}
    <div hidden={profile}>
      {!isStudent ? <TeacherPage key={epoch} request={request} onBecomeStation={becomeStation} />
        : !language ? <LanguagePicker key={epoch} request={request} onPick={chooseLanguage} />
          : <CourseContext.Provider value={COURSES[language]}><StudentPage key={`${language}:${lessonReload}:${epoch}`} request={request} /></CourseContext.Provider>}
    </div>
    </div>
  </main></HeaderContext.Provider></UserContext.Provider>
}

/** «Сессия истекла»: signs in again over the current screen; nothing under it is unmounted, so the code on screen stays. */
function Relogin({ user, onLogin, onLogout }: { user: User; onLogin: (me: User) => void; onLogout: () => void }) {
  const { locale } = useLocale()
  const [login, setLogin] = useState(user.login); const [password, setPassword] = useState(''); const [sending, setSending] = useState(false); const [error, setError] = useState('')
  async function submit(e: FormEvent) {
    e.preventDefault(); setSending(true); setError('')
    try { const value = await post<MeResponse>('/auth/login', { login: login.trim(), password }); if (!metrikaRunning()) startMetrika(value.metrikaCounter, value.user.id); onLogin(value.user) }
    catch (err) { setError(err instanceof Error ? err.message : tr(currentLocale(), "Не удалось войти", "Connexion impossible", "تعذر تسجيل الدخول")); setSending(false) }
  }
  return <div className="board-call-backdrop relogin" role="dialog" aria-modal="true" aria-labelledby="relogin-title">
    <form className="card login-card relogin-card" onSubmit={submit}>
      <span className="board-call-icon"><Icon name="lock" size={28} /></span>
      <h2 id="relogin-title" className="title">{user.role === 'STUDENT' ? tr(locale, 'Сессия истекла — войди снова, твой код сохранён', 'La session a expiré : reconnecte-toi, ton code est conservé', 'الجلسة انتهت — ادخل تاني، الكود محفوظ') : tr(locale, 'Сессия истекла — войдите снова', 'La session a expiré — reconnectez-vous', 'الجلسة انتهت — سجل الدخول تاني')}</h2>
      <p className="muted">{user.role === 'STUDENT' ? tr(locale, 'Всё на экране останется как было. После входа повтори последнее действие.', 'Tout restera à l’écran. Après la connexion, répète ta dernière action.', 'كل شي في الشاشة حيفضل زي ما هو. بعد الدخول كرر آخر خطوة.') : tr(locale, 'Экран останется как был. После входа повторите последнее действие.', 'L’écran restera inchangé. Après la connexion, répétez votre dernière action.', 'الشاشة حتفضل زي ما هي. بعد الدخول كرر آخر خطوة.')}</p>
      <label>{tr(locale, "Логин", "Identifiant", "اسم المستخدم")}<input required className="ym-record-keys" value={login} onChange={e => setLogin(e.target.value)} autoComplete="username" autoCapitalize="none" spellCheck={false} /></label>
      <label>{tr(locale, "Пароль", "Mot de passe", "كلمة المرور")}<input required type="password" value={password} onChange={e => setPassword(e.target.value)} autoComplete="current-password" autoFocus /></label>
      {error && <p className="form-error shake" role="alert" key={error}>{error}</p>}
      <button className="primary big" disabled={sending}>{sending ? <><Spinner /> {tr(locale, "Входим…", "Connexion…", "جاري الدخول…")}</> : <>{tr(locale, "Войти", "Se connecter", "دخول")} <Icon name="arrow" /></>}</button>
      <button type="button" className="ghost small-button" onClick={onLogout}><Icon name="logout" size={15} /> {tr(locale, "Выйти", "Se déconnecter", "خروج")}</button>
    </form>
  </div>
}

function LanguageSwitch({ value, onChange }: { value: CourseLanguage; onChange: (language: CourseLanguage) => void }) {
  return <div className="course-switch" role="group" aria-label={uiText("Курс")}>
    {LANGUAGES.map(language => <button key={language} type="button" aria-pressed={language === value} onClick={() => language !== value && onChange(language)}>{COURSES[language].title}</button>)}
  </div>
}

/** First visit: the student chooses a course. Both stay available later through the switch in the header. */
function LanguagePicker({ request, onPick }: { request: Request; onPick: (language: CourseLanguage) => void }) {
  const { locale } = useLocale()
  const [solved, setSolved] = useState<Partial<Record<CourseLanguage, number>>>({})
  useEffect(() => {
    for (const language of LANGUAGES) request(() => api<Progress>(withCourse('/progress', language))).then(value => { if (value) setSolved(s => ({ ...s, [language]: experience(value).solved })) })
  }, [request])
  return <section className="picker">
    <div className="enter">
      <h1 className="display small">{tr(locale, "Что будем учить?", "Qu’allons-nous apprendre ?", "عايز تتعلم شنو؟")}</h1>
      <p className="muted">{tr(locale, "Оба курса устроены одинаково: диагностика, объяснения и задачи от простых к сложным. Переключиться можно в любой момент — прогресс у каждого курса свой.", "Les deux cours suivent le même principe : diagnostic, explications et exercices progressifs. Tu peux changer de cours à tout moment ; chaque progression est conservée séparément.", "الكورسين بنفس الطريقة: اختبار وشرح وتمارين بتتدرج في الصعوبة. ممكن تبدل في أي وقت، وتقدمك في كل كورس محفوظ براهو.")}</p>
    </div>
    <div className="picker-grid">{LANGUAGES.map((language, i) => {
      const course = COURSES[language]
      return <button key={language} className={`lang-card ${course.key}`} onClick={() => onPick(language)} style={{ animationDelay: `${120 + i * 80}ms` }}>
        <h2>{course.title}</h2>
        <p>{language === "JAVA" ? tr(locale, course.pitch, "Typage strict et programmation orientée objet. Pour le backend, Android et les grands systèmes.", "أنواع صارمة وبرمجة كائنية. للباك إند وأندرويد والأنظمة الكبيرة.") : tr(locale, course.pitch, "Une syntaxe simple et concise. Automatisation, analyse de données, backend et apprentissage automatique.", "صياغة بسيطة وواضحة. للأتمتة وتحليل البيانات والباك إند وتعلم الآلة.")}</p>
        <ul>{(locale === "ru" ? course.tags : language === "JAVA" ? (locale === "fr" ? ["POO", "Backend", "Android"] : ["البرمجة الكائنية", "باك إند", "Android"]) : (locale === "fr" ? ["Syntaxe simple", "Données", "Automatisation"] : ["صياغة بسيطة", "بيانات", "أتمتة"])).map(tag => <li key={tag}>{tag}</li>)}</ul>
        {!!solved[language] && <span className="stat-line">{tr(locale, "Уже решено задач", "Exercices déjà résolus", "التمارين الحليتها")}: {solved[language]}</span>}
        <span className="go">{solved[language] ? tr(locale, 'Продолжить', 'Continuer', 'واصل') : tr(locale, 'Начать', 'Commencer', 'ابدأ')} {course.title} <Icon name="arrow" /></span>
      </button>
    })}</div>
  </section>
}

function Login({ onLogin, onError, error, onBack }: { onLogin: (me: User) => void; onError: (message: string) => void; error: string; onBack?: () => void }) {
  const { locale } = useLocale()
  const [login, setLogin] = useState(''); const [password, setPassword] = useState(''); const [sending, setSending] = useState(false)
  /** Webvisor is on for students: the form says so before they sign in. */
  const [recorded, setRecorded] = useState(false)
  useEffect(() => { api<{ webvisor: boolean }>('/auth/recording').then(v => setRecorded(!!v.webvisor), () => {}) }, [])
  async function submit(e: FormEvent) {
    e.preventDefault(); setSending(true); onError('')
    try { const value = await post<MeResponse>('/auth/login', { login: login.trim(), password }); if (!metrikaRunning()) startMetrika(value.metrikaCounter, value.user.id); onLogin(value.user) }
    catch (err) { onError(err instanceof Error ? err.message : tr(currentLocale(), "Не удалось войти", "Connexion impossible", "تعذر تسجيل الدخول")); setSending(false) }
  }
  return <main className="login">
    <section className="login-hero" aria-hidden="false">
      <div className="brand"><RouteMark /><b>Rmzn Tutor</b></div>
      <h1 className="login-title">{tr(locale, 'Java и Python по темам', 'Java et Python, notion par notion', 'Java و Python موضوع بموضوع')}</h1>
      <svg className="login-route" viewBox="0 0 700 120" aria-hidden="true"><path d="M10 90H220L290 30H690" stroke="currentColor" strokeWidth="6" fill="none" /><g fill="currentColor"><circle cx="16" cy="90" r="13" /><circle cx="120" cy="90" r="13" /><circle cx="220" cy="90" r="13" /></g><g fill="var(--login)" stroke="currentColor" strokeWidth="5"><circle cx="290" cy="30" r="12" /><circle cx="420" cy="30" r="12" /><circle cx="550" cy="30" r="12" /><circle cx="684" cy="30" r="12" /></g></svg>
    </section>
    <section className="login-panel">
      <LocaleSwitch />
      <form className="card login-card enter" onSubmit={submit}>
        <h2 className="display small">{tr(locale, "Вход", "Connexion", "تسجيل الدخول")}</h2>
        <p className="muted">{tr(locale, "Войди по данным, которые выдал преподаватель.", "Connecte-toi avec les identifiants fournis par ton enseignant.", "ادخل بالبيانات المداك ليها الأستاذ.")}</p>
        <label>{tr(locale, "Логин", "Identifiant", "اسم المستخدم")}<input required className="ym-record-keys" value={login} onChange={e => setLogin(e.target.value)} autoComplete="username" autoCapitalize="none" spellCheck={false} /></label>
        <label>{tr(locale, "Пароль", "Mot de passe", "كلمة المرور")}<input required type="password" value={password} onChange={e => setPassword(e.target.value)} autoComplete="current-password" /></label>
        {error && <p className="form-error shake" role="alert" key={error}>{error}</p>}
        <button className="primary big" disabled={sending}>{sending ? <><Spinner /> {tr(locale, "Входим…", "Connexion…", "جاري الدخول…")}</> : <>{tr(locale, "Войти", "Se connecter", "دخول")} <Icon name="arrow" /></>}</button>
        {recorded && <p className="muted small login-recording">{tr(locale, "Действия студентов на сайте записываются (Яндекс Метрика, Вебвизор), чтобы улучшать курс.", "Les actions des étudiants sur le site sont enregistrées (Yandex Metrica, Webvisor) pour améliorer le cours.", "تصرفات الطلاب في الموقع بتتسجل (Yandex Metrica، Webvisor) عشان نحسن الكورس.")}</p>}
        {onBack && <button type="button" className="ghost small-button" onClick={onBack}><Icon name="back" size={15} /> {tr(locale, "Назад к компьютеру у доски", "Retour à l’ordinateur du tableau", "الرجوع لكمبيوتر السبورة")}</button>}
      </form>
    </section>
  </main>
}

type LoadState = 'loading' | 'ready' | 'failed'

function StudentPage({ request }: { request: Request }) {
  const { locale } = useLocale()
  const [diagnostic, setDiagnostic] = useState<Diagnostic | null>(null)
  const [lesson, setLesson] = useState<LearningNext | null>(null)
  const [state, setState] = useState<LoadState>('loading')
  /** The open lesson while its next task is being prepared: it can be finished without waiting. */
  const [preparing, setPreparing] = useState<Lesson | null>(null)
  const [progress, setProgress] = useState<Progress | null>(null)
  const [modeBusy, setModeBusy] = useState(false)
  const [otherProgress, setOtherProgress] = useState<Partial<Record<CourseLanguage, Progress>>>({})
  const [othersReady, setOthersReady] = useState(false)
  const [tab, setTab] = useState<StudentTab>('lesson')
  const shownTab = useRef<StudentTab>(tab)
  useEffect(() => { if (shownTab.current === tab) return; shownTab.current = tab; metrikaScreen(tab, STUDENT_TABS.find(t => t.id === tab)?.title ?? tab) }, [tab])
  const toast = useToast()
  const course = useCourse()
  const loadId = useRef(0)
  // Inactivity: the server finishes an open lesson idleMinutes after its last activity (task load, run, submission, chat message).
  // The page mirrors that countdown with the client clock to warn the student and to notice when the server has closed the lesson.
  const idleMs = useRef(0) // 0 = no countdown: no open lesson, content being prepared, or the server does not finish idle lessons
  const idleMinutes = useRef(20) // for the notice text
  const deadline = useRef(0); const warned = useRef(false); const checking = useRef(false)
  const [idleWarning, setIdleWarning] = useState(false)
  const [ended, setEnded] = useState<LessonEnd | null>(null)
  /** Starts the countdown for a freshly loaded lesson (null stops it). The load itself is activity, so it starts no earlier than now. */
  const armIdle = useCallback((open: Lesson | null) => {
    const minutes = open?.idleMinutes ?? 0
    idleMs.current = minutes > 0 ? minutes * 60_000 : 0
    if (minutes > 0) idleMinutes.current = minutes
    const last = open ? parseDate(open.lastActivityAt ?? open.startedAt).getTime() : NaN
    deadline.current = Math.max(Number.isNaN(last) ? 0 : last, Date.now()) + idleMs.current
    warned.current = false; setIdleWarning(false)
  }, [])
  const touch = useCallback(() => { if (!idleMs.current) return; deadline.current = Date.now() + idleMs.current; warned.current = false; setIdleWarning(false) }, [])
  const loadProgress = useCallback(() => request(() => api<Progress>(withCourse('/progress', course.id))).then(value => { if (value) setProgress(value) }), [request, course.id])
  // Other courses only feed the shared achievements, so they load once and quietly.
  useEffect(() => {
    Promise.allSettled(LANGUAGES.filter(language => language !== course.id).map(language =>
      api<Progress>(withCourse('/progress', language)).then(value => setOtherProgress(p => ({ ...p, [language]: value })))))
      .then(() => setOthersReady(true))
  }, [course.id])
  const load = useCallback(async () => {
    const id = ++loadId.current
    const stale = () => id !== loadId.current
    setState('loading'); setPreparing(null); armIdle(null)
    loadProgress()
    const d = await request(() => api<Diagnostic>(withCourse('/diagnostic', course.id)))
    if (stale()) return
    if (!d) return setState('failed')
    setDiagnostic(d)
    if (!d.completed) return setState('ready')
    const current = await request(() => api<{ lesson: Lesson | null }>(withCourse('/lessons/current', course.id)))
    if (stale()) return
    if (!current) return setState('failed')
    if (!current.lesson) { setLesson(null); return setState('ready') }
    setPreparing(current.lesson)
    // A request the student left (finished the lesson, switched course) is ignored, its error too.
    const next = await request(() => api<LearningNext>(withCourse('/learning/next', course.id)).catch(e => { if (stale()) return undefined; throw e }))
    if (stale()) return
    setPreparing(null)
    if (!next) return setState('failed')
    // Finished elsewhere (another tab, the teacher, a logout, inactivity) while the task was being prepared.
    if (next.reason === 'LESSON_FINISHED') { setLesson(null); setEnded({ reason: next.lesson?.finishReason ?? null, minutes: next.lesson?.idleMinutes || idleMinutes.current }); return setState('ready') }
    if (next.retakeDone) { toast(retakeToast(next.retakeDone)); loadProgress() }
    if (next.practiceDone) { toast(practiceToast(next.practiceDone)); loadProgress() }
    armIdle(next.lesson); setEnded(null); setLesson(next); setState('ready')
  }, [request, loadProgress, course.id, armIdle, toast])
  const changeMode = useCallback(async (enabled: boolean) => {
    setModeBusy(true)
    const result = await request(() => patch<unknown>('/me/accelerated-mode', { language: course.id, enabled }))
    if (result != null) await load()
    setModeBusy(false)
  }, [request, course.id, load])
  /** «Повторить»: starts a re-take of a closed topic (and a lesson if none is open) and shows its first task. */
  const startRetake = useCallback(async (skillCode: string) => {
    const started = await request(() => post<{ retake: Retake }>('/retakes', { language: course.id, skillCode }))
    if (started) { setTab('lesson'); load() }
  }, [request, course.id, load])
  /** «Тренировочная аттестация»: asked from the lesson or «Темы», confirmed in the dialog; the lesson's task waits meanwhile. */
  const [practiceAsk, setPracticeAsk] = useState(false); const [practiceBusy, setPracticeBusy] = useState(false)
  const [practiceDates, setPracticeDates] = useState<string[]>([])
  useEffect(() => {
    let active = true
    setPracticeDates([])
    api<{ dates: string[] }>(withCourse('/attestation-practice/dates', course.id)).then(result => { if (active) setPracticeDates(result.dates) }).catch(() => { if (active) setPracticeDates([]) })
    return () => { active = false }
  }, [course.id])
  const askPractice = useCallback(async () => {
    const value = await request(() => api<Progress>(withCourse('/progress', course.id)))
    if (value) { setProgress(value); setPracticeAsk(true) }
  }, [request, course.id])
  const cancelPractice = useCallback(() => setPracticeAsk(false), [])
  const startPractice = useCallback(async (date: string) => {
    setPracticeBusy(true)
    const started = await request(() => post<{ practice: Practice }>('/attestation-practice', { language: course.id, ...(date ? { date } : {}) }))
    setPracticeBusy(false); if (started) setPracticeAsk(false)
    if (started) { setTab('lesson'); load() }
  }, [request, course.id, load])
  useEffect(() => { load() }, [load])
  // Responses that arrive after the page is gone (logout, course switch) are ignored.
  useEffect(() => () => { loadId.current++ }, [])

  /** The lesson is no longer open on the server: back to «Начать урок», as after «Завершить урок», with a notice why. */
  const lessonEnded = useCallback((reason: Lesson['finishReason']) => { armIdle(null); setLesson(null); setEnded({ reason, minutes: idleMinutes.current }); load() }, [armIdle, load])
  const openId = state === 'ready' && lesson ? lesson.lesson.id : null
  /** Asks the server whether the lesson is still open; called after the deadline (+ grace for its minute check) and after failed actions. */
  const recheck = useCallback(async () => {
    if (openId === null || checking.current) return
    const id = loadId.current; checking.current = true
    const value = await api<{ lesson: Lesson | null }>(withCourse('/lessons/current', course.id)).catch(() => undefined)
    checking.current = false
    if (!value || id !== loadId.current) return // offline: the next tick tries again; a newer load wins
    const current = value.lesson
    if (current && current.id !== openId) return load() // finished and a new one started in another tab
    if (!current) return lessonEnded(Date.now() >= deadline.current ? 'IDLE' : null)
    const minutes = current.idleMinutes ?? 0
    if (minutes <= 0) return armIdle(null)
    idleMs.current = minutes * 60_000; idleMinutes.current = minutes
    // Activity elsewhere moves the deadline; otherwise the server closes the lesson at its next minute check — look again in a minute.
    const last = parseDate(current.lastActivityAt ?? current.startedAt).getTime()
    deadline.current = Math.max(Number.isNaN(last) ? 0 : last + idleMs.current, Date.now() - IDLE_GRACE_MS + 60_000)
    if (Date.now() < deadline.current - IDLE_WARNING_MS) { warned.current = false; setIdleWarning(false) }
  }, [openId, course.id, load, lessonEnded, armIdle])
  const activity = useCallback((ok: boolean) => { if (ok) touch(); else recheck() }, [touch, recheck])
  // Edits are sent immediately, then at most once per minute while typing. A pending final edit gets one trailing send.
  // Abort and discard pending work as soon as the lesson/course changes or the page is unmounted.
  const editHandler = useRef<() => void>(() => {})
  useEffect(() => {
    if (openId === null) { editHandler.current = () => {}; return }
    let active = true
    const controllers = new Set<AbortController>()
    const edits = lessonEditActivity(() => {
      const controller = new AbortController(); controllers.add(controller)
      api<{ lastActivityAt: string }>(withCourse(`/lessons/${openId}/activity`, course.id), { method: 'POST', signal: controller.signal })
        .then(result => {
          if (!active || !idleMs.current) return
          const at = parseDate(result.lastActivityAt).getTime()
          if (!Number.isNaN(at)) deadline.current = Math.max(deadline.current, at + idleMs.current)
          if (Date.now() < deadline.current - IDLE_WARNING_MS) { warned.current = false; setIdleWarning(false) }
        }, () => { if (active && !controller.signal.aborted) void recheck() })
        .finally(() => controllers.delete(controller))
    })
    editHandler.current = edits.edit
    // Reading the lecture or the task, scrolling, clicking or a playing video also count as activity (sent as edits:
    // at most once a minute), so a student who reads for twenty minutes is not dropped from the lesson.
    const present = () => { if (document.visibilityState === 'visible') edits.edit() }
    const events = ['scroll', 'wheel', 'pointerdown', 'keydown', 'touchstart'] as const
    events.forEach(e => window.addEventListener(e, present, { passive: true, capture: true }))
    const video = setInterval(() => { if ([...document.querySelectorAll('video')].some(v => !v.paused && !v.ended)) edits.edit() }, 30_000)
    return () => {
      active = false; editHandler.current = () => {}; edits.stop(); controllers.forEach(c => c.abort())
      events.forEach(e => window.removeEventListener(e, present, { capture: true })); clearInterval(video)
    }
  }, [openId, course.id, recheck])
  const editActivity = useCallback(() => editHandler.current(), [])
  // One timer per open lesson: the warning 3 minutes before the deadline, the re-check after it. Hidden tabs throttle timers, so waking up checks at once.
  useEffect(() => {
    if (openId === null) return
    const tick = () => {
      if (!idleMs.current) return
      const now = Date.now()
      if (now >= deadline.current + IDLE_GRACE_MS) recheck()
      else if (now >= deadline.current - IDLE_WARNING_MS && !warned.current) { warned.current = true; setIdleWarning(true) }
    }
    const timer = setInterval(tick, IDLE_TICK_MS)
    const onWake = () => { if (document.visibilityState === 'visible') tick() }
    document.addEventListener('visibilitychange', onWake); window.addEventListener('focus', onWake)
    return () => { clearInterval(timer); document.removeEventListener('visibilitychange', onWake); window.removeEventListener('focus', onWake) }
  }, [openId, recheck])

  // Celebrate milestones that the attempt response reveals (iteration closed, topic mastered), then refresh stats.
  const onProgress = useCallback((skills: SkillProgress[]) => {
    setProgress(previous => {
      if (previous) for (const skill of skills) {
        const before = previous.skills.find(s => s.skillCode === skill.skillCode)
        if (!before) continue
        if (skill.mastered && !before.mastered) toast({ tone: 'reward', icon: 'award', title: tr(currentLocale(), `Тема освоена: ${skill.title}`, `Notion maîtrisée : ${skill.title}`, `اكتمل الموضوع: ${skill.title}`), text: tr(currentLocale(), `+${XP.mastery} XP за полное освоение`, `+${XP.mastery} XP pour la maîtrise complète`, `+${XP.mastery} XP للإتقان الكامل`) })
        else if (skill.completedIterations > before.completedIterations) toast({ tone: 'reward', icon: 'target', title: tr(currentLocale(), `Итерация ${skill.completedIterations} из ${previous.acceleratedMode ? 2 : ITERATIONS} завершена`, `Étape ${skill.completedIterations} sur ${previous.acceleratedMode ? 2 : ITERATIONS} terminée`, `اكتملت المرحلة ${skill.completedIterations} من ${previous.acceleratedMode ? 2 : ITERATIONS}`), text: `${skill.title} · +${XP.iteration} XP` })
      }
      return previous ? { ...previous, skills } : { skills }
    })
    loadProgress()
  }, [toast, loadProgress])

  // Announce achievements unlocked during this session (not the ones already unlocked on first load).
  const unlocked = useRef<Set<string> | null>(null)
  useEffect(() => {
    // Wait for every course: otherwise shared badges would look "new" the moment the other course loads.
    if (!progress || !othersReady) return
    const now = [...achievements(progress, course.id), ...commonAchievements({ ...otherProgress, [course.id]: progress })].filter(a => a.unlocked)
    if (unlocked.current) for (const a of now) if (!unlocked.current.has(a.id)) toast({ tone: 'reward', icon: a.icon, title: `${uiText("Достижение")}: ${uiText(a.title)}`, text: uiText(a.description) })
    unlocked.current = new Set(now.map(a => a.id))
  }, [progress, otherProgress, othersReady, toast, course.id])

  if (!diagnostic) return state === 'failed'
    ? <section className="empty-state enter"><h1 className="title">{uiText("Не удалось загрузить данные")}</h1><button className="primary" onClick={load}><Icon name="refresh" /> {uiText("Повторить")}</button></section>
    : <div className="center"><Spinner /><span>{tr(locale, "Загружаем…", "Chargement…", "جاري التحميل…")}</span></div>
  // A grade given before the student started this course (an attestation, a call to the board) is visible above the diagnostic.
  if (!diagnostic.completed) return <><StudentBoardGrades language={course.id} visible hideEmpty /><DiagnosticForm diagnostic={diagnostic} request={request} onDone={load} /></>
  const currentSkill = lesson?.skill ? progress?.skills.find(s => s.skillCode === lesson.skill?.code) : undefined
  const practiceInfo = progress?.attestationPractice
  const ongoing = openId === null ? null : lesson?.practice ? 'practice' : lesson?.retake ? 'retake' : null
  return <>
    {practiceAsk && practiceInfo && <PracticeDialog info={practiceInfo} dates={practiceDates} busy={practiceBusy} onStart={startPractice} onCancel={cancelPractice} />}
    <HeaderTabs tabs={STUDENT_TABS} active={tab} onSelect={t => { if (t !== tab) window.scrollTo({ top: 0 }); setTab(t) }} />
    {idleWarning && openId !== null && <div className="lesson-notice warn" role="alert"><Icon name="clock" size={18} /><span>{uiText("Урок завершится через 3 минуты без активности. Если ты ещё занимаешься, нажми «Я здесь».")}</span><button type="button" className="ghost small-button" onClick={editActivity}>{uiText("Я здесь")}</button></div>}
    {ended && !lesson && <div className="lesson-notice" role="status"><Icon name="flag" size={18} /><span>{lessonEndText(ended)}</span><button className="flash-close" aria-label={uiText("Скрыть сообщение")} onClick={() => setEnded(null)}><Icon name="x" size={16} /></button></div>}
    {/* All tabs stay mounted so leaving the lesson does not discard the code in the editor. */}
    <div hidden={tab !== 'topics'} className={tab === 'topics' ? 'enter' : ''}><TopicsView progress={progress} onModeChange={changeMode} modeBusy={modeBusy} onRetake={startRetake} lessonOpen={!!lesson || !!preparing} ongoing={ongoing} practiceDates={practiceDates} onPractice={askPractice} /></div>
    <div hidden={tab !== 'grades'} className={tab === 'grades' ? 'enter' : ''}><GradesView progress={progress} visible={tab === 'grades'} /></div>
    <div hidden={tab !== 'achievements'} className={tab === 'achievements' ? 'enter' : ''}><AchievementsView progress={progress} otherProgress={otherProgress} /></div>
    <div hidden={tab !== 'lesson'} className={tab === 'lesson' ? 'enter' : ''}>
      {state === 'loading' ? <LessonSkeleton lesson={preparing} request={request} onFinished={load} />
        : state === 'failed' ? <section className="empty-state enter"><h2 className="title">{uiText("Не удалось загрузить урок")}</h2><button className="primary" onClick={load}><Icon name="refresh" /> {uiText("Повторить")}</button></section>
          : <LessonActivity.Provider value={activity}><LessonEdit.Provider value={editActivity}><LessonView lesson={lesson} skillProgress={currentSkill} progress={progress} request={request} refresh={load} onProgress={onProgress} onRetake={startRetake} practiceDates={practiceDates} onPractice={askPractice} /></LessonEdit.Provider></LessonActivity.Provider>}
    </div>
  </>
}

/** Level, XP and the streak in the lesson's bar. */
function Hud({ progress }: { progress: Progress }) {
  const level = experience(progress)
  const days = streak(progress.activity)
  const xp = useCountUp(level.xp)
  return <div className="game" role="group" aria-label={uiText("Твой прогресс")}>
    <div className="game-level" title={`${xp} XP`}>
      <span className="game-number">{level.level}</span>
      <div><b>{level.rank}</b>
        <div className="xp-bar" role="progressbar" aria-valuemin={0} aria-valuemax={level.need} aria-valuenow={level.into} aria-label={uiText("Опыт до следующего уровня")}><i style={{ width: `${(level.into / level.need) * 100}%` }} /></div>
        <small>{tr(currentLocale(), 'ещё', 'encore', 'باقي')} {level.need - level.into} XP {uiText("до уровня")} {level.level + 1}</small></div>
    </div>
    <div className={`game-stat ${days.activeToday ? 'lit' : ''}`}><Icon name="flame" size={18} /><b className="game-number">{days.count}</b><small>{days.count === 1 ? uiText("день подряд") : days.count >= 2 && days.count <= 4 ? uiText("дня подряд") : uiText("дней подряд")}</small></div>
    <div className="game-stat"><Icon name="check" size={18} /><b className="game-number">{level.solved}</b><small>{tr(currentLocale(), 'решено задач', 'exercices résolus', 'تمرين محلول')}</small></div>
  </div>
}

function DiagnosticForm({ diagnostic, request, onDone }: { diagnostic: Diagnostic; request: Request; onDone: () => void }) {
  const course = useCourse()
  const userId = useContext(UserContext)
  // Answers survive a reload or a discarded phone tab: «rmzn-diag:<userId>:<course>:<first question id>:<count>».
  const storeKey = `rmzn-diag:${userId ?? ''}:${course.id}:${diagnostic.questions[0]?.id ?? ''}:${diagnostic.questions.length}`
  const restored = useMemo(() => {
    try {
      const value = JSON.parse(localStorage.getItem(storeKey) ?? 'null')
      if (value && typeof value.index === 'number' && value.answers && typeof value.answers === 'object')
        return { index: Math.min(Math.max(0, value.index), Math.max(0, diagnostic.questions.length - 1)), answers: value.answers as Record<string, number | null> }
    } catch { /* private mode or broken value: start over */ }
    return null
  }, [storeKey, diagnostic.questions.length])
  const [index, setIndex] = useState(restored?.index ?? 0); const [answers, setAnswers] = useState<Record<string, number | null>>(restored?.answers ?? {}); const [sending, setSending] = useState(false)
  const [direction, setDirection] = useState<'forward' | 'back'>('forward')
  useEffect(() => { try { localStorage.setItem(storeKey, JSON.stringify({ index, answers })) } catch { /* full or private mode */ } }, [storeKey, index, answers])
  const toast = useToast()
  /** The diagnostic is sent: its outcome stays on screen until «Начать урок» (a toast alone went by in four seconds). */
  const [result, setResult] = useState<{ confirmed: number; gaps: number } | null>(null)
  const total = diagnostic.questions.length
  const question = diagnostic.questions[index]
  const last = index === total - 1
  useEffect(() => { window.scrollTo({ top: 0, behavior: 'smooth' }) }, [index])
  const answered = question ? answers[question.id] !== undefined : false
  const go = (to: number) => { setDirection(to > index ? 'forward' : 'back'); setIndex(to) }
  const save = async () => {
    setSending(true)
    const body = { answers: diagnostic.questions.map(q => ({ questionId: q.id, selectedOption: answers[q.id] ?? null })) }
    const done = await request(() => post<{ confirmedTopics?: number; gapTopics?: number }>(withCourse('/diagnostic', course.id), body))
    setSending(false)
    if (!done) return
    try { localStorage.removeItem(storeKey) } catch { /* private mode */ }
    const confirmed = done.confirmedTopics ?? 0, gaps = done.gapTopics ?? 0
    setResult({ confirmed, gaps })
    toast(confirmed
      ? { tone: 'reward', icon: 'sparkle', title: tr(currentLocale(), `Диагностика: подтверждено тем — ${confirmed}`, `Diagnostic : ${confirmed} notions validées`, `التشخيص: ${confirmed} موضوع مؤكد`), text: tr(currentLocale(), `+${confirmed * XP.confirmed} XP · эти темы пропустим, к практике: ${gaps}`, `+${confirmed * XP.confirmed} XP · notions à pratiquer : ${gaps}`, `+${confirmed * XP.confirmed} XP · موضوعات للتدريب: ${gaps}`) }
      : { tone: 'info', icon: 'target', title: uiText("Диагностика завершена"), text: tr(currentLocale(), `Начнём с самого начала — тем к практике: ${gaps}`, `Commençons par le début : ${gaps} notions à pratiquer`, `نبدأ من البداية: ${gaps} موضوع للتدريب`) })
  }
  // Keyboard: 1–5 choose an option, Enter moves on — handy for ~60 questions in a row.
  useEffect(() => {
    if (!question) return
    const onKey = (e: globalThis.KeyboardEvent) => {
      if (e.target instanceof HTMLElement && e.target.closest('input[type=text], textarea')) return
      const n = Number(e.key)
      if (n >= 1 && n <= question.options.length + 1) setAnswers(a => ({ ...a, [question.id]: n === question.options.length + 1 ? null : n - 1 }))
      else if (e.key === 'Enter' && answered && !sending) {
        // A focused «Назад» would also take Enter as its own click and undo the step; the hint promises Enter = next.
        e.preventDefault()
        if (last) save(); else go(index + 1)
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  })
  if (result) return <section className="empty-state diag-result enter">
    <span className="empty-icon"><Icon name={result.confirmed ? 'sparkle' : 'target'} size={26} /></span>
    <h1 className="title">{uiText("Диагностика завершена")}</h1>
    <p>{result.confirmed ? tr(currentLocale(), `Засчитано тем: ${result.confirmed}. Их не нужно проходить заново — начнём со следующей.`, `Notions validées : ${result.confirmed}. Inutile de les refaire, on commence par la suivante.`, `اتحسب ليك ${result.confirmed} موضوع. ما محتاج تعيدها — حنبدأ بالبعدها.`) : tr(currentLocale(), 'Начнём с первой темы курса — так надёжнее.', 'Commençons par la première notion du cours.', 'حنبدأ من أول موضوع في الكورس.')}</p>
    {result.gaps > 0 && <p className="muted">{tr(currentLocale(), `Тем к практике: ${result.gaps}.`, `Notions à pratiquer : ${result.gaps}.`, `مواضيع للتدريب: ${result.gaps}.`)}</p>}
    <button className="primary" autoFocus onClick={onDone}>{uiText("Начать урок")} <Icon name="arrow" /></button>
  </section>
  if (!question) return <section className="empty-state enter"><h1 className="title">{uiText("Диагностика пока недоступна")}</h1><p className="muted">{uiText("Вопросы ещё не загружены. Обратись к преподавателю.")}</p></section>
  const answeredCount = Object.keys(answers).length
  return <section className="diagnostic">
    <div className="enter">
      <h1 className="display small">{uiText("Поймём, с чего начать")}</h1>
      <p className="muted">{uiText("Здесь нет оценки. Если не уверен — смело выбирай «Не знаю», так мы точнее подберём старт.")} {tr(currentLocale(), `${total} вопросов, около ${Math.max(5, Math.round(total * 12 / 60))} минут. Ответы сохраняются — можно прерваться и вернуться позже.`, `${total} questions, environ ${Math.max(5, Math.round(total * 12 / 60))} minutes. Les réponses sont enregistrées : tu peux t’arrêter et revenir plus tard.`, `${total} سؤال، حوالي ${Math.max(5, Math.round(total * 12 / 60))} دقيقة. الإجابات بتتحفظ — ممكن توقف وترجع بعدين.`)}</p>
    </div>
    <div className="diag-progress">
      <div className="meter" aria-hidden="true">{diagnostic.questions.map((q, i) => <i key={q.id} className={i <= index ? 'on' : ''} />)}</div>
      <span className="tabular"><b>{index + 1}</b> / {total}</span>
    </div>
    <article className={`card question slide-${direction}`} key={question.id}>
      <div className="question-prompt"><Markdown>{question.prompt}</Markdown></div>
      <div className="choices" role="radiogroup">{[...question.options, tr(currentLocale(), UNKNOWN, 'Je ne sais pas', 'ما عارف')].map((option, optionIndex) => {
        const value = optionIndex === question.options.length ? null : optionIndex
        const unknown = value === null
        return <label key={optionIndex} className={`choice ${unknown ? 'unknown' : ''}`} style={{ animationDelay: `${optionIndex * 40}ms` }}>
          <input type="radio" name={`question-${question.id}`} checked={answers[question.id] === value} onChange={() => setAnswers({ ...answers, [question.id]: value })} />
          <span className="choice-key" aria-hidden="true">{unknown ? '?' : String.fromCharCode(65 + optionIndex)}</span>
          <Markdown inline>{option}</Markdown><kbd aria-hidden="true">{optionIndex + 1}</kbd>
        </label>
      })}</div>
    </article>
    <div className="actions">
      {index > 0 && <button className="ghost" disabled={sending} onClick={() => go(index - 1)}><Icon name="back" /> {uiText("Назад")}</button>}
      <span className="kbd-hint">{uiText("Клавиши")} <kbd>1</kbd>–<kbd>{question.options.length + 1}</kbd> {uiText("и")} <kbd>Enter</kbd> {uiText("· отвечено")} {answeredCount}</span>
      {last
        ? <button className="primary" disabled={!answered || sending} onClick={save}>{sending ? <><Spinner /> {uiText("Сохраняем…")}</> : <>{uiText("Завершить диагностику")} <Icon name="check" /></>}</button>
        : <button className="primary" disabled={!answered} onClick={() => go(index + 1)}>{uiText("Далее")} <Icon name="arrow" /></button>}
    </div>
  </section>
}

/**
 * Shown while the lesson content is prepared. The lesson can be finished right away: the server keeps preparing,
 * and a task generated for a finished lesson is given first in the next one. The pending response is ignored.
 */
function LessonSkeleton({ lesson, request, onFinished }: { lesson: Lesson | null; request: Request; onFinished: () => void }) {
  const [working, setWorking] = useState(false)
  const course = useCourse()
  const toast = useToast()
  async function finish(current: Lesson) {
    setWorking(true); const finished = await request(() => post(`/lessons/${current.id}/finish`)); setWorking(false)
    if (!finished) return
    toast({ tone: 'info', icon: 'flag', title: uiText("Урок завершён"), text: uiText("Если задача ещё готовилась, она будет ждать тебя в начале следующего урока") })
    onFinished()
  }
  return <section className="lesson" aria-busy="true">
    {lesson
      ? <div className="lesson-bar">
        <div className="preparing-title"><span className="sk sk-title" /></div>
        <button className="ghost" disabled={working} onClick={() => finish(lesson)}>{working ? <><Spinner /> {uiText("Завершаем…")}</> : <><Icon name="flag" size={16} /> {uiText("Завершить урок")}</>}</button>
      </div>
      : <div className="skeleton-head"><span className="sk sk-line short" /><span className="sk sk-title" /></div>}
    <div className="loading-note"><Spinner /> {uiText("Готовим урок… Подбор новой задачи может занять до минуты.")}</div>
    <div className="work no-tasks"><div className="sk sk-card tall" /><div className="sk sk-card tall" /></div>
  </section>
}

function LessonView({ lesson, skillProgress, progress, request, refresh, onProgress, onRetake, practiceDates, onPractice }: { lesson: LearningNext | null; skillProgress?: SkillProgress; progress: Progress | null; request: Request; refresh: () => void; onProgress: (skills: SkillProgress[]) => void; onRetake: (skillCode: string) => void; practiceDates: string[]; onPractice: () => void }) {
  const [working, setWorking] = useState(false)
  const flushPractice = useRef<(() => Promise<boolean>) | null>(null)
  const course = useCourse()
  const toast = useToast()
  // «Тренировочная аттестация»: the countdown starts from the server's secondsLeft; at 0 the hint and the assistant open, nothing closes.
  const practice = lesson?.practice && !lesson.practice.finished ? lesson.practice : undefined
  const practiceEnds = useMemo(() => practice ? Date.now() + Math.max(0, practice.secondsLeft) * 1000 : null, [practice])
  const timeUp = usePassed(practiceEnds)
  /** When this screen saw the practice's task accepted: the plate stops counting. */
  const [solvedAt, setSolvedAt] = useState<number | null>(null)
  const practicePassed = useCallback(() => setSolvedAt(at => at ?? Date.now()), [])
  const practiceRunning = !!practice && !timeUp && solvedAt === null
  // The lecture: the whole page before the first task of a new topic, beside the task later; it can be opened in full again.
  const userId = useContext(UserContext)
  const lectureKey = lesson?.skill ? `rmzn.lecture:${userId}:${lesson.skill.code}` : null
  const newTopic = !!lesson?.explanation && !!lesson.task && !lesson.task.hard && !lesson.retake && !lesson.practice
    && !!skillProgress && skillProgress.completedIterations === 0 && skillProgress.iterationSuccesses === 0
  const [lectureRead, setLectureRead] = useState(() => { try { return !!lectureKey && localStorage.getItem(lectureKey) !== null } catch { return false } })
  const [lectureOpen, setLectureOpen] = useState(false)
  const firstReading = newTopic && !lectureRead
  const reading = firstReading || lectureOpen
  // A new topic's lecture opens at its top (the page may have been scrolled down at the previous task).
  useEffect(() => { if (firstReading) window.scrollTo({ top: 0 }) }, [firstReading, lectureKey])
  const closeLecture = () => {
    if (firstReading && lectureKey) { try { localStorage.setItem(lectureKey, '1') } catch { /* private mode: asked again next time */ } setLectureRead(true) }
    setLectureOpen(false); window.scrollTo({ top: 0 })
  }
  const openLecture = useCallback(() => { setLectureOpen(true); window.scrollTo({ top: 0 }) }, [])
  // A video on the lesson's topic is offered beside the lecture (owner, 2026-12-23); never in a practice attestation.
  const topicVideos = useTopicVideos(lesson?.skill?.code, !!lesson?.practice)
  const videoOffer = topicVideos.videos.length ? <VideoOffer videos={topicVideos.videos} update={topicVideos.update} /> : undefined
  /** Solved on this screen: the list marks it while «Следующая задача» is still ahead. */
  const [solvedHere, setSolvedHere] = useState(false)
  const passedHere = useCallback(() => { setSolvedHere(true); if (practice) practicePassed() }, [practice, practicePassed])
  // Tasks of this repetition still to come; frozen once the task is solved, because the server's counters move on.
  const ahead = useRef(0)
  if (!solvedHere) ahead.current = !lesson?.task || lesson.practice || lesson.task.hard ? 0 : lesson.retake ? Math.max(0, lesson.retake.total - lesson.retake.given)
    : skillProgress && !skillProgress.mastered ? Math.max(0, iterationTasks(skillProgress.completedIterations, !!progress?.acceleratedMode) - skillProgress.iterationSuccesses - 1) : 0
  async function endRetake(retake: Retake) {
    if (retake.given < retake.total && !window.confirm(tr(currentLocale(), `Закончить повторение темы сейчас? Решено ${retake.passed} из ${retake.total}; оставшиеся задачи не будут выданы. На прогресс это не влияет.`, `Terminer la révision maintenant ? ${retake.passed} sur ${retake.total} réussis ; les exercices restants ne seront pas donnés. Sans effet sur la progression.`, `تنهي المراجعة هسي؟ اتحل ${retake.passed} من ${retake.total}؛ باقي المسائل ما حتتدي. ما بتأثر على التقدم.`))) return
    setWorking(true); const ended = await request(() => post<{ retake: Retake }>(`/retakes/${retake.id}/finish`)); setWorking(false)
    if (ended) { toast(retakeToast(ended.retake)); refresh() }
  }
  async function endPractice(open: Practice) {
    if (!window.confirm(tr(currentLocale(), "Завершить тренировочную аттестацию? Задача не решена — попытка запишется без решения, урок продолжится.", "Terminer l’évaluation blanche ? L’exercice n’est pas résolu : la tentative sera enregistrée sans solution et le cours continuera.", "تنهي الامتحان التدريبي؟ التمرين ما اتحل — المحاولة حتتسجل بدون حل والدرس حيواصل."))) return
    setWorking(true); if (flushPractice.current && !await flushPractice.current()) { setWorking(false); return }
    const ended = await request(() => post<{ practice: Practice }>(`/attestation-practice/${open.id}/finish`)); setWorking(false)
    if (ended) { toast(practiceToast(ended.practice)); refresh() }
  }
  async function start() { setWorking(true); const started = await request(() => post<{ lesson: Lesson }>(withCourse('/lessons/start', course.id))); setWorking(false); if (started) refresh() }
  async function finish(current: Lesson, hasTask: boolean) {
    if (hasTask && !window.confirm(tr(currentLocale(), "Текущая задача ещё не решена. Завершить урок?", "L’exercice actuel n’est pas encore résolu. Terminer le cours ?", "التمرين الحالي لسه ما اتحل. تنهي الدرس؟"))) return
    setWorking(true); if (practice && flushPractice.current && !await flushPractice.current()) { setWorking(false); return }
    const finished = await request(() => post(`/lessons/${current.id}/finish`)); setWorking(false); if (finished) refresh()
  }
  if (!lesson) return <section className="lesson">
    <div className="lesson-bar enter"><div className="lesson-name"><h1 className="display small">{uiText("Урок")}</h1></div>{progress && <Hud progress={progress} />}</div>
    <div className="panel start-panel enter">
      <h2 className="display">{uiText("Готов к уроку")} {course.title}?</h2>
      <p className="muted">{uiText("Сервис выберет следующую тему по результатам диагностики и предыдущим занятиям.")}</p>
      <button className="primary big" disabled={working} onClick={start}>{working ? <><Spinner /> {uiText("Готовим урок…")}</> : <>{uiText("Начать урок")} <Icon name="arrow" /></>}</button>
    </div>
  </section>
  const finished = lesson.reason === 'NO_DUE_SKILL' || lesson.reason === 'COURSE_COMPLETE' || lesson.reason === 'HARD_BANK_COMPLETE'
  const title = practice ? tr(currentLocale(), "Тренировочная аттестация", "Évaluation blanche", "امتحان تدريبي") : lesson.skill?.title ?? (lesson.reason === 'COURSE_COMPLETE' ? tr(currentLocale(), "Все темы курса закрыты", "Toutes les notions du cours sont acquises", "كل موضوعات الكورس مكتملة") : lesson.reason === 'HARD_BANK_COMPLETE' ? tr(currentLocale(), "Все hard-задачи решены", "Tous les exercices difficiles sont résolus", "كل التمارين الصعبة اتحلت") : lesson.reason === 'NO_DUE_SKILL' ? tr(currentLocale(), "На сегодня задач больше нет", "Plus d’exercices pour aujourd’hui", "ما في تمارين تانية اليوم") : tr(currentLocale(), "Текущий урок", "Cours en cours", "الدرس الحالي"))
  const practiceInfo = progress?.attestationPractice
  const free = !practice && !lesson.retake
  const need = free && practiceInfo && !practiceInfo.available && !practiceDates.length ? practiceInfo.needTopics : null
  const retryable = lesson.reason === 'LLM_GENERATION_FAILED_VALIDATION' || lesson.reason === 'RUNNER_UNAVAILABLE' || lesson.reason === 'LLM_RATE_LIMITED'
  const emptyMessage = lesson.reason === 'NO_TASK_AVAILABLE' ? tr(currentLocale(), "Подходящей задачи в банке пока нет. Преподаватель увидит это состояние.", "Aucun exercice adapté dans la banque pour le moment. L’enseignant en sera informé.", "ما في تمرين مناسب في البنك حالياً. الأستاذ حيشوف الحالة دي.")
    : lesson.reason === 'LLM_GENERATION_FAILED_VALIDATION' ? tr(currentLocale(), "Новая задача не прошла проверку. Попробуй запросить её ещё раз.", "Le nouvel exercice n’a pas passé la vérification. Demande-en un autre.", "التمرين الجديد ما اجتاز الفحص. حاول تطلبه تاني.")
      : lesson.reason === 'RUNNER_UNAVAILABLE' ? tr(currentLocale(), `Проверка ${course.title} сейчас недоступна. Попробуй ещё раз позже.`, `La vérification ${course.title} est indisponible. Réessaie plus tard.`, `فحص ${course.title} غير متاح حالياً. حاول تاني بعدين.`)
        : lesson.reason === 'LLM_RATE_LIMITED' ? tr(currentLocale(), "Новые задачи сейчас создаются слишком часто — сработал лимит курса. Попробуй через несколько минут или спроси преподавателя.", "Trop d’exercices sont créés en ce moment : la limite du cours est atteinte. Réessaie dans quelques minutes ou demande à l’enseignant.", "تم إنشاء تمارين كتيرة والحد المسموح للكورس انتهى. حاول بعد دقائق أو اسأل الأستاذ.")
        : lesson.reason === 'COURSE_COMPLETE' ? tr(currentLocale(), "Каждая тема освоена практикой или подтверждена диагностикой — задач для обязательной практики не осталось.", "Chaque notion est maîtrisée par la pratique ou validée par le diagnostic : il ne reste plus d’exercice obligatoire.", "كل موضوع مكتمل بالتدريب أو مؤكد بالتشخيص — ما في تمارين إجبارية متبقية.")
          : lesson.reason === 'NO_DUE_SKILL' ? tr(currentLocale(), "Все задачи этого урока выполнены — отличная работа! Повторения запланированы на следующие уроки.", "Tous les exercices de ce cours sont terminés. Les révisions sont prévues dans les prochains cours.", "كل تمارين الدرس اكتملت! المراجعات مخططة للدروس الجاية.")
            : lesson.reason === 'HARD_BANK_COMPLETE' ? tr(currentLocale(), "Ты решил все задачи hard-режима этого курса. Выключи hard-режим, чтобы вернуться к обычным задачам и повторам тем.", "Tu as résolu tous les exercices difficiles de ce cours. Désactive le mode difficile pour revenir aux exercices et révisions ordinaires.", "حليت كل تمارين الوضع الصعب. اقفل الوضع الصعب عشان ترجع للتمارين والمراجعات العادية.") : tr(currentLocale(), "Контент урока загружается.", "Le contenu du cours se charge.", "محتوى الدرس جاري تحميله.")
  const total = lesson.task && !lesson.practice ? ahead.current + 1 : 0
  const tasksText = (n: number) => tr(currentLocale(), `${n} ${plural(n, 'задача', 'задачи', 'задач')}`, `${n} exercice${n > 1 ? 's' : ''}`, `${n} تمارين`)
  const lessonNote = !lesson.task || practice || lesson.retake ? null
    : lesson.task.hard ? tr(currentLocale(), `сложная задача · +${XP.hardTask} XP`, `exercice difficile · +${XP.hardTask} XP`, `تمرين صعب · +${XP.hardTask} XP`)
      : firstReading ? tr(currentLocale(), `новая тема · сначала лекция, потом ${tasksText(total)}`, `nouvelle notion · d’abord la leçon, puis ${tasksText(total)}`, `موضوع جديد · المحاضرة أول، بعدها ${tasksText(total)}`)
        : skillProgress && skillProgress.completedIterations > 0 ? tr(currentLocale(), 'повторение темы', 'révision de la notion', 'مراجعة الموضوع') : tr(currentLocale(), 'новая тема', 'nouvelle notion', 'موضوع جديد')
  const lecture = lesson.explanation && lesson.skill ? { title: lesson.skill.title, content: lesson.explanation.content, onOpen: openLecture } : undefined
  return <section className="lesson">
    <div className="lesson-bar enter">
      <div className="lesson-name">
        <h1 className="display small">{title}</h1>
        {lessonNote && <p className="muted">{lessonNote}</p>}
        {!!need && <p className="muted small practice-need">{practiceNeedText(need)}</p>}
      </div>
      {progress && <Hud progress={progress} />}
      <div className="lesson-bar-actions">
        {free && practiceInfo && (practiceInfo.available || practiceDates.length > 0) && <button className="secondary practice-button" disabled={working} onClick={onPractice} title={tr(currentLocale(), `Одна задача как на аттестации, ${minutesText(practiceInfo.minutes)}, без оценки`, `Un exercice comme à l’évaluation, ${minutesText(practiceInfo.minutes)}, sans note`, `تمرين زي الامتحان، ${minutesText(practiceInfo.minutes)}، بدون درجة`)}><Icon name="award" size={16} /> {uiText("Тренировочная аттестация")}</button>}
        <button className="ghost" disabled={working} onClick={() => finish(lesson.lesson, !!lesson.task && !firstReading)}>{working ? <><Spinner /> {uiText("Завершаем…")}</> : <><Icon name="flag" size={16} /> {uiText("Завершить урок")}</>}</button>
      </div>
    </div>
    {practice && practiceEnds !== null && <PracticePlate practice={practice} endsAt={practiceEnds} timeUp={timeUp} solvedAt={solvedAt} busy={working} onFinish={() => endPractice(practice)} />}
    {lesson.retake && !practice && <div className="retake-plate enter" role="status">
      <Icon name="refresh" size={18} />
      <span><b>{uiText("Повторение")}</b> · {lesson.retake.skillTitle} · {Math.min(lesson.retake.given, lesson.retake.total)} {uiText("из")} {lesson.retake.total}
        {lesson.retake.similar && <span className="retake-similar" title={uiText("Новых задач по этой теме пока нет — это та же история с другими числами")}>{uiText("похожая на решённую")}</span>}</span>
      <button className="ghost small-button" disabled={working} onClick={() => endRetake(lesson.retake!)}>{uiText("Закончить повторение")}</button>
    </div>}
    {reading && lecture && <LecturePage title={lecture.title} content={lecture.content} tasks={total || null} again={!firstReading} onContinue={closeLecture} video={videoOffer} />}
    {firstReading ? null : lesson.task
      ? <div hidden={reading}><TaskWorkspace key={`${lesson.task.id}-${practice?.id ?? "lesson"}-${!!progress?.acceleratedMode}`} task={lesson.task} llm={lesson.llm} request={request} onNext={refresh} onProgress={onProgress}
        practiceEnds={practiceRunning ? practiceEnds : null} practice={practice} flushPractice={flushPractice} onPassed={passedHere} lecture={lecture} video={practice ? undefined : videoOffer}
        list={practice ? undefined : <LessonTasks tasks={lesson.lessonTasks ?? []} current={lesson.task} solved={solvedHere} ahead={ahead.current} skill={lesson.skill?.title} progress={lesson.retake || lesson.task.hard ? undefined : skillProgress} accelerated={!!progress?.acceleratedMode} />} /></div>
      : <div className="work no-tasks enter" hidden={reading}>
        <article className={`task empty-task ${finished ? 'done' : ''}`}>
          {finished && <span className="empty-icon success"><Icon name={lesson.reason === 'COURSE_COMPLETE' ? 'award' : 'check'} size={28} /></span>}
          {lesson.reason === 'COURSE_COMPLETE' && <Burst trigger={1} />}
          <h2 className="title">{lesson.reason === 'COURSE_COMPLETE' ? uiText("Курс пройден") : finished ? uiText("Урок можно завершить") : uiText("Задача ещё не подготовлена")}</h2>
          <p className="muted">{emptyMessage}</p>
          {retryable && <button className="secondary" onClick={refresh}><Icon name="refresh" /> {uiText("Повторить")}</button>}
          {(lesson.reason === 'NO_DUE_SKILL' || lesson.reason === 'COURSE_COMPLETE') && progress && <RetakeChoices progress={progress} onRetake={onRetake} />}
        </article>
        <aside className="help"><Chat llm={lesson.llm} request={request} /></aside>
      </div>}
  </section>
}

/** The lesson's tasks beside the current one: solved, current, and how many are still ahead in this repetition. */
function LessonTasks({ tasks, current, solved, ahead, skill, progress, accelerated }: { tasks: LessonOutlineTask[]; current: Task; solved: boolean; ahead: number; skill?: string; progress?: SkillProgress; accelerated: boolean }) {
  const rows = tasks.some(t => t.id === current.id) ? tasks : [...tasks, { id: current.id, title: current.title, skillTitle: skill ?? null, passed: false, extra: false }]
  const total = accelerated ? 2 : ITERATIONS
  const completed = Math.min(progress?.completedIterations ?? 0, total)
  const [stop] = useState(completed)
  return <aside className="lesson-tasks" aria-label={tr(currentLocale(), 'Задачи урока', 'Exercices du cours', 'تمارين الدرس')}>
    {progress && <div className="lesson-route"><Route total={total} done={stop} current={stop} label={tr(currentLocale(), `Итерация ${Math.min(stop + 1, total)} из ${total}`, `Étape ${Math.min(stop + 1, total)} sur ${total}`, `المرحلة ${Math.min(stop + 1, total)} من ${total}`)} />
      <small>{tr(currentLocale(), `итерация ${Math.min(stop + 1, total)} из ${total}`, `étape ${Math.min(stop + 1, total)} sur ${total}`, `المرحلة ${Math.min(stop + 1, total)} من ${total}`)}</small></div>}
    <ol>{rows.map((task, i) => {
      const now = task.id === current.id, passed = task.passed || (now && solved)
      return <li key={task.id} className={now ? 'now' : passed ? 'passed' : ''} aria-current={now ? 'step' : undefined}>
        {task.skillTitle && task.skillTitle !== rows[i - 1]?.skillTitle && <small className="lesson-tasks-topic">{task.skillTitle}</small>}
        <span className="task-number">{i + 1}</span><span className="task-name">{task.title}</span>
        {passed ? <span className="task-mark ok"><Icon name="check" size={16} /><span className="sr-only">{tr(currentLocale(), 'решена', 'résolu', 'محلول')}</span></span> : now ? <span className="task-mark dot" aria-hidden="true" /> : null}</li>
    })}
    {Array.from({ length: ahead }, (_, i) => <li key={`ahead-${i}`} className="ahead"><span className="task-number">{rows.length + i + 1}</span><span className="task-name">{tr(currentLocale(), 'Следующая задача', 'Exercice suivant', 'التمرين الجاي')}</span><span className="task-mark"><Icon name="lock" size={15} /></span></li>)}</ol>
  </aside>
}

type ConsoleState = { run: ConsoleRun; origin: ConsoleOrigin }

/** practiceEnds — while a practice's timer runs (client clock): the hint is hidden and the assistant closed; onPassed — the task was accepted. */
const CHAT_FOLDED_KEY = 'rmzn.lessonChatFolded'
const chatFoldedStored = () => { try { return localStorage.getItem(CHAT_FOLDED_KEY) === '1' } catch { return false } }
const storeChatFolded = (folded: boolean) => { try { localStorage.setItem(CHAT_FOLDED_KEY, folded ? '1' : '0') } catch { /* private mode: lasts for this page only */ } }

function TaskWorkspace({ task, llm, request, onNext, onProgress, practiceEnds, practice, flushPractice, onPassed, lecture, list, video }: { lecture?: { title: string; content: string; onOpen: () => void }; list?: ReactNode; video?: ReactNode; task: Task; llm?: LlmStatus; request: Request; onNext: () => void; onProgress: (skills: SkillProgress[]) => void; practiceEnds?: number | null; practice?: Practice; flushPractice: React.MutableRefObject<(() => Promise<boolean>) | null>; onPassed?: () => void }) {
  const course = useCourse()
  const starter = task.starterCode || course.fallback
  // The code survives a reload or a re-login: a draft in this browser, per user and task, until the task is accepted.
  const userId = useContext(UserContext)
  const key = userId !== null ? (practice ? `${DRAFT_PREFIX}practice:${userId}:${practice.id}` : draftKey(userId, task.id)) : null
  const [draft] = useState(() => {
    const local = key ? readDraft(key) : null
    const saved = practice ? practice.draft : task.draft
    const server = saved ? { code: saved.code, savedAt: saved.updatedAt } : null
    const legacy = practice && !local && !server && userId !== null ? readDraft(draftKey(userId, task.id)) : null
    if (legacy && Date.parse(legacy.savedAt) >= Date.parse(practice!.startedAt)) return legacy
    return local && (!server || Date.parse(local.savedAt) > Date.parse(server.savedAt)) ? local : server
  })
  const [restored, setRestored] = useState(!!draft && draft.code !== starter)
  const [code, setCode] = useState(restored && draft ? draft.code : starter)
  const accepted = useRef(false)
  const latestCode = useRef(code)
  const [saveStatus, setSaveStatus] = useState<'idle' | 'saved' | 'saving' | 'error'>(draft && practice?.draft?.code !== draft.code ? 'saving' : practice?.draft ? 'saved' : 'idle')
  // The server's copy: the practice's draft, or the task's own draft that follows the student to another computer.
  const serverDraft = practice ? practice.draft : task.draft
  const savedCode = useRef(serverDraft?.code ?? starter)
  const hasServerDraft = useRef(!!serverDraft)
  const inFlight = useRef<Promise<boolean> | null>(null)
  const mounted = useRef(true)
  const flush = useCallback(async (): Promise<boolean> => {
    if (accepted.current) return true
    if (inFlight.current) { if (!await inFlight.current) return false; return latestCode.current === savedCode.current || flush() }
    if (latestCode.current === savedCode.current) { if (mounted.current) setSaveStatus(hasServerDraft.current ? 'saved' : 'idle'); return true }
    const value = latestCode.current
    if (mounted.current) setSaveStatus('saving')
    const pending = api<{ code: string; updatedAt: string }>(practice ? `/attestation-practice/${practice.id}/draft` : `/tasks/${task.id}/draft`, { method: 'PUT', body: JSON.stringify({ code: value }), keepalive: new Blob([JSON.stringify({ code: value })]).size < 60000 })
      .then(() => { savedCode.current = value; hasServerDraft.current = true; if (mounted.current) setSaveStatus('saved'); return true })
      .catch(() => { if (mounted.current) setSaveStatus('error'); return false })
    inFlight.current = pending
    const ok = await pending
    inFlight.current = null
    if (ok && latestCode.current !== savedCode.current) return flush()
    return ok
  }, [practice?.id, task.id])
  useEffect(() => {
    mounted.current = true
    if (practice) { flushPractice.current = flush; if (key && draft && !readDraft(key)) writeDraft(key, draft.code) }
    return () => { mounted.current = false; if (flushPractice.current === flush) flushPractice.current = null; void flush() }
  }, [practice?.id, flush, flushPractice])
  const updateCode = (value: string) => { latestCode.current = value; if (practice && key) writeDraft(key, value); if (practice) setSaveStatus('saving'); setCode(value) }
  useEffect(() => {
    if (accepted.current) return
    // A practice saves at once (its timer runs); a lesson task a few seconds after typing stops, to spare the server.
    const timer = setTimeout(() => { void flush() }, practice ? 700 : 3000)
    return () => clearTimeout(timer)
  }, [practice?.id, code, flush])
  useEffect(() => {
    const save = () => { if (document.visibilityState === 'hidden') void flush() }
    document.addEventListener('visibilitychange', save)
    return () => document.removeEventListener('visibilitychange', save)
  }, [practice?.id, flush])
  useEffect(() => () => {
    if (!key || accepted.current || practice) return
    if (latestCode.current === starter) dropDraft(key); else writeDraft(key, latestCode.current)
  }, [key, starter])
  useEffect(() => {
    if (!key || accepted.current || practice) return
    const timer = setTimeout(() => { if (code === starter) dropDraft(key); else writeDraft(key, code) }, 500)
    return () => clearTimeout(timer)
  }, [key, code, starter])
  const onAccepted = useCallback(() => { accepted.current = true; if (key) dropDraft(key); onPassed?.() }, [key, onPassed])
  const startOver = useCallback(() => { if (key && !practice) dropDraft(key); updateCode(starter); setRestored(false) }, [key, starter, practice])
  // The console on screen; the assistant sees the same text when the student asks about it.
  const [screen, setScreen] = useState<ConsoleState | null>(null)
  // «Разобрать с помощником»: the check says why a solution was rejected, the assistant helps to understand it.
  const [prefill, setPrefill] = useState<{ text: string; nonce: number } | undefined>()
  const [side, setSide] = useState<'lecture' | 'chat'>(lecture ? 'lecture' : 'chat')
  /** A phone shows one of the three at a time (side — which of the help's two); a wide screen shows the task, the lecture and the chat together. */
  const [pane, setPane] = useState<'task' | 'help'>('task')
  /** A wide screen: the chat folds to its heading (remembered in this browser) and the lecture takes the whole column. */
  const [chatOpen, setChatOpen] = useState(() => !chatFoldedStored())
  const toggleChat = () => setChatOpen(open => { storeChatFolded(open); return !open })
  const askAssistant = useCallback((text: string) => { setSide('chat'); setPane('help'); setChatOpen(true); storeChatFolded(false); setPrefill({ text, nonce: Date.now() }) }, [])
  const practiceRunning = practiceEnds != null
  const showSide = (value: 'lecture' | 'chat') => { setSide(value); setPane('help') }
  const lectureTab = tr(currentLocale(), 'Лекция', 'Leçon', 'المحاضرة'), chatTab = tr(currentLocale(), 'Помощник', 'Assistant', 'المساعد')
  return <div className={`work enter ${list ? '' : 'no-tasks'}`} data-pane={pane}>
    <div className="work-tabs" role="group" aria-label={uiText("Урок")}>
      <button type="button" aria-pressed={pane === 'task'} onClick={() => setPane('task')}>{uiText("Задача")}</button>
      {lecture && <button type="button" aria-pressed={pane === 'help' && side === 'lecture'} onClick={() => showSide('lecture')}>{lectureTab}</button>}
      <button type="button" aria-pressed={pane === 'help' && side === 'chat'} onClick={() => showSide('chat')}>{chatTab}</button>
    </div>
    {list}
    <TaskEditor task={task} code={code} onCodeChange={updateCode} request={request} onNext={onNext} onProgress={onProgress} console={screen} onConsole={setScreen} onAskAssistant={llm?.available && !practiceRunning ? askAssistant : undefined}
      restored={restored} onStartOver={startOver} onAccepted={onAccepted} hideHint={practiceRunning} practiceSave={practice ? { status: saveStatus, retry: () => void flush(), flush } : undefined} />
    <aside className="help" data-side={lecture ? side : 'chat'}>
      <div className="help-stack">
        {lecture ? <LecturePanel title={lecture.title} content={lecture.content} onOpenPage={lecture.onOpen} video={video} /> : video && <div className="help-video">{video}</div>}
        <div className={`help-chat ${chatOpen || !lecture ? '' : 'folded'}`}>
          <h2 className="side-title"><span>{chatTab}</span>
            {lecture && <button type="button" className="link lecture-fold" aria-expanded={chatOpen} onClick={toggleChat}>{chatOpen ? tr(currentLocale(), 'Свернуть', 'Réduire', 'اطوي') : tr(currentLocale(), 'Развернуть', 'Afficher', 'افتح')}<Icon name="down" size={16} /></button>}</h2>
          <Chat llm={llm} request={request} taskId={task.id} sourceCode={code} consoleOutput={screen ? consoleText(screen.run) : undefined} prefill={prefill} lockedUntil={practiceEnds} shown={pane === 'help' && side === 'chat' || chatOpen} /></div>
      </div>
    </aside>
  </div>
}

/** The task shown last in this page: a different one means the student moved on and the page scrolls to its title. */
let shownTask: Id | null = null

function TaskEditor({ task, code, onCodeChange, request, onNext, onProgress, console: screen, onConsole, onAskAssistant, restored, onStartOver, onAccepted, hideHint, practiceSave }: {
  task: Task; code: string; onCodeChange: (code: string) => void; request: Request; onNext: () => void; onProgress: (skills: SkillProgress[]) => void
  console: ConsoleState | null; onConsole: (console: ConsoleState | null) => void; onAskAssistant?: (text: string) => void
  /** The code came from this browser's draft; «Начать заново» goes back to the starter. onAccepted — the draft is no longer needed. */
  restored: boolean; onStartOver: () => void; onAccepted: () => void
  /** A practice's timer runs: the statement's «Подсказка» section is not shown. */
  hideHint?: boolean
  practiceSave?: { status: 'idle' | 'saved' | 'saving' | 'error'; retry: () => void; flush: () => Promise<boolean> }
}) {
  // Hard tasks read their input: the student types it here to try the program with «Запустить».
  const [stdin, setStdin] = useState('')
  const [styleCheck, setStyleCheck] = useState<{ code: string; warnings: StyleWarning[] } | null>(null)
  const [attempt, setAttempt] = useState<Attempt | null>(null); const [sending, setSending] = useState(false); const [tries, setTries] = useState(task.attempts ?? 0)
  // The code of the last failed check: sending it unchanged would only repeat the same verdict.
  const [failedCode, setFailedCode] = useState<string | null>(null); const [sameCode, setSameCode] = useState(false)
  const titleRef = useRef<HTMLHeadingElement>(null)
  // A new task after «Следующая задача» starts at its title, not where the previous one was scrolled to.
  useEffect(() => {
    if (shownTask !== null && shownTask !== task.id) { window.scrollTo({ top: 0 }); titleRef.current?.focus({ preventScroll: true }) }
    shownTask = task.id
  }, [task.id])
  const [running, setRunning] = useState(false); const [runs, setRuns] = useState(0)
  const resultRef = useRef<HTMLDivElement>(null)
  const consoleRef = useRef<HTMLElement>(null)
  const course = useCourse()
  const activity = useContext(LessonActivity)
  const editActivity = useContext(LessonEdit)
  async function submit() {
    if (failedCode !== null && code === failedCode && attempt && !attempt.passed) { setSameCode(true); resultRef.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' }); return }
    setSameCode(false)
    setSending(true)
    if (practiceSave && !await practiceSave.flush()) { setSending(false); return }
    setStyleCheck({ code, warnings: checkCodeStyle(course.id, code) })
    const result = await request(() => post<Attempt & { progress?: SkillProgress[] }>('/attempts', { taskId: task.id, sourceCode: code }))
    setSending(false); activity(!!result)
    if (!result) return
    setAttempt(result); setTries(t => result.attempt ?? t + 1); setFailedCode(result.passed ? null : code)
    if (result.passed) onAccepted()
    // A hard task reads input: a run without it shows only an input error, so its console is not shown here.
    if (result.console && !task.hard) onConsole({ run: result.console, origin: 'attempt' })
    if (result.progress) onProgress(result.progress)
  }
  /**
   * «Запустить»: runs the code as is and shows the console. Not a submission: no attempt, no credit, no «Попытка N».
   * The failed check's verdict belongs to the code as it was then; after a run of the edited code it would only confuse.
   */
  async function run() {
    setStyleCheck({ code, warnings: checkCodeStyle(course.id, code) })
    setRunning(true)
    const result = await request(() => post<{ console: ConsoleRun }>(withCourse('/run', course.id), task.hard ? { sourceCode: code, stdin } : { sourceCode: code }))
    setRunning(false); activity(!!result)
    if (!result) return
    setAttempt(null)
    onConsole({ run: result.console, origin: 'run' }); setRuns(n => n + 1)
  }
  useEffect(() => { if (runs) consoleRef.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' }) }, [runs])
  useEffect(() => { if (attempt) resultRef.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' }) }, [attempt, tries])
  const passed = !!attempt?.passed
  const mismatch = attempt ? attempt.mismatch ?? (attempt.passed ? null : parseMismatch(attempt.output)) : null
  const hints = attempt && !attempt.passed && !attempt.review && !mismatch && currentLocale() === 'ru' ? checkHints(attempt.output, course.id) : []
  const ask = () => onAskAssistant?.(tr(currentLocale(), `Мою отправку не приняли. Вот что сказала проверка:\n\n${attempt?.output ?? ''}\n\nПомоги понять, в чём ошибка, но не пиши готовое решение.`, `Ma soumission n’a pas été acceptée. Voici le résultat de la vérification :\n\n${attempt?.output ?? ''}\n\nAide-moi à comprendre l’erreur sans écrire la solution complète.`, `حلي ما اتقبل. دي نتيجة الفحص:\n\n${attempt?.output ?? ''}\n\nساعدني أفهم الخطأ بدون ما تكتب الحل كامل.`))
  const { text, expected, hint } = useMemo(() => splitStatement(withoutShownCode(task.statement, task.starterCode ?? '')), [task.statement, task.starterCode])
  const [hintOpen, setHintOpen] = useState(false)
  return <section className={`task ${passed ? 'is-passed' : ''} ${task.hard ? 'hard-task' : ''}`}>
    <div className="task-head"><h2 className="title" ref={titleRef} tabIndex={-1}>{task.title}</h2>
      {task.integrative && <span className="integ-chip" title={uiText("Тема урока вместе с тем, что ты уже прошёл, — как на аттестации")}>{uiText("Комплексная задача")}</span>}
      {hint && !hideHint && <button type="button" className="ghost small-button hint-button" aria-expanded={hintOpen} onClick={() => setHintOpen(open => !open)}>{hintOpen ? tr(currentLocale(), 'Скрыть подсказку', 'Masquer l’indice', 'أخفِ التلميح') : tr(currentLocale(), 'Подсказка', 'Indice', 'تلميح')}</button>}
    </div>
    <div className="task-text">
    {task.redo && <p className="redo-note"><Icon name="refresh" size={15} /> {uiText("Преподаватель попросил решить эту задачу заново — прежнее решение не засчитано.")}</p>}
    <Markdown>{boldStepVerbs(text)}</Markdown>
    {hintOpen && hint && !hideHint && <div className="hint-box"><Markdown>{hint}</Markdown></div>}
    {hint && hideHint && <p className="practice-hint-note"><Icon name="lock" size={14} /> {uiText("Подсказка откроется, когда выйдет время")}</p>}
    {expected && <div className="expected"><h3>{tr(currentLocale(), 'Должно получиться', 'Résultat attendu', 'المفروض يطلع')}</h3>{expected.before && <Markdown>{expected.before}</Markdown>}<pre className="output-box">{expected.output || ' '}</pre>{expected.after && <Markdown>{expected.after}</Markdown>}</div>}
    </div>
    <div className="task-work">
    {restored && !passed && <p className="draft-note" role="status"><Icon name="refresh" size={15} /><span>{practiceSave ? tr(currentLocale(), "Восстановлен твой код.", "Ton code a été restauré.", "تم استرجاع كودك.") : uiText("Восстановлен твой код.")}</span>
      <button type="button" className="ghost small-button" onClick={() => { if (window.confirm(tr(currentLocale(), "Вернуть начальный код задачи? Твой код будет удалён.", "Restaurer le code initial ? Ton code sera supprimé.", "ترجع الكود المبدئي؟ الكود الحالي حيتحذف."))) onStartOver() }}>{uiText("Начать заново")}</button></p>}
    <div className="editor-box"><CodeMirror className="code-editor" value={code} height="auto" minHeight="13rem" maxHeight="34rem" extensions={EDITOR_EXTENSIONS[course.id]} onChange={value => { setStyleCheck(null); onCodeChange(value); editActivity() }} editable={!passed && !sending} aria-label={tr(currentLocale(), `Редактор решения на ${course.title}`, `Éditeur de solution ${course.title}`, `محرر الحل بلغة ${course.title}`)} />
    {practiceSave && practiceSave.status !== 'idle' && !passed && <p className="practice-save-status muted small" role="status">{practiceSave.status === 'saving' ? tr(currentLocale(), 'Сохраняем код…', 'Enregistrement du code…', 'جاري حفظ الكود…') : practiceSave.status === 'error' ? <>{tr(currentLocale(), 'Не удалось сохранить на сервере. Проверь соединение и повтори.', 'Échec de l’enregistrement sur le serveur. Vérifie la connexion et réessaie.', 'تعذر الحفظ في الخادم. تأكد من الاتصال وحاول تاني.')} <button type="button" className="ghost small-button" onClick={practiceSave.retry}>{tr(currentLocale(), 'Повторить', 'Réessayer', 'حاول تاني')}</button></> : tr(currentLocale(), 'Код сохранён', 'Code enregistré', 'تم حفظ الكود')}</p>}
    {task.hard && !passed && <label className="stdin-field">
      <span>{uiText("Входные данные для «Запустить»")}</span>
      <textarea className="ym-record-keys" value={stdin} onChange={e => setStdin(e.target.value)} rows={3} spellCheck={false} placeholder="Например, ввод из примера в условии" />
    </label>}
    <div className="task-actions">
      {passed ? <span className="muted small">{tries > 1 ? tr(currentLocale(), `решено с ${tries}-й попытки`, `résolu à la tentative ${tries}`, `اتحل في المحاولة ${tries}`) : tr(currentLocale(), 'решено с первой попытки', 'résolu du premier coup', 'اتحل من أول محاولة')}</span>
        : <>
          <button className="ghost" disabled={sending || running || !code.trim()} onClick={run} title={uiText("Запустить программу и посмотреть вывод. Попытка не засчитывается.")}>{running ? <><Spinner /> {uiText("Запускаем…")}</> : <><Icon name="play" size={16} /> {uiText("Запустить")}</>}</button>
          <button className="primary" disabled={sending || running || !code.trim()} onClick={submit}>{sending ? <><Spinner /> {uiText("Проверяем…")}</> : <><Icon name="send" size={16} /> {uiText("Отправить на проверку")}</>}</button>
          <span className="muted small task-tries">{tries > 0 && `${tr(currentLocale(), 'попытка', 'tentative', 'المحاولة')} ${tries}`}{!practiceSave && <>{tries > 0 && ' · '}{tr(currentLocale(), 'код сохраняется сам', 'code enregistré automatiquement', 'الكود بتحفظ براهو')}</>}</span>
        </>}
    </div></div>
    <CodeStyleWarnings warnings={styleCheck?.code === code ? styleCheck.warnings : []} />
    {attempt && <div ref={resultRef} key={tries} className={`result ${passed ? 'success' : 'failed'}`} role="status">
      {passed && <Burst trigger={tries} />}
      <div className="result-head">
        <span className="result-icon"><Icon name={passed ? 'check' : 'x'} size={18} /></span>
        <b>{passed ? uiText("Решение принято!") : mismatch ? mismatchTitle(mismatch) : uiText("Пока не проходит — это нормально")}</b>
        {passed && <span className={`xp-gain ${task.hard ? 'hard' : ''}`}>+{task.hard ? XP.hardTask : XP.task} XP</span>}
        {passed ? <button className="primary" onClick={onNext}>{uiText("Следующая задача")} <Icon name="arrow" /></button>
          : <button type="button" className="link" onClick={() => setAttempt(null)}>{tr(currentLocale(), 'Скрыть', 'Masquer', 'إخفاء')}</button>}
      </div>
      {attempt.grader === 'LLM' && <p className="grader-label"><Icon name="sparkle" size={13} /> {tr(currentLocale(), "Подход проверил помощник", "Démarche vérifiée par l’assistant", "المساعد راجع الطريقة")}</p>}
      {attempt.review
        ? <ReviewVerdict review={attempt.review} />
        : mismatch
          ? <OutputCompare mismatch={mismatch} />
          : <>
            {hints.length > 0 && <ul className="check-hints">{hints.map((h, i) => <li key={i}><Icon name="target" size={15} /> {hintText(h)}</li>)}</ul>}
            {!passed && !hints.length && <p className="muted small">{uiText("Посмотри на вывод проверки ниже или спроси помощника, где искать ошибку.")}</p>}
            {attempt.output && <pre className={/^\s*\^\s*$/m.test(attempt.output) ? 'compiler-output' : undefined}>{checkText(attempt.output)}</pre>}
          </>}
      {sameCode && !passed && <p className="same-code-note" role="alert"><Icon name="refresh" size={15} /> {uiText("Код не изменился с прошлой проверки — она скажет то же самое. Исправь код по подсказке выше и отправь снова.")}</p>}
      {!passed && onAskAssistant && <button type="button" className="ghost small-button ask-assistant" onClick={ask}><Icon name="chat" size={15} /> {uiText("Разобрать с помощником")}</button>}
    </div>}
    {screen && (!passed || screen.origin === 'attempt') && <ConsolePanel ref={consoleRef} key={`${screen.origin}-${runs}-${tries}`} run={screen.run} origin={screen.origin} language={course.id} onHide={() => onConsole(null)} />}
    </div>
  </section>
}

/** Where a wrong output leaves the expected one: the first line that differs, and whether a line is missing, extra or changed. */
function firstDifference({ expected, actual }: OutputMismatch) {
  const need = expected.replace(/\n$/, '').split('\n'), got = actual ? actual.replace(/\n$/, '').split('\n') : []
  let at = 0
  while (at < need.length && at < got.length && need[at] === got[at]) at++
  const tail = (a: string[], b: string[]) => a.length === b.length && a.every((line, i) => line === b[i])
  const kind = at === need.length && at === got.length ? 'end' : tail(need.slice(at + 1), got.slice(at)) ? 'missing' : tail(need.slice(at), got.slice(at + 1)) ? 'extra' : 'changed'
  return { need, got, at, kind }
}
const mismatchTitle = (mismatch: OutputMismatch) => {
  const { need, got, at, kind } = firstDifference(mismatch)
  const short = (line: string) => line.length > 40 ? `${line.slice(0, 40)}…` : line
  if (!got.length) return tr(currentLocale(), 'Программа ничего не вывела', 'Le programme n’a rien affiché', 'البرنامج ما طبع أي حاجة')
  if (kind === 'missing' && need[at]) return tr(currentLocale(), `Не хватает строки «${short(need[at])}»`, `Il manque la ligne « ${short(need[at])} »`, `ناقص السطر «${short(need[at])}»`)
  if (kind === 'extra' && got[at]) return tr(currentLocale(), `Лишняя строка «${short(got[at])}»`, `Ligne en trop : « ${short(got[at])} »`, `سطر زائد «${short(got[at])}»`)
  if (need.length === 1 && got.length === 1 && kind !== 'end') return tr(currentLocale(), 'Вывод не совпал', 'La sortie est différente', 'الناتج ما مطابق')
  if (kind === 'end') return tr(currentLocale(), 'Отличается конец вывода', 'La fin de la sortie est différente', 'نهاية الناتج مختلفة')
  return tr(currentLocale(), `Отличается строка ${at + 1}`, `La ligne ${at + 1} est différente`, `السطر ${at + 1} مختلف`)
}

/** A wrong output next to the expected one; the first difference is marked, trailing spaces are visible. */
function OutputCompare({ mismatch }: { mismatch: OutputMismatch }) {
  const { need, got, at, kind } = firstDifference(mismatch)
  const spaces = [mismatch.expected, mismatch.actual].some(text => / +$/m.test(text))
  const show = (lines: string[], mark: boolean, tone: string) => lines.length ? lines.map((line, i) => <span key={i} className={mark && i === at ? tone : ''}>{line.replace(/ +$/, m => '·'.repeat(m.length)) || ' '}{'\n'}</span>) : tr(currentLocale(), '(пусто)', '(vide)', '(فاضي)')
  return <div className="output-compare">
    <div className="compare-grid">
      <div><small>{tr(currentLocale(), 'Ожидалось', 'Attendu', 'المتوقع')}</small><pre className="output-box">{show(need, kind !== 'extra', 'line-missing')}</pre></div>
      <div><small>{uiText("Твоя программа")}</small><pre className="output-box">{show(got, true, 'line-wrong')}</pre></div>
    </div>
    {kind === 'end' ? <p className="muted small">{mismatch.actual.endsWith('\n') ? tr(currentLocale(), 'В конце лишний перевод строки.', 'Il y a un retour à la ligne en trop à la fin.', 'في سطر جديد زائد في النهاية.') : tr(currentLocale(), 'В конце не хватает перевода строки.', 'Il manque un retour à la ligne à la fin.', 'ناقص سطر جديد في النهاية.')}</p>
      : spaces && <p className="muted small">{tr(currentLocale(), '· — пробел в конце строки.', '· — espace en fin de ligne.', '· — مسافة في نهاية السطر.')}</p>}
  </div>
}

/** The reviewer's verdict: why the solution was (not) accepted, each problem with its line and where to look. */
function ReviewVerdict({ review }: { review: Review }) {
  return <div className="review">
    {review.summary && <p className="review-summary">{review.summary}</p>}
    {review.issues.length > 0 && <ul className="review-issues">{review.issues.map((issue, i) => <li key={i}>
      {issue.line != null && <span className="review-line">{uiText("Строка")} {issue.line}</span>}
      <span className="review-problem">{issue.problem}</span>
      {issue.hint && <span className="review-hint"><Icon name="target" size={13} /> {issue.hint}</span>}
    </li>)}</ul>}
  </div>
}

type ChatState = { messages: ChatMessage[]; llm: LlmStatus; quota?: ChatQuota }

const HELP_REQUESTS = [
  ['Помоги, пожалуйста, я почти сдался!', 'Aide-moi, s’il te plaît, je suis presque prêt à abandonner !', 'ساعدني بالله، أنا قربت أستسلم!'],
  ['Не понимаю, почему не работает. С чего начать проверку?', 'Je ne comprends pas pourquoi ça ne marche pas. Par où commencer ?', 'ما فاهم ليه ما شغال. أبدأ أراجع من وين؟'],
  ['Кажется, мой код знает что-то, чего не знаю я. Подскажешь?', 'Mon code sait quelque chose que j’ignore. Un indice ?', 'شكلي الكود عارف حاجة أنا ما عارفها. تديني تلميح؟'],
  ['Моя программа и я немного запутались. Поможешь найти дорогу?', 'Mon programme et moi sommes un peu perdus. Tu nous guides ?', 'أنا وبرنامجي تهنا شوية. تورينا الطريق؟'],
  ['Кажется, ошибка играет со мной в прятки. Дай подсказку!', 'L’erreur joue à cache-cache avec moi. Un indice !', 'الخطأ شكله بلعب معاي غماية. اديني تلميح!'],
  ['Я смотрю на код, а код смотрит на меня. Что дальше?', 'Je regarde le code et il me regarde. On fait quoi ?', 'أنا بتفرج على الكود وهو بتفرج عليّ. أعمل شنو؟'],
  ['Мозг ушёл на перерыв. Поможешь с первым шагом?', 'Mon cerveau est en pause. Tu m’aides à faire le premier pas ?', 'مخي مشى استراحة. تساعدني بالخطوة الأولى؟'],
  ['Можно маленькую подсказку? Обещаю подумать сам!', 'Un petit indice ? Promis, je réfléchis moi-même !', 'ممكن تلميح صغير؟ بوعدك أفكر بنفسي!'],
] as const

/** lockedUntil — a practice's timer runs until then (client clock): the composer gives way to «Помощник откроется, когда выйдет время». */
function Chat({ llm, request, taskId, sourceCode, consoleOutput, prefill, lockedUntil, shown = true }: { shown?: boolean; llm?: LlmStatus; request: Request; taskId?: Id; sourceCode?: string; consoleOutput?: string; prefill?: { text: string; nonce: number }; lockedUntil?: number | null }) {
  const [messages, setMessages] = useState<ChatMessage[]>([]); const [text, setText] = useState(''); const [status, setStatus] = useState<LlmStatus | undefined>(llm); const [sending, setSending] = useState(false)
  /** The server still holds the assistant for a practice (its clock is ahead of this one): its message, the question stays in the box. */
  const [held, setHeld] = useState('')
  const composer = useRef<HTMLTextAreaElement>(null)
  const previousHelpRequest = useRef<number | null>(null)
  // A question prepared from a rejected check; the student can edit it before sending.
  useEffect(() => { if (prefill) { setText(prefill.text); composer.current?.focus() } }, [prefill])
  const listRef = useRef<HTMLDivElement>(null)
  const course = useCourse()
  const activity = useContext(LessonActivity)
  const [quota, setQuota] = useState<ChatQuota | undefined>()
  const sync = useCallback(async () => {
    const value = await request(() => api<ChatState>(withCourse('/chat', course.id)))
    if (value) { setMessages(value.messages); setStatus(value.llm); setQuota(value.quota) }
    return value
  }, [request, course.id])
  useEffect(() => { sync() }, [sync])
  // When the limit is reached, check again as soon as the oldest counted message leaves the window.
  useEffect(() => {
    if (!quota?.retryAfterSeconds) return
    const timer = setTimeout(() => { sync() }, Math.min(quota.retryAfterSeconds, 3600) * 1000 + 1000)
    return () => clearTimeout(timer)
  }, [quota?.retryAfterSeconds, sync])
  useEffect(() => { const list = listRef.current; if (list) list.scrollTo({ top: list.scrollHeight, behavior: 'smooth' }) }, [messages, sending, shown])
  async function send(content: string, fromComposer: boolean) {
    content = content.trim(); if (!content || sending || !status?.available || quota?.retryAfterSeconds || lockedUntil != null) return
    const localId = `local-${Date.now()}`
    const matchesQuestion = (m: ChatMessage) => m.role === 'STUDENT' && m.content === content
    const previousCount = messages.filter(matchesQuestion).length
    setSending(true)
    setMessages(m => [...m, { id: localId, role: 'STUDENT', content, createdAt: new Date().toISOString() }]); if (fromComposer) setText('')
    const body = taskId !== undefined ? { content, taskId, sourceCode, consoleOutput } : { content }
    const hold = { message: '' }
    const result = await request(() => post<{ message: ChatMessage; llm?: LlmStatus; quota?: ChatQuota }>(withCourse('/chat', course.id), body)
      .catch(e => { if (e instanceof ApiError && e.code === 'PRACTICE_RUNNING') { hold.message = e.message; return undefined } throw e }))
    activity(!!result || !!hold.message)
    setHeld(hold.message)
    if (hold.message) {
      // Not stored: the question goes back to the box, to send once the time is up.
      setMessages(m => m.filter(x => x.id !== localId)); if (fromComposer) setText(t => t || content)
    } else if (result) {
      setMessages(m => [...m, result.message]); if (result.llm) setStatus(result.llm); if (result.quota) setQuota(result.quota)
    } else {
      // The server may or may not have stored the question; resync and give the text back if it was lost.
      const synced = await sync()
      const stored = synced && synced.messages.filter(matchesQuestion).length > previousCount
      if (!stored) { setMessages(m => m.filter(x => x.id !== localId)); if (fromComposer) setText(t => t || content) }
    }
    setSending(false)
  }
  const onKeyDown = (e: KeyboardEvent<HTMLTextAreaElement>) => { if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) { e.preventDefault(); send(text, true) } }
  const unavailable = status && !status.available ? humanize(status.reason) || tr(currentLocale(), "Помощник временно недоступен.", "L’assistant est temporairement indisponible.", "المساعد غير متاح مؤقتاً.") : ''
  const limited = !!quota?.retryAfterSeconds
  const dayLimited = limited && quota!.dayLimit > 0 && quota!.dayUsed >= quota!.dayLimit
  // Up to `burst` messages in a row, then one per interval; the hourly limit stays a cap on top (backend README).
  const burst = quota?.burst ?? 3, intervalMinutes = Math.round((quota?.intervalSeconds ?? 0) / 60) || 1
  const hourCapped = limited && quota!.hourLimit > 0 && quota!.hourUsed >= quota!.hourLimit
  const nextAt = useMemo(() => quota?.retryAfterSeconds ? Date.now() + quota.retryAfterSeconds * 1000 : null, [quota])
  const locked = lockedUntil != null
  function askForHelp() {
    const previous = previousHelpRequest.current
    let index = Math.floor(Math.random() * (previous === null ? HELP_REQUESTS.length : HELP_REQUESTS.length - 1))
    if (previous !== null && index >= previous) index++
    previousHelpRequest.current = index
    const [ru, fr, ar] = HELP_REQUESTS[index]
    send(tr(currentLocale(), ru, fr, ar), false)
  }
  return <section className="chat" aria-label={uiText("Учебный помощник")}>
    <div className="chat-head">
      <div><small className={`presence ${unavailable || locked ? 'off' : 'on'}`}>{unavailable ? uiText("Недоступен") : locked ? uiText("Закрыт до конца времени") : uiText("На связи")}{taskId !== undefined && !unavailable && !locked && <span className="muted"> · {tr(currentLocale(), 'видит твой код', 'voit ton code', 'شايف كودك')}</span>}</small></div>
    </div>
    <div className="messages" ref={listRef} aria-live="polite">
      {messages.length ? messages.map(m => <div key={m.id} className={`message ${m.role.toLowerCase()}`}><Markdown>{m.content}</Markdown><small>{m.role === 'STUDENT' ? uiText("Ты") : uiText("Помощник")} · {fmt(m.createdAt)}</small></div>)
        : <div className="chat-empty"><Icon name="chat" size={22} /><p>{uiText("Помощник подскажет ход мысли, а не готовый ответ. Спроси, что непонятно в условии или почему код не работает.")}</p></div>}
      {sending && <div className="message assistant typing" aria-label={uiText("Помощник думает")}><span /><span /><span /></div>}
    </div>
    {unavailable ? <p className="muted small chat-off">{unavailable}</p>
      : locked ? <p className="chat-off practice-lock"><Icon name="lock" size={15} /><span>{uiText("Помощник откроется, когда выйдет время — через")} <PracticeClock endsAt={lockedUntil} /></span></p>
      : <form onSubmit={e => { e.preventDefault(); send(text, true) }} className="composer">
      {taskId !== undefined && <button type="button" className="ghost small-button" disabled={sending || limited || !status?.available} onClick={askForHelp}><Icon name="sparkle" size={15} /> {tr(currentLocale(), 'Попросить помощь', 'Demander de l’aide', 'أطلب مساعدة')}</button>}
      <div className="composer-row">
        <textarea className="ym-record-keys" ref={composer} value={text} onChange={e => setText(e.target.value)} onKeyDown={onKeyDown} placeholder={dayLimited ? tr(currentLocale(), 'Лимит сообщений исчерпан', 'Limite de messages atteinte', 'وصلت حد الرسائل') : limited ? tr(currentLocale(), 'Следующее сообщение — чуть позже', 'Prochain message un peu plus tard', 'الرسالة الجاية بعد شوية') : tr(currentLocale(), 'Опиши, где возникло затруднение…', 'Décris ce qui te pose problème…', 'اشرح وين واجهتك الصعوبة…')} aria-label={tr(currentLocale(), 'Твой вопрос учебному помощнику', 'Ta question à l’assistant', 'سؤالك للمساعد')} rows={2} disabled={limited} />
        <button className="primary icon-only" disabled={sending || !text.trim() || limited} aria-label={uiText("Отправить")} title={uiText("Отправить (Ctrl+Enter)")}>{sending ? <Spinner /> : <Icon name="send" />}</button>
      </div>
      {held ? <p className="quota-note limited" role="status">{held}</p>
        : dayLimited ? <p className="quota-note limited">{uiText("Лимит сообщений помощнику исчерпан. Снова можно через")} {Math.max(1, Math.ceil(quota!.retryAfterSeconds / 60))} {uiText("мин. — а пока перечитай объяснение или спроси преподавателя.")}</p>
        : limited && nextAt !== null ? <p className="quota-note" role="status">{tr(currentLocale(), 'Следующее сообщение — через', 'Prochain message dans', 'الرسالة الجاية بعد')} <ChatWait until={nextAt} /> · {hourCapped
          ? tr(currentLocale(), `лимит — ${quota!.hourLimit} в час`, `limite : ${quota!.hourLimit} par heure`, `الحد ${quota!.hourLimit} في الساعة`)
          : tr(currentLocale(), `подряд можно ${burst}, потом раз в ${intervalMinutes} мин.`, `${burst} d’affilée, puis un toutes les ${intervalMinutes} min`, `${burst} ورا بعض، وبعدها رسالة كل ${intervalMinutes} دقيقة`)}</p>
        : quota && quota.intervalSeconds > 0 && quota.left !== undefined && quota.left < burst && <p className="quota-note" role="status">{tr(currentLocale(),
          `Подряд можно ещё ${quota.left} ${plural(quota.left, 'сообщение', 'сообщения', 'сообщений')}, потом пауза ${intervalMinutes} мин.`,
          `Encore ${quota.left} message(s) d’affilée, puis une pause de ${intervalMinutes} min`, `باقي ${quota.left} رسالة ورا بعض، وبعدها استراحة ${intervalMinutes} دقيقة`)}</p>}
    </form>}
  </section>
}

/** The student's tabs; on a phone the short titles. */
type StudentTab = 'lesson' | 'topics' | 'grades' | 'achievements'
const STUDENT_TABS: { id: StudentTab; title: string; short: string }[] = [
  { id: 'lesson', title: 'Урок', short: 'Урок' },
  { id: 'topics', title: 'Темы', short: 'Темы' },
  { id: 'grades', title: 'Оценки и план', short: 'Оценки' },
  { id: 'achievements', title: 'Достижения', short: 'Награды' },
]

const TOPIC_FILTERS: { id: 'todo' | 'confirmed' | 'mastered' | 'all'; label: string; match: (state: SkillState) => boolean }[] = [
  { id: 'todo', label: 'Нужна практика', match: state => state === 'gap' || state === 'started' || state === 'new' },
  { id: 'confirmed', label: 'Подтверждено диагностикой', match: state => state === 'confirmed' },
  { id: 'mastered', label: 'Освоено практикой', match: state => state === 'mastered' },
  { id: 'all', label: 'Все', match: () => true },
]

/** lessonOpen — a lesson of this course is open; ongoing — what that lesson runs now besides its own tasks. */
type Ongoing = 'practice' | 'retake' | null
function TopicsView({ progress, onModeChange, modeBusy, onRetake, lessonOpen, ongoing, practiceDates, onPractice }: { progress: Progress | null; onModeChange: (enabled: boolean) => void; modeBusy: boolean; onRetake: (skillCode: string) => void; lessonOpen: boolean; ongoing: Ongoing; practiceDates: string[]; onPractice: () => void }) {
  const [filter, setFilter] = useState<(typeof TOPIC_FILTERS)[number]['id']>('todo')
  if (!progress) return <section><h1 className="display small">{uiText("Темы")}</h1><div className="sk sk-card" /></section>
  const level = experience(progress)
  const counts = Object.fromEntries(TOPIC_FILTERS.map(f => [f.id, progress.skills.filter(skill => f.match(skillState(skill))).length]))
  // Nothing left to practise (every topic closed): open on «Все» instead of an empty list that hides «Повторить».
  const active = TOPIC_FILTERS.find(f => f.id === (filter === 'todo' && !counts.todo ? 'all' : filter))!
  const skills = progress.skills.filter(skill => active.match(skillState(skill)))
  const blocks = [...new Set(skills.map(skill => skill.blockNo ?? 0))].map(no => ({ no, shown: skills.filter(s => (s.blockNo ?? 0) === no), all: progress.skills.filter(s => (s.blockNo ?? 0) === no) }))
  const working = progress.skills.filter(skill => skillState(skill) === 'started').sort((a, b) => (a.dueIn ?? 0) - (b.dueIn ?? 0))
  const when = (n: number) => n === 0 ? lessonOpen ? tr(currentLocale(), 'Сейчас', 'Maintenant', 'هسع') : tr(currentLocale(), 'Следующий урок', 'Prochain cours', 'الدرس الجاي')
    : n === 1 ? tr(currentLocale(), 'Через урок', 'Dans un cours', 'بعد درس') : tr(currentLocale(), `Через ${n} ${plural(n, 'урок', 'урока', 'уроков')}`, `Dans ${n} cours`, `بعد ${n} دروس`)
  const open = progress.session?.date ? <StudentSessionCard session={progress.session} /> : null
  return <section className="progress-page">
    <h1 className="display small">{uiText("Темы")}</h1>
    <dl className="facts">
      <div><dt>{tr(currentLocale(), 'закрыто тем', 'notions terminées', 'موضوع مكتمل')}</dt><dd>{level.closed} {tr(currentLocale(), 'из', 'sur', 'من')} {level.topics}</dd></div>
      <div><dt>{tr(currentLocale(), 'освоено практикой', 'acquises par la pratique', 'مكتمل بالتدريب')}</dt><dd>{level.mastered}</dd></div>
      <div><dt>{tr(currentLocale(), 'подтвердила диагностика', 'validées par le diagnostic', 'أكدها التشخيص')}</dt><dd>{level.confirmed}</dd></div>
      <div><dt>{tr(currentLocale(), 'решено задач', 'exercices résolus', 'تمرين محلول')}</dt><dd>{level.solved}</dd></div>
      <div><dt>{level.diagnosticXp ? tr(currentLocale(), `опыт, ${level.diagnosticXp} за диагностику`, `expérience, dont ${level.diagnosticXp} du diagnostic`, `خبرة، ${level.diagnosticXp} من التشخيص`) : tr(currentLocale(), 'опыт', 'expérience', 'خبرة')}</dt><dd>{level.xp} XP</dd></div>
    </dl>
    <div className={`topics-layout ${open || progress.attestationPractice ? '' : 'single'}`}>
      <div className="topics-main">
        {working.length > 0 && <>
          <h2 className="title">{tr(currentLocale(), 'Сейчас в работе', 'En cours', 'شغال عليها')}</h2>
          <table className="rows"><tbody>{working.map(skill => <tr key={skill.skillCode}>
            <td className="topic-when">{skill.dueIn != null && <b>{when(skill.dueIn)}</b>}</td><td><b>{skill.title}</b></td>
            <td><TopicRoute skill={skill} accelerated={!!progress.acceleratedMode} /></td>
            <td className="end muted small tabular">{tr(currentLocale(), `задачи ${skill.iterationSuccesses} из ${iterationTasks(skill.completedIterations, progress.acceleratedMode)}`, `exercices ${skill.iterationSuccesses} sur ${iterationTasks(skill.completedIterations, progress.acceleratedMode)}`, `التمارين ${skill.iterationSuccesses} من ${iterationTasks(skill.completedIterations, progress.acceleratedMode)}`)}</td>
          </tr>)}</tbody></table>
        </>}
        <div className="topics-tools">
          <div className="topic-filters" role="tablist" aria-label={uiText("Темы")}>{TOPIC_FILTERS.map(f => <button key={f.id} role="tab" aria-selected={f.id === active.id} className={f.id === active.id ? 'active' : ''} onClick={() => setFilter(f.id)}>
            {uiText(f.label)}<span className="tabular">{counts[f.id]}</span></button>)}</div>
        </div>
        {skills.some(skillClosed) && <RetakeLagHint progress={progress} />}
        {!skills.length && <p className="muted">{filter === 'todo' ? uiText("Все темы закрыты — практикой или диагностикой. Отличная работа!") : filter === 'confirmed' ? uiText("Диагностика пока не подтвердила ни одной темы.") : tr(currentLocale(), 'Пока ни одна тема не освоена полностью: для этого нужно завершить все повторения на разных уроках.', 'Aucune notion n’est encore entièrement maîtrisée : termine toutes les étapes dans des cours différents.', 'لسه ما أتقنت أي موضوع بالكامل: لازم تكمل كل المراحل في دروس مختلفة.')}</p>}
        {blocks.map(block => <section key={block.no} className="topic-block">
          <h2 className="topic-block-head">{tr(currentLocale(), `Блок ${block.no}`, `Bloc ${block.no}`, `القسم ${block.no}`)}<small className="muted">{tr(currentLocale(), `${block.all.filter(skillClosed).length} из ${block.all.length} закрыто`, `${block.all.filter(skillClosed).length} sur ${block.all.length} terminées`, `${block.all.filter(skillClosed).length} من ${block.all.length} مكتمل`)}</small></h2>
          {block.shown.map(skill => <TopicRow key={skill.skillCode} skill={skill} accelerated={!!progress.acceleratedMode} retake={progress.retakes?.find(r => r.skillCode === skill.skillCode)} lag={lagOf(progress)} onRetake={onRetake} practiceOpen={ongoing === 'practice'} />)}
        </section>)}
      </div>
      <aside className="topics-side">
        {open}
        <PracticeCard info={progress.attestationPractice} dates={practiceDates} lessonOpen={lessonOpen} ongoing={ongoing} onStart={onPractice} />
        <section className="card accelerated-mode">
          <div><b>{tr(currentLocale(), 'Ускоренный режим', 'Mode accéléré', 'الوضع السريع')}</b>
            <p className="muted small">{tr(currentLocale(), 'Тема повторяется два раза по одной задаче вместо трёх раз (3, 2 и 1 задача). Действует сразу; закрытые темы остаются закрытыми.', 'Deux étapes d’un exercice au lieu de trois étapes (3, 2 et 1 exercice). Le changement prend effet immédiatement ; les notions terminées restent terminées.', 'مرحلتان، في كل واحدة تمرين واحد، بدل ثلاث مراحل (3 و2 و1 تمرين). التغيير بيسري فوراً، والمواضيع المكتملة بتبقى مكتملة.')}</p></div>
          <button type="button" className={`switch ${progress.acceleratedMode ? 'on' : ''}`} role="switch" aria-checked={!!progress.acceleratedMode} aria-label={tr(currentLocale(), 'Ускоренный режим', 'Mode accéléré', 'الوضع السريع')} disabled={modeBusy} onClick={() => onModeChange(!progress.acceleratedMode)}><span /></button>
        </section>
      </aside>
    </div>
  </section>
}

/** The topic's repetitions as stops; the one under way is marked. */
function TopicRoute({ skill, accelerated }: { skill: SkillProgress; accelerated: boolean }) {
  const total = accelerated ? 2 : ITERATIONS, done = skill.mastered ? total : Math.min(skill.completedIterations, total)
  return <Route total={total} done={done} current={skillState(skill) === 'started' ? done : null} label={tr(currentLocale(), `Повторения: ${done} из ${total}`, `Étapes : ${done} sur ${total}`, `المراحل: ${done} من ${total}`)} />
}

/** «Оценки и план»: answers at the board and attestations, then the pace to the session. Grades reload each time the tab opens. */
function GradesView({ progress, visible }: { progress: Progress | null; visible: boolean }) {
  const course = useCourse()
  return <section className="progress-page">
    <h1 className="display small">{uiText("Оценки и план")}</h1>
    <StudentBoardGrades language={course.id} visible={visible} />
    {!progress ? <div className="sk sk-card" /> : progress.session && <StudentSessionCard session={progress.session} />}
  </section>
}

function AchievementsView({ progress, otherProgress }: { progress: Progress | null; otherProgress: Partial<Record<CourseLanguage, Progress>> }) {
  const course = useCourse()
  const list = useMemo(() => progress ? achievements(progress, course.id) : [], [progress, course.id])
  const shared = useMemo(() => progress ? commonAchievements({ ...otherProgress, [course.id]: progress }) : [], [progress, otherProgress, course.id])
  if (!progress) return <section><h1 className="display small">{uiText("Достижения")}</h1><div className="sk sk-card" /></section>
  return <section className="progress-page">
    <h1 className="display small">{uiText("Достижения")}</h1>
    <div className="awards-head">
      <Hud progress={progress} />
      <ol className="week" aria-label={tr(currentLocale(), 'Последние 7 дней', 'Les 7 derniers jours', 'آخر 7 أيام')}>{streak(progress.activity).week.map((day, i) => <li key={i} className={`${day.active ? 'done' : ''} ${day.today ? 'today' : ''}`}><i aria-hidden="true" />{day.label}<span className="sr-only">{day.active ? tr(currentLocale(), ': есть решённая задача', ' : un exercice résolu', ': في تمرين محلول') : ''}</span></li>)}</ol>
    </div>
    <h2 className="section-title">{uiText("Курс")} {course.title}<span className="muted">{unlocked(list)} {uiText("из")} {list.length}</span></h2>
    <AchievementGrid items={list} />
    <h2 className="section-title">{uiText("Общие — для обоих курсов")}<span className="muted">{unlocked(shared)} {uiText("из")} {shared.length}</span></h2>
    <AchievementGrid items={shared} />
  </section>
}

/** Practice progress and the diagnostic result side by side; a confirmed topic is never drawn as practiced. */
function TopicRow({ skill, accelerated, retake, lag, onRetake, practiceOpen }: { skill: SkillProgress; accelerated: boolean; retake?: RetakeHistory; lag: number; onRetake: (skillCode: string) => void; practiceOpen?: boolean }) {
  const state = skillState(skill)
  const diagnostic = skill.diagnosticTotal ? `${skill.diagnosticCorrect ?? 0}/${skill.diagnosticTotal}` : null
  return <div className={`skill-row ${state}`}>
    <span className="skill-name">{skill.title}</span>
    {state === 'confirmed'
      ? <span className="confirmed-note muted small">{tr(currentLocale(), 'практика не нужна', 'pas besoin de pratique', 'ما محتاج تدريب')}</span>
      : <TopicRoute skill={skill} accelerated={accelerated} />}
    <small className="tabular topic-meta">
      <span className={`topic-state ${state}`}>{state === 'mastered' ? <><Icon name="check" size={14} /> {uiText("Освоено практикой")}</> : state === 'confirmed' ? <><Icon name="check" size={14} /> {uiText("Подтверждено диагностикой")}</> : state === 'started' ? tr(currentLocale(), `в работе · задачи ${skill.iterationSuccesses} из ${iterationTasks(skill.completedIterations, accelerated)}`, `en cours · exercices ${skill.iterationSuccesses} sur ${iterationTasks(skill.completedIterations, accelerated)}`, `شغال · التمارين ${skill.iterationSuccesses} من ${iterationTasks(skill.completedIterations, accelerated)}`) : tr(currentLocale(), 'не начата', 'pas commencée', 'لسه ما بدأت')}</span>
      {diagnostic && <span className={`diag-chip ${skill.confirmedByDiagnostic ? 'ok' : 'gap'}`} title={uiText("Результат первичной диагностики по теме")}>{uiText("диагностика")} {diagnostic}</span>}
      {retake && <span className="retake-meta">{retakeTimes(retake)}</span>}
      {skillClosed(skill) && <button className="secondary retake-button" disabled={practiceOpen} onClick={() => onRetake(skill.skillCode)} title={practiceOpen ? uiText("Повторить тему можно после тренировочной аттестации") : lag > 0 ? lagText(lag) : uiText("Три задачи по теме: от простой к сложной. На освоение темы не влияет.")}><Icon name="refresh" size={14} /> {uiText("Повторить")}</button>}
    </small>
  </div>
}

/** The plan line's lag of the student (positive — topics behind), 0 without a plan. */
const lagOf = (progress: Progress) => Math.max(0, progress.session?.lag ?? 0)
const lagText = (lag: number) => tr(currentLocale(), `Ты отстаёшь от плана на ${lag} ${plural(lag, 'тему', 'темы', 'тем')} — сначала лучше пройти новые.`, `Tu as ${lag} notions de retard sur le plan : mieux vaut d’abord étudier les nouvelles.`, `إنت متأخر ${lag} موضوع عن الخطة — الأحسن تبدأ بالموضوعات الجديدة.`)
function plural(n: number, one: string, few: string, many: string) { const m10 = n % 10, m100 = n % 100; return m10 === 1 && m100 !== 11 ? one : m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14) ? few : many }
const retakeTimes = (r: RetakeHistory) => tr(currentLocale(), `Повторено ${r.times} ${plural(r.times, 'раз', 'раза', 'раз')} · последний раз ${parseDate(r.lastAt).toLocaleDateString('ru-RU', { day: 'numeric', month: 'long' })}`, `Révisé ${r.times} fois · dernière fois le ${parseDate(r.lastAt).toLocaleDateString(currentLocale(), { day: 'numeric', month: 'long' })}`, `اتراجع ${r.times} مرة · آخر مرة ${parseDate(r.lastAt).toLocaleDateString(currentLocale(), { day: 'numeric', month: 'long' })}`)
const retakeToast = (r: Retake) => ({ tone: r.passed > 0 ? 'reward' as const : 'info' as const, icon: 'refresh' as const, title: tr(currentLocale(), `Повторение закончено: решено ${r.passed} из ${r.total}`, `Révision terminée : ${r.passed} sur ${r.total} réussis`, `المراجعة خلصت: اتحل ${r.passed} من ${r.total}`), text: r.skillTitle })

/** A soft hint for a student behind the plan line: re-takes are allowed, new topics come first. */
function RetakeLagHint({ progress }: { progress: Progress }) {
  const lag = lagOf(progress)
  return lag > 0 ? <p className="retake-hint"><Icon name="clock" size={15} /> {lagText(lag)} {uiText("Повторить пройденную тему можно в любой момент.")}</p> : null
}

/** Closed topics to re-take when the lesson has nothing due: the ones re-taken least recently (never first) on top. */
function RetakeChoices({ progress, onRetake }: { progress: Progress; onRetake: (skillCode: string) => void }) {
  const [all, setAll] = useState(false)
  const last = (code: string) => progress.retakes?.find(r => r.skillCode === code)?.lastAt ?? ''
  const closed = progress.skills.filter(skillClosed).sort((a, b) => last(a.skillCode).localeCompare(last(b.skillCode)))
  if (!closed.length) return null
  const shown = all ? closed : closed.slice(0, 5)
  return <div className="retake-choices">
    <h3 className="card-title">{uiText("Повторить пройденную тему")}</h3>
    <RetakeLagHint progress={progress} />
    <ul>{shown.map(s => {
      const r = progress.retakes?.find(x => x.skillCode === s.skillCode)
      return <li key={s.skillCode}><span>{s.title}{r && <small className="muted"> · {retakeTimes(r)}</small>}</span>
        <button className="secondary retake-button" onClick={() => onRetake(s.skillCode)}><Icon name="refresh" size={14} /> {uiText("Повторить")}</button></li>
    })}</ul>
    {closed.length > shown.length && <button className="ghost small-button" onClick={() => setAll(true)}>{uiText("Показать все (")}{closed.length})</button>}
  </div>
}

// ───────── «Тренировочная аттестация»: one attestation-sized task, a timer, no grade, no effect on progress ─────────

/** True once the moment `at` (client clock) has passed; re-renders once, at that moment. null — no moment. */
function usePassed(at: number | null) {
  const [passed, setPassed] = useState(() => at !== null && Date.now() >= at)
  useEffect(() => {
    if (at === null) { setPassed(false); return }
    const left = at - Date.now()
    setPassed(left <= 0)
    if (left <= 0) return
    const timer = setTimeout(() => setPassed(true), left)
    // A hidden tab throttles timers: coming back checks at once.
    const onWake = () => { if (Date.now() >= at) setPassed(true) }
    document.addEventListener('visibilitychange', onWake); window.addEventListener('focus', onWake)
    return () => { clearTimeout(timer); document.removeEventListener('visibilitychange', onWake); window.removeEventListener('focus', onWake) }
  }, [at])
  return passed
}

const practiceNeedText = (n: number) => tr(currentLocale(), `Тренировочная аттестация откроется, когда пройдёшь ещё ${n} ${plural(n, 'тему', 'темы', 'тем')} по порядку`, `L’évaluation blanche sera accessible après ${n} notions supplémentaires suivies dans l’ordre`, `الامتحان التدريبي بيفتح بعد ما تكمل ${n} موضوع إضافي بالترتيب`)
const practiceTopics = (p: { levelTopics: number | null }) => tr(currentLocale(), `темы 1–${p.levelTopics}`, `notions 1–${p.levelTopics}`, `الموضوعات 1–${p.levelTopics}`)
/** «6 мин 12 с», «42 с». */
const durationText = (seconds: number) => { const m = Math.floor(seconds / 60), s = Math.round(seconds % 60); return m ? tr(currentLocale(), `${m} мин ${s} с`, `${m} min ${s} s`, `${m} دقيقة ${s} ثانية`) : tr(currentLocale(), `${s} с`, `${s} s`, `${s} ثانية`) }
const practiceToast = (p: Practice) => {
  const text = tr(currentLocale(), `Тренировочная аттестация · ${practiceTopics(p)}`, `Évaluation blanche · ${practiceTopics(p)}`, `امتحان تدريبي · ${practiceTopics(p)}`)
  return p.result === 'IN_TIME' ? { tone: 'reward' as const, icon: 'award' as const, title: tr(currentLocale(), `Решено${p.seconds != null ? ` за ${durationText(p.seconds)}` : ''} — уложился в ${minutesText(p.minutes)}`, `Résolu${p.seconds != null ? ` en ${durationText(p.seconds)}` : ''} — dans la limite de ${minutesText(p.minutes)}`, `اتحل${p.seconds != null ? ` خلال ${durationText(p.seconds)}` : ''} — في الزمن المحدد ${minutesText(p.minutes)}`), text }
    : p.result === 'LATE' ? { tone: 'info' as const, icon: 'clock' as const, title: tr(currentLocale(), `Решено после времени${p.seconds != null ? `: ${Math.ceil(p.seconds / 60)} мин` : ''}`, `Résolu après le délai${p.seconds != null ? ` : ${Math.ceil(p.seconds / 60)} min` : ''}`, `اتحل بعد الزمن${p.seconds != null ? `: ${Math.ceil(p.seconds / 60)} دقيقة` : ''}`), text }
      : { tone: 'info' as const, icon: 'flag' as const, title: tr(currentLocale(), "Тренировка завершена без решения", "Entraînement terminé sans solution", "التدريب انتهى بدون حل"), text }
}

/** «07:32» counting down to `endsAt` (client clock); red in the last minute. */
/** Time left until the next assistant message, m:ss. */
function ChatWait({ until }: { until: number }) {
  return <b className="tabular" role="timer" aria-live="off">{clock(until - useNow(500))}</b>
}

function PracticeClock({ endsAt }: { endsAt: number }) {
  const left = endsAt - useNow(250)
  return <b className={`practice-clock tabular ${left < 60_000 ? 'low' : ''}`} role="timer" aria-live="off">{clock(left).padStart(5, '0')}</b>
}

/** Over the practice's task, like the re-take plate: the topics and the time left; after the deadline «Время вышло»; once solved — the time it took. */
function PracticePlate({ practice, endsAt, timeUp, solvedAt, busy, onFinish }: { practice: Practice; endsAt: number; timeUp: boolean; solvedAt: number | null; busy: boolean; onFinish: () => void }) {
  const elapsed = solvedAt === null ? 0 : practice.minutes * 60_000 - (endsAt - solvedAt)
  return <div className={`retake-plate practice-plate enter ${solvedAt !== null ? 'solved' : timeUp ? 'over' : ''}`}>
    <Icon name={solvedAt !== null ? 'check' : 'clock'} size={18} />
    <span><b>{uiText("Тренировочная аттестация")}</b> · {practiceTopics(practice)} · {minutesText(practice.minutes)} · {solvedAt !== null ? <>{uiText("решено за")} <b className="tabular">{clock(elapsed)}</b></>
      : timeUp ? <span role="status"><b>{uiText("Время вышло")}</b> {uiText("— можно дорешать, помощник открыт")}</span>
        : <>{uiText("осталось")} <PracticeClock endsAt={endsAt} /></>}</span>
    {solvedAt === null && <button className="ghost small-button" disabled={busy} onClick={onFinish}>{uiText("Завершить")}</button>}
  </div>
}

/** Before the start: what the practice is; Esc or a click outside cancels. */
/** A practice variant in the list: «Зачёт» or its date («14 декабря 2026 г.»). */
function practiceVariantTitle(id: string) {
  return id === 'zachet' ? tr(currentLocale(), "Зачёт — все темы", "Examen final — toutes les notions", "الامتحان النهائي — كل المواضيع")
    : new Date(`${id}T12:00:00`).toLocaleDateString(currentLocale(), { day: "numeric", month: "long", year: "numeric" })
}

function PracticeDialog({ info, dates, busy, onStart, onCancel }: { info: AttestationPractice; dates: string[]; busy: boolean; onStart: (date: string) => void; onCancel: () => void }) {
  const [date, setDate] = useState(info.available ? '' : dates[0] ?? '')
  const startRef = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    startRef.current?.focus()
    const onKey = (e: globalThis.KeyboardEvent) => { if (e.key === 'Escape') onCancel() }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onCancel])
  return <div className="board-call-backdrop" onClick={busy ? undefined : onCancel}>
    <div className="board-call practice-dialog" role="dialog" aria-modal="true" aria-labelledby="practice-dialog-title" onClick={e => e.stopPropagation()}>
      <span className="board-call-icon"><Icon name="award" size={30} /></span>
      <h2 id="practice-dialog-title" className="display small">{uiText("Тренировочная аттестация")}</h2>
      <p>{uiText("Одна задача как на аттестации:")} {date === 'zachet' ? tr(currentLocale(), "зачёт по всем темам курса", "examen final sur toutes les notions du cours", "الامتحان النهائي على كل مواضيع الكورس") : date ? tr(currentLocale(), "вариант на выбранную дату", "version pour la date choisie", "نسخة التاريخ المختار") : <>{practiceTopics(info)} {uiText("(до «")}{info.levelTitle}»)</>}. {minutesText(info.minutes)}{uiText(", помощник закрыт до конца времени. Оценки нет, на прогресс не влияет — можно бросить в любой момент.")}</p>
      {dates.length > 0 && <label className="practice-date"><span>{tr(currentLocale(), "Вариант аттестации", "Version de l’évaluation", "نسخة الامتحان")}</span><select value={date} disabled={busy} onChange={e => setDate(e.target.value)}>{info.available && <option value="">{tr(currentLocale(), "По пройденным темам", "Selon les notions étudiées", "حسب المواضيع المدروسة")}</option>}{dates.map(d => <option key={d} value={d}>{practiceVariantTitle(d)}</option>)}</select></label>}
      <div className="board-confirm-actions">
        <button type="button" className="ghost big" disabled={busy} onClick={onCancel}>{uiText("Отмена")}</button>
        <button type="button" ref={startRef} className="primary big" disabled={busy} onClick={() => onStart(date)}>{busy ? <><Spinner /> {uiText("Начинаем…")}</> : <>{uiText("Начать")} <Icon name="arrow" /></>}</button>
      </div>
    </div>
  </div>
}

/** «Темы»: the start (or what is left before it opens) and the student's own attempts. Nothing when the course has no pool. */
function PracticeCard({ info, dates, lessonOpen, ongoing, onStart }: { info?: AttestationPractice; dates: string[]; lessonOpen: boolean; ongoing: Ongoing; onStart: () => void }) {
  if (!info || (!info.available && !dates.length && info.needTopics == null && !info.history.length)) return null
  const note = !info.available && !dates.length ? null : ongoing === 'practice' ? tr(currentLocale(), "Тренировка идёт — она во вкладке «Урок».", "L’entraînement est en cours dans l’onglet « Cours ».", "التدريب جاري في علامة «الدرس».") : ongoing === 'retake' ? tr(currentLocale(), "Начать можно, когда закончишь повторение темы.", "Tu pourras commencer après la révision de la notion.", "ممكن تبدأ بعد ما تخلص مراجعة الموضوع.") : !lessonOpen ? tr(currentLocale(), "Начни урок — тренировка проходит внутри урока.", "Commence un cours : l’entraînement se fait pendant le cours.", "ابدأ الدرس — التدريب بيكون داخل الدرس.") : null
  return <section className="card practice-card" aria-label={uiText("Тренировочная аттестация")}>
    <div className="practice-card-head">
      <span className="chip-icon"><Icon name="award" size={16} /></span>
      <div>
        <h2 className="card-title">{uiText("Тренировочная аттестация")}</h2>
        <p className="muted small">{info.available ? tr(currentLocale(), `Одна задача как на аттестации: ${practiceTopics(info)} (до «${info.levelTitle}»), ${minutesText(info.minutes)}. Без оценки, на прогресс не влияет.`, `Un exercice comme à l’évaluation : ${practiceTopics(info)} (jusqu’à « ${info.levelTitle} »), ${minutesText(info.minutes)}. Sans note ni effet sur la progression.`, `تمرين زي الامتحان: ${practiceTopics(info)} (حتى «${info.levelTitle}»)، ${minutesText(info.minutes)}. بدون درجة وما بأثر على التقدم.`)
          : dates.length ? tr(currentLocale(), "Выбери вариант на доступную дату. Без оценки, на прогресс не влияет.", "Choisis une version pour une date disponible. Sans note ni effet sur la progression.", "اختار نسخة لتاريخ متاح. بدون درجة وما بأثر على التقدم.") : info.needTopics ? tr(currentLocale(), `Откроется, когда пройдёшь ещё ${info.needTopics} ${plural(info.needTopics, 'тему', 'темы', 'тем')} по порядку.`, `Disponible après ${info.needTopics} notions supplémentaires suivies dans l’ordre.`, `بيفتح بعد ما تكمل ${info.needTopics} موضوع إضافي بالترتيب.`) : uiText("Пока недоступна.")}</p>
      </div>
      {(info.available || dates.length > 0) && !ongoing && <button className="secondary" disabled={!lessonOpen} onClick={onStart}><Icon name="award" size={16} /> {uiText("Начать")}</button>}
    </div>
    {note && <p className="muted small practice-card-note">{note}</p>}
    {info.history.length > 0 && <PracticeAttempts items={info.history} />}
  </section>
}

const PRACTICE_RESULT: Record<NonNullable<PracticeAttempt['result']> | 'OPEN', { label: string; tone: string }> = {
  IN_TIME: { label: 'в срок', tone: 'ok' }, LATE: { label: 'после времени', tone: 'warn' }, NOT_SOLVED: { label: 'без решения', tone: 'bad' }, OPEN: { label: 'идёт', tone: '' },
}
/** «28 окт., 11:20». */
// In the interface language; isolated so an Arabic page doesn't reorder the day, month and time.
const shortDateTime = (value: string) => '\u2068' + parseDate(value).toLocaleString(currentLocale() === 'ru' ? 'ru-RU' : currentLocale(), { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) + '\u2069'

/** Attempts newest first: date, level, task, result and the time to the first pass; the latest five until «Показать все». */
function PracticeAttempts({ items }: { items: PracticeAttempt[] }) {
  const [all, setAll] = useState(false)
  const shown = all ? items : items.slice(0, 5)
  return <>
    <ul className="practice-attempts">{shown.map(a => {
      const result = PRACTICE_RESULT[a.result ?? 'OPEN']
      return <li key={a.id}>
        <span className="muted tabular">{shortDateTime(a.startedAt)}</span>
        <span className="practice-level" title={tr(currentLocale(), `до «${a.levelTitle}»`, `jusqu’à « ${a.levelTitle} »`, `حتى «${a.levelTitle}»`)}>{practiceTopics(a)}</span>
        <span className="practice-task" title={a.taskTitle}>{a.taskTitle}</span>
        <span className={`check-tag ${result.tone}`}>{a.result === 'IN_TIME' ? tr(currentLocale(), result.label, 'dans les temps', 'في الزمن') : a.result === 'LATE' ? tr(currentLocale(), result.label, 'hors délai', 'بعد الزمن') : a.result === 'NOT_SOLVED' ? tr(currentLocale(), result.label, 'sans solution', 'بدون حل') : tr(currentLocale(), result.label, 'en cours', 'جاري')}{a.seconds != null && <span className="tabular"> · {clock(a.seconds * 1000)}</span>}</span>
      </li>
    })}</ul>
    {items.length > shown.length && <button className="ghost small-button practice-more" onClick={() => setAll(true)}>{uiText("Показать все (")}{items.length})</button>}
  </>
}

const unlocked = (items: ReturnType<typeof achievements>) => items.filter(a => a.unlocked).length

function AchievementGrid({ items }: { items: ReturnType<typeof achievements> }) {
  return <ul className="achievements">{[...items].sort((a, b) => Number(a.unlocked) - Number(b.unlocked)).map(a => <li key={a.id} className={`achievement ${a.unlocked ? 'unlocked' : ''}`}>
    <span className="badge" aria-hidden="true"><Icon name={a.unlocked ? a.icon : 'lock'} size={20} /></span>
    <div><b>{uiText(a.title)}</b><small>{uiText(a.description)}</small>{!a.unlocked && <div className="xp-bar"><i style={{ width: `${(a.current / a.goal) * 100}%` }} /></div>}</div>
    {a.unlocked ? <span className="topic-state mastered"><Icon name="check" size={14} /> {tr(currentLocale(), 'получено', 'obtenu', 'تم')}</span> : <span className="achievement-count">{a.current} {uiText("из")} {a.goal}</span>}
  </li>)}</ul>
}

const TEACHER_TABS = [
  { id: 'students', title: 'Студенты', short: 'Студенты' }, { id: 'progress', title: 'Прогресс', short: 'Прогресс' }, { id: 'pairs', title: 'Работа на паре', short: 'На паре' },
  { id: 'board', title: 'К доске', short: 'К доске' }, { id: 'videos', title: 'Видеолекции', short: 'Видео' }, { id: 'llm', title: 'Аналитика LLM', short: 'LLM' }, { id: 'settings', title: 'Настройки', short: 'Настройки' },
] as const
function TeacherPage({ request, onBecomeStation }: { request: Request; onBecomeStation: () => void }) {
  const [students, setStudents] = useState<Student[] | null>(null); const [selected, setSelected] = useState<Student | null>(null)
  const [globalLlm, setGlobalLlm] = useState<LlmStatus | null>(null)
  const [name, setName] = useState(''); const [login, setLogin] = useState(''); const [password, setPassword] = useState(''); const [group, setGroup] = useState(''); const [creating, setCreating] = useState(false)
  /** The account just created: login and password stay on screen to be copied or read out, until «Готово». */
  const [created, setCreated] = useState<{ name: string; login: string; password: string } | null>(null)
  const [view, setView] = useState<'students' | 'progress' | 'pairs' | 'board' | 'videos' | 'llm' | 'settings'>('students')
  const toast = useToast()
  const [groupFilter, setGroupFilter] = useGroupFilter(students ? [...new Set(students.map(s => s.group).filter((g): g is string => !!g))] : null)
  const [tool, setTool] = useState<'new' | 'groups' | null>(null)
  const [presence, setPresence] = useState<'all' | 'lesson' | 'away'>('all')
  const [search, setSearch] = useState('')
  /** The chosen group is filled in for a new account, the usual way to add students to a group. */
  const openTool = (next: 'new' | 'groups') => { if (next === 'new') { setPassword(p => p || generatePassword()); setCreated(null) } if (next === 'new') setGroup(groupsOf(groupFilter).length === 1 ? groupFilter : ''); setTool(current => current === next ? null : next) }
  const schedule = useSchedule(request)
  // The open card follows the list: a renamed group or changed login shows there too.
  const load = useCallback(() => request(() => api<{ students: Student[] }>('/admin/students')).then(s => {
    if (!s) return
    setStudents(s.students); setSelected(current => current && (s.students.find(x => x.id === current.id) ?? current))
  }), [request])
  useEffect(() => {
    load()
    request(() => api<MeResponse>('/auth/me')).then(value => { if (value) setGlobalLlm(value.llm) })
  }, [load, request])
  // Keeps «урок идёт» current while the teacher has the list open.
  useEffect(() => {
    if (view !== 'students') return
    const timer = setInterval(() => { api<{ students: Student[] }>('/admin/students').then(s => setStudents(s.students)).catch(() => {}) }, 60_000)
    return () => clearInterval(timer)
  }, [view])
  async function create(e: FormEvent) {
    e.preventDefault(); setCreating(true)
    const student = await request(() => post<Student>('/admin/students', { displayName: name.trim(), login: login.trim(), password, group: group.trim() || null }))
    setCreating(false)
    if (student) { setCreated({ name: student.displayName, login: student.login, password }); setName(''); setLogin(''); setPassword(generatePassword()); load(); toast({ tone: 'info', icon: 'user', title: uiText("Учётная запись создана"), text: [student.displayName, student.login, student.group].filter(Boolean).join(' · ') }) }
  }
  const onUpdated = useCallback((updated: Student) => {
    setStudents(xs => xs && xs.map(x => x.id === updated.id ? { ...x, ...updated } : x))
    setSelected(s => s && s.id === updated.id ? { ...s, ...updated } : s)
  }, [])
  async function toggle(student: Student) {
    const updated = await request(() => patch<{ id: Id; enabled: boolean }>(`/admin/students/${student.id}/llm`, { enabled: !student.llmEnabled }))
    if (!updated) return
    setStudents(xs => xs && xs.map(x => x.id === updated.id ? { ...x, llmEnabled: updated.enabled } : x))
    setSelected(s => s && s.id === updated.id ? { ...s, llmEnabled: updated.enabled } : s)
  }
  async function toggleGlobal() {
    if (!globalLlm) return
    const updated = await request(() => patch<{ enabled: boolean }>('/admin/llm', { enabled: !globalLlm.globallyEnabled }))
    if (updated) request(() => api<MeResponse>('/auth/me')).then(value => setGlobalLlm(value ? value.llm : { ...globalLlm, globallyEnabled: updated.enabled }))
  }
  const onLlmStatus = useCallback((llm: LlmStatus) => setGlobalLlm(current => current ? { ...current, globallyEnabled: llm.globallyEnabled } : current), [])
  /** From the progress tab: opens the student's card in the list. */
  const openStudent = useCallback((id: Id) => {
    const student = students?.find(x => x.id === id)
    if (!student) return
    if (!inGroup(groupFilter, student.group)) setGroupFilter('')
    setSelected(student); setView('students'); window.scrollTo({ top: 0 })
  }, [students, groupFilter, setGroupFilter])
  /** From a student's card: the progress tab opens on that student (course, group, panel). */
  const [progressFocus, setProgressFocus] = useState<{ id: Id; nonce: number } | null>(null)
  const openProgress = useCallback((id: Id) => {
    setProgressFocus(focus => ({ id, nonce: (focus?.nonce ?? 0) + 1 })); setView('progress'); window.scrollTo({ top: 0 })
  }, [])
  const configDisabled = globalLlm?.reason === 'DISABLED_BY_CONFIGURATION'
  const groupList = students ? groupCounts(students, s => s.group).groups.map(g => g.name) : null
  const tabs = <><HeaderTabs tabs={TEACHER_TABS} active={view} onSelect={id => { if (id !== view && !confirmLeave()) return; if (id === 'progress') setProgressFocus(null); setView(id) }} />{view !== 'settings' && view !== 'videos' && <GroupPicker groups={groupList} ungrouped={!!students?.some(s => !s.group)} slots={schedule.slots} current={schedule.current} />}</>
  if (view === 'progress') return <>{tabs}<ProgressAnalytics request={request} onOpenStudent={openStudent} focus={progressFocus} /></>
  if (view === 'pairs') return <>{tabs}<PairWork request={request} groups={groupList} current={schedule.current} /></>
  if (view === 'board') return <>{tabs}<BoardAdmin request={request} groups={groupList} onBecomeStation={onBecomeStation} /></>
  if (view === 'videos') return <>{tabs}<VideoLecturesAdmin request={request} /></>
  if (view === 'llm') return <>{tabs}<LlmAnalytics request={request} /></>
  if (view === 'settings') return <>{tabs}<LlmSettingsView request={request} /><PracticeSettingsView request={request} /><DrawSettingsView request={request} /></>
  const counts = groupCounts(students ?? [], s => s.group)
  const groupNames = counts.groups.map(g => g.name)
  const visible = students?.filter(s => inGroup(groupFilter, s.group)) ?? null
  const inLesson = (student: Student) => !!student.activeLessons?.length
  const studying = visible?.filter(inLesson).length ?? 0
  const needle = search.trim().toLocaleLowerCase()
  const listed = visible?.filter(s => (presence === 'all' || inLesson(s) === (presence === 'lesson')) && `${s.displayName} ${s.login}`.toLocaleLowerCase().includes(needle))
    .sort((a, b) => Number(inLesson(b)) - Number(inLesson(a))) ?? null
  const t = (ru: string, fr: string, ar: string) => tr(currentLocale(), ru, fr, ar)
  const presences = [['all', t('Все', 'Tous', 'الكل'), visible?.length ?? 0], ['lesson', t('В уроке', 'En leçon', 'في الدرس'), studying], ['away', t('Не в уроке', 'Hors leçon', 'ما في الدرس'), (visible?.length ?? 0) - studying]] as const
  return <>{tabs}<section className="analytics">
    <header className="desk-bar">
      <h1 className="display small">{uiText("Студенты")}</h1>
      <label className="switch-label" title={!globalLlm ? undefined : globalLlm.globallyEnabled ? uiText("Помощник и генерация контента включены") : configDisabled ? uiText("Отключена в настройках сервера (APP_LLM_ENABLED)") : uiText("Выключена для всех студентов")}>
        <Switch checked={!!globalLlm?.globallyEnabled} disabled={!globalLlm || configDisabled} onChange={toggleGlobal} label={uiText("LLM для курса")} />
        <span>{uiText("LLM для курса")}{configDisabled && <small className="muted"> · {t('отключена на сервере', 'désactivé sur le serveur', 'مقفول في السيرفر')}</small>}</span></label>
      <div className="desk-bar-end">
        <button type="button" className="ghost small-button" aria-expanded={tool === 'groups'} onClick={() => openTool('groups')}>{t('Группы и расписание', 'Groupes et emploi du temps', 'المجموعات والجدول')}</button>
        <button type="button" className="ghost small-button" aria-expanded={tool === 'new'} onClick={() => openTool('new')}><Icon name="plus" size={15} />{t('Новый студент', 'Nouvel étudiant', 'طالب جديد')}</button>
      </div>
    </header>
    {tool === 'new' && <div className="card desk-tool enter">
      <h2 className="card-title">{uiText("Новая учётная запись")}</h2>
      <form className="inline-form" onSubmit={create} autoComplete="off">
        <input placeholder={uiText("Имя")} aria-label={uiText("Имя")} required autoFocus value={name} onChange={e => setName(e.target.value)} />
        <input placeholder={uiText("Логин")} aria-label={uiText("Логин")} required value={login} onChange={e => setLogin(e.target.value)} autoComplete="off" autoCapitalize="none" spellCheck={false} />
        <span className="password-row"><input placeholder={uiText("Пароль")} aria-label={uiText("Пароль")} required minLength={6} value={password} onChange={e => setPassword(e.target.value)} autoComplete="new-password" spellCheck={false} />
          <button type="button" className="ghost" onClick={() => setPassword(generatePassword())} title={uiText("Сгенерировать")} aria-label={uiText("Сгенерировать")}>↻</button></span>
        <input placeholder={uiText("Группа")} title={uiText("Группа — необязательно")} aria-label={uiText("Группа, необязательно")} list="known-groups" maxLength={60} value={group} onChange={e => setGroup(e.target.value)} autoComplete="off" />
        <GroupOptions id="known-groups" groups={groupNames} />
        <button className="primary" disabled={creating}>{creating ? <><Spinner /> {uiText("Создаём…")}</> : uiText("Создать")}</button>
      </form>
      {created && <div className="password-saved created-account" role="status">
        <span className="muted small">{uiText("Учётная запись создана — передай вход студенту. После «Готово» пароль больше не будет показан.")}</span>
        <div className="password-row"><b>{created.name}</b> <code>{created.login}</code> <code>{created.password}</code>
          <button type="button" className="secondary" onClick={() => navigator.clipboard?.writeText(`${uiText("Логин")}: ${created.login}\n${uiText("Пароль")}: ${created.password}`).then(() => toast({ tone: 'info', icon: 'check', title: uiText("Логин и пароль скопированы") })).catch(() => {})}>{uiText("Скопировать")}</button>
          <button type="button" className="ghost" onClick={() => setCreated(null)}>{uiText("Готово")}</button></div>
      </div>}
    </div>}
    {tool === 'groups' && students && <div className="desk-tool enter">
      <div className="card"><h2 className="card-title">{t('Группы', 'Groupes', 'المجموعات')}</h2>
        {counts.groups.length ? <ul className="desk-groups">{counts.groups.map(g => <li key={g.name}><b>{g.name}</b><span className="muted small">{g.count} {t(plural(g.count, 'студент', 'студента', 'студентов'), 'étudiants', 'طالب')}</span>
          <RenameGroup group={g.name} groups={groupNames} request={request} onRenamed={to => { if (groupFilter === g.name) setGroupFilter(to ?? ''); load() }} /></li>)}</ul>
          : <p className="muted small">{t('Групп пока нет: укажи группу при создании студента или в его данных.', 'Pas encore de groupe : indique-le à la création de l’étudiant ou dans ses données.', 'ما في مجموعات لسه: حدد المجموعة عند إنشاء الطالب أو في بياناته.')}</p>}
        <GroupOptions id="known-groups" groups={groupNames} /></div>
      <ScheduleEditor request={request} groups={groupNames} slots={schedule.slots} onChange={schedule.setSlots} />
    </div>}
    <div className="desk students-desk">
      <div className="desk-side"><section>
        <div className="students-tools">
          <div className="period" role="group" aria-label={t('Кого показать', 'Qui afficher', 'منو نعرض')}>{presences.map(([key, title, count]) =>
            <button key={key} type="button" className={presence === key ? 'active' : ''} aria-pressed={presence === key} onClick={() => setPresence(key)}>{title} {count}</button>)}</div>
          <input type="search" value={search} onChange={e => setSearch(e.target.value)} placeholder={t('Имя или логин студента', 'Nom ou identifiant', 'الاسم أو اسم المستخدم')} aria-label={t('Найти студента', 'Rechercher un étudiant', 'بحث عن طالب')} />
        </div>
        {!students || !listed ? <p className="muted">{uiText("Загружаем…")}</p> : listed.length
          ? <ul className="student-rows">{listed.map(s => <li key={s.id}><button type="button" className={selected?.id === s.id ? 'selected' : ''} aria-pressed={selected?.id === s.id} onClick={() => { setSelected(s); if (window.innerWidth <= 1100) requestAnimationFrame(() => document.querySelector('.desk-main')?.scrollIntoView({ block: 'start' })) }}>
            <span className="student-meta"><b>{s.displayName}</b><small>{[s.login, s.group].filter(Boolean).join(' · ')}</small></span>
            <span className="student-state">{s.activeLessons?.map(l => <ActiveLessonBadge key={l.language} lesson={l} />)}
              {(!!s.hardModeOn || !s.hardModeAllowed) && <i className={`pill hard ${s.hardModeOn ? 'on' : 'forbidden'}`} title={s.hardModeOn ? uiText("Hard mode включён") : tr(currentLocale(), "Hard mode запрещён преподавателем", "Mode difficile interdit par l’enseignant", "الأستاذ قفل الوضع الصعب")}><Icon name="flame" size={12} /> HARD</i>}
              {!s.llmEnabled && <i className="pill">{t('без LLM', 'sans LLM', 'بدون LLM')}</i>}</span>
          </button></li>)}</ul>
          : <p className="muted">{!students.length ? t('Студентов пока нет. Создай первую учётную запись.', 'Pas encore d’étudiant. Crée le premier compte.', 'ما في طلاب لسه. أنشئ أول حساب.') : needle || presence !== 'all' ? t('Никого не нашлось.', 'Aucun résultat.', 'ما لقينا زول.') : uiText("В этой группе студентов нет.")}</p>}
      </section></div>
      {selected ? <StudentDetail key={selected.id} student={selected} groups={groupNames} request={request} toggle={() => toggle(selected)} onOpenProgress={() => openProgress(selected.id)} onLlmStatus={onLlmStatus} onUpdated={onUpdated} onDeleted={() => { setStudents(xs => xs && xs.filter(x => x.id !== selected.id)); setSelected(null) }} />
        : <div className="desk-main"><section><p className="muted">{uiText("Выбери студента, чтобы увидеть его уроки, решения и переписку с помощником.")}</p></section></div>}
    </div>
  </section></>
}

// No look-alike characters (0/O, 1/l/I) so a password read aloud or copied by hand survives.
const PASSWORD_ALPHABET = 'abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789'
function generatePassword(length = 10) {
  const bytes = new Uint32Array(length); crypto.getRandomValues(bytes)
  return Array.from(bytes, b => PASSWORD_ALPHABET[b % PASSWORD_ALPHABET.length]).join('')
}

function PasswordReset({ student, request }: { student: Student; request: Request }) {
  const [open, setOpen] = useState(false); const [password, setPassword] = useState(''); const [saving, setSaving] = useState(false); const [saved, setSaved] = useState('')
  const toast = useToast()
  async function save(e: FormEvent) {
    e.preventDefault(); setSaving(true)
    const result = await request(() => patch<{ sessionsClosed: number }>(`/admin/students/${student.id}/password`, { password }))
    setSaving(false)
    if (!result) return
    setSaved(password); setPassword('')
    toast({ tone: 'info', icon: 'lock', title: uiText("Пароль изменён"), text: result.sessionsClosed ? tr(currentLocale(), `Студент вышел из системы на ${result.sessionsClosed} устр.`, `L’étudiant a été déconnecté sur ${result.sessionsClosed} appareils.`, `تم خروج الطالب من ${result.sessionsClosed} جهاز.`) : tr(currentLocale(), `${student.displayName} войдёт с новым паролем`, `${student.displayName} se connectera avec le nouveau mot de passe`, `${student.displayName} حيدخل بكلمة المرور الجديدة`) })
  }
  const copy = () => navigator.clipboard?.writeText(saved).then(() => toast({ tone: 'info', icon: 'check', title: uiText("Пароль скопирован") })).catch(() => {})
  if (!open) return <button className="ghost small-button" onClick={() => { setOpen(true); setPassword(generatePassword()); setSaved('') }}><Icon name="lock" size={15} /> {uiText("Сменить пароль")}</button>
  return <div className="password-reset enter">
    {saved ? <div className="password-saved">
      <span className="muted small">{uiText("Новый пароль — передай его студенту. После закрытия он больше не будет показан.")}</span>
      <div className="password-row"><code>{saved}</code><button className="secondary" onClick={copy}>{uiText("Скопировать")}</button><button className="ghost" onClick={() => { setOpen(false); setSaved('') }}>{uiText("Готово")}</button></div>
    </div> : <form onSubmit={save} autoComplete="off">
      <label className="small">{uiText("Новый пароль для")} {student.displayName}
        <div className="password-row">
          <input value={password} onChange={e => setPassword(e.target.value)} minLength={6} required autoComplete="new-password" spellCheck={false} aria-describedby="password-hint" />
          <button type="button" className="ghost" onClick={() => setPassword(generatePassword())} title={uiText("Сгенерировать")}>↻</button>
        </div>
      </label>
      <p id="password-hint" className="muted small">{uiText("Не короче 6 символов. Все открытые сессии студента будут завершены.")}</p>
      <div className="password-row"><button className="primary" disabled={saving || password.length < 6}>{saving ? <><Spinner /> {uiText("Сохраняем…")}</> : uiText("Сохранить пароль")}</button><button type="button" className="ghost" onClick={() => setOpen(false)}>{uiText("Отмена")}</button></div>
    </form>}
  </div>
}

/** What the diagnostic confirmed and which topics it flagged, so the teacher sees why practice starts where it does. */
function DiagnosticSummary({ skills }: { skills: SkillProgress[] }) {
  const taken = skills.filter(s => s.diagnosticTotal)
  if (!taken.length) return <p className="diag-summary muted small">{uiText("Диагностика не пройдена")}</p>
  const confirmed = taken.filter(s => s.confirmedByDiagnostic).length
  const gaps = taken.filter(s => !s.confirmedByDiagnostic && !s.mastered)
  return <div className="diag-summary">
    <span className="small"><b>{uiText("Диагностика:")}</b> {uiText("подтверждено")} {confirmed} {uiText("из")} {taken.length} {uiText("тем")}{gaps.length ? tr(currentLocale(), `, пробелов — ${gaps.length}`, `, lacunes — ${gaps.length}`, `، الفجوات — ${gaps.length}`) : uiText(", пробелов нет")}</span>
    {gaps.length > 0 && <div className="gap-chips">{gaps.slice(0, 8).map(g => <span key={g.skillCode} className="diag-chip gap" title={tr(currentLocale(), `диагностика ${g.diagnosticCorrect ?? 0}/${g.diagnosticTotal}`, `diagnostic ${g.diagnosticCorrect ?? 0}/${g.diagnosticTotal}`, `التشخيص ${g.diagnosticCorrect ?? 0}/${g.diagnosticTotal}`)}>{g.title} {g.diagnosticCorrect ?? 0}/{g.diagnosticTotal}</span>)}{gaps.length > 8 && <span className="muted small">{uiText("и ещё")} {gaps.length - 8}</span>}</div>}
  </div>
}

/** The course's closed topics in the teacher's card, each with «Снять освоение»: the topic starts over for the student. */
function ClosedTopics({ skills, onReopen }: { skills: SkillProgress[]; onReopen: (skill: SkillProgress) => void }) {
  const closed = skills.filter(skillClosed)
  if (!closed.length) return null
  return <details className="closed-topics">
    <summary className="small"><b>{uiText("Закрытые темы:")}</b> {closed.length}</summary>
    <ul>{closed.map(s => <li key={s.skillCode}>
      <span className="small">{s.title} <span className="muted">{s.mastered ? s.completedIterations === 2 ? tr(currentLocale(), 'освоена ускоренно', 'maîtrisée en mode accéléré', 'مكتملة بالوضع السريع') : uiText("освоена") : uiText("подтверждена диагностикой")}</span></span>
      <button type="button" className="ghost danger small-button" onClick={() => onReopen(s)} title={tr(currentLocale(), 'Тема начнётся заново по текущему режиму студента', 'La notion recommencera selon le mode actuel de l’élève', 'الموضوع حيبدأ من جديد حسب وضع الطالب الحالي')}>{uiText("Снять освоение")}</button>
    </li>)}</ul>
  </details>
}

/** The teacher's view of a course's «Тренировочная аттестация»: how many attempts, how many in time, then the list. */
function PracticeSummary({ attempts, student }: { attempts: PracticeAttempt[]; student: Student }) {
  const inTime = attempts.filter(a => a.result === 'IN_TIME').length
  return <div className="practice-summary">
    <span className="small"><b>{uiText("Тренировочная аттестация:")}</b> {uiText("попыток")} {attempts.length}{uiText(", в срок")} {inTime}</span>
    <PracticeDraftHistory attempts={attempts} studentId={student.id} studentName={student.displayName} />
  </div>
}

/** «урок идёт · Java, 12 мин» — the open lesson and how long it has been going. */
function ActiveLessonBadge({ lesson }: { lesson: ActiveLesson }) {
  const minutes = Math.max(0, Math.round((Date.now() - parseDate(lesson.startedAt).getTime()) / 60_000))
  const since = minutes < 60 ? tr(currentLocale(), `${minutes} мин`, `${minutes} min`, `${minutes} دقيقة`) : minutes < 24 * 60 ? tr(currentLocale(), `${Math.floor(minutes / 60)} ч ${minutes % 60} мин`, `${Math.floor(minutes / 60)} h ${minutes % 60} min`, `${Math.floor(minutes / 60)} ساعة ${minutes % 60} دقيقة`) : tr(currentLocale(), `${Math.floor(minutes / (24 * 60))} дн`, `${Math.floor(minutes / (24 * 60))} j`, `${Math.floor(minutes / (24 * 60))} يوم`)
  return <span className="active-lesson" title={tr(currentLocale(), `Урок ${lesson.number} начат ${fmt(lesson.startedAt)}`, `Cours ${lesson.number} commencé ${fmt(lesson.startedAt)}`, `الدرس ${lesson.number} بدأ ${fmt(lesson.startedAt)}`)}><span className="live-dot" aria-hidden="true" />{uiText("урок идёт ·")} {COURSES[lesson.language].title}, {since}</span>
}

function Switch({ checked, disabled, onChange, label }: { checked: boolean; disabled?: boolean; onChange: () => void; label: string }) {
  return <button type="button" role="switch" aria-checked={checked} aria-label={label} className={`switch ${checked ? 'on' : ''}`} disabled={disabled} onClick={onChange}><span /></button>
}

/** Renames the selected group for all its students; an existing name merges the groups, an empty one removes the group. */
function RenameGroup({ group, groups, request, onRenamed }: { group: string; groups: string[]; request: Request; onRenamed: (to: string | null) => void }) {
  const [open, setOpen] = useState(false); const [name, setName] = useState(group); const [saving, setSaving] = useState(false)
  const toast = useToast()
  useEffect(() => { setOpen(false); setName(group) }, [group])
  async function save(e: FormEvent) {
    e.preventDefault()
    const to = name.trim()
    if (!to && !window.confirm(tr(currentLocale(), `Убрать группу «${group}» у всех её студентов? Сами студенты останутся.`, `Retirer le groupe « ${group} » de tous ses étudiants ? Les étudiants resteront.`, `تشيل المجموعة «${group}» من كل طلابها؟ الطلاب نفسهم حيفضلوا.`))) return
    const merging = to && groups.some(g => g !== group && g.toLocaleLowerCase('ru') === to.toLocaleLowerCase('ru'))
    if (merging && !window.confirm(tr(currentLocale(), `Группа «${to}» уже есть. Объединить с ней «${group}»?`, `Le groupe « ${to} » existe déjà. Y fusionner « ${group} » ?`, `المجموعة «${to}» موجودة بالفعل. تدمج معاها «${group}»؟`))) return
    setSaving(true)
    const result = await request(() => post<{ group: string | null; students: number }>('/admin/groups/rename', { from: group, to }))
    setSaving(false)
    if (!result) return
    toast({ tone: 'info', icon: 'user', title: result.group ? tr(currentLocale(), `Группа теперь «${result.group}»`, `Le groupe est maintenant « ${result.group} »`, `المجموعة بقت «${result.group}»`) : tr(currentLocale(), `Группа «${group}» убрана`, `Groupe « ${group} » retiré`, `المجموعة «${group}» اتشالت`), text: tr(currentLocale(), `Студентов: ${result.students}`, `Étudiants : ${result.students}`, `الطلاب: ${result.students}`) })
    window.dispatchEvent(new Event(GROUPS_CHANGED))
    onRenamed(result.group)
  }
  if (!open) return <button type="button" className="ghost small-button" onClick={() => setOpen(true)}>{uiText("Переименовать группу")}</button>
  return <form className="rename-group enter" onSubmit={save} autoComplete="off">
    <input aria-label={tr(currentLocale(), `Новое название группы «${group}»`, `Nouveau nom du groupe « ${group} »`, `اسم جديد للمجموعة «${group}»`)} value={name} onChange={e => setName(e.target.value)} maxLength={60} autoFocus list="known-groups" />
    <button className="primary" disabled={saving || name.trim() === group}>{saving ? <><Spinner /> {uiText("Сохраняем…")}</> : uiText("Сохранить")}</button>
    <button type="button" className="ghost" onClick={() => setOpen(false)}>{uiText("Отмена")}</button>
    <small className="muted">{uiText("Пустое название убирает группу. Название существующей группы объединяет их.")}</small>
  </form>
}

/** sessionParticipant is on unless the server says otherwise (new accounts take part by default). */
const participates = (student: Student) => student.sessionParticipant !== false

/** Name, login, group and session participation of a student. A new login works from the next sign-in; open sessions stay. */
function EditStudent({ student, groups, request, onUpdated }: { student: Student; groups: string[]; request: Request; onUpdated: (student: Student) => void }) {
  const [open, setOpen] = useState(false); const [saving, setSaving] = useState(false)
  const initial = () => ({ displayName: student.displayName, login: student.login, group: student.group ?? '', sessionParticipant: participates(student) })
  const [draft, setDraft] = useState(initial)
  const toast = useToast()
  const reset = () => setDraft(initial())
  const changed = draft.displayName.trim() !== student.displayName || draft.login.trim() !== student.login || draft.group.trim() !== (student.group ?? '') || draft.sessionParticipant !== participates(student)
  async function save(e: FormEvent) {
    e.preventDefault(); setSaving(true)
    const updated = await request(() => patch<Student>(`/admin/students/${student.id}`, { displayName: draft.displayName.trim(), login: draft.login.trim(), group: draft.group.trim() || null, sessionParticipant: draft.sessionParticipant }))
    setSaving(false)
    if (!updated) return
    // The answer may omit the flag: keep what was sent rather than the old value.
    const saved = { ...updated, sessionParticipant: updated.sessionParticipant ?? draft.sessionParticipant }
    onUpdated(saved); setOpen(false)
    const participation = participates(saved) !== participates(student) ? (participates(saved) ? tr(currentLocale(), "участвует в сессии", "participe à la session", "مشارك في الامتحان") : tr(currentLocale(), "не участвует в сессии", "ne participe pas à la session", "غير مشارك في الامتحان")) : null
    toast({ tone: 'info', icon: 'user', title: uiText("Данные студента сохранены"), text: updated.login !== student.login ? tr(currentLocale(), `Новый логин «${updated.login}» — со следующего входа`, `Nouvel identifiant « ${updated.login} » dès la prochaine connexion`, `اسم الدخول الجديد «${updated.login}» من الدخول الجاي`) : [updated.displayName, updated.group, participation].filter(Boolean).join(' · ') })
  }
  if (!open) return <button className="ghost small-button" onClick={() => { reset(); setOpen(true) }}><Icon name="user" size={15} /> {uiText("Изменить данные")}</button>
  return <form className="password-reset edit-student enter" onSubmit={save} autoComplete="off">
    <label className="small">{uiText("Имя")}<input value={draft.displayName} onChange={e => setDraft(d => ({ ...d, displayName: e.target.value }))} required maxLength={100} /></label>
    <label className="small">{uiText("Логин")}<input value={draft.login} onChange={e => setDraft(d => ({ ...d, login: e.target.value }))} required maxLength={64} autoCapitalize="none" spellCheck={false} /></label>
    <label className="small"><span>{uiText("Группа")} <span className="muted">{uiText("— необязательно")}</span></span><input value={draft.group} onChange={e => setDraft(d => ({ ...d, group: e.target.value }))} maxLength={60} list="student-groups" placeholder={uiText("Без группы")} /></label>
    <GroupOptions id="student-groups" groups={groups} />
    <div className="participant-row">
      <span><b className="small">{uiText("Участвует в сессии")}</b><small className="muted">{uiText("Выключи для себя, добровольцев и тестовых аккаунтов")}</small></span>
      <Switch checked={draft.sessionParticipant} onChange={() => setDraft(d => ({ ...d, sessionParticipant: !d.sessionParticipant }))} label={uiText("Участвует в сессии")} />
    </div>
    {draft.login.trim() !== student.login && <p className="muted small">{uiText("Студент войдёт с новым логином в следующий раз; открытые сессии сохранятся, пароль не меняется.")}</p>}
    <div className="password-row"><button className="primary" disabled={saving || !changed || !draft.displayName.trim() || !draft.login.trim()}>{saving ? <><Spinner /> {uiText("Сохраняем…")}</> : uiText("Сохранить")}</button><button type="button" className="ghost" onClick={() => setOpen(false)}>{uiText("Отмена")}</button></div>
  </form>
}

function StudentDetail({ student, groups, request, toggle, onOpenProgress, onLlmStatus, onUpdated, onDeleted }: { student: Student; groups: string[]; request: Request; toggle: () => void; onOpenProgress?: () => void; onLlmStatus: (llm: LlmStatus) => void; onUpdated: (student: Student) => void; onDeleted: () => void }) {
  const [lessons, setLessons] = useState<Lesson[] | null>(null)
  const [progress, setProgress] = useState<Partial<Record<CourseLanguage, SkillProgress[]>> | null>(null)
  const [retakes, setRetakes] = useState<Partial<Record<CourseLanguage, number>>>({})
  const [practice, setPractice] = useState<PracticeByLanguage>({})
  const [hardCourses, setHardCourses] = useState<Student['hardModeCourses']>(student.hardModeCourses)
  const [openLesson, setOpenLesson] = useState<Id | null>(null)
  const [detail, setDetail] = useState<LessonDetail | null>(null)
  const openRef = useRef<Id | null>(null)
  useEffect(() => {
    let alive = true
    setLessons(null); setDetail(null); setOpenLesson(null); openRef.current = null
    request(() => api<{ lessons: Lesson[] }>(`/admin/students/${student.id}/lessons`)).then(value => { if (!alive || !value) return; setLessons(value.lessons); const running = value.lessons.find(l => !l.finishedAt); if (running) open(running) })
    request(() => api<{ llm: LlmStatus; student?: Student; progress: SkillProgress[]; progressByLanguage?: Partial<Record<CourseLanguage, SkillProgress[]>>; retakesByLanguage?: Partial<Record<CourseLanguage, number>>; practiceByLanguage?: PracticeByLanguage }>(`/admin/students/${student.id}`)).then(value => { if (alive && value) { onLlmStatus(value.llm); setProgress(value.progressByLanguage ?? { JAVA: value.progress }); setRetakes(value.retakesByLanguage ?? {}); setPractice(value.practiceByLanguage ?? {}); if (value.student?.hardModeCourses) setHardCourses(value.student.hardModeCourses) } })
    return () => { alive = false }
  }, [student.id, request, onLlmStatus])
  const toast = useToast()
  const chatRef = useRef<HTMLDivElement>(null)
  async function open(lesson: Lesson, keepView = false) {
    openRef.current = lesson.id; setOpenLesson(lesson.id); if (!keepView) setDetail(null)
    const value = await request(() => api<LessonDetail>(`/admin/students/${student.id}/lessons/${lesson.id}`))
    if (value && openRef.current === lesson.id) setDetail(value)
  }
  const reloadLessons = () => request(() => api<{ lessons: Lesson[] }>(`/admin/students/${student.id}/lessons`)).then(value => { if (value) setLessons(value.lessons) })
  const reloadProgress = () => request(() => api<{ student?: Student; progress: SkillProgress[]; progressByLanguage?: Partial<Record<CourseLanguage, SkillProgress[]>> }>(`/admin/students/${student.id}`)).then(value => { if (value) { setProgress(value.progressByLanguage ?? { JAVA: value.progress }); if (value.student?.hardModeCourses) setHardCourses(value.student.hardModeCourses) } })
  // The chat opens at its latest messages: the end of the conversation is what the teacher usually needs.
  useEffect(() => {
    const chat = chatRef.current
    if (!detail || !chat) return
    chat.scrollTop = chat.scrollHeight
  }, [detail?.lesson.id])
  async function finishLesson(lesson: Lesson) {
    if (!window.confirm(tr(currentLocale(), `Завершить урок ${lesson.number} студента ${student.displayName}? Студент начнёт следующий урок сам.`, `Terminer le cours ${lesson.number} de ${student.displayName} ? L’étudiant commencera lui-même le cours suivant.`, `تنهي الدرس ${lesson.number} للطالب ${student.displayName}؟ الطالب حيبدأ الدرس الجاي بنفسه.`))) return
    const result = await request(() => post<{ lesson: Lesson }>(`/admin/students/${student.id}/lessons/${lesson.id}/finish`))
    if (!result) return
    toast({ tone: 'info', icon: 'flag', title: tr(currentLocale(), `Урок ${lesson.number} завершён`, `Cours ${lesson.number} terminé`, `الدرس ${lesson.number} انتهى`), text: student.displayName })
    await reloadLessons(); open(result.lesson, true)
  }
  async function toggleHard() {
    const allowed = !student.hardModeAllowed
    const result = await request(() => patch<{ hardModeAllowed: boolean }>(`/admin/students/${student.id}/hard-mode`, { allowed }))
    if (!result) return
    onUpdated({ ...student, hardModeAllowed: result.hardModeAllowed, hardModeOn: result.hardModeAllowed ? student.hardModeOn : 0 })
    toast({ tone: 'info', icon: 'flame', title: result.hardModeAllowed ? tr(currentLocale(), "Hard mode снова разрешён", "Mode difficile à nouveau autorisé", "الوضع الصعب مسموح تاني") : tr(currentLocale(), "Hard mode запрещён", "Mode difficile interdit", "الوضع الصعب اتقفل"), text: result.hardModeAllowed ? tr(currentLocale(), `${student.displayName} включит его сам, когда пройдёт курс`, `${student.displayName} l’activera lui-même une fois le cours parcouru`, `${student.displayName} حيشغلو بنفسه لما يكمّل الكورس`) : student.displayName })
  }
  async function revoke(lesson: Lesson, task: { id: Id; title: string }) {
    if (!window.confirm(tr(currentLocale(), `Отменить зачёт задачи «${task.title}»? Студенту придётся решить её заново, прогресс по теме будет пересчитан.`, `Annuler la validation de « ${task.title} » ? L’étudiant devra résoudre l’exercice à nouveau et sa progression sera recalculée.`, `تلغي إجازة التمرين «${task.title}»؟ الطالب حيحلو تاني والتقدم في الموضوع حيتحسب من جديد.`))) return
    const result = await request(() => post<{ redoInOpenLesson: boolean }>(`/admin/students/${student.id}/lessons/${lesson.id}/tasks/${task.id}/revoke`))
    if (!result) return
    toast({ tone: 'info', icon: 'refresh', title: uiText("Зачёт отменён"), text: result.redoInOpenLesson ? tr(currentLocale(), "Задача снова ждёт решения в текущем уроке", "L’exercice attend à nouveau une solution dans le cours actuel", "التمرين منتظر الحل تاني في الدرس الحالي") : tr(currentLocale(), "Задача будет первой в следующем уроке студента", "L’exercice sera le premier du prochain cours de l’étudiant", "التمرين حيكون أول تمرين في درس الطالب الجاي") })
    reloadProgress(); open(lesson, true)
  }
  async function accept(lesson: Lesson, task: { id: Id; title: string }, submission: Id) {
    if (!window.confirm(tr(currentLocale(), `Засчитать эту попытку задачи «${task.title}»? Задача будет решена, прогресс по теме будет пересчитан.`, `Valider cette tentative de « ${task.title} » ? L’exercice sera résolu et la progression recalculée.`, `تجيز المحاولة دي للتمرين «${task.title}»؟ التمرين حيتحسب محلول والتقدم في الموضوع حيتحسب من جديد.`))) return
    const result = await request(() => post<{ acceptedSubmission: Id }>(`/admin/students/${student.id}/lessons/${lesson.id}/submissions/${submission}/accept`))
    if (!result) return
    toast({ tone: 'info', icon: 'check', title: tr(currentLocale(), 'Решение засчитано', 'Solution validée', 'الحل اتجاز'), text: task.title })
    reloadProgress(); open(lesson, true)
  }
  async function reopen(skill: SkillProgress) {
    if (!window.confirm(tr(currentLocale(), `Снять освоение темы «${skill.title}» у студента ${student.displayName}? Тема начнётся заново по текущему режиму студента. Решённые задачи и баллы останутся, XP за тему вернётся при новом освоении. Отменить это кнопкой нельзя.`, `Retirer la maîtrise de « ${skill.title} » à ${student.displayName} ? La notion recommencera selon le mode actuel de l’élève. Les solutions et les points restent ; les XP seront rendus après une nouvelle maîtrise. Cette action ne peut pas être annulée par un bouton.`, `تلغي إتقان «${skill.title}» للطالب ${student.displayName}؟ الموضوع حيبدأ من جديد حسب وضع الطالب الحالي. الحلول والدرجات بتبقى، وXP الموضوع برجع بعد الإتقان من جديد. ما في زر للتراجع عن الخطوة دي.`))) return
    const result = await request(() => post<{ skillCode: string }>(`/admin/students/${student.id}/topics/${encodeURIComponent(skill.skillCode)}/reopen`))
    if (!result) return
    toast({ tone: 'info', icon: 'refresh', title: uiText("Освоение снято"), text: tr(currentLocale(), `«${skill.title}» начнётся заново в ближайшем уроке`, `« ${skill.title} » recommencera au prochain cours`, `«${skill.title}» حيبدأ من جديد في الدرس الجاي`) })
    reloadProgress()
  }
  return <div className="desk-main student-detail">
    <section>
      <div className="detail-head"><div><h2 className="display small">{student.displayName}</h2><p className="muted">{[student.group, `${tr(currentLocale(), 'логин', 'identifiant', 'اسم الدخول')} ${student.login}`].filter(Boolean).join(' · ')}</p></div>
        {onOpenProgress && <button type="button" className="ghost small-button " onClick={onOpenProgress}><Icon name="target" size={15} /> {uiText("Прогресс")}</button>}</div>
      <div className="detail-actions"><EditStudent key={`${student.login}|${student.displayName}|${student.group ?? ''}|${participates(student)}`} student={student} groups={groups} request={request} onUpdated={onUpdated} /><PasswordReset student={student} request={request} /></div>
    {!!student.hardModeAllowed && hardCourses && LANGUAGES.some(language => hardCourses[language]) && <p className="hard-ready muted small">
      Hard mode: {LANGUAGES.filter(language => hardCourses[language]).map(language => {
        const course = hardCourses[language]!
        return `${COURSES[language].title} — ${course.ready ? uiText("открыт") : tr(currentLocale(), `осталось тем: ${course.remaining}`, `notions restantes : ${course.remaining}`, `الموضوعات المتبقية: ${course.remaining}`)}`
      }).join(', ')}</p>}
    {!!student.hardModeOn && <p className="hard-note"><Icon name="flame" size={14} /> {uiText("Студент сейчас в hard mode")}</p>}
    {!participates(student) && <p className="muted small participant-note">{uiText("Не участвует в сессии — не учитывается в статистике прогресса.")}</p>}
      {progress && <div className="course-columns">{LANGUAGES.filter(language => progress[language]).map(language => {
        const skills = progress[language]!, level = experience({ skills })
        return <div key={language}>
          <h3 className="lang-badge"><span className={`lang-dot ${COURSES[language].key}`} aria-hidden="true" />{COURSES[language].title}</h3>
          <dl className="course-facts">
            <div><dd>{skills.filter(skillClosed).length} {uiText("из")} {skills.length}</dd><dt>{tr(currentLocale(), 'тем закрыто', 'notions terminées', 'مواضيع مقفولة')}</dt></div>
            <div><dd>{level.level}</dd><dt>{uiText("уровень")}</dt></div>
            <div><dd>{level.iterations}</dd><dt>{tr(currentLocale(), plural(level.iterations, 'итерация', 'итерации', 'итераций'), 'itérations', 'تكرارات')}</dt></div>
            <div><dd>{level.mastered}</dd><dt>{uiText("тем освоено")}</dt></div>
            {!!retakes[language] && <div title={uiText("Повторений пройденных тем с хотя бы одной решённой задачей")}><dd>{retakes[language]}</dd><dt>{uiText("повторений тем")}</dt></div>}
          </dl>
          <DiagnosticSummary skills={skills} />
          <ClosedTopics skills={skills} onReopen={reopen} />
          {!!practice[language]?.length && <PracticeSummary attempts={practice[language]!} student={student} />}
        </div>
      })}</div>}
    </section>
    <section>
    {!lessons ? <p className="muted">{uiText("Загружаем данные…")}</p> : <>
      <h2 className="card-title">{uiText("Уроки")}</h2>
      {lessons.length ? <div className="lesson-list">{lessons.map(l => <button key={l.id} className={openLesson === l.id ? 'lesson-item selected' : 'lesson-item'} aria-pressed={openLesson === l.id} onClick={() => open(l)}>
        <b><span className={`lang-dot ${COURSES[l.language ?? 'JAVA'].key}`} title={COURSES[l.language ?? 'JAVA'].title} /> {COURSES[l.language ?? 'JAVA'].title} {uiText("· урок")} {l.number}</b><span className={l.finishedAt ? '' : 'live'}>{l.finishedAt ? finishedLabel(l) : tr(currentLocale(), `идёт · начат ${fmt(l.startedAt)}`, `en cours · commencé ${fmt(l.startedAt)}`, `جاري · بدأ ${fmt(l.startedAt)}`)}</span>
      </button>)}</div> : <p className="muted">{uiText("Уроков пока нет.")}</p>}
      {openLesson !== null && !detail && <p className="muted"><Spinner /> {uiText("Загружаем урок…")}</p>}
      {detail && <div className="enter">
        <div className="lesson-detail-head">
          <div><b>{COURSES[detail.lesson.language ?? 'JAVA'].title} {uiText("· урок")} {detail.lesson.number}</b>
            <span className={detail.lesson.finishedAt ? 'muted small' : 'live small'}>{detail.lesson.finishedAt ? finishedLabel(detail.lesson) : uiText("идёт сейчас")}</span></div>
          {!detail.lesson.finishedAt && <button className="ghost small-button" onClick={() => finishLesson(detail.lesson)}><Icon name="flag" size={15} /> {uiText("Завершить урок")}</button>}
        </div>
        <h3 className="section-title">{uiText("Задачи и попытки")}</h3>
        {detail.tasks.length ? <div className="detail-task-list">{detail.tasks.map((t, i) => <LessonTaskRow key={t.id} task={t} number={i + 1} language={detail.lesson.language ?? 'JAVA'} onRevoke={() => revoke(detail.lesson, t)} onAccept={submission => accept(detail.lesson, t, submission)} />)}</div>
          : <p className="muted">{uiText("Задач в этом уроке не было.")}</p>}
        <h3 className="section-title">{uiText("Чат")}</h3>
        {detail.chat.length ? <div className="messages static" ref={chatRef}>{detail.chat.map(m => <div key={m.id} className={`message ${m.role === 'STUDENT' ? 'student' : 'assistant'}`}><Markdown>{m.content}</Markdown><small>{m.role === 'STUDENT' ? uiText("Студент") : uiText("Помощник")} · {fmt(m.createdAt)}</small></div>)}</div> : <p className="muted">{uiText("Переписки не было.")}</p>}
      </div>}
    </>}
    </section>
    <section className="student-access">
      <h2 className="card-title">{tr(currentLocale(), 'Доступ', 'Accès', 'الصلاحيات')}</h2>
        <label className="switch-label"><span>{tr(currentLocale(), 'Помощник (LLM)', 'Assistant (LLM)', 'المساعد (LLM)')}</span><Switch checked={!!student.llmEnabled} onChange={toggle} label={tr(currentLocale(), `LLM для ${student.displayName}`, `LLM pour ${student.displayName}`, `المساعد لـ ${student.displayName}`)} /></label>
        <label className="switch-label hard" title={tr(currentLocale(), "Hard mode разрешён: студент сам включает алгоритмические задачи, когда пройдёт курс. Выключи, чтобы запретить.", "Mode difficile autorisé : l’étudiant active lui-même les exercices algorithmiques une fois le cours parcouru. Désactive pour l’interdire.", "الوضع الصعب مسموح: الطالب بيشغّل التمارين الخوارزمية بنفسه لما يكمّل الكورس. اقفلو عشان تمنعو.")}><span className="muted small"><Icon name="flame" size={13} /> Hard</span><Switch checked={!!student.hardModeAllowed} onChange={toggleHard} label={tr(currentLocale(), `Hard mode разрешён для ${student.displayName}`, `Mode difficile autorisé pour ${student.displayName}`, `الوضع الصعب مسموح لـ ${student.displayName}`)} /></label>
      <DeleteAccount student={student} request={request} onDeleted={onDeleted} />
    </section>
  </div>
}

/** Comparable form of a server time: SQLite "2026-12-08 12:00:00" and ISO "2026-12-08T12:00:00Z". */
const timeKey = (value?: string | null) => (value ?? '').slice(0, 19).replace('T', ' ')

/**
 * One task of a lesson in the teacher's view: a compact row (status, topic, attempts, questions to the assistant); opened,
 * the statement and, in time order, the attempts and the assistant messages about the task.
 */
function LessonTaskRow({ task: t, number, language, onRevoke, onAccept }: { task: LessonDetailTask; number: number; language: CourseLanguage; onRevoke: () => void; onAccept: (submission: Id) => void }) {
  const locale = currentLocale()
  const credited = t.submissions.some(a => a.passed && !a.revokedAt)
  const revoked = !credited && t.submissions.some(a => a.revokedAt)
  const status: { key: string; icon: Icon; text: string } = credited ? { key: 'passed', icon: 'check', text: tr(locale, 'решена', 'résolu', 'اتحلّت') }
    : revoked ? { key: 'revoked', icon: 'refresh', text: tr(locale, 'зачёт отменён', 'validation annulée', 'الإجازة أُلغيت') }
    : t.replaced ? { key: 'replaced', icon: 'x', text: t.practice ? uiText("снята в конце тренировки") : t.retakeSkill ? uiText("снята в конце повторения") : uiText("снята с урока") }
    // No attempt yet: the task being worked on (or not reached) is not a failure.
    : !t.submissions.length ? { key: 'untouched', icon: 'clock', text: tr(locale, 'без попыток', 'sans tentative', 'بدون محاولة') }
    : { key: 'open', icon: 'x', text: tr(locale, 'не решена', 'non résolu', 'ما اتحلّت') }
  const questions = t.chat.filter(m => m.role === 'STUDENT').length
  const timeline: { at: string; order: number; attempt?: LessonDetailTask['submissions'][number]; message?: ChatMessage }[] = [
    ...t.submissions.map(a => ({ at: timeKey(a.createdAt), order: 0, attempt: a })),
    ...t.chat.map(m => ({ at: timeKey(m.createdAt), order: 1, message: m })),
  ].sort((a, b) => a.at.localeCompare(b.at) || a.order - b.order)
  const first = timeline[0]?.at
  return <details className={`detail-task compact ${status.key}`}>
    <summary className="detail-task-row">
      <span className={`task-status ${status.key}`} title={status.text}><Icon name={status.icon} size={13} /></span>
      <span className="task-row-main">
        <b>{number}. {!!t.hard && <span className="hard-chip"><Icon name="flame" size={12} /> HARD</span>}{!!t.integrative && <span className="integ-chip"><Icon name="target" size={11} /> {uiText("Комплексная задача")}</span>}{!!t.practice && <span className="retake-chip practice">{uiText("тренировочная аттестация")}</span>}{t.retakeSkill && !t.practice && <span className="retake-chip">{uiText("повторение ·")} {t.retakeSkill}</span>}{t.title}</b>
        <small>{[t.skillTitle, status.text].filter(Boolean).join(' · ')}</small>
      </span>
      <span className="task-row-meta">
        <span title={tr(locale, 'Попыток сдачи', 'Soumissions', 'محاولات التسليم')}><Icon name="play" size={12} /> {t.submissions.length}</span>
        <span title={tr(locale, 'Вопросов помощнику', 'Questions à l’assistant', 'أسئلة للمساعد')}><Icon name="chat" size={12} /> {questions}</span>
        {first && <span className="task-row-time">{fmt(first)}</span>}
      </span>
    </summary>
    <div className="detail-task-body">
      <div className="detail-task-head">
        <details className="task-statement"><summary>{tr(locale, 'Условие', 'Énoncé', 'نص المسألة')}</summary><Markdown>{t.statement}</Markdown></details>
        {credited && <button className="ghost danger small-button" onClick={onRevoke} title={uiText("Студенту придётся решить задачу заново")}><Icon name="refresh" size={14} /> {uiText("Отменить зачёт")}</button>}
      </div>
      {timeline.length ? <div className="task-timeline">{timeline.map(item => item.attempt
        ? <details key={`a${item.attempt.id}`} className="timeline-attempt"><summary className={item.attempt.revokedAt ? 'revoked' : item.attempt.passed ? 'passed' : 'not-passed'}><Icon name={item.attempt.revokedAt ? 'refresh' : item.attempt.passed ? 'check' : 'x'} size={14} /> {item.attempt.revokedAt ? tr(locale, `зачёт отменён ${fmt(item.attempt.revokedAt)}`, `validation annulée ${fmt(item.attempt.revokedAt)}`, `الإجازة أُلغيت ${fmt(item.attempt.revokedAt)}`) : item.attempt.passed ? (item.attempt.acceptedAt ? tr(locale, `засчитано преподавателем ${fmt(item.attempt.acceptedAt)}`, `validé par l’enseignant ${fmt(item.attempt.acceptedAt)}`, `أجازه الأستاذ ${fmt(item.attempt.acceptedAt)}`) : uiText("принято")) : uiText("не принято")} · {fmt(item.attempt.createdAt)}</summary>{!credited && !item.attempt.passed && !item.attempt.revokedAt && <button className="ghost small-button accept-attempt" onClick={() => onAccept(item.attempt!.id)} title={tr(locale, 'Проверка отклонила решение, но ты считаешь его верным', 'La vérification a rejeté la solution, mais tu la considères correcte', 'الفحص رفض الحل، لكن انت شايفو صحيح')}><Icon name="check" size={14} /> {tr(locale, 'Засчитать', 'Valider', 'أجِز')}</button>}<pre>{item.attempt.sourceCode}</pre>{item.attempt.grader === 'LLM' && <p className="grader-label"><Icon name="sparkle" size={13} /> {tr(currentLocale(), "Подход проверил помощник", "Démarche vérifiée par l’assistant", "المساعد راجع الطريقة")}</p>}{item.attempt.review ? <ReviewVerdict review={item.attempt.review} /> : item.attempt.output && <pre>{item.attempt.output}</pre>}{item.attempt.console && <ConsolePanel run={item.attempt.console} origin="attempt" language={language} />}</details>
        : <div key={`m${item.message!.id}`} className={`message ${item.message!.role === 'STUDENT' ? 'student' : 'assistant'}`}><Markdown>{item.message!.content}</Markdown><small>{item.message!.role === 'STUDENT' ? uiText("Студент") : uiText("Помощник")} · {fmt(item.message!.createdAt)}</small></div>)}</div>
        : <p className="muted small">{uiText("Попыток не было.")}</p>}
    </div>
  </details>
}

/** Irreversible, so the teacher types the student's login to confirm; the server checks it too. */
function DeleteAccount({ student, request, onDeleted }: { student: Student; request: Request; onDeleted: () => void }) {
  const [open, setOpen] = useState(false); const [typed, setTyped] = useState(''); const [deleting, setDeleting] = useState(false)
  const toast = useToast()
  const matches = typed.trim() === student.login
  async function confirm(e: FormEvent) {
    e.preventDefault(); if (!matches) return
    setDeleting(true)
    const result = await request(() => remove<{ lessons: number; submissions: number }>(`/admin/students/${student.id}`, { confirmLogin: typed.trim() }))
    setDeleting(false)
    if (!result) return
    toast({ tone: 'info', icon: 'user', title: tr(currentLocale(), `Аккаунт ${student.displayName} удалён`, `Compte de ${student.displayName} supprimé`, `حساب ${student.displayName} اتحذف`), text: tr(currentLocale(), `Уроков: ${result.lessons}, отправок решений: ${result.submissions}`, `Cours : ${result.lessons}, solutions envoyées : ${result.submissions}`, `الدروس: ${result.lessons}، الحلول المرسلة: ${result.submissions}`) })
    onDeleted()
  }
  if (!open) return <div className="danger-zone"><button className="ghost danger small-button" onClick={() => setOpen(true)}><Icon name="x" size={15} /> {uiText("Удалить аккаунт")}</button></div>
  return <form className="danger-zone open enter" onSubmit={confirm} autoComplete="off">
    <b>{uiText("Удалить аккаунт")} {student.displayName}?</b>
    <p className="muted small">{tr(currentLocale(), "Будут удалены вход в систему, диагностика, все уроки, решения, переписка с помощником и прогресс по обоим курсам. Восстановить их нельзя. Статистика обращений к LLM останется в аналитике без привязки к студенту.", "Le compte, le diagnostic, les leçons, les solutions, les échanges avec l’assistant et la progression des deux cours seront supprimés définitivement. Les statistiques LLM resteront dans les analyses sans lien avec l’étudiant.", "سيتم حذف الحساب والتشخيص والدروس والحلول والمحادثات والتقدم في الكورسين نهائياً. ستبقى إحصاءات المساعد دون ربطها بالطالب.")}</p>
    <label className="small">{uiText("Чтобы подтвердить, введи логин")} <code>{student.login}</code>
      <input value={typed} onChange={e => setTyped(e.target.value)} autoCapitalize="none" spellCheck={false} aria-invalid={typed.length > 0 && !matches} autoFocus />
    </label>
    <div className="password-row">
      <button className="danger-solid" disabled={!matches || deleting}>{deleting ? <><Spinner /> {uiText("Удаляем…")}</> : uiText("Удалить навсегда")}</button>
      <button type="button" className="ghost" onClick={() => { setOpen(false); setTyped('') }}>{uiText("Отмена")}</button>
    </div>
  </form>
}
