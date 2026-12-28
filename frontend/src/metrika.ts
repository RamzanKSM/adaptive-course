import { stationToken } from './api'

/**
 * Yandex Metrika with Webvisor, for students only. The server sends `metrikaCounter` in /auth/me and /auth/login only to a
 * student and only when APP_METRIKA_COUNTER is set; without it nothing is loaded. Never on the board station's tab.
 * The owner wants everything on the student's screens recorded (names and grades included); text fields Metrika
 * might mask by itself carry `ym-record-keys`. Passwords are never recorded by Webvisor. The page address and title
 * carry no name: the app has one URL and the title «Rmzn Tutor»; screens are sent as virtual hits «/#lesson», «/#topics»…
 */

type Ym = ((counter: number, method: string, ...args: unknown[]) => void) & { a?: unknown[][]; l?: number }
declare global { interface Window { ym?: Ym } }

let running: number | null = null

/** Starts the counter once per page load for a signed-in student (userId: the course's internal number, no name). */
export function startMetrika(counter: number | undefined, userId: number | string) {
  if (running !== null || !counter || stationToken()) return
  running = counter
  if (!window.ym) {
    const ym = ((...args: unknown[]) => { (ym.a = ym.a || []).push(args) }) as Ym
    ym.l = Date.now()
    window.ym = ym
    const script = document.createElement('script')
    script.async = true
    script.src = `https://mc.yandex.ru/metrika/tag.js?id=${counter}`
    document.head.appendChild(script)
  }
  window.ym(counter, 'init', { webvisor: true, clickmap: true, trackLinks: true, accurateTrackBounce: true, userParams: { UserID: String(userId) } })
  window.ym(counter, 'setUserID', String(userId))
}

/** Whether this page records: after a sign-out or a switch to another account the page reloads, so nothing goes on recording. */
export const metrikaRunning = () => running !== null

/** A screen change without a page load (student tabs, profile): a virtual page view. */
export function metrikaScreen(screen: string, title: string) {
  if (running === null || !window.ym) return
  window.ym(running, 'hit', `/#${screen}`, { title: `${title} · Rmzn Tutor` })
}
