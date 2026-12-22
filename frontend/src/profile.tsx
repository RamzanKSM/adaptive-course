import { useEffect, useState } from 'react'
import { api, patch } from './api'
import { Icon } from './fx'
import { experience } from './game'
import { currentLocale, tr, useLocale, type Locale } from './locale'
import type { CourseLanguage, Progress, User } from './types'

const LOCALES: { id: Locale; name: string; dir: 'ltr' | 'rtl' }[] = [
  { id: 'ru', name: 'Русский', dir: 'ltr' }, { id: 'fr', name: 'Français', dir: 'ltr' }, { id: 'ar-SD', name: 'العربية السودانية', dir: 'rtl' },
]
export const saveLocale = (locale: Locale) => patch<{ uiLocale: Locale }>('/me/locale', { locale })

/** «Профиль»: the interface language (kept on the server, so the board uses it too), the courses, the sign-out. */
export function ProfileView({ user, request, onPickCourse, onLogout, onClose }: { user: User; request: <T>(action: () => Promise<T>) => Promise<T | undefined>; onPickCourse: (language: CourseLanguage) => void; onLogout: () => void; onClose: () => void }) {
  const { locale, setLocale } = useLocale()
  const student = user.role === 'STUDENT'
  const [saving, setSaving] = useState<Locale | null>(null)
  const [courses, setCourses] = useState<Partial<Record<CourseLanguage, Progress>>>({})
  useEffect(() => {
    if (!student) return
    let active = true
    for (const language of ['JAVA', 'PYTHON'] as const) api<Progress>(`/progress?language=${language}`).then(value => { if (active) setCourses(c => ({ ...c, [language]: value })) }).catch(() => {})
    return () => { active = false }
  }, [student])
  async function choose(value: Locale) {
    if (value === locale || saving) return
    setSaving(value)
    const saved = await request(() => saveLocale(value))
    setSaving(null)
    if (saved) setLocale(value) // The whole page loads again in the new language; the code is kept as a draft.
  }
  return <section className="profile panel enter">
    <div className="profile-head"><div><h1 className="display small">{user.displayName}</h1>
      <p className="muted">{student ? tr(currentLocale(), 'Студент', 'Étudiant', 'طالب') : tr(currentLocale(), 'Преподаватель', 'Enseignant', 'أستاذ')} · {tr(currentLocale(), 'логин', 'identifiant', 'اسم المستخدم')} {user.login}</p></div>
      <button className="ghost" onClick={onClose}><Icon name="back" size={16} /> {tr(currentLocale(), 'Назад', 'Retour', 'رجوع')}</button></div>
    <fieldset className="profile-languages" disabled={saving !== null}>
      <legend className="title">{tr(currentLocale(), 'Язык интерфейса', 'Langue de l’interface', 'لغة الواجهة')}</legend>
      {student && <p className="muted">{tr(currentLocale(), 'На этом же языке будут задания у доски и на аттестации.', 'Les exercices au tableau et à l’évaluation seront dans la même langue.', 'تمارين السبورة والامتحان حتكون بنفس اللغة.')}</p>}
      {LOCALES.map(l => <label key={l.id} className="pick-row"><input type="radio" name="ui-locale" checked={(saving ?? locale) === l.id} onChange={() => choose(l.id)} /><span lang={l.id} dir={l.dir}>{l.name}</span></label>)}
    </fieldset>
    {student && <><h2 className="title">{tr(currentLocale(), 'Курсы', 'Cours', 'الكورسات')}</h2>
      <table className="rows"><tbody>{(['JAVA', 'PYTHON'] as const).map(language => {
        const progress = courses[language], level = progress && experience(progress)
        const started = !!level && (level.solved > 0 || level.closed > 0)
        return <tr key={language}><td><b>{language === 'JAVA' ? 'Java' : 'Python'}</b></td>
          <td className="muted">{!level ? '…' : started ? `${tr(currentLocale(), 'уровень', 'niveau', 'المستوى')} ${level.level} · ${level.rank} · ${tr(currentLocale(), `${level.closed} из ${level.topics} тем`, `${level.closed} notions sur ${level.topics}`, `${level.closed} من ${level.topics} موضوع`)}` : tr(currentLocale(), 'ещё не начат', 'pas encore commencé', 'لسه ما بدأ')}</td>
          <td className="end"><button className="ghost small-button" onClick={() => onPickCourse(language)}>{started ? tr(currentLocale(), 'Открыть', 'Ouvrir', 'افتح') : tr(currentLocale(), 'Начать', 'Commencer', 'ابدأ')}</button></td></tr>
      })}</tbody></table></>}
    <div className="profile-foot"><span className="muted small">{student ? tr(currentLocale(), 'Пароль меняет преподаватель.', 'L’enseignant change le mot de passe.', 'الأستاذ هو البغير كلمة المرور.') : ''}</span>
      <button className="ghost" onClick={onLogout}><Icon name="logout" size={16} /> {tr(currentLocale(), 'Выйти', 'Se déconnecter', 'خروج')}</button></div>
  </section>
}
