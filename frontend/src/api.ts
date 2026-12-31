import { currentLocale, tr } from './locale'
import { uiText } from './uiText'

/** code — the backend's «error» field (e.g. PRACTICE_RUNNING), when the answer has one. */
export class ApiError extends Error {
  constructor(message: string, public readonly status: number, public readonly code?: string) { super(message) }
}

// Backend status codes (LLM/runner availability) that may reach the UI as reasons or error messages.
const REASONS: Record<string, string> = {
  DISABLED_GLOBALLY: 'Учебный помощник выключен преподавателем для всего курса.',
  DISABLED_BY_CONFIGURATION: 'Учебный помощник отключён в настройках сервера.',
  DISABLED_FOR_STUDENT: 'Учебный помощник выключен для твоей учётной записи.',
  DISABLED_IN_HARD_MODE: 'В hard mode помощник отключён — разбирайся сам.',
  STUDENT_RUNTIME_NOT_VALIDATED: 'Учебный помощник ещё не допущен к работе со студентами.',
  APP_SERVER_NOT_CONFIGURED: 'Учебный помощник не настроен на сервере.',
  APP_SERVER_UNAVAILABLE: 'Учебный помощник временно недоступен.',
  LESSON_FINISHED: 'Урок уже завершён. Начни новый урок.',
}
/** A known reason in words; an unknown internal code (UPPER_SNAKE) never reaches a student as is. */
export const humanize = (reason?: string | null) => reason ? (REASONS[reason] ? uiText(REASONS[reason]) : /^[A-Z][A-Z0-9_]+$/.test(reason) ? tr(currentLocale(), 'Сейчас это недоступно. Попробуй позже.', 'Indisponible pour le moment. Réessaie plus tard.', 'ما متاح هسي. جرب بعدين.') : reason) : ''

let unauthorizedHandler: (() => void) | null = null
export const onUnauthorized = (handler: (() => void) | null) => { unauthorizedHandler = handler }

/** The board station's token: it lives in this tab's sessionStorage, so closing the tab ends the station. */
const STATION_KEY = 'rmzn-board-station'
export function stationToken(): string | null { try { return sessionStorage.getItem(STATION_KEY) } catch { return null } }
export function setStationToken(token: string | null) {
  try { if (token) sessionStorage.setItem(STATION_KEY, token); else sessionStorage.removeItem(STATION_KEY) } catch { /* no storage: no station */ }
}

export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  let response: Response
  try {
    response = await fetch(`/api${path}`, {
    ...options,
    credentials: 'include',
    headers: { 'Content-Type': 'application/json', 'Accept-Language': currentLocale(), ...(path.startsWith('/station') ? { 'X-Board-Station': stationToken() ?? '' } : {}), ...(options.headers ?? {}) }
    })
  } catch (error) {
    if (options.signal?.aborted) throw error
    // No answer at all: the network, not the server. The code typed in the editor stays where it is.
    throw new ApiError(tr(currentLocale(), 'Нет связи с сервером. Проверь интернет и повтори — твой код не потерян.', 'Pas de connexion au serveur. Vérifie Internet et réessaie — ton code n’est pas perdu.', 'ما في اتصال بالخادم. اتأكد من الإنترنت وحاول تاني — كودك ما ضاع.'), 0, 'NETWORK')
  }
  if (!response.ok) throw await failure(response, path)
  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

/**
 * A 401 means the user's session has expired — except for /station (the board station's own token, never the user's
 * session) and the login itself; those report their own error and leave the app as it is.
 */
async function failure(response: Response, path: string): Promise<ApiError> {
  const body = await response.json().catch(() => null) as { message?: string; error?: string } | null
  if (response.status === 401 && path.startsWith('/station')) { setStationToken(null); return new ApiError(tr(currentLocale(), 'Компьютер у доски отключён', 'L’ordinateur du tableau est déconnecté', 'كمبيوتر السبورة اتفصل'), 401) }
  if (response.status === 401 && !path.startsWith('/auth/login')) {
    unauthorizedHandler?.()
    return new ApiError(tr(currentLocale(), 'Сессия истекла. Войди снова.', 'La session a expiré. Reconnecte-toi.', 'الجلسة انتهت. سجل دخولك تاني.'), 401)
  }
  return new ApiError(humanize(body?.message) || (response.status >= 500 ? tr(currentLocale(), `Сервер не ответил как надо (${response.status}). Подожди немного и повтори.`, `Le serveur a mal répondu (${response.status}). Attends un peu et réessaie.`, `الخادم ما رد صاح (${response.status}). استنى شوية وحاول تاني.`) : tr(currentLocale(), `Ошибка сервера (${response.status})`, `Erreur du serveur (${response.status})`, `خطأ في الخادم (${response.status})`)), response.status, body?.error)
}

/** Fetches a file (same session cookie and error handling as api) and saves it through a temporary download link. */
export async function download(path: string, fallbackName: string): Promise<string> {
  const response = await fetch(`/api${path}`, { credentials: 'include', headers: { 'Accept-Language': currentLocale() } })
  if (!response.ok) throw await failure(response, path)
  const disposition = response.headers.get('Content-Disposition') ?? ''
  const name = /filename\*=UTF-8''([^;]+)/i.exec(disposition)?.[1] ?? /filename="?([^";]+)"?/i.exec(disposition)?.[1] ?? fallbackName
  const filename = decodeURIComponent(name)
  const url = URL.createObjectURL(await response.blob())
  const link = Object.assign(document.createElement('a'), { href: url, download: filename })
  document.body.appendChild(link); link.click(); link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
  return filename
}

export const post = <T>(path: string, body?: unknown) => api<T>(path, { method: 'POST', body: body === undefined ? undefined : JSON.stringify(body) })
export const patch = <T>(path: string, body: unknown) => api<T>(path, { method: 'PATCH', body: JSON.stringify(body) })
export const remove = <T>(path: string, body?: unknown) => api<T>(path, { method: 'DELETE', body: body === undefined ? undefined : JSON.stringify(body) })
