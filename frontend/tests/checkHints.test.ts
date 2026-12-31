import assert from 'node:assert/strict'
import { checkHints, hintText, parseMismatch } from '../src/checkHints.ts'

const javaSymbol = "Ошибка компиляции Java:\nSolution.java:42: error: cannot find symbol\n      notebooks = notebooks + 1;\n      ^\n  symbol:   variable notebooks\n  location: class Solution\nSolution.java:42: error: cannot find symbol\n      notebooks = notebooks + 1;\n                  ^\n  symbol:   variable notebooks\n  location: class Solution\n2 errors\nerror: compilation failed"
assert.deepEqual(checkHints(javaSymbol, 'JAVA').map(hintText), ['Строка 42: имя «notebooks» не найдено: проверь написание (регистр важен) и что переменная объявлена выше, в том же блоке {}.'])
assert.equal(hintText(checkHints("Ошибка компиляции Java:\nSolution.java:7: error: ';' expected\n  int a = 1\n           ^\n1 error", 'JAVA')[0]), 'Строка 7: не хватает точки с запятой «;» в конце команды.')
assert.match(checkHints("Ошибка компиляции Java:\nSolution.java:50: error: variable points is already defined in method main(String[])\n         int points = 8;", 'JAVA')[0].text, /points = …/)
assert.match(checkHints("Ошибка компиляции Java:\nSolution.java:3: error: cannot find symbol\n  Scanner s;\n  symbol:   class Scanner\n", 'JAVA')[0].text, /import java.util.Scanner/)
assert.equal(checkHints("Ошибка компиляции Java:\nSolution.java:9: error: something new\n", 'JAVA').length, 0)

const py = 'Ошибка выполнения:\nTraceback (most recent call last):\n  Строка 4\n    print(total)\n          ^^^^^\nNameError: name \'totl\' is not defined'
assert.deepEqual(checkHints(py, 'PYTHON'), [{ line: 4, text: 'имя «totl» не найдено: проверь написание (регистр важен), кавычки у текста и что переменная создана выше.' }])
assert.match(checkHints('Синтаксическая ошибка в коде Python:\n  Строка 2\n    if x > 1\n            ^\nSyntaxError: expected \':\'', 'PYTHON')[0].text, /двоеточия/)
assert.match(checkHints('Ошибка выполнения:\n  Строка 3\nTypeError: can only concatenate str (not "int") to str', 'PYTHON')[0].text, /с числом/)
assert.equal(checkHints('Неверный результат: В переменную total нужно записать сумму', 'PYTHON').length, 0)
assert.match(checkHints('Превышен лимит времени выполнения.', 'JAVA')[0].text, /бесконечный цикл/)
assert.equal(hintText(checkHints('Превышен лимит времени выполнения.', 'PYTHON')[0]).charAt(0), 'П')

assert.deepEqual(parseMismatch('Неверный результат: Вывод не совпадает с примером: ожидалось «Free cups: 0↵Total: 600 rub↵», получилось «Free cups:v↵Total: 0 rub↵»'),
  { expected: 'Free cups: 0\nTotal: 600 rub\n', actual: 'Free cups:v\nTotal: 0 rub\n' })
assert.equal(parseMismatch('Неверный результат: Вывод не совпадает с примером: ожидалось «a↵», получилось «b…»'), null)
assert.equal(parseMismatch('Неверный результат: Программа должна вывести одну строку'), null)
console.log('checkHints ok')
