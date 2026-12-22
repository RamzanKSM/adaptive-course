import { useState } from 'react'
import { currentLocale, tr } from './locale'
import { Icon } from './fx'
import type { BoardCheckpoint, BoardTestSummary } from './types'
import './attestationCheckpoint.css'

/**
 * «Контрольная точка» of an attestation (backend AttestationCheckpoint): the task's first step must be done within the
 * first minutes, else the attestation ends. STALL_MS — the teacher's «не продвигается»: the code has not changed this long.
 */
export const STALL_MS = 5 * 60_000

const time = (iso: string) => new Date(iso).toLocaleTimeString(currentLocale() === 'ar-SD' ? 'ar' : currentLocale(), { hour: '2-digit', minute: '2-digit' })

/** The student's banner over the attestation: the deadline of the first step while pending, a short «засчитан» when passed. */
export function CheckpointBanner({ checkpoint, message }: { checkpoint: BoardCheckpoint | null | undefined; message: string | null }) {
  if (!checkpoint || checkpoint.status === 'UNAVAILABLE' || checkpoint.status === 'FAILED') return null
  if (checkpoint.status === 'PASSED') return <p className="checkpoint-banner passed" role="status"><Icon name="check" size={20} />
    {tr(currentLocale(), 'Шаг 1 засчитан — контрольная точка пройдена.', 'Étape 1 validée — point de contrôle franchi.', 'الخطوة 1 اتحسبت — عديت نقطة التحقق.')}</p>
  return <div className="checkpoint-banner" role="status">
    <Icon name="flag" size={20} />
    <div>
      <b>{tr(currentLocale(), `Контрольная точка: сделай шаг 1 задачи до ${time(checkpoint.at)}.`, `Point de contrôle : fais l’étape 1 avant ${time(checkpoint.at)}.`, `نقطة التحقق: اعمل الخطوة 1 قبل ${time(checkpoint.at)}.`)}</b>
      <span>{tr(currentLocale(), ' Если к этому времени он не будет готов, аттестация завершится. Проверить шаг можно кнопкой «Запустить».', ' Sinon, l’évaluation se terminera. Vérifie l’étape avec « Exécuter ».', ' لو ما جهزت لحدي الوقت ده، الامتحان بينتهي. تقدر تتحقق من الخطوة بزر «تشغيل».')}</span>
      {message && <small>{tr(currentLocale(), 'Шаг 1 пока не засчитан: ', 'Étape 1 pas encore validée : ', 'الخطوة 1 لسه ما اتحسبت: ')}{message}</small>}
    </div>
  </div>
}

/** The line of «Работа сдана» after the checkpoint ended the attestation. */
export function checkpointEndedText() {
  return tr(currentLocale(), 'Аттестация завершена: шаг 1 задачи не был сделан за первые 10 минут. Преподаватель вызовет тебя на пересдачу с другой задачей.',
    'L’évaluation est terminée : l’étape 1 n’a pas été faite dans les 10 premières minutes. L’enseignant te convoquera pour une autre tâche.',
    'الامتحان انتهى: الخطوة 1 ما اتعملت في أول 10 دقائق. الأستاذ بيستدعيك تاني بمسألة تانية.')
}

/**
 * The teacher's line of a running attestation: the checkpoint (pending until hh:mm / passed / ended it) and, when the code
 * has not changed for STALL_MS, «N мин без изменений» with «Завершить» next to it.
 */
export function AttestationPulse({ test, now, busy, onFinish }: { test: BoardTestSummary; now: number; busy: boolean; onFinish: () => void }) {
  const [confirm, setConfirm] = useState(false)
  const cp = test.checkpoint
  const running = test.status === 'STARTED' && !test.pausedAt
  const idle = running && test.progressAt ? now - new Date(test.progressAt).getTime() : 0
  const stalled = idle >= STALL_MS
  const step = !cp ? null : cp.status === 'PASSED' ? <small className="checkpoint-chip ok"><Icon name="check" size={13} /> {tr(currentLocale(), 'шаг 1 сделан', 'étape 1 faite', 'الخطوة 1 اتعملت')}</small>
    : cp.status === 'FAILED' ? <small className="checkpoint-chip bad">{tr(currentLocale(), 'шаг 1 не сделан за 10 мин', 'étape 1 non faite en 10 min', 'الخطوة 1 ما اتعملت في 10 دقائق')}</small>
    : cp.status === 'UNAVAILABLE' ? null
    : test.status === 'STARTED' ? <small className="checkpoint-chip">{tr(currentLocale(), `шаг 1 до ${time(cp.at)}`, `étape 1 avant ${time(cp.at)}`, `الخطوة 1 قبل ${time(cp.at)}`)}</small> : null
  if (!step && !stalled) return null
  return <span className="attestation-pulse">
    {step}
    {stalled && <>
      <small className="checkpoint-chip warn" title={tr(currentLocale(), 'Код не менялся', 'Le code n’a pas changé', 'الكود ما اتغير')}><Icon name="clock" size={13} /> {tr(currentLocale(), `${Math.floor(idle / 60_000)} мин без изменений`, `${Math.floor(idle / 60_000)} min sans changement`, `${Math.floor(idle / 60_000)} دقيقة بدون تغيير`)}</small>
      {confirm
        ? <><button type="button" className="danger-solid small-button" disabled={busy} onClick={() => { setConfirm(false); onFinish() }}>{busy && <span className="spinner" aria-hidden="true" />}{tr(currentLocale(), 'Да, завершить', 'Oui, terminer', 'أيوه، أنهي')}</button>
          <button type="button" className="ghost small-button" onClick={() => setConfirm(false)}>{tr(currentLocale(), 'Отмена', 'Annuler', 'إلغاء')}</button></>
        : <button type="button" className="ghost small-button" disabled={busy} onClick={() => setConfirm(true)}><Icon name="flag" size={15} />{tr(currentLocale(), 'Завершить', 'Terminer', 'إنهاء')}</button>}
    </>}
  </span>
}
