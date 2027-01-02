import { Modal } from 'antd'
import { useEffect } from 'react'
import { useBlocker } from 'react-router'

/** Asks before unsent data is left behind, whether through a link, the browser's buttons or a reload. */
export function LeaveGuard({ unsent }: { unsent: boolean }) {
  const blocker = useBlocker(({ currentLocation, nextLocation }) => unsent && currentLocation.pathname !== nextLocation.pathname)

  useEffect(() => {
    if (!unsent) return
    const ask = (event: BeforeUnloadEvent) => event.preventDefault()
    window.addEventListener('beforeunload', ask)
    return () => window.removeEventListener('beforeunload', ask)
  }, [unsent])

  return (
    <Modal
      open={blocker.state === 'blocked'}
      title="Tinggalkan isian ini?"
      okText="Tinggalkan"
      cancelText="Tetap di sini"
      okButtonProps={{ danger: true }}
      onOk={() => blocker.proceed?.()}
      onCancel={() => blocker.reset?.()}
    >
      Data yang sudah diisi belum dikirim dan akan hilang.
    </Modal>
  )
}
