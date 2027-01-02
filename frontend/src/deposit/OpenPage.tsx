import { Alert, Button, Checkbox, Form, Result, Select, Spin, Typography } from 'antd'
import { useEffect, useRef, useState } from 'react'
import { Link, useParams } from 'react-router'
import { ApiError, useApi } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { useStaff } from '../auth/useStaff.ts'
import { entityTitle } from '../customer/entity/labels.ts'
import { RISK_LEVELS } from '../customer/labels.ts'
import type { Cif } from '../customer/types.ts'
import { useCustomer } from '../customer/useCustomer.ts'
import { LeaveGuard } from '../LeaveGuard.tsx'
import { ValueSections } from '../ValueSections.tsx'
import { BONUS_NOTE, describeTerms } from './labels.ts'
import type { Product } from './types.ts'

export function OpenPage() {
  const { cifNumber = '' } = useParams()
  return (
    <>
      <p>
        <Link to={`/customers/${cifNumber}`}>Kembali ke data nasabah</Link>
      </p>
      <Typography.Title level={3} style={{ marginTop: 0 }}>
        Buka tabungan
      </Typography.Title>
      <Opening key={cifNumber} cifNumber={cifNumber} />
    </>
  )
}

function Opening({ cifNumber }: { cifNumber: string }) {
  const staff = useStaff()
  const state = useCustomer(cifNumber)
  if (state.status === 'loading') return <Spin />
  if (state.status === 'error') return <Alert type="error" showIcon title={state.message} />
  if (state.customer.homeBranchCode !== staff.branchCode) {
    return <Alert type="error" showIcon title="Nasabah ini terdaftar di cabang lain. Tabungan hanya dapat dibuka di cabangnya." />
  }
  return <OpenForm customer={state.customer} />
}

/** Asks for the account. It exists only once someone else has approved it. */
function OpenForm({ customer }: { customer: Cif }) {
  const api = useApi()
  const [products, setProducts] = useState<Product[] | null>(null)
  const [code, setCode] = useState<string>()
  const [confirmed, setConfirmed] = useState(false)
  const [sending, setSending] = useState(false)
  const inFlight = useRef(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [requestId, setRequestId] = useState<number | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    api<Product[]>('/api/tabungan/products', { signal: controller.signal })
      .then(setProducts)
      .catch((e: unknown) => !controller.signal.aborted && setProblem(messageFor(e)))
    return () => controller.abort()
  }, [api])

  const [name, riskLevel] =
    customer.customerType === 'ENTITY'
      ? [entityTitle(customer.entity.name, customer.entity.legalForm), customer.entity.riskLevel]
      : [customer.customer.fullName, customer.customer.riskLevel]
  const checker = riskLevel === 'HIGH' ? 'staf kantor pusat' : 'supervisor cabang atau staf kantor pusat'

  if (requestId !== null) {
    return (
      <Result
        status="success"
        title="Permintaan terkirim"
        subTitle={`Permintaan nomor ${requestId} menunggu persetujuan ${checker}. Rekening ini belum ada sampai permintaan disetujui.`}
        extra={[
          <Link key="customer" to={`/customers/${customer.cifNumber}`}>
            Ke data nasabah
          </Link>,
          <Link key="requests" to="/approvals?list=MADE_BY_ME">
            Lihat permintaan saya
          </Link>,
        ]}
      />
    )
  }
  if (!products) return problem ? <Alert type="error" showIcon title={problem} /> : <Spin />
  if (products.length === 0) {
    return <Alert type="info" showIcon title="Belum ada produk tabungan. Kantor pusat mengajukannya, dan DPS menyetujuinya." />
  }

  const product = products.find((p) => p.code === code)
  const send = async () => {
    if (!product || !confirmed || inFlight.current) return
    inFlight.current = true
    setSending(true)
    setProblem(null)
    try {
      const body = { cifNumber: customer.cifNumber, productCode: product.code, akadConfirmed: true }
      setRequestId((await api<{ approvalRequestId: number }>('/api/tabungan', { method: 'POST', body })).approvalRequestId)
    } catch (e) {
      setProblem(
        e instanceof ApiError && e.code === 'PENDING_REQUEST_EXISTS'
          ? 'Masih ada permintaan pembukaan tabungan dengan produk ini untuk nasabah ini. Tunggu sampai permintaan itu diputuskan.'
          : messageFor(e),
      )
    } finally {
      inFlight.current = false
      setSending(false)
    }
  }

  return (
    <>
      <LeaveGuard unsent={code !== undefined || confirmed} />
      <ValueSections
        sections={[
          {
            title: 'Nasabah',
            lines: [
              { path: 'name', label: 'Nama', text: name },
              { path: 'cif', label: 'Nomor CIF', text: customer.cifNumber },
              { path: 'risk', label: 'Tingkat risiko', text: RISK_LEVELS[riskLevel] },
            ],
          },
        ]}
      />
      <Form layout="vertical" onFinish={() => void send()}>
        <Form.Item label="Produk" htmlFor="product">
          <Select
            id="product"
            style={{ maxWidth: 420 }}
            placeholder="Pilih produk"
            value={code}
            onChange={setCode}
            options={products.map((p) => ({ value: p.code, label: p.name }))}
          />
        </Form.Item>
        {product && <ValueSections sections={[describeTerms(product)]} />}
        <Alert type="info" showIcon style={{ marginBottom: 16 }} title={BONUS_NOTE} />
        <Form.Item>
          <Checkbox checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)}>
            Nasabah sudah menandatangani akad wadiah, dan sudah diberi tahu bahwa bonus bersifat sukarela dan tidak dijanjikan.
          </Checkbox>
        </Form.Item>
        {problem && <Alert type="error" showIcon title={problem} style={{ marginBottom: 16 }} />}
        <Button type="primary" htmlType="submit" loading={sending} disabled={!product || !confirmed}>
          Kirim untuk disetujui
        </Button>
      </Form>
    </>
  )
}
