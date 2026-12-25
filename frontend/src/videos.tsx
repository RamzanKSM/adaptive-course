import { FormEvent, ReactNode, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { api, patch, post, remove } from './api'
import { currentLocale, tr } from './locale'
import { Icon } from './fx'
import type { CourseLanguage } from './types'
import './videos.css'

type Request = <T>(action: () => Promise<T>) => Promise<T | undefined>
const t = (ru: string, fr: string, ar: string) => tr(currentLocale(), ru, fr, ar)

/** A video on the current topic as the student sees it: their own place in it and whether they watched it. */
export type TopicVideo = { id: number; title: string; description: string; durationSeconds: number | null; subtitles: boolean; version: string | null; position: number; opened: boolean; completed: boolean }

export const clockTime = (seconds: number) => { const s = Math.max(0, Math.floor(seconds)); const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, r = s % 60; return `${h ? `${h}:${String(m).padStart(2, '0')}` : m}:${String(r).padStart(2, '0')}` }
const minutes = (seconds: number | null) => { const n = Math.max(1, Math.round((seconds ?? 0) / 60)); return t(`${n} мин`, `${n} min`, `${n} د`) }

/** Videos on this topic for the student; none while off (practice attestation) or when the server says a test runs. Errors stay silent: a video is optional. */
export function useTopicVideos(skill: string | null | undefined, off: boolean) {
  const [videos, setVideos] = useState<TopicVideo[]>([])
  useEffect(() => {
    setVideos([])
    if (!skill || off) return
    let live = true
    api<{ videos: TopicVideo[] }>(`/videos?skill=${encodeURIComponent(skill)}`).then(v => { if (live) setVideos(v.videos) }).catch(() => {})
    return () => { live = false }
  }, [skill, off])
  const update = useCallback((id: number, change: Partial<TopicVideo>) => setVideos(vs => vs.map(v => v.id === id ? { ...v, ...change } : v)), [])
  return { videos, update }
}

/** The quiet offer beside the lecture: «Есть видео по этой теме · 6 мин» and «Смотреть»; the player opens over the page. */
export function VideoOffer({ videos, update, className }: { videos: TopicVideo[]; update: (id: number, change: Partial<TopicVideo>) => void; className?: string }) {
  const [open, setOpen] = useState<TopicVideo | null>(null)
  if (!videos.length) return null
  return <div className={`video-offers ${className ?? ''}`}>
    {videos.map(v => {
      const resume = !v.completed && v.position > 5
      return <div key={v.id} className="video-offer">
        <span className="video-offer-icon" aria-hidden="true"><Icon name="play" size={14} /></span>
        <span className="video-offer-text">
          <b>{videos.length > 1 ? v.title : t('Есть видео по этой теме', 'Une vidéo sur cette notion', 'في فيديو عن الموضوع ده')}</b>
          <small>{[videos.length > 1 ? null : v.title, minutes(v.durationSeconds), v.completed ? t('просмотрено', 'vue', 'اتشاف') : resume ? t(`остановился на ${clockTime(v.position)}`, `arrêté à ${clockTime(v.position)}`, `وقفت عند ${clockTime(v.position)}`) : null].filter(Boolean).join(' · ')}</small>
        </span>
        <button type="button" className="secondary video-offer-button" onClick={() => setOpen(v)}>{resume ? t('Продолжить', 'Reprendre', 'كمّل') : t('Смотреть', 'Regarder', 'شوف')}</button>
      </div>
    })}
    {open && <VideoPlayerDialog video={open} onProgress={change => update(open.id, change)} onClose={() => setOpen(null)} />}
  </div>
}

/** Reports the player's place: on opening, every 15 s of playing, on pause, at the end and on closing. Played time counts only real playback. */
function useWatchReports(id: number, record: boolean, onProgress?: (change: Partial<TopicVideo>) => void) {
  const played = useRef(0), last = useRef<number | null>(null), sent = useRef(Date.now())
  const send = useCallback((video: HTMLVideoElement | null, extra: { opened?: boolean; ended?: boolean } = {}, closing = false) => {
    if (!record) return
    const body = { position: video ? video.currentTime : 0, played: played.current, ...extra }
    played.current = 0; sent.current = Date.now()
    const done = (r: { position: number; completed: boolean }) => onProgress?.({ position: r.position, completed: r.completed, opened: true })
    if (closing) {
      fetch(`/api/videos/${id}/progress`, { method: 'POST', credentials: 'include', keepalive: true, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
        .then(r => r.ok ? r.json() : null).then(r => { if (r) done(r) }).catch(() => {})
      onProgress?.({ position: extra.ended ? 0 : body.position, opened: true })
    } else post<{ position: number; completed: boolean }>(`/videos/${id}/progress`, body).then(done).catch(() => {})
  }, [id, record, onProgress])
  const onTime = useCallback((video: HTMLVideoElement) => {
    const now = video.currentTime
    if (last.current !== null && !video.paused && !video.seeking) { const delta = now - last.current; if (delta > 0 && delta < 3) played.current += delta }
    last.current = now
    if (!video.paused && Date.now() - sent.current > 15_000) send(video)
  }, [send])
  const onSeek = useCallback((video: HTMLVideoElement) => { last.current = video.currentTime }, [])
  return { send, onTime, onSeek }
}

/** The player over the page: continues from the student's place, subtitles if there are any, Escape or the cross closes it. */
export function VideoPlayerDialog({ video, onClose, onProgress, record = true }: { video: Pick<TopicVideo, 'id' | 'title' | 'description' | 'subtitles' | 'version' | 'position' | 'completed'>; onClose: () => void; onProgress?: (change: Partial<TopicVideo>) => void; record?: boolean }) {
  const element = useRef<HTMLVideoElement>(null)
  const { send, onTime, onSeek } = useWatchReports(video.id, record, onProgress)
  const close = useCallback(() => { send(element.current, {}, true); onClose() }, [send, onClose])
  useEffect(() => {
    send(null, { opened: true })
    const onKey = (e: globalThis.KeyboardEvent) => { if (e.key === 'Escape') close() }
    const onHide = () => send(element.current, {}, true)
    window.addEventListener('keydown', onKey); window.addEventListener('pagehide', onHide)
    return () => { window.removeEventListener('keydown', onKey); window.removeEventListener('pagehide', onHide) }
  }, []) // eslint-disable-line react-hooks/exhaustive-deps
  const version = encodeURIComponent(video.version ?? '')
  // In a portal: the lesson's entrance animation leaves a transform, which would trap position: fixed inside the lesson.
  return createPortal(<div className="video-backdrop" onClick={close}>
    <div className="video-dialog" role="dialog" aria-modal="true" aria-labelledby={`video-title-${video.id}`} onClick={e => e.stopPropagation()}>
      <header className="video-dialog-head">
        <h2 id={`video-title-${video.id}`}>{video.title}</h2>
        <button type="button" className="ghost video-close" onClick={close} aria-label={t('Закрыть видео', 'Fermer la vidéo', 'اقفل الفيديو')} autoFocus><Icon name="x" /></button>
      </header>
      <video ref={element} controls autoPlay playsInline preload="metadata" src={`/api/videos/${video.id}/file?v=${version}`}
        onLoadedMetadata={e => { const v = e.currentTarget; if (!video.completed && video.position > 0 && video.position < v.duration - 3) v.currentTime = video.position }}
        onTimeUpdate={e => onTime(e.currentTarget)} onSeeked={e => onSeek(e.currentTarget)} onPause={e => { if (!e.currentTarget.ended) send(e.currentTarget) }} onEnded={e => send(e.currentTarget, { ended: true })}>
        {video.subtitles && <track kind="subtitles" srcLang="ru" label="Русский" src={`/api/videos/${video.id}/subtitles?v=${version}`} />}
      </video>
      {video.description && <p className="video-description">{video.description}</p>}
      <p className="muted small video-note">{t('Смотреть не обязательно: на прогресс это не влияет. Место, где ты остановился, запоминается.', 'Regarder n’est pas obligatoire et ne change pas ta progression. L’endroit où tu t’arrêtes est retenu.', 'المشاهدة مش إجبارية وما بتأثر على تقدمك. المكان اللي وقفت فيه بيتحفظ.')}</p>
    </div>
  </div>, document.body)
}

// ───────────────────────────── Teacher: «Видеолекции» ─────────────────────────────

type AdminVideo = {
  id: number; language: CourseLanguage; title: string; description: string; active: boolean; uploaded: boolean; durationSeconds: number | null
  sizeBytes: number | null; uploadedAt: string | null; subtitles: boolean; skills: string[]; opened: number; completed: number
}
type CourseSkill = { code: string; title: string; language: CourseLanguage; block: number; number: number }
type Storage = { dir: string; freeBytes: number | null; maxUploadBytes: number }
type ViewStudent = { id: number; name: string; login: string; openedAt: string | null; lastSeenAt: string | null; opens: number; watchedPercent: number; completedAt: string | null }
type ViewGroup = { group: string | null; students: ViewStudent[]; opened: number; completed: number }

const megabytes = (bytes: number | null) => bytes == null ? '—' : bytes >= 1 << 30 ? `${(bytes / (1 << 30)).toFixed(1)} ГБ` : `${Math.round(bytes / (1 << 20))} МБ`
const dateText = (value: string | null) => value ? new Date(value).toLocaleString(currentLocale(), { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) : ''
const titleFromFile = (name: string) => name.replace(/\.[^.]+$/, '').replace(/\.ru$/, '').replace(/[-_]+/g, ' ').trim()

/** Sends a file as the raw body of a PUT (the server streams it to disk), with upload progress. */
function putFile<T>(path: string, file: File, type: string, onProgress?: (share: number) => void): Promise<T> {
  return new Promise((resolve, reject) => {
    const x = new XMLHttpRequest()
    x.open('PUT', `/api${path}`); x.withCredentials = true; x.setRequestHeader('Content-Type', type); x.setRequestHeader('Accept-Language', currentLocale())
    x.upload.onprogress = e => { if (e.lengthComputable) onProgress?.(e.loaded / e.total) }
    x.onload = () => {
      let body: { message?: string } | null = null
      try { body = JSON.parse(x.responseText) } catch { /* not JSON */ }
      if (x.status >= 200 && x.status < 300) resolve(body as T)
      else reject(new Error(body?.message || (x.status === 413 ? t('Файл слишком большой для сервера', 'Fichier trop gros pour le serveur', 'الملف كبير على السيرفر') : t(`Ошибка загрузки (${x.status})`, `Erreur d’envoi (${x.status})`, `خطأ في الرفع (${x.status})`))))
    }
    x.onerror = () => reject(new Error(t('Связь прервалась во время загрузки', 'Connexion interrompue pendant l’envoi', 'الاتصال انقطع أثناء الرفع')))
    x.send(file)
  })
}

/** Topics of one course grouped by diagnostic block, numbered as in the course; a click adds or removes one. */
function TopicPicker({ skills, language, value, onChange }: { skills: CourseSkill[]; language: CourseLanguage; value: string[]; onChange: (codes: string[]) => void }) {
  const blocks = useMemo(() => {
    const byBlock = new Map<number, CourseSkill[]>()
    for (const s of skills) if (s.language === language) byBlock.set(s.block, [...(byBlock.get(s.block) ?? []), s])
    return [...byBlock.entries()].sort((a, b) => a[0] - b[0])
  }, [skills, language])
  const toggle = (code: string) => onChange(value.includes(code) ? value.filter(c => c !== code) : [...value, code])
  return <div className="video-topics" role="group" aria-label={t('Темы ролика', 'Notions de la vidéo', 'مواضيع الفيديو')}>
    {blocks.map(([block, list]) => <div key={block} className="video-topic-block">
      <small className="muted">{t(`Блок ${block}`, `Bloc ${block}`, `البلوك ${block}`)}</small>
      <div className="topic-filters">{list.map(s => <button key={s.code} type="button" className={value.includes(s.code) ? 'active' : ''} aria-pressed={value.includes(s.code)} onClick={() => toggle(s.code)}><span>{s.number}</span>{s.title}</button>)}</div>
    </div>)}
  </div>
}

export function VideoLecturesAdmin({ request }: { request: Request }) {
  const [data, setData] = useState<{ videos: AdminVideo[]; skills: CourseSkill[]; storage: Storage } | null>(null)
  const [course, setCourse] = useState<CourseLanguage | ''>('')
  const [adding, setAdding] = useState(false)
  const [openId, setOpenId] = useState<number | null>(null)
  const load = useCallback(() => request(() => api<{ videos: AdminVideo[]; skills: CourseSkill[]; storage: Storage }>('/admin/videos')).then(v => { if (v) setData(v) }), [request])
  useEffect(() => { load() }, [load])
  const replace = useCallback((video: AdminVideo) => setData(d => d && { ...d, videos: d.videos.some(v => v.id === video.id) ? d.videos.map(v => v.id === video.id ? video : v) : [...d.videos, video] }), [])
  const skillTitle = useMemo(() => new Map((data?.skills ?? []).map(s => [s.code, s])), [data])
  const shown = data?.videos.filter(v => !course || v.language === course) ?? []
  return <section className="analytics videos-admin">
    <header className="desk-bar">
      <h1 className="display small">{t('Видеолекции', 'Vidéos de cours', 'محاضرات فيديو')}</h1>
      <div className="topic-filters" role="group" aria-label={t('Курс', 'Cours', 'الكورس')}>
        {(['', 'JAVA', 'PYTHON'] as const).map(c => <button key={c} type="button" className={course === c ? 'active' : ''} aria-pressed={course === c} onClick={() => setCourse(c)}>
          {c === '' ? t('Все', 'Tous', 'الكل') : c === 'JAVA' ? 'Java' : 'Python'}<span>{data ? data.videos.filter(v => !c || v.language === c).length : ''}</span></button>)}
      </div>
      <div className="desk-bar-end">
        {data?.storage.freeBytes != null && <span className="muted small">{t(`Свободно на диске: ${megabytes(data.storage.freeBytes)}`, `Espace libre : ${megabytes(data.storage.freeBytes)}`, `المساحة الفاضية: ${megabytes(data.storage.freeBytes)}`)}</span>}
        <button type="button" className="primary" onClick={() => setAdding(a => !a)}><Icon name="plus" size={16} /> {t('Загрузить ролик', 'Ajouter une vidéo', 'ارفع فيديو')}</button>
      </div>
    </header>
    <p className="muted small video-admin-note">{t('Студент видит предложение посмотреть ролик рядом с лекцией, когда тема его задачи есть в темах ролика. Смотреть не обязательно, на прогресс не влияет. В тесте у доски и в аттестациях ролики не предлагаются.', 'L’étudiant voit la proposition à côté de la leçon quand la notion de son exercice fait partie des notions de la vidéo. Facultatif, sans effet sur la progression. Pas de vidéos pendant les tests au tableau et les évaluations.', 'الطالب بيشوف اقتراح الفيديو جنب المحاضرة لما يكون موضوع تمرينه من مواضيع الفيديو. اختياري وما بيأثر على التقدم. ما في فيديوهات أثناء اختبار السبورة والامتحانات.')}</p>
    {adding && data && <VideoUploadForm request={request} skills={data.skills} storage={data.storage} initialCourse={course || 'PYTHON'} onDone={video => { replace(video); setAdding(false); setOpenId(video.id) }} onCancel={() => setAdding(false)} />}
    {!data ? <p className="muted">{t('Загружаем…', 'Chargement…', 'جاري التحميل…')}</p>
      : !shown.length ? <div className="card"><p className="muted">{t('Роликов пока нет.', 'Aucune vidéo pour le moment.', 'ما في فيديوهات لسه.')}</p></div>
        : <ul className="video-list">{shown.map(v => <li key={v.id} className={`video-row ${openId === v.id ? 'open' : ''} ${v.active ? '' : 'hidden-video'}`}>
          <button type="button" className="video-row-head" aria-expanded={openId === v.id} onClick={() => setOpenId(id => id === v.id ? null : v.id)}>
            <span className="video-row-title"><b>{v.title}</b>
              <small className="muted">{[v.language === 'JAVA' ? 'Java' : 'Python', v.durationSeconds ? clockTime(v.durationSeconds) : null, v.uploaded ? megabytes(v.sizeBytes) : t('файл не загружен', 'fichier absent', 'الملف ما اترفع'), v.subtitles ? t('субтитры', 'sous-titres', 'ترجمة') : null].filter(Boolean).join(' · ')}</small>
              <span className="video-row-topics">{v.skills.length ? v.skills.map(code => { const s = skillTitle.get(code); return <span key={code} className="pill">{s ? `${s.number}. ${s.title}` : code}</span> }) : <span className="pill">{t('без тем', 'sans notion', 'بدون مواضيع')}</span>}</span>
            </span>
            <span className="video-row-stats">
              {!v.active && <span className="status-pill timeout">{t('скрыт', 'masquée', 'مخفي')}</span>}
              <span title={t('Студенты, которые открыли ролик / досмотрели до конца', 'Étudiants qui ont ouvert / regardé jusqu’au bout', 'الطلاب اللي فتحوا / كملوا الفيديو')}>{t(`открыли ${v.opened} · досмотрели ${v.completed}`, `ouverte ${v.opened} · vue ${v.completed}`, `فتحوه ${v.opened} · كملوه ${v.completed}`)}</span>
              <Icon name="down" size={16} />
            </span>
          </button>
          {openId === v.id && <VideoDetails request={request} video={v} skills={data.skills} storage={data.storage} onChange={replace} onDeleted={() => { setOpenId(null); load() }} />}
        </li>)}</ul>}
  </section>
}

function VideoUploadForm({ request, skills, storage, initialCourse, onDone, onCancel }: { request: Request; skills: CourseSkill[]; storage: Storage; initialCourse: CourseLanguage; onDone: (video: AdminVideo) => void; onCancel: () => void }) {
  const [file, setFile] = useState<File | null>(null), [subtitles, setSubtitles] = useState<File | null>(null)
  const [title, setTitle] = useState(''), [description, setDescription] = useState('')
  const [language, setLanguage] = useState<CourseLanguage>(initialCourse), [topics, setTopics] = useState<string[]>([])
  const [progress, setProgress] = useState<number | null>(null), [error, setError] = useState('')
  const [createdId, setCreatedId] = useState<number | null>(null)
  const preview = useMemo(() => file ? URL.createObjectURL(file) : null, [file])
  useEffect(() => () => { if (preview) URL.revokeObjectURL(preview) }, [preview])
  async function submit(e: FormEvent) {
    e.preventDefault(); if (!file) return
    if (file.size > storage.maxUploadBytes) { setError(t(`Файл больше ${megabytes(storage.maxUploadBytes)}`, `Fichier de plus de ${megabytes(storage.maxUploadBytes)}`, `الملف أكبر من ${megabytes(storage.maxUploadBytes)}`)); return }
    setError(''); setProgress(0)
    // A failed upload keeps the form: the retry sends the file to the video already created, not to a new one.
    const meta = { title, description, language, skills: topics }
    const created = await request(() => createdId === null ? post<AdminVideo>('/admin/videos', { ...meta, active: true }) : patch<AdminVideo>(`/admin/videos/${createdId}`, meta))
    if (!created) { setProgress(null); return }
    setCreatedId(created.id)
    try {
      let video = await putFile<AdminVideo>(`/admin/videos/${created.id}/file`, file, 'video/mp4', setProgress)
      if (subtitles) video = await putFile<AdminVideo>(`/admin/videos/${created.id}/subtitles`, subtitles, 'text/vtt')
      onDone(video)
    } catch (err) { setError((err as Error).message); setProgress(null) }
  }
  return <form className="card video-form enter" onSubmit={submit}>
    <h2 className="card-title">{t('Новый ролик', 'Nouvelle vidéo', 'فيديو جديد')}</h2>
    <div className="video-form-grid">
      <div className="video-form-fields">
        <label>{t('Файл MP4', 'Fichier MP4', 'ملف MP4')}<input type="file" accept="video/mp4,.mp4" required onChange={e => { const f = e.target.files?.[0] ?? null; setFile(f); if (f && !title) setTitle(titleFromFile(f.name)) }} /></label>
        <label>{t('Название', 'Titre', 'العنوان')}<input value={title} required maxLength={200} onChange={e => setTitle(e.target.value)} /></label>
        <label>{t('Курс', 'Cours', 'الكورس')}<select value={language} onChange={e => { setLanguage(e.target.value as CourseLanguage); setTopics([]) }}><option value="JAVA">Java</option><option value="PYTHON">Python</option></select></label>
        <label>{t('Описание (необязательно)', 'Description (facultatif)', 'الوصف (اختياري)')}<textarea rows={2} value={description} maxLength={2000} onChange={e => setDescription(e.target.value)} /></label>
        <label>{t('Субтитры .vtt или .srt (необязательно)', 'Sous-titres .vtt ou .srt (facultatif)', 'ترجمة .vtt أو .srt (اختياري)')}<input type="file" accept=".vtt,.srt,text/vtt" onChange={e => setSubtitles(e.target.files?.[0] ?? null)} /></label>
      </div>
      {preview && <video className="video-preview" src={preview} controls preload="metadata" />}
    </div>
    <h3 className="video-form-sub">{t('Темы', 'Notions', 'المواضيع')} <small className="muted">{t(`выбрано: ${topics.length}`, `choisies : ${topics.length}`, `مختارة: ${topics.length}`)}</small></h3>
    <TopicPicker skills={skills} language={language} value={topics} onChange={setTopics} />
    {progress !== null && <div className="video-progress" role="progressbar" aria-valuenow={Math.round(progress * 100)} aria-valuemin={0} aria-valuemax={100}><i style={{ width: `${progress * 100}%` }} /><span>{Math.round(progress * 100)}%</span></div>}
    {error && <p className="form-error" role="alert">{error}</p>}
    <div className="video-form-actions">
      <button type="button" className="ghost" disabled={progress !== null} onClick={onCancel}>{t('Отмена', 'Annuler', 'إلغاء')}</button>
      <button className="primary" disabled={!file || progress !== null}>{progress !== null ? t('Загружаем…', 'Envoi…', 'جاري الرفع…') : t('Загрузить', 'Envoyer', 'ارفع')}</button>
    </div>
  </form>
}

function VideoDetails({ request, video, skills, storage, onChange, onDeleted }: { request: Request; video: AdminVideo; skills: CourseSkill[]; storage: Storage; onChange: (video: AdminVideo) => void; onDeleted: () => void }) {
  const [title, setTitle] = useState(video.title), [description, setDescription] = useState(video.description)
  const [language, setLanguage] = useState(video.language), [topics, setTopics] = useState(video.skills)
  const [busy, setBusy] = useState(false), [progress, setProgress] = useState<number | null>(null), [error, setError] = useState('')
  const [views, setViews] = useState<ViewGroup[] | null>(null)
  const [preview, setPreview] = useState(false)
  useEffect(() => { request(() => api<{ groups: ViewGroup[] }>(`/admin/videos/${video.id}/views`)).then(v => { if (v) setViews(v.groups) }) }, [request, video.id, video.opened, video.completed])
  const changed = title !== video.title || description !== video.description || language !== video.language || topics.join() !== video.skills.join()
  async function save(e: FormEvent) {
    e.preventDefault(); setBusy(true)
    const updated = await request(() => patch<AdminVideo>(`/admin/videos/${video.id}`, { title, description, language, skills: topics })); setBusy(false)
    if (updated) onChange(updated)
  }
  async function toggleActive() { setBusy(true); const updated = await request(() => patch<AdminVideo>(`/admin/videos/${video.id}`, { active: !video.active })); setBusy(false); if (updated) onChange(updated) }
  async function upload(file: File, kind: 'file' | 'subtitles') {
    if (kind === 'file' && file.size > storage.maxUploadBytes) { setError(t(`Файл больше ${megabytes(storage.maxUploadBytes)}`, `Fichier de plus de ${megabytes(storage.maxUploadBytes)}`, `الملف أكبر من ${megabytes(storage.maxUploadBytes)}`)); return }
    setError(''); setProgress(kind === 'file' ? 0 : null); setBusy(true)
    try { onChange(await putFile<AdminVideo>(`/admin/videos/${video.id}/${kind}`, file, kind === 'file' ? 'video/mp4' : 'text/vtt', kind === 'file' ? setProgress : undefined)) }
    catch (err) { setError((err as Error).message) }
    setProgress(null); setBusy(false)
  }
  async function dropSubtitles() { const updated = await request(() => remove<AdminVideo>(`/admin/videos/${video.id}/subtitles`)); if (updated) onChange(updated) }
  async function drop() {
    if (!window.confirm(t(`Удалить ролик «${video.title}» вместе с файлом и статистикой просмотров? Это нельзя отменить. Чтобы просто убрать его у студентов, нажми «Скрыть от студентов».`, `Supprimer « ${video.title} » avec le fichier et les statistiques ? C’est définitif. Pour la retirer aux étudiants, choisis « Masquer ».`, `تمسح «${video.title}» مع الملف والإحصائيات؟ ما بتقدر ترجعه. عشان تخفيه بس من الطلاب، اختار «إخفاء».`))) return
    setBusy(true); const done = await request(() => remove(`/admin/videos/${video.id}`)); setBusy(false)
    if (done) onDeleted()
  }
  const fileInput = (kind: 'file' | 'subtitles', label: ReactNode, accept: string) => <label className="secondary file-button">{label}<input type="file" accept={accept} hidden disabled={busy} onChange={e => { const f = e.target.files?.[0]; e.target.value = ''; if (f) upload(f, kind) }} /></label>
  return <div className="video-details">
    <div className="video-details-grid">
      <div>
        {video.uploaded ? preview ? <video className="video-preview" controls autoPlay preload="metadata" src={`/api/videos/${video.id}/file?v=${encodeURIComponent(video.uploadedAt ?? '')}`}>
          {video.subtitles && <track kind="subtitles" srcLang="ru" label="Русский" default src={`/api/videos/${video.id}/subtitles?v=${encodeURIComponent(video.uploadedAt ?? '')}`} />}</video>
          : <button type="button" className="video-preview video-preview-start" onClick={() => setPreview(true)}><Icon name="play" size={28} /><span>{t('Предпросмотр', 'Aperçu', 'معاينة')}</span></button>
          : <p className="muted">{t('Файл ещё не загружен.', 'Le fichier n’est pas encore envoyé.', 'الملف ما اترفع لسه.')}</p>}
        <p className="muted small">{video.uploadedAt ? t(`Загружен ${dateText(video.uploadedAt)}`, `Envoyée le ${dateText(video.uploadedAt)}`, `اترفع ${dateText(video.uploadedAt)}`) : ''}</p>
        <div className="video-file-actions">
          {fileInput('file', <><Icon name="refresh" size={15} /> {video.uploaded ? t('Заменить файл', 'Remplacer le fichier', 'غيّر الملف') : t('Загрузить файл', 'Envoyer le fichier', 'ارفع الملف')}</>, 'video/mp4,.mp4')}
          {fileInput('subtitles', <>{video.subtitles ? t('Заменить субтитры', 'Remplacer les sous-titres', 'غيّر الترجمة') : t('Добавить субтитры', 'Ajouter des sous-titres', 'ضيف ترجمة')}</>, '.vtt,.srt,text/vtt')}
          {video.subtitles && <button type="button" className="ghost" disabled={busy} onClick={dropSubtitles}>{t('Убрать субтитры', 'Retirer les sous-titres', 'شيل الترجمة')}</button>}
        </div>
        {progress !== null && <div className="video-progress" role="progressbar" aria-valuenow={Math.round(progress * 100)} aria-valuemin={0} aria-valuemax={100}><i style={{ width: `${progress * 100}%` }} /><span>{Math.round(progress * 100)}%</span></div>}
        {error && <p className="form-error" role="alert">{error}</p>}
      </div>
      <form className="video-form-fields" onSubmit={save}>
        <label>{t('Название', 'Titre', 'العنوان')}<input value={title} required maxLength={200} onChange={e => setTitle(e.target.value)} /></label>
        <label>{t('Курс', 'Cours', 'الكورس')}<select value={language} onChange={e => { setLanguage(e.target.value as CourseLanguage); setTopics([]) }}><option value="JAVA">Java</option><option value="PYTHON">Python</option></select></label>
        <label>{t('Описание', 'Description', 'الوصف')}<textarea rows={2} value={description} maxLength={2000} onChange={e => setDescription(e.target.value)} /></label>
        <div className="video-form-actions">
          <button type="button" className="ghost danger" disabled={busy} onClick={drop}>{t('Удалить', 'Supprimer', 'امسح')}</button>
          <button type="button" className="secondary" disabled={busy} onClick={toggleActive}>{video.active ? t('Скрыть от студентов', 'Masquer aux étudiants', 'خبيه من الطلاب') : t('Показать студентам', 'Montrer aux étudiants', 'وريه للطلاب')}</button>
          <button className="primary" disabled={busy || !changed}>{t('Сохранить', 'Enregistrer', 'احفظ')}</button>
        </div>
      </form>
    </div>
    <h3 className="video-form-sub">{t('Темы', 'Notions', 'المواضيع')} <small className="muted">{t(`выбрано: ${topics.length}`, `choisies : ${topics.length}`, `مختارة: ${topics.length}`)}{topics.join() !== video.skills.join() ? t(' · не сохранено', ' · non enregistré', ' · ما اتحفظ') : ''}</small></h3>
    <TopicPicker skills={skills} language={language} value={topics} onChange={setTopics} />
    <h3 className="video-form-sub">{t('Просмотры', 'Vues', 'المشاهدات')}</h3>
    {!views ? <p className="muted small">{t('Загружаем…', 'Chargement…', 'جاري التحميل…')}</p> : !views.length ? <p className="muted small">{t('Студентов этого курса пока нет.', 'Pas encore d’étudiants dans ce cours.', 'ما في طلاب في الكورس ده لسه.')}</p>
      : <div className="video-views">{views.map(g => <details key={g.group ?? ''} className="fold" open={views.length === 1}>
        <summary><span>{g.group ?? t('Без группы', 'Sans groupe', 'بدون مجموعة')}</span><small className="muted">{t(`открыли ${g.opened} из ${g.students.length} · досмотрели ${g.completed}`, `ouverte ${g.opened} sur ${g.students.length} · vue ${g.completed}`, `فتحوه ${g.opened} من ${g.students.length} · كملوه ${g.completed}`)}</small><Icon name="down" size={16} /></summary>
        <div className="fold-body table-scroll"><table className="data-table"><thead><tr><th>{t('Студент', 'Étudiant', 'الطالب')}</th><th>{t('Открыл', 'Ouverte', 'فتح')}</th><th>{t('Просмотрено', 'Regardé', 'اتشاف')}</th><th>{t('До конца', 'Jusqu’au bout', 'للآخر')}</th></tr></thead>
          <tbody>{g.students.map(s => <tr key={s.id}><td>{s.name}</td><td>{s.openedAt ? `${dateText(s.openedAt)}${s.opens > 1 ? ` · ×${s.opens}` : ''}` : <span className="muted">—</span>}</td>
            <td>{s.openedAt ? `${s.watchedPercent}%` : ''}</td><td>{s.completedAt ? <span className="topic-state mastered"><Icon name="check" size={14} /> {dateText(s.completedAt)}</span> : ''}</td></tr>)}</tbody></table></div>
      </details>)}</div>}
  </div>
}
