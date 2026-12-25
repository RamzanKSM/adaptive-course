import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react'
import { clearUiText, loadUiText } from './uiText'

export type Locale = 'ru' | 'fr' | 'ar-SD'
const KEY = 'rmzn.ui-locale'
let activeLocale: Locale = (() => {
  try { const value = localStorage.getItem(KEY); return value === 'fr' || value === 'ar-SD' ? value : 'ru' } catch { return 'ru' }
})()
export function currentLocale(): Locale { return activeLocale }
const Context = createContext<{ locale: Locale; revision: number; setLocale: (value: Locale, preserveState?: boolean) => void }>({ locale: 'ru', revision: 0, setLocale: () => {} })
export function useLocale() { return useContext(Context) }
export function LocaleProvider({ children }: { children: ReactNode }) {
  const [locale, setLocaleState] = useState<Locale>(currentLocale)
  const [revision, setRevision] = useState(0)
  const [screenKey, setScreenKey] = useState(0)
  const setLocale = useCallback((value: Locale, preserveState = false) => { clearUiText(); activeLocale = value; try { localStorage.setItem(KEY, value) } catch { /* private mode */ }; if (!preserveState) setScreenKey(n => n + 1); setLocaleState(value) }, [])
  useEffect(() => {
    let cancelled = false
    document.documentElement.lang = locale; document.documentElement.dir = locale === 'ar-SD' ? 'rtl' : 'ltr'
    void loadUiText(locale, () => { if (!cancelled) setRevision(n => n + 1) })
    return () => { cancelled = true }
  }, [locale])
  return <Context.Provider value={{ locale, revision, setLocale }}><div key={screenKey}>{children}</div></Context.Provider>
}
export function tr(locale: Locale, ru: string, fr: string, ar: string): string { return locale === 'fr' ? fr : locale === 'ar-SD' ? ar : ru }
/** save — keeps the choice in the signed-in user's profile first: the server answers in the stored language. */
export function LocaleSwitch({ preserveState = false, save }: { preserveState?: boolean; save?: (locale: Locale) => Promise<unknown> }) {
  const { locale, setLocale: apply } = useLocale()
  const setLocale = (next: Locale, keep: boolean) => { if (save) save(next).then(() => apply(next, keep), () => {}); else apply(next, keep) }
  return <label className="ui-locale"><span className="sr-only">{tr(locale, 'Язык интерфейса', 'Langue de l’interface', 'لغة الواجهة')}</span><select value={locale} onChange={e => { const next = e.target.value as Locale; if (next === locale) return; if (preserveState || window.confirm(tr(next, "При смене языка страница обновится. Несохранённые данные форм будут потеряны. Продолжить?", "Changer de langue recharge la page. Les données non enregistrées des formulaires seront perdues. Continuer ?", "تغيير اللغة حيعيد تحميل الصفحة. البيانات غير المحفوظة في النماذج حتضيع. نواصل؟"))) setLocale(next, preserveState); else e.currentTarget.value = locale }}><option value="ru">Русский</option><option value="fr">Français</option><option value="ar-SD">العربية السودانية</option></select></label>
}

/** Fixed check verdicts the server sends in Russian; the rest of a check message is translated by the server or quotes code. */
export function checkText(text: string): string
export function checkText(text: string | null | undefined): string | null | undefined
export function checkText(text: string | null | undefined) {
  if (text === 'Решение прошло скрытые проверки') return tr(currentLocale(), text, 'La solution a passé les vérifications cachées', 'الحل نجح في الفحوصات المخفية')
  if (text === 'Программа печатает слишком много — проверь, нет ли бесконечного цикла.') return tr(currentLocale(), text, 'Le programme affiche trop de texte : vérifie qu’il n’y a pas de boucle infinie.', 'البرنامج بيطبع كتير شديد — اتأكد ما في حلقة لا نهائية.')
  return text
}
