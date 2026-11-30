/** Report actual edits immediately and then at most once a minute, with one trailing report. */
export function lessonEditActivity(send: () => void) {
  const interval = 60_000
  let active = true, lastSent: number | null = null, lastEdit = 0
  let timer: ReturnType<typeof setTimeout> | undefined
  const flush = () => {
    timer = undefined
    const now = Date.now()
    // A throttled background tab must not turn an old edit into fresh activity.
    if (!active || now - lastEdit >= interval) return
    lastSent = now
    send()
  }
  return {
    edit() {
      lastEdit = Date.now()
      if (lastSent === null || lastEdit - lastSent >= interval) { if (timer) clearTimeout(timer); flush() }
      else if (!timer) timer = setTimeout(flush, interval - (lastEdit - lastSent))
    },
    stop() { active = false; if (timer) clearTimeout(timer) },
  }
}
