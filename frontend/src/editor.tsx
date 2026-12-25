import { redo } from '@codemirror/commands'
import { java } from '@codemirror/lang-java'
import { python } from '@codemirror/lang-python'
import { indentUnit } from '@codemirror/language'
import { EditorView, keymap } from '@uiw/react-codemirror'
import ReactMarkdown from 'react-markdown'
import { memo } from 'react'
import { javaCompletions } from './javaCompletions'

/** Ctrl+Shift+Z redoes everywhere (CodeMirror binds it only on Linux; Ctrl+Y and ⌘⇧Z on macOS stay). */
const redoKeys = keymap.of([{ key: 'Ctrl-Shift-z', run: redo, preventDefault: true }])
// Stable references: a new extensions array on every render would make CodeMirror reconfigure the editor.
// Four spaces, as in the lectures and starter code (CodeMirror's default is two: mixing them gives IndentationError).
// On a phone a long line (e.g. «public static void main(String[] args)») wraps instead of hiding past the edge.
const narrow = typeof window !== 'undefined' && window.matchMedia?.('(max-width: 600px)').matches
const wrap = narrow ? [EditorView.lineWrapping] : []
export const EDITOR_EXTENSIONS = { JAVA: [java(), javaCompletions, redoKeys, indentUnit.of('    '), ...wrap], PYTHON: [python(), redoKeys, indentUnit.of('    '), ...wrap] }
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
  // A text with no translation yet stays Russian on an Arabic page: it keeps its own direction.
  const dir = /[\u0600-\u06FF]/.test(children) ? 'rtl' : /[а-яё]/i.test(children) ? 'ltr' : undefined
  return inline ? <span className="markdown inline-markdown" dir={dir}>{content}</span> : <div className="markdown" dir={dir}>{content}</div>
})
