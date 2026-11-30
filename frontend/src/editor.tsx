import { redo } from '@codemirror/commands'
import { java } from '@codemirror/lang-java'
import { python } from '@codemirror/lang-python'
import { keymap } from '@uiw/react-codemirror'
import ReactMarkdown from 'react-markdown'
import { memo, useRef, useState } from 'react'
import { currentLocale, tr } from './locale'
import { javaCompletions } from './javaCompletions'

/** Ctrl+Shift+Z redoes everywhere (CodeMirror binds it only on Linux; Ctrl+Y and ⌘⇧Z on macOS stay). */
const redoKeys = keymap.of([{ key: 'Ctrl-Shift-z', run: redo, preventDefault: true }])
// Stable references: a new extensions array on every render would make CodeMirror reconfigure the editor.
export const EDITOR_EXTENSIONS = { JAVA: [java(), javaCompletions, redoKeys], PYTHON: [python(), redoKeys] }
/** The editor's text when a task has no starter code. */
export const FALLBACK_CODE = {
  JAVA: 'public class Solution {\n    public static void main(String[] args) {\n        // Напишите решение здесь\n    }\n}\n',
  PYTHON: '# Напиши решение здесь\n',
}

const codeRenderer = ({ className, children, node: _node, ...props }: React.ComponentProps<'code'> & { node?: unknown }) => {
  const language = /language-(\w+)/.exec(className || '')?.[1]
  return language ? <code className={`language-${language}`}>{children}</code> : <code {...props}>{children}</code>
}
const blockComponents = { code: codeRenderer }
const inlineComponents = { code: codeRenderer, p: ({ children }: React.PropsWithChildren) => <>{children}</> }

export const Markdown = memo(function Markdown({ children, inline = false }: { children: string; inline?: boolean }) {
  const content = <ReactMarkdown
    components={inline ? inlineComponents : blockComponents}
  >{children}</ReactMarkdown>
  return inline ? <span className="markdown inline-markdown">{content}</span> : <div className="markdown">{content}</div>
})

// innerText preserves rendered line breaks and code whitespace, but omits CSS list markers.
function statementText(element: HTMLElement): string {
  const clone = element.cloneNode(true) as HTMLElement
  clone.querySelectorAll('ol, ul').forEach(list => {
    const ordered = list instanceof HTMLOListElement
    const items = Array.from(list.children).filter((child): child is HTMLLIElement => child instanceof HTMLLIElement)
    let number = ordered ? (list.hasAttribute('start') ? list.start : list.reversed ? items.length : 1) : 0
    let nesting = 0
    for (let parent = list.parentElement?.closest('li'); parent; parent = parent.parentElement?.closest('li')) nesting++
    for (const item of items) {
      if (ordered && item.hasAttribute('value')) number = item.value
      const marker = document.createElement('span')
      marker.style.whiteSpace = 'pre'
      marker.textContent = `${'  '.repeat(nesting)}${ordered ? `${number}.` : '•'} `
      const first = item.firstElementChild
      if (first?.tagName === 'P') first.prepend(marker)
      else item.prepend(marker)
      item.style.listStyle = 'none'
      if (ordered) number += list.reversed ? -1 : 1
    }
  })
  Object.assign(clone.style, { position: 'fixed', left: '-10000px', top: '0', width: `${element.offsetWidth}px`, pointerEvents: 'none' })
  document.body.appendChild(clone)
  try { return clone.innerText } finally { clone.remove() }
}

export function TaskStatement({ children }: { children: string }) {
  const content = useRef<HTMLDivElement>(null)
  const [status, setStatus] = useState<'copied' | 'selected' | ''>('')
  async function copy() {
    const element = content.current
    if (!element) return
    try {
      if (!navigator.clipboard?.writeText) throw new Error('Clipboard unavailable')
      await navigator.clipboard.writeText(statementText(element))
      setStatus('copied')
    } catch {
      const selection = window.getSelection()
      if (selection) {
        const range = document.createRange()
        range.selectNodeContents(element)
        selection.removeAllRanges()
        selection.addRange(range)
      }
      setStatus('selected')
    }
  }
  return <div className="task-statement">
    <div ref={content}><Markdown>{children}</Markdown></div>
    <button type="button" className="ghost small-button task-statement-copy" onClick={copy}>{tr(currentLocale(), 'Скопировать условие', 'Copier l’énoncé', 'نسخ نص المسألة')}</button>
    <span className="task-statement-status" role="status">{status === 'copied' ? tr(currentLocale(), 'Условие скопировано', 'Énoncé copié', 'تم نسخ نص المسألة') : status === 'selected' ? tr(currentLocale(), 'Текст выделен — скопируй его сочетанием клавиш', 'Texte sélectionné : copie-le avec le clavier', 'تم تحديد النص، انسخه باستخدام لوحة المفاتيح') : ''}</span>
  </div>
}
