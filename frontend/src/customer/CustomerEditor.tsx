import { Alert, Button, Form, Modal, Result, Space, Table } from 'antd'
import { useRef, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { ApiError, useApi, type CustomerMatch } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { useStaff } from '../auth/useStaff.ts'
import { LeaveGuard } from '../LeaveGuard.tsx'
import { CustomerForm } from './CustomerForm.tsx'
import { NikTaken, PossibleDuplicates } from './DuplicatePanel.tsx'
import { toCustomer, toForm, type FormValues } from './formValues.ts'
import { differences, type Difference } from './labels.ts'
import { markRefused } from './markRefused.ts'
import type { CustomerData } from './types.ts'

/** What the backend compares to find possible duplicates; changing one makes its last answer worthless. */
const IDENTITY: (keyof FormValues)[] = ['fullName', 'birthDate', 'motherMaidenName']

type Props = {
  /** Where the form is sent. */
  target: { method: 'POST' | 'PUT'; path: string }
  /** What the form starts with. */
  initial?: CustomerData
  /** The record being changed: what will change is shown before it is sent. */
  before?: CustomerData
  sendLabel: string
  sentTitle: string
  sentActions: ReactNode
}

/** The customer form together with sending it, for a registration and for a change. */
export function CustomerEditor({ target, initial, before, sendLabel, sentTitle, sentActions }: Props) {
  const api = useApi()
  const staff = useStaff()
  const [form] = Form.useForm<FormValues>()
  const [unsent, setUnsent] = useState(false)
  const [sending, setSending] = useState(false)
  const inFlight = useRef(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [nikTaken, setNikTaken] = useState<CustomerMatch[]>([])
  const [duplicates, setDuplicates] = useState<CustomerMatch[]>([])
  const [ticked, setTicked] = useState<string[]>([])
  const [toConfirm, setToConfirm] = useState<{ customer: CustomerData; changes: Difference[] } | null>(null)
  const [sent, setSent] = useState<{ id: number; customer: CustomerData } | null>(null)

  const showDuplicates = (found: CustomerMatch[]) => {
    setDuplicates(found)
    setTicked([])
  }

  const changed = (values: FormValues) => {
    setUnsent(true)
    setProblem(null)
    if ('nik' in values) setNikTaken([])
    if (IDENTITY.some((field) => field in values)) showDuplicates([])
  }

  const submit = (values: FormValues) => {
    const customer = toCustomer(values)
    if (!before) {
      void send(customer)
      return
    }
    const changes = differences(before, customer)
    if (changes.length === 0) {
      setProblem('Belum ada data yang diubah.')
      showMessages()
    } else {
      setToConfirm({ customer, changes })
    }
  }

  const send = async (customer: CustomerData) => {
    // State alone would let a second click through before the button is disabled.
    if (inFlight.current) return
    inFlight.current = true
    setSending(true)
    setProblem(null)
    const post = (differentFrom: string[]) =>
      api<{ approvalRequestId: number }>(target.path, { method: target.method, body: { customer, differentFrom } })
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
      setSent({ id: answer.approvalRequestId, customer })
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
    if (e instanceof ApiError && e.code === 'NIK_TAKEN') {
      setNikTaken(e.existing)
    } else if (e instanceof ApiError && e.code === 'POSSIBLE_DUPLICATE') {
      showDuplicates(e.existing)
    } else if (e instanceof ApiError && e.fields.length > 0) {
      const marked = markRefused(form, e.fields.map((field) => field.replace(/^customer\./, '')))
      setProblem(marked ? 'Beberapa isian ditolak. Periksa isian yang ditandai.' : messageFor(e))
      // The screen has moved to the first marked field.
      if (marked) return
    } else {
      setProblem(messageFor(e))
    }
    showMessages()
  }

  if (sent) {
    const onlyHq = sent.customer.riskLevel === 'HIGH' || before?.riskLevel === 'HIGH'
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
      {nikTaken.length > 0 && <NikTaken existing={nikTaken} />}
      {duplicates.length > 0 && <PossibleDuplicates existing={duplicates} ticked={ticked} onTick={setTicked} />}
      <CustomerForm form={form} initial={initial && toForm(initial)} onChange={changed} onSubmit={submit}>
        <Button type="primary" htmlType="submit" size="large" loading={sending} disabled={nikTaken.length > 0 || !everyoneTicked}>
          {sendLabel}
        </Button>
      </CustomerForm>
      <Modal
        open={toConfirm !== null}
        title="Yang akan berubah"
        width={760}
        okText="Kirim untuk disetujui"
        cancelText="Kembali"
        confirmLoading={sending}
        onOk={() => toConfirm && void send(toConfirm.customer)}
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
