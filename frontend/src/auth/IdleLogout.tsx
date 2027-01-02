import { Modal } from 'antd'
import { useEffect, useState } from 'react'
import { useSession } from './session.ts'

const MINUTE = 60_000
export const IDLE_LIMIT = 15 * MINUTE
const WARNING_AT = IDLE_LIMIT - MINUTE
const CHECK_EVERY = 1_000
const ACTIVITY = ['keydown', 'pointerdown', 'wheel', 'scroll'] as const

/**
 * Ends the session after 15 minutes without a key press, click or scroll in any tab (issue #39, C3).
 * It compares clock times rather than waiting for one long timer, because a sleeping computer or a
 * background tab delays timers.
 */
export function IdleLogout() {
  const { end } = useSession()
  const [secondsLeft, setSecondsLeft] = useState<number | null>(null)

  useEffect(() => {
    let last = Date.now()
    let announced = 0
    // Tells the other tabs, which share the Keycloak session. It stores nothing.
    const channel = new BroadcastChannel('cbs-activity')

    const check = () => {
      const idle = Date.now() - last
      if (idle >= IDLE_LIMIT) end('idle')
      setSecondsLeft(idle >= WARNING_AT ? Math.max(0, Math.ceil((IDLE_LIMIT - idle) / 1000)) : null)
      return idle < IDLE_LIMIT
    }
    const active = () => {
      // Waking a computer that slept past the limit is not staying active.
      if (!check()) return
      last = Date.now()
      setSecondsLeft(null)
      if (last - announced >= CHECK_EVERY) {
        announced = last
        channel.postMessage('active')
      }
    }
    channel.onmessage = () => {
      last = Date.now()
      setSecondsLeft(null)
    }

    const timer = setInterval(check, CHECK_EVERY)
    document.addEventListener('visibilitychange', check)
    for (const event of ACTIVITY) window.addEventListener(event, active, { capture: true, passive: true })
    return () => {
      clearInterval(timer)
      document.removeEventListener('visibilitychange', check)
      for (const event of ACTIVITY) window.removeEventListener(event, active, { capture: true })
      channel.close()
    }
  }, [end])

  return (
    <Modal open={secondsLeft !== null} title="Anda masih di sana?" closable={false} footer={null}>
      Tidak ada aktivitas selama beberapa waktu. Anda akan dikeluarkan dalam {secondsLeft} detik, dan isian yang belum
      dikirim akan hilang. Tekan tombol apa saja atau klik untuk melanjutkan.
    </Modal>
  )
}
