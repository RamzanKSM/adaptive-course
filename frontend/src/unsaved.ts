import { useEffect } from 'react'

/**
 * Forms with changes not saved yet (the settings blocks). Leaving the tab or the page asks first, so a change in one block
 * is not lost when another block's «Сохранить» is pressed or the teacher switches tabs.
 */
const dirty = new Set<string>()
let listening = false

function beforeUnload(e: BeforeUnloadEvent) {
  if (!dirty.size) return
  e.preventDefault(); e.returnValue = ''
}

/** Marks the form `key` as changed (true) or saved (false) while the component is mounted. */
export function useUnsaved(key: string, changed: boolean) {
  useEffect(() => {
    if (!listening) { window.addEventListener('beforeunload', beforeUnload); listening = true }
    if (changed) dirty.add(key); else dirty.delete(key)
    return () => { dirty.delete(key) }
  }, [key, changed])
}

/** True when the teacher may leave: nothing unsaved, or they agreed to drop the changes. */
export function confirmLeave(): boolean {
  if (!dirty.size) return true
  if (!window.confirm('Есть несохранённые изменения в настройках. Уйти без сохранения?')) return false
  dirty.clear()
  return true
}
