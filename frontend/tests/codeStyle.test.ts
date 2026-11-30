import assert from 'node:assert/strict'
import { checkCodeStyle } from '../src/codeStyle.ts'

assert.deepEqual(checkCodeStyle('JAVA', `class A {
  void f() {
    int x=1;
    if (x<2) foo(x,3);
    Map<String,Integer> m = null;
    String s = "a,b=x<2"; // x=2
    foo(x,
      3);
  }
}`), [
  { line: 3, rule: 'assignment' },
  { line: 4, rule: 'comparison' },
  { line: 4, rule: 'comma' },
])
assert.deepEqual(checkCodeStyle('PYTHON', `x=1
if x<2: foo(x,3, key=2)
def f(a=1, b: int=2):
    return "x=1,a<b"
# x=1
items = [1,
    2,]
`), [
  { line: 1, rule: 'assignment' },
  { line: 2, rule: 'comparison' },
  { line: 2, rule: 'comma' },
  { line: 3, rule: 'assignment' },
])
assert.deepEqual(checkCodeStyle('PYTHON', 'x=\nfoo(a,b)\n'), [{ line: 2, rule: 'comma' }])
assert.equal(checkCodeStyle('PYTHON', 'a=1\nb=2\nc=3\nd=4\ne=5\nf=6').length, 5)
assert.deepEqual(checkCodeStyle('JAVA', `class A {
  boolean f(int a, int b) {
    return a
      <
      b;
  }
}`), [])
assert.deepEqual(checkCodeStyle('PYTHON', `result = (a
    <
    b)
`), [])
assert.deepEqual(checkCodeStyle('PYTHON', 'x=1\n' + ' '.repeat(64 * 1024)), [])
assert.deepEqual(checkCodeStyle('JAVA', 'class A { void f() { print("a",2); } }'), [{ line: 1, rule: 'comma' }])
assert.deepEqual(checkCodeStyle('PYTHON', 'print("a",2)'), [{ line: 1, rule: 'comma' }])
console.log('codeStyle tests passed')
