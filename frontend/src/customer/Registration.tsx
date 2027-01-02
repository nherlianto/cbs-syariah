import { Alert, Button, Typography } from 'antd'
import { useEffect, useState } from 'react'
import { useCorrection, type Correction } from '../approval/correction.ts'
import { CustomerEditor } from './CustomerEditor.tsx'
import type { EditorKind } from './editorKind.ts'
import type { RiskLevel } from './types.ts'

type Props<D extends { riskLevel: RiskLevel }, F> = {
  kind: EditorKind<D, F>
  path: string
  /** What is registered, as in "Daftarkan nasabah". */
  what: string
  initialOf: (correction: Correction) => D | undefined
}

/** From an empty form, or from a registration that was not approved. */
export function Registration<D extends { riskLevel: RiskLevel }, F extends object>({ kind, path, what, initialOf }: Props<D, F>) {
  const { correction, correct } = useCorrection()
  const [start, setStart] = useState({ key: 0, correction })
  // Used once: coming back to this screen later starts with an empty form.
  useEffect(() => correct(null), [correct])

  const from = start.correction
  return (
    <>
      <Typography.Title level={3}>{from ? `Perbaiki pendaftaran ${what}` : `Daftarkan ${what}`}</Typography.Title>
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
        kind={kind}
        target={{ method: 'POST', path }}
        initial={from ? initialOf(from) : undefined}
        sendLabel="Kirim untuk disetujui"
        sentTitle="Pendaftaran terkirim"
        sentActions={<Button onClick={() => setStart({ key: start.key + 1, correction: null })}>Daftarkan {what} lain</Button>}
      />
    </>
  )
}
