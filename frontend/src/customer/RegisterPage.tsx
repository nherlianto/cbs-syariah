import { Alert, Button, Typography } from 'antd'
import { useEffect, useState } from 'react'
import { useCorrection } from '../approval/correction.ts'
import { CustomerEditor } from './CustomerEditor.tsx'

/** Registers a customer, from an empty form or from a registration that was not approved. */
export function RegisterPage() {
  const { correction, correct } = useCorrection()
  const [start, setStart] = useState({ key: 0, correction })
  // Used once: coming back to this screen later starts with an empty form.
  useEffect(() => correct(null), [correct])

  const from = start.correction
  return (
    <>
      <Typography.Title level={3}>{from ? 'Perbaiki pendaftaran nasabah' : 'Daftarkan nasabah'}</Typography.Title>
      {from && (
        <Alert
          type="info"
          showIcon
          style={{ marginBottom: 16 }}
          title={`Diisi dari permintaan nomor ${from.requestId}. Pengiriman ini menjadi permintaan baru.`}
          description={from.reason && `Alasan penolakan: ${from.reason}`}
        />
      )}
      <CustomerEditor
        key={start.key}
        target={{ method: 'POST', path: '/api/customers' }}
        initial={from?.customer}
        sendLabel="Kirim untuk disetujui"
        sentTitle="Pendaftaran terkirim"
        sentActions={<Button onClick={() => setStart({ key: start.key + 1, correction: null })}>Daftarkan nasabah lain</Button>}
      />
    </>
  )
}
