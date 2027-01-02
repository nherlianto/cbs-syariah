import { Alert, Button, Empty, Flex, Form, Input, Spin, Table, Typography } from 'antd'
import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router'
import { ApiError, useApi } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { formatAmount, formatDate, formatDateTime, parseDate } from '../format.ts'
import { NOTHING } from '../values.ts'
import { ValueSections } from '../ValueSections.tsx'
import { BONUS_NOTE, describeTerms, MOVEMENT_TYPES } from './labels.ts'
import { ACCOUNT_NUMBER, type Account, type Movement } from './types.ts'

const PAGE_SIZE = 20
const NOT_FOUND = 'Rekening dengan nomor ini tidak ditemukan, atau berada di cabang lain.'

type Shown = { from?: string; to?: string; page: number }
type Dates = { from?: string; to?: string }

export function AccountPage() {
  const { accountNumber = '' } = useParams()
  if (!ACCOUNT_NUMBER.test(accountNumber)) return <Alert type="error" showIcon title={NOT_FOUND} />
  return <Record key={accountNumber} accountNumber={accountNumber} />
}

/** One account to read. There is no cash here: that is for the teller screens. */
function Record({ accountNumber }: { accountNumber: string }) {
  const api = useApi()
  const [shown, setShown] = useState<Shown>({ page: 0 })
  const [account, setAccount] = useState<Account | null>(null)
  const [loading, setLoading] = useState(true)
  const [problem, setProblem] = useState<string | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    const query = new URLSearchParams({ page: String(shown.page), size: String(PAGE_SIZE) })
    if (shown.from) query.set('from', shown.from)
    if (shown.to) query.set('to', shown.to)
    api<Account>(`/api/tabungan/${accountNumber}?${query}`, { signal: controller.signal })
      .then((answer) => {
        setAccount(answer)
        setProblem(null)
        setLoading(false)
      })
      .catch((e: unknown) => {
        if (controller.signal.aborted) return
        // What was shown before is of other dates, or of a moment ago.
        setAccount(null)
        setProblem(e instanceof ApiError && e.status === 404 ? NOT_FOUND : messageFor(e))
        setLoading(false)
      })
    return () => controller.abort()
  }, [api, accountNumber, shown])

  const show = (next: Shown) => {
    setLoading(true)
    setShown(next)
  }

  if (problem) {
    return (
      <>
        <Alert type="error" showIcon title={problem} style={{ marginBottom: 16 }} />
        <Button loading={loading} onClick={() => show({ page: 0 })}>
          Muat ulang
        </Button>
      </>
    )
  }
  if (!account) return <Spin />

  const { product, movements } = account
  return (
    <>
      <p>
        <Link to={`/customers/${account.cifNumber}`}>Ke data nasabah</Link>
      </p>
      <Flex justify="space-between" align="start">
        <div>
          <Typography.Title level={3} style={{ marginTop: 0 }}>
            {product.name}
          </Typography.Title>
          <Typography.Paragraph type="secondary">
            Rekening {account.accountNumber} · {account.customerName}
          </Typography.Paragraph>
        </div>
        <div style={{ textAlign: 'right' }}>
          <Typography.Text type="secondary">Saldo</Typography.Text>
          <Typography.Title level={3} style={{ marginTop: 0 }}>
            {formatAmount(account.balance)}
          </Typography.Title>
        </div>
      </Flex>
      <ValueSections
        sections={[
          {
            title: 'Rekening',
            lines: [
              { path: 'cif', label: 'Nomor CIF', text: account.cifNumber },
              { path: 'branch', label: 'Kantor cabang', text: account.branchCode },
              { path: 'opened', label: 'Tanggal dibuka', text: formatDate(account.openedOn) },
            ],
          },
          describeTerms(product),
        ]}
      />
      <Alert type="info" showIcon style={{ marginBottom: 24 }} title={BONUS_NOTE} />

      <Typography.Title level={5}>Mutasi</Typography.Title>
      <DateRange onShow={(dates) => show({ ...dates, page: 0 })} loading={loading} />
      <Table<Movement>
        rowKey="sequence"
        size="small"
        loading={loading}
        dataSource={movements.content}
        locale={{ emptyText: <Empty description="Tidak ada mutasi." /> }}
        pagination={{
          current: shown.page + 1,
          pageSize: PAGE_SIZE,
          total: movements.totalElements,
          showSizeChanger: false,
          onChange: (next) => show({ ...shown, page: next - 1 }),
        }}
        columns={[
          { title: 'No.', dataIndex: 'sequence' },
          { title: 'Tanggal bisnis', dataIndex: 'businessDate', render: formatDate },
          { title: 'Waktu', dataIndex: 'occurredAt', render: formatDateTime },
          {
            title: 'Jenis',
            render: (_, m) => `${MOVEMENT_TYPES[m.type] ?? m.type}${m.reverses === null ? '' : ` mutasi no. ${m.reverses}`}`,
          },
          { title: 'Cabang kas', dataIndex: 'cashBranchCode' },
          { title: 'Jurnal', dataIndex: 'journalNumber', render: (n: number | null) => n ?? NOTHING },
          { title: 'Oleh', dataIndex: 'madeBy' },
          { title: 'Jumlah', dataIndex: 'amount', align: 'right', render: formatAmount },
          { title: 'Saldo', dataIndex: 'balanceAfter', align: 'right', render: formatAmount },
        ]}
      />
    </>
  )
}

const aDate = {
  validator: (_: unknown, value: string | undefined) =>
    !value?.trim() || parseDate(value) ? Promise.resolve() : Promise.reject(new Error('Isi sebagai hh/bb/tttt.')),
}

/** Limits the movements by business date. Nothing loads until it is asked for, because each look is audited. */
function DateRange({ onShow, loading }: { onShow: (dates: Dates) => void; loading: boolean }) {
  const [form] = Form.useForm<Dates>()
  const submit = (typed: Dates) => {
    const from = parseDate(typed.from ?? '') ?? undefined
    const to = parseDate(typed.to ?? '') ?? undefined
    if (from && to && from > to) {
      form.setFields([{ name: 'to', errors: ['Tidak boleh sebelum tanggal awal.'] }])
      return
    }
    onShow({ from, to })
  }
  return (
    <Form<Dates> form={form} layout="inline" onFinish={submit} autoComplete="off" style={{ marginBottom: 16, rowGap: 8 }}>
      <Form.Item name="from" label="Dari tanggal" rules={[aDate]}>
        <Input placeholder="hh/bb/tttt" style={{ width: 130 }} />
      </Form.Item>
      <Form.Item name="to" label="Sampai tanggal" rules={[aDate]}>
        <Input placeholder="hh/bb/tttt" style={{ width: 130 }} />
      </Form.Item>
      <Button htmlType="submit" loading={loading}>
        Tampilkan
      </Button>
    </Form>
  )
}
