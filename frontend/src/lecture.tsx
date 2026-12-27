import { ReactNode, useId, useMemo, useRef, useState } from 'react'
import { currentLocale, tr } from './locale'
import { Markdown } from './editor'
import { Icon } from './fx'

const fenceLine = (line: string) => /^\s*(```|~~~)/.test(line)

/** Takes the section whose heading matches out of a Markdown text (up to the next heading of the same or a higher level); headings inside code blocks do not count. */
export function cutSection(text: string, heading: RegExp): { rest: string; section: string | null } {
  let fence = false, level = 0, found = false
  const rest: string[] = [], section: string[] = []
  for (const line of text.split('\n')) {
    if (fenceLine(line)) { fence = !fence; (level ? section : rest).push(line); continue }
    const match = fence ? null : /^(#{1,6})\s+(.*)$/.exec(line)
    if (match) {
      if (level && match[1].length <= level) level = 0
      if (!level && heading.test(match[2].trim())) { level = match[1].length; found = true; continue }
    }
    (level ? section : rest).push(line)
  }
  return { rest: rest.join('\n').trimEnd(), section: found ? section.join('\n').trim() : null }
}

const HINT = /^(подсказк|indice|astuce|conseil|تلميح)/i
// «Пример» with one ```text block is the program's whole output; «Примеры» (calls or several inputs) stay in the statement.
const EXAMPLE = /^(пример|exemple|مثال|должно получиться.*|résultat attendu.*|(?:المفروض|النتيجة|الناتج).*)\s*:?$/i

/** A task statement split for the lesson: the text, «Должно получиться» (the example's only output block) with the words around it, and the hint. */
export function splitStatement(statement: string): { text: string; expected: { before: string; output: string; after: string } | null; hint: string | null } {
  const hint = cutSection(statement, HINT)
  // Seed tasks mark the output with a bold line instead of a heading.
  const example = cutSection(hint.rest.replace(/^\*\*(Должно получиться[^*\n]*)\*\*[ \t]*$/m, '###### $1'), EXAMPLE)
  const blocks = [...(example.section ?? '').matchAll(/^```([^\n]*)\n([\s\S]*?)\n?^```[ \t]*$/gm)]
  if (blocks.length !== 1 || !/^(text)?\s*$/.test(blocks[0][1])) return { text: hint.rest, expected: null, hint: hint.section }
  const at = blocks[0].index, end = at + blocks[0][0].length
  return { text: example.rest, expected: { before: example.section!.slice(0, at).trim(), output: blocks[0][2], after: example.section!.slice(end).trim() }, hint: hint.section }
}

/** «Что нужно сделать» reads by its verbs: the first word of each numbered step, when it is a Russian word (not code), in bold. */
export function boldStepVerbs(text: string) {
  return text.replace(/^([ \t]*\d+[.)][ \t]+)([А-ЯЁ][а-яё]+)(?=[\s,:])/gm, '$1**$2**')
}

/** The statement without the code block that only repeats what the editor already shows on the same screen. */
export function withoutShownCode(text: string, shown: string) {
  const lines = (code: string) => code.split('\n').map(line => line.trim()).filter(line => line && !/^(\/\/|#)/.test(line))
  const visible = new Set(lines(shown))
  return text.replace(/:?[ \t]*\n+```(?:java|python)[^\n]*\n([\s\S]*?)^```[ \t]*$/gm, (block, code: string) => {
    const own = lines(code)
    return own.length > 1 && own.every(line => visible.has(line)) ? '.' : block
  })
}

type Section = { title: string; body: string }
/** The lecture by its top-level headings; intro — the text before the first one. */
function lectureSections(content: string): { intro: string; sections: Section[] } {
  let fence = false, top = 7
  const lines = content.split('\n')
  for (const line of lines) {
    if (fenceLine(line)) fence = !fence
    const match = fence ? null : /^(#{1,6})\s+\S/.exec(line)
    if (match) top = Math.min(top, match[1].length)
  }
  fence = false
  const intro: string[] = [], sections: { title: string; lines: string[] }[] = []
  for (const line of lines) {
    if (fenceLine(line)) fence = !fence
    const match = fence ? null : /^(#{1,6})\s+(.*)$/.exec(line)
    if (match && match[1].length === top) sections.push({ title: match[2].replace(/[*_`]/g, '').replace(/\s+#+\s*$/, '').trim(), lines: [] })
    else (sections.at(-1)?.lines ?? intro).push(line)
  }
  return { intro: intro.join('\n').trim(), sections: sections.map(s => ({ title: s.title, body: s.lines.join('\n').trim() })) }
}

/** The whole lecture on the page: before the first task of a new topic, or opened again from the side panel. */
export function LecturePage({ title, content, tasks, again, onContinue, video }: { title: string; content: string; tasks: number | null; again: boolean; onContinue: () => void; video?: ReactNode }) {
  const { intro, sections } = useMemo(() => lectureSections(content), [content])
  const id = useId()
  const article = useRef<HTMLElement>(null)
  const [current, setCurrent] = useState(0)
  const go = (index: number) => { setCurrent(index); article.current?.querySelector(`[data-section="${index}"]`)?.scrollIntoView({ behavior: 'smooth', block: 'start' }) }
  return <div className="lecture enter">
    {sections.length > 1 && <nav className="lecture-toc" aria-label={tr(currentLocale(), 'Содержание лекции', 'Sommaire de la leçon', 'محتويات المحاضرة')}>
      <h2 className="side-title">{tr(currentLocale(), 'Лекция', 'Leçon', 'المحاضرة')}</h2>
      {sections.map((s, i) => <button key={i} type="button" className={i === current ? 'active' : ''} aria-current={i === current} aria-controls={`${id}-${i}`} onClick={() => go(i)}>{s.title}</button>)}
    </nav>}
    <article ref={article} className="lecture-text" aria-label={title}>
      {video}
      {intro && <Markdown>{intro}</Markdown>}
      {sections.map((s, i) => <section key={i} id={`${id}-${i}`} data-section={i}><h2 dir="auto">{s.title}</h2><Markdown>{s.body}</Markdown></section>)}
      <div className="lecture-next">
        <p><b>{again ? tr(currentLocale(), 'Вернёмся к задаче?', 'On revient à l’exercice ?', 'نرجع للتمرين؟') : tr(currentLocale(), 'Лекция прочитана?', 'Leçon terminée ?', 'قريت المحاضرة؟')}</b>
          <span className="muted">{again ? tr(currentLocale(), 'Твой код на месте.', 'Ton code est toujours là.', 'كودك في مكانه.') : tr(currentLocale(), 'Её всегда можно открыть справа во время задач.', 'Tu pourras la rouvrir à droite pendant les exercices.', 'ممكن تفتحها على الجنب أي وقت أثناء التمارين.')}</span></p>
        <button className="primary big" onClick={onContinue}>{again ? tr(currentLocale(), 'К задаче', 'À l’exercice', 'للتمرين') : tasks !== null && tasks > 1 ? tr(currentLocale(), 'К первой задаче', 'Au premier exercice', 'لأول تمرين') : tr(currentLocale(), 'К задаче', 'À l’exercice', 'للتمرين')} <Icon name="arrow" /></button>
      </div>
    </article>
  </div>
}

/** The same lecture beside the task: sections fold, so the student opens only the one needed. */
export function LecturePanel({ title, content, onOpenPage, video }: { title: string; content: string; onOpenPage: () => void; video?: ReactNode }) {
  const { intro, sections } = useMemo(() => lectureSections(content), [content])
  /** On a wide screen the panel stands above the chat and folds to its heading, giving the chat the whole height. */
  const [open, setOpen] = useState(true)
  return <div className={`lecture-panel ${open ? '' : 'folded'}`}>
    <h2 className="side-title"><span>{title}</span>
      <button type="button" className="link lecture-fold" aria-expanded={open} onClick={() => setOpen(o => !o)}>{open ? tr(currentLocale(), 'Свернуть', 'Réduire', 'اطوي') : tr(currentLocale(), 'Лекция', 'Leçon', 'المحاضرة')}<Icon name="down" size={16} /></button></h2>
    <div className="lecture-panel-body">
      {video}
      {intro && <div className="lecture-intro"><Markdown>{intro}</Markdown></div>}
      {sections.map((s, i) => <details key={i} className="fold"><summary>{s.title}<Icon name="down" size={16} /></summary><div className="fold-body"><Markdown>{s.body}</Markdown></div></details>)}
      <button type="button" className="link lecture-open" onClick={onOpenPage}>{tr(currentLocale(), 'Открыть лекцию целиком', 'Ouvrir la leçon entière', 'افتح المحاضرة كاملة')}</button>
    </div>
  </div>
}
