import { useEffect, useRef, useState } from 'react'
import CodeMirror, { EditorView } from '@uiw/react-codemirror'
import { java } from '@codemirror/lang-java'
import { python } from '@codemirror/lang-python'
import { api } from './api'
import { Icon } from './fx'
import { parseDate } from './game'
import { currentLocale, tr } from './locale'
import type { CourseLanguage, Id, PracticeAttempt, PracticeResult } from './types'
import './PracticeDraftHistory.css'

type Draft = { taskTitle: string; language: CourseLanguage; result: PracticeResult | null; code: string | null; updatedAt: string | null }
const extensions = { JAVA: [java(), EditorView.lineWrapping], PYTHON: [python(), EditorView.lineWrapping] }
const resultText = (r: PracticeResult | null) => {
  const l = currentLocale()
  return r === 'IN_TIME' ? tr(l, 'в срок', 'dans les temps', 'في الزمن') : r === 'LATE' ? tr(l, 'после времени', 'hors délai', 'بعد الزمن') : r === 'NOT_SOLVED' ? tr(l, 'без решения', 'sans solution', 'بدون حل') : tr(l, 'идёт', 'en cours', 'جاري')
}
const dateText = (s: string) => { const d = parseDate(s); return Number.isNaN(d.getTime()) ? s : d.toLocaleString(currentLocale(), { dateStyle: 'medium', timeStyle: 'short' }) }
export function PracticeDraftHistory({ attempts, studentId, studentName }: { attempts: PracticeAttempt[]; studentId: Id; studentName: string }) {
  const [all, setAll] = useState(false), [selected, setSelected] = useState<PracticeAttempt | null>(null)
  const [draft, setDraft] = useState<Draft | null>(null), [error, setError] = useState(false), [copyState, setCopyState] = useState('')
  const dialog = useRef<HTMLDialogElement>(null), trigger = useRef<HTMLButtonElement | null>(null)
  const locale = currentLocale()
  useEffect(() => {
    if (!selected) return
    let active = true
    setDraft(null); setError(false); setCopyState(''); dialog.current?.showModal()
    api<Draft>(`/admin/students/${studentId}/attestation-practice/${selected.id}/draft`).then(v => { if (active) setDraft(v) }).catch(() => { if (active) setError(true) })
    return () => { active = false; if (dialog.current?.open) dialog.current.close() }
  }, [selected, studentId])
  const close = () => { dialog.current?.close(); setSelected(null); trigger.current?.focus() }
  const copy = async () => { if (draft?.code == null) return; try { await navigator.clipboard.writeText(draft.code); setCopyState(tr(locale, 'Скопировано', 'Copié', 'اتنسخ')) } catch { setCopyState(tr(locale, 'Не удалось скопировать', 'Échec de la copie', 'تعذر النسخ')) } }
  const shown = all ? attempts : attempts.slice(0, 5)
  return <>
    <ul className="practice-attempts">{shown.map(a => <li key={a.id}>
      <span className="muted tabular">{dateText(a.startedAt)}</span><span className="practice-level" title={a.levelTitle}>{tr(locale, 'Темы', 'Notions', 'المواضيع')} 1–{a.levelTopics}</span>
      <span className="practice-task" title={a.taskTitle}>{a.taskTitle}</span><span className={`check-tag ${a.result === 'IN_TIME' ? 'ok' : a.result === 'LATE' ? 'warn' : a.result === 'NOT_SOLVED' ? 'bad' : ''}`}>{resultText(a.result)}{a.seconds != null && <span className="tabular"> · {Math.floor(a.seconds / 60)}:{String(a.seconds % 60).padStart(2, '0')}</span>}</span>
      {a.draftUpdatedAt || !a.result ? <button type="button" className="ghost small-button practice-draft-button" onClick={e => { trigger.current = e.currentTarget; setSelected(a) }}><Icon name="code" size={14} /> {tr(locale, 'Код', 'Code', 'الكود')}</button> : <span className="muted">{tr(locale, 'Черновик не сохранён', 'Aucun brouillon enregistré', 'ما في مسودة محفوظة')}</span>}
    </li>)}</ul>
    {attempts.length > shown.length && <button className="ghost small-button practice-more" onClick={() => setAll(true)}>{tr(locale, `Показать все (${attempts.length})`, `Tout afficher (${attempts.length})`, `عرض الكل (${attempts.length})`)}</button>}
    {selected && <dialog ref={dialog} className="practice-draft-dialog" aria-labelledby="practice-draft-title" onCancel={e => { e.preventDefault(); close() }} onClick={e => { if (e.target === e.currentTarget) close() }}>
      <div className="practice-draft-head"><div><p className="practice-draft-eyebrow">{studentName} · {tr(locale, 'Тренировочная аттестация', 'Évaluation blanche', 'الامتحان التدريبي')}</p><h2 id="practice-draft-title">{draft?.taskTitle ?? selected.taskTitle}</h2></div><button type="button" className="ghost practice-draft-close" onClick={close} aria-label={tr(locale, 'Закрыть', 'Fermer', 'إغلاق')} autoFocus><Icon name="x" size={20} /></button></div>
      <div className="practice-draft-meta"><span className="check-tag">{resultText(draft?.result ?? selected.result)}</span>{draft?.updatedAt && <span>{tr(locale, 'Сохранено', 'Enregistré', 'اتحفظ')} {dateText(draft.updatedAt)}</span>}</div>
      {!draft && !error && <p className="practice-draft-message" role="status">{tr(locale, 'Загружаем код…', 'Chargement du code…', 'جاري تحميل الكود…')}</p>}
      {error && <p className="practice-draft-message" role="alert">{tr(locale, 'Не удалось загрузить код. Закройте окно и попробуйте снова.', 'Impossible de charger le code. Fermez la fenêtre et réessayez.', 'تعذر تحميل الكود. اقفل النافذة وحاول تاني.')}</p>}
      {draft && draft.code == null && <p className="practice-draft-message">{tr(locale, 'Сохранённого черновика нет. Для старых попыток код мог не сохраняться.', 'Aucun brouillon enregistré. Le code des anciennes tentatives peut ne pas avoir été conservé.', 'ما في مسودة محفوظة.')}</p>}
      {draft?.code != null && <><div className="practice-draft-toolbar"><span>{draft.language === 'JAVA' ? 'Java' : 'Python'}</span><button type="button" className="secondary small-button" onClick={copy}>{tr(locale, 'Копировать', 'Copier', 'نسخ')}</button><span role="status">{copyState}</span></div><CodeMirror className="practice-draft-code" readOnly value={draft.code} extensions={extensions[draft.language]} editable={false} basicSetup={{ lineNumbers: true, foldGutter: false, highlightActiveLine: false, highlightActiveLineGutter: false }} aria-label={tr(locale, 'Сохранённый код', 'Code enregistré', 'الكود المحفوظ')} /></>}
    </dialog>}
  </>
}
