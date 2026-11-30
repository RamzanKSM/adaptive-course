import type { StyleWarning } from './codeStyle'
import { tr, useLocale } from './locale'
import './codeStyleWarnings.css'

export function CodeStyleWarnings({ warnings }: { warnings: StyleWarning[] }) {
  const { locale } = useLocale()
  if (!warnings.length) return null

  const advice = {
    assignment: tr(locale, 'Поставь пробелы вокруг оператора присваивания.', 'Ajoute des espaces autour de l’opérateur d’affectation.', 'خلي مسافة حول علامة الإسناد.'),
    comparison: tr(locale, 'Поставь пробелы вокруг оператора сравнения.', 'Ajoute des espaces autour de l’opérateur de comparaison.', 'خلي مسافة حول علامة المقارنة.'),
    comma: tr(locale, 'Поставь пробел после запятой.', 'Ajoute une espace après la virgule.', 'خلي مسافة بعد الفاصلة.'),
  }

  return <aside className="code-style-warnings" aria-label={tr(locale, 'Подсказки по оформлению кода', 'Conseils de présentation du code', 'نصائح لتنسيق الكود')}>
    <strong>{tr(locale, 'Подсказки по оформлению', 'Conseils de présentation', 'نصائح للتنسيق')}</strong>
    <p>{tr(locale, 'Оформление не влияет на зачёт.', 'La présentation ne change pas la validation de la solution.', 'التنسيق ما بأثّر على قبول الحل.')}</p>
    <ul>{warnings.map(warning => <li key={`${warning.line}-${warning.rule}`}>
      <span>{tr(locale, `Строка ${warning.line}`, `Ligne ${warning.line}`, `السطر ${warning.line}`)}:</span> {advice[warning.rule]}
    </li>)}</ul>
  </aside>
}
