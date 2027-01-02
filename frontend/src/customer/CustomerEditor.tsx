import { Alert, Button, Form, Modal, Result, Space, Table } from 'antd'
import { useRef, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { ApiError, useApi, type CustomerMatch } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { useStaff } from '../auth/useStaff.ts'
import { LeaveGuard } from '../LeaveGuard.tsx'
import type { Difference } from '../values.ts'
import { NumberTaken, PossibleDuplicates } from './DuplicatePanel.tsx'
import type { EditorKind } from './editorKind.ts'
import { markRefused } from './markRefused.ts'
import type { RiskLevel } from './types.ts'

type Props<D extends { riskLevel: RiskLevel }, F> = {
  kind: EditorKind<D, F>
  /** Where the form is sent. */
  target: { method: 'POST' | 'PUT'; path: string }
  /** What the form starts with. */
  initial?: D
  /** The record being changed: what will change is shown before it is sent. */
  before?: D
  sendLabel: string
  sentTitle: string
  sentActions: ReactNode
}

/** The form of either type of customer together with sending it, for a registration and for a change. */
export function CustomerEditor<D extends { riskLevel: RiskLevel }, F extends object>({
  kind,
  target, 
  initial,
  before,
  sendLabel,
  sentTitle,
  sentActions,
}: Props<D, F>) {
  const api = useApi()
  const staff = useStaff()
  const [form] = Form.useForm<F>()
  const [unsent, setUnsent] = useState(false)
  const [sending, setSending] = useState(false)
  const inFlight = useRef(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [taken, setTaken] = useState<CustomerMatch[]>([])
  const [duplicates, setDuplicates] = useState<CustomerMatch[]>([])
  const [ticked, setTicked] = useState<string[]>([])
  const [toConfirm, setToConfirm] = useState<{ data: D; changes: Difference[] } | null>(null)
  const [sent, setSent] = useState<{ id: number; data: D } | null>(null)

  const showDuplicates = (found: CustomerMatch[]) => {
    setDuplicates(found)
    setTicked([])
  }

  const changed = (values: F) => {
    setUnsent(true)
    setProblem(null)
    if (kind.number.field in values) setTaken([])
    if (kind.identity.some((field) => field in values)) showDuplicates([])
  }

  const submit = (values: F) => {
    const data = kind.toData(values)
    if (!before) {
      void send(data)
      return
    }
    const changes = kind.differences(before, data)
    if (changes.length === 0) {
      setProblem('Belum ada data yang diubah.')
      showMessages()
    } else {
      setToConfirm({ data, changes })
    }
  }

  const send = async (data: D) => {
    // State alone would let a second click through before the button is disabled.
    if (inFlight.current) return
    inFlight.current = true
    setSending(true)
    setProblem(null)
    const post = (differentFrom: string[]) =>
      api<{ approvalRequestId: number }>(target.path, { method: target.method, body: { [kind.bodyKey]: data, differentFrom } })
    try {
      const answer = await post(ticked).catch((e: unknown) => {
        // Nobody is left to name: whoever was listed has changed since.
        if (e instanceof ApiError && e.fields.length === 1 && e.fields[0] === 'differentFrom') {
          showDuplicates([])
          return post([])
        }
        throw e
      })
      setUnsent(false)
      setSent({ id: answer.approvalRequestId, data })
    } catch (e) {
      refused(e)
    } finally {
      inFlight.current = false
      setSending(false)
      setToConfirm(null)
    }
  }

  /** They stand above the form, and what sends it is below. */
  const showMessages = () => window.scrollTo({ top: 0 })

  const refused = (e: unknown) => {
    if (e instanceof ApiError && e.code === kind.number.takenCode) {
      setTaken(e.existing)
    } else if (e instanceof ApiError && e.code === 'POSSIBLE_DUPLICATE') {
      showDuplicates(e.existing)
    } else if (e instanceof ApiError && e.fields.length > 0) {
      const marked = markRefused(
        form,
        e.fields.map((field) => (field.startsWith(`${kind.bodyKey}.`) ? field.slice(kind.bodyKey.length + 1) : field)),
        kind.placeOf,
      )
      setProblem(marked ? 'Beberapa isian ditolak. Periksa isian yang ditandai.' : messageFor(e))
      // The screen has moved to the first marked field.
      if (marked) return
    } else {
      setProblem(messageFor(e))
    }
    showMessages()
  }

  if (sent) {
    const onlyHq = sent.data.riskLevel === 'HIGH' || before?.riskLevel === 'HIGH'
    return (
      <Result
        status="success"
        title={sentTitle}
        subTitle={
          <>
            <p>
              Permintaan nomor {sent.id} menunggu persetujuan{' '}
              {onlyHq ? 'kantor pusat, karena tingkat risikonya tinggi' : `supervisor cabang ${staff.branchCode} atau kantor pusat`}.
            </p>
            <p>{before ? 'Data nasabah belum berubah sampai permintaan ini disetujui.' : 'Nasabah belum terdaftar sampai permintaan ini disetujui.'}</p>
          </>
        }
        extra={
          <Space>
            <Link to="/approvals?list=MADE_BY_ME">Lihat permintaan saya</Link>
            {sentActions}
          </Space>
        }
      />
    )
  }

  const everyoneTicked = duplicates.every((match) => ticked.includes(match.cifNumber))
  return (
    <>
      <LeaveGuard unsent={unsent} />
      {problem && <Alert type="error" showIcon title={problem} style={{ marginBottom: 16 }} />}
      {taken.length > 0 && <NumberTaken label={kind.number.label} existing={taken} />}
      {duplicates.length > 0 && <PossibleDuplicates texts={kind.duplicates} existing={duplicates} ticked={ticked} onTick={setTicked} />}
      <kind.Form form={form} initial={initial && kind.toForm(initial)} onChange={changed} onSubmit={submit}>
        <Button type="primary" htmlType="submit" size="large" loading={sending} disabled={taken.length > 0 || !everyoneTicked}>
          {sendLabel}
        </Button>
      </kind.Form>
      <Modal
        open={toConfirm !== null}
        title="Yang akan berubah"
        width={760}
        okText="Kirim untuk disetujui"
        cancelText="Kembali"
        confirmLoading={sending}
        onOk={() => toConfirm && void send(toConfirm.data)}
        onCancel={() => setToConfirm(null)}
      >
        <Table
          rowKey="path"
          size="small"
          pagination={false}
          dataSource={toConfirm?.changes}
          columns={[
            { title: 'Isian', dataIndex: 'label' },
            { title: 'Sebelum', dataIndex: 'before' },
            { title: 'Sesudah', dataIndex: 'after' },
          ]}
        />
      </Modal>
    </>
  )
}
