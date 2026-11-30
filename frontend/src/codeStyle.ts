import { javaLanguage } from '@codemirror/lang-java'
import { pythonLanguage } from '@codemirror/lang-python'

export type StyleWarning = {
  line: number
  rule: 'assignment' | 'comparison' | 'comma'
}

/** Return a small, non-blocking set of high-confidence spacing warnings. */
export function checkCodeStyle(language: 'JAVA' | 'PYTHON', source: string): StyleWarning[] {
  // This advisory check runs synchronously, so skip unusually large pastes.
  if (source.length > 64 * 1024) return []
  const tree = (language === 'JAVA' ? javaLanguage : pythonLanguage).parser.parse(source)
  const lineStarts = [0]
  for (let i = 0; i < source.length; i++) if (source[i] === '\n') lineStarts.push(i + 1)
  const lineAt = (position: number) => {
    let low = 0, high = lineStarts.length
    while (low + 1 < high) {
      const mid = (low + high) >>> 1
      if (lineStarts[mid] <= position) low = mid
      else high = mid
    }
    return low + 1
  }
  const errorLines = new Set<number>()
  tree.iterate({ enter(node) { if (node.type.isError) errorLines.add(lineAt(node.from)) } })
  const warnings: StyleWarning[] = []
  const seen = new Set<string>()
  const add = (position: number, rule: StyleWarning['rule']) => {
    const line = lineAt(position)
    const key = `${line}:${rule}`
    if (!errorLines.has(line) && !seen.has(key) && warnings.length < 5) {
      seen.add(key)
      warnings.push({ line, rule })
    }
  }
  const cursor = tree.cursor()
  while (true) {
    const node = cursor.node
    // Do not descend into literal contents, comments, or Java generic arguments.
    if (/^(?:LineComment|BlockComment|StringLiteral|Comment|String|FormatString|ContinuedString)$/.test(node.name) || (language === 'JAVA' && node.name === 'TypeArguments')) {
      if (!cursor.next(false)) break
      continue
    }
    const parent = node.parent
    if (node.name === 'AssignOp' && source.slice(node.from, node.to) === '=') {
      const javaAssignment = language === 'JAVA' && (parent?.name === 'AssignmentExpression' || parent?.name === 'VariableDeclarator')
      const pythonAssignment = language === 'PYTHON' && parent?.name === 'AssignStatement'
      // Annotated Python defaults require spaces; ordinary defaults and keyword arguments do not.
      const annotatedDefault = language === 'PYTHON' && parent?.name === 'ParamList' && node.prevSibling?.name === 'TypeDef'
      if ((javaAssignment || pythonAssignment || annotatedDefault) && node.prevSibling && node.nextSibling &&
          (!/\s/.test(source[node.from - 1] ?? '') || !/\s/.test(source[node.to] ?? ''))) add(node.from, 'assignment')
    } else if (node.name === 'CompareOp' && parent?.name === 'BinaryExpression' && node.prevSibling && node.nextSibling &&
               (!/\s/.test(source[node.from - 1] ?? '') || !/\s/.test(source[node.to] ?? ''))) {
      add(node.from, 'comparison')
    } else if (node.name === ',' && node.prevSibling && node.nextSibling) {
      const next = source[node.to]
      if (next && !/[\s)\]}]/.test(next) && !node.nextSibling.type.isError) add(node.from, 'comma')
    }
    if (warnings.length >= 5 || !cursor.next()) break
  }
  return warnings
}
