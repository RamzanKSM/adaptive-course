import { redo } from '@codemirror/commands'
import { java, javaLanguage } from '@codemirror/lang-java'
import { python, pythonLanguage } from '@codemirror/lang-python'
import { classHighlighter, highlightTree } from '@lezer/highlight'
import { indentUnit } from '@codemirror/language'
import { EditorView, keymap } from '@uiw/react-codemirror'
import ReactMarkdown from 'react-markdown'
import { memo, type ReactNode } from 'react'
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

const PARSERS: Record<string, typeof pythonLanguage.parser> = { python: pythonLanguage.parser, py: pythonLanguage.parser, java: javaLanguage.parser }

/** A code block coloured by the editor's own parser (classes tok-*, colours in markdown.css); other languages stay plain. */
function highlighted(source: string, language: string): ReactNode {
  const parser = PARSERS[language.toLowerCase()]
  if (!parser) return source
  const parts: ReactNode[] = []
  let at = 0
  highlightTree(parser.parse(source), classHighlighter, (from, to, classes) => {
    if (from > at) parts.push(source.slice(at, from))
    parts.push(<span key={from} className={classes}>{source.slice(from, to)}</span>)
    at = to
  })
  if (at < source.length) parts.push(source.slice(at))
  return parts
}

const codeRenderer = ({ className, children, node: _node, ...props }: React.ComponentProps<'code'> & { node?: unknown }) => {
  const language = /language-(\w+)/.exec(className || '')?.[1]
  return language ? <code className={`language-${language}`}>{typeof children === 'string' ? highlighted(children, language) : children}</code> : <code {...props}>{children}</code>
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
