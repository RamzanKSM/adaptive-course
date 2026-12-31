/**
 * Plain-Russian help over a check's raw output: a beginner reads «Строка 12: не хватает «;»» before javac's English.
 * The raw output stays below; a hint only says where to look. Pure functions, tested in tests/checkHints.test.ts.
 */

export interface CheckHint { line: number | null; text: string }
export interface ParsedMismatch { expected: string; actual: string }

const TIME_LIMIT = 'Превышен лимит времени выполнения.'

/** «Вывод не совпадает с примером: ожидалось «…», получилось «…»» from a task with recorded cases, as two outputs. */
export function parseMismatch(output: string | null | undefined): ParsedMismatch | null {
  if (!output) return null
  const m = /ожидалось «([\s\S]*?)», получилось «([\s\S]*)»\s*$/.exec(output)
  if (!m || m[2].endsWith('…')) return null
  const lines = (s: string) => s.replace(/↵/g, '\n')
  return { expected: lines(m[1]), actual: lines(m[2]) }
}

const JAVA: [RegExp, (m: RegExpExecArray, symbol: string | null) => string][] = [
  [/'([;)\]}(])' expected/, m => m[1] === ';' ? 'не хватает точки с запятой «;» в конце команды.' : `не хватает символа «${m[1]}»: проверь парные скобки.`],
  [/cannot find symbol/, (_, symbol) => symbol ? symbolHint(symbol) : 'имя не найдено: проверь написание (регистр важен) и что переменная объявлена выше.'],
  [/variable (\w+) is already defined/, m => `переменная «${m[1]}» объявлена второй раз. Чтобы изменить её значение, пиши без типа: ${m[1]} = …`],
  [/variable (\w+) might not have been initialized/, m => `переменной «${m[1]}» не присвоено значение до использования.`],
  [/incompatible types: (.+?) cannot be converted to (\S+)/, m => `значение типа ${m[1]} нельзя записать туда, где нужен ${m[2]}.`],
  [/possible lossy conversion from (\w+) to (\w+)/, m => `${m[1]} не помещается в ${m[2]} без потерь: нужен явный перевод типа или другой тип переменной.`],
  [/not a statement/, () => 'это не команда: например, выражение без присваивания или лишнее слово.'],
  [/class, interface, (?:enum, or record|or enum) expected/, () => 'код оказался вне класса: обычно лишняя или недостающая фигурная скобка «}».'],
  [/reached end of file while parsing/, () => 'в конце не хватает закрывающей фигурной скобки «}».'],
  [/illegal start of (?:expression|type)/, () => 'здесь команда начаться не может: чаще всего выше не закрыта скобка или метод объявлен внутри другого метода.'],
  [/<identifier> expected/, () => 'здесь ожидалось имя. Часто это команда вне метода main или лишний символ.'],
  [/unclosed (?:string|character) literal/, () => 'не закрыта кавычка. Текст пишут в двойных кавычках: "Hello".'],
  [/missing return statement/, () => 'метод должен вернуть значение (return) на всех путях.'],
  [/non-static (?:variable|method) (\S+) cannot be referenced from a static context/, () => 'класс или метод объявлен внутри Solution без static: вынеси класс за пределы Solution или добавь static.'],
  [/bad operand types? for (?:binary|unary) operator '(.+?)'/, m => `оператор «${m[1]}» не подходит для этих типов. Строки сравнивают через .equals(), а не ==.`],
  [/else without if/, () => '«else» без «if»: проверь фигурные скобки и лишнюю «;» после if (...).'],
  [/invalid method declaration; return type required/, () => 'у метода не указан тип результата (void, int, String…).'],
]

function symbolHint(symbol: string): string {
  const [kind, name] = symbol.trim().split(/\s+/, 2)
  const bare = (name ?? '').replace(/\(.*$/, '')
  if (kind === 'class') return `класс «${bare}» не найден: проверь написание и нужный import (например, import java.util.Scanner;).`
  if (kind === 'method') return `метод «${bare}» не найден: проверь написание, регистр букв и число аргументов.`
  return `имя «${bare}» не найдено: проверь написание (регистр важен) и что переменная объявлена выше, в том же блоке {}.`
}

const PYTHON: [RegExp, (m: RegExpExecArray) => string][] = [
  [/IndentationError: expected an indented block/, () => 'после строки с двоеточием нужен отступ — 4 пробела.'],
  [/IndentationError: unexpected indent/, () => 'лишний отступ в начале строки.'],
  [/IndentationError: unindent does not match/, () => 'отступы в блоке разные: выровняй строки одинаково (по 4 пробела).'],
  [/TabError/, () => 'в отступах смешаны пробелы и табуляция: используй только пробелы.'],
  [/SyntaxError: expected ':'/, () => 'не хватает двоеточия «:» в конце строки с if, for, while, def или class.'],
  [/SyntaxError: unterminated (?:triple-quoted )?string literal/, () => 'не закрыта кавычка в строке.'],
  [/SyntaxError: '([(\[{])' was never closed/, m => `скобка «${m[1]}» не закрыта.`],
  [/SyntaxError: unmatched '([)\]}])'/, m => `лишняя закрывающая скобка «${m[1]}».`],
  [/SyntaxError: invalid syntax\. Perhaps you forgot a comma\?/, () => 'похоже, между значениями не хватает запятой.'],
  [/SyntaxError: invalid syntax\. Maybe you meant '==' or ':=' instead of '='\?/, () => 'для сравнения нужно «==», а «=» — это присваивание.'],
  [/SyntaxError/, () => 'ошибка в записи: проверь двоеточия после if/for/def, парные скобки и кавычки.'],
  [/NameError: name '(\w+)' is not defined/, m => `имя «${m[1]}» не найдено: проверь написание (регистр важен), кавычки у текста и что переменная создана выше.`],
  [/TypeError: can only concatenate str \(not "(\w+)"\) to str/, m => `строку нельзя склеить с ${m[1] === 'int' ? 'числом' : m[1]} через «+»: используй f-строку или str(...).`],
  [/TypeError: unsupported operand type\(s\) for (.+?): '(\w+)' and '(\w+)'/, m => `операция «${m[1]}» не работает для ${m[2]} и ${m[3]}: возможно, число осталось строкой (нужен int(...)).`],
  [/TypeError: '(\w+)' object is not callable/, m => `${m[1]} — не функция: проверь лишние скобки или имя, совпавшее с функцией.`],
  [/TypeError: (\w+)\(\) missing (\d+) required positional argument/, m => `функции ${m[1]} передано меньше аргументов, чем нужно.`],
  [/TypeError: (\w+)\(\) takes (\d+) positional arguments? but (\d+) (?:was|were) given/, m => `функции ${m[1]} передано ${m[3]} аргумента вместо ${m[2]}. В методах класса первым параметром должен быть self.`],
  [/ZeroDivisionError/, () => 'деление на ноль.'],
  [/ValueError: invalid literal for int\(\) with base 10: '(.*)'/, m => `int(...) получил не целое число: «${m[1]}».`],
  [/ValueError: could not convert string to float/, () => 'float(...) получил не число.'],
  [/AttributeError: '(\w+)' object has no attribute '(\w+)'/, m => `у значения типа ${m[1]} нет «${m[2]}»: проверь название метода или поля.`],
  [/IndexError: (?:list|string|tuple) index out of range/, () => 'индекс за пределами: элементы нумеруются с 0 до len(...) - 1.'],
  [/KeyError: (.+)/, m => `в словаре нет ключа ${m[1]}.`],
  [/RecursionError/, () => 'функция вызывает себя без конца: проверь условие выхода из рекурсии.'],
]

/** Up to two hints for the output of a failed check; none when the output is not an error the hints know. */
export function checkHints(output: string | null | undefined, language: 'JAVA' | 'PYTHON'): CheckHint[] {
  if (!output) return []
  if (output.startsWith(TIME_LIMIT)) return [{ line: null, text: 'программа не успела завершиться. Чаще всего это бесконечный цикл: проверь, что условие цикла когда-нибудь станет ложным и переменная в нём меняется.' }]
  if (language === 'JAVA') {
    const hints: CheckHint[] = []
    const errors = [...output.matchAll(/(?:^|\n)\S*?:(\d+): error: ([^\n]+)((?:\n(?!\S*:\d+: error)[^\n]*)*)/g)]
    for (const [, line, message, rest] of errors) {
      const symbol = /symbol:\s+(.+)/.exec(rest)?.[1] ?? null
      for (const [rx, text] of JAVA) {
        const m = rx.exec(message)
        if (m) { push(hints, { line: Number(line), text: text(m, symbol) }); break }
      }
      if (hints.length >= 2) break
    }
    if (!hints.length && /Exception in thread|Exception:|Error:/.test(output)) {
      if (/ArithmeticException: \/ by zero/.test(output)) push(hints, { line: lineOf(output), text: 'деление на ноль.' })
      else if (/ArrayIndexOutOfBoundsException|StringIndexOutOfBoundsException|IndexOutOfBoundsException/.test(output)) push(hints, { line: lineOf(output), text: 'индекс за пределами: элементы нумеруются с 0 до length - 1.' })
      else if (/NullPointerException/.test(output)) push(hints, { line: lineOf(output), text: 'обращение к объекту, которого нет (null): проверь, что переменной присвоено значение.' })
      else if (/NumberFormatException/.test(output)) push(hints, { line: lineOf(output), text: 'строку не удалось превратить в число.' })
      else if (/InputMismatchException|NoSuchElementException/.test(output)) push(hints, { line: lineOf(output), text: 'программа прочитала не то, что ожидала: проверь входные данные и порядок nextInt()/nextLine().' })
    }
    return hints
  }
  const last = output.trim().split('\n').filter(l => l.trim()).pop() ?? ''
  for (const [rx, text] of PYTHON) {
    const m = rx.exec(last) ?? (rx.source.includes('Error') ? rx.exec(output) : null)
    if (m) return [{ line: lineOf(output), text: text(m) }]
  }
  return []
}

function push(hints: CheckHint[], hint: CheckHint) {
  if (!hints.some(h => h.text === hint.text && h.line === hint.line)) hints.push(hint)
}

/** The student's line in a traceback («Строка 12» or «line 12»), the last one mentioned. */
function lineOf(output: string): number | null {
  const all = [...output.matchAll(/(?:Строка|строка|line) (\d+)/g)]
  return all.length ? Number(all[all.length - 1][1]) : null
}

/** «Строка 12: не хватает…» or «Не хватает…» without a line. */
export function hintText(hint: CheckHint): string {
  const text = hint.text.charAt(0).toUpperCase() + hint.text.slice(1)
  return hint.line ? `Строка ${hint.line}: ${hint.text}` : text
}
