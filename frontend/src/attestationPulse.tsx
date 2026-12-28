import { useState } from 'react'
import { currentLocale, tr } from './locale'
import { Icon } from './fx'
import type { BoardTestSummary } from './types'
import './attestationPulse.css'

/** STALL_MS — the teacher's «не продвигается» of a running attestation: the code has not changed this long (progress_at). */
export const STALL_MS = 5 * 60_000

/** The teacher's line of a running attestation whose code has not changed for STALL_MS: «N мин без изменений» with «Завершить» next to it. */
export function AttestationPulse({ test, now, busy, onFinish }: { test: BoardTestSummary; now: number; busy: boolean; onFinish: () => void }) {
  const [confirm, setConfirm] = useState(false)
  const running = test.status === 'STARTED' && !test.pausedAt
  const idle = running && test.progressAt ? now - new Date(test.progressAt).getTime() : 0
  const stalled = idle >= STALL_MS
  if (!stalled) return null
  return <span className="attestation-pulse">
    <small className="checkpoint-chip warn" title={tr(currentLocale(), 'Код не менялся', 'Le code n’a pas changé', 'الكود ما اتغير')}><Icon name="clock" size={13} /> {tr(currentLocale(), `${Math.floor(idle / 60_000)} мин без изменений`, `${Math.floor(idle / 60_000)} min sans changement`, `${Math.floor(idle / 60_000)} دقيقة بدون تغيير`)}</small>
    {confirm
      ? <><button type="button" className="danger-solid small-button" disabled={busy} onClick={() => { setConfirm(false); onFinish() }}>{busy && <span className="spinner" aria-hidden="true" />}{tr(currentLocale(), 'Да, завершить', 'Oui, terminer', 'أيوه، أنهي')}</button>
        <button type="button" className="ghost small-button" onClick={() => setConfirm(false)}>{tr(currentLocale(), 'Отмена', 'Annuler', 'إلغاء')}</button></>
      : <button type="button" className="ghost small-button" disabled={busy} onClick={() => setConfirm(true)}><Icon name="flag" size={15} />{tr(currentLocale(), 'Завершить', 'Terminer', 'إنهاء')}</button>}
  </span>
}
