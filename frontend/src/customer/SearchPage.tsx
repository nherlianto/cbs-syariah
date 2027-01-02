import { Alert, Button, Card, Col, Empty, Form, Input, Row, Table, Tag, Typography } from 'antd'
import { useRef, useState } from 'react'
import { Link } from 'react-router'
import { useApi } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { isHq, useStaff } from '../auth/useStaff.ts'
import { formatDate, parseDate } from '../format.ts'
import { LEGAL_FORMS } from './entity/labels.ts'
import { RISK_LEVELS } from './labels.ts'
import { NOTHING } from '../values.ts'
import { clean } from './rules.ts'
import { useLastSearch, type Criteria, type SearchForm } from './search.ts'
import { CIF_NUMBER, type CustomerRow, type Page } from './types.ts'

const PAGE_SIZE = 20
const RISK_COLORS = { LOW: 'green', MEDIUM: 'gold', HIGH: 'red' }

/** An optional field that, once filled in, has to fit. */
const fits = (test: (text: string) => boolean, message: string) => ({
  validator: (_: unknown, value: string | undefined) => {
    const text = clean(value ?? '')
    return text === '' || test(text) ? Promise.resolve() : Promise.reject(new Error(message))
  },
})

/** Finds customers. Nothing is searched until it is asked for, because every search is audited. */
export function SearchPage() {
  const api = useApi()
  const staff = useStaff()
  const { last, keep } = useLastSearch()
  const [searching, setSearching] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  const latest = useRef(0)

  const search = async (typed: SearchForm, criteria: Criteria, page: number) => {
    const mine = ++latest.current
    setSearching(true)
    setProblem(null)
    try {
      const result = await api<Page<CustomerRow>>(`/api/customers/search?page=${page}&size=${PAGE_SIZE}`, { method: 'POST', body: criteria })
      if (mine === latest.current) keep({ typed, criteria, result })
    } catch (e) {
      if (mine !== latest.current) return
      keep(null)
      setProblem(messageFor(e))
    } finally {
      if (mine === latest.current) setSearching(false)
    }
  }

  const submit = (typed: SearchForm) => {
    const text = (value: string | undefined) => clean(value ?? '') || undefined
    const criteria: Criteria = {
      cifNumber: text(typed.cifNumber),
      nik: text(typed.nik),
      npwp: text(typed.npwp),
      name: text(typed.name),
      birthDate: parseDate(typed.birthDate ?? '') ?? undefined,
    }
    if (!criteria.cifNumber && !criteria.nik && !criteria.npwp && !criteria.name) {
      keep(null)
      setProblem('Isi nomor CIF, NIK, NPWP, atau nama. Tanggal lahir saja tidak cukup.')
      return
    }
    void search(typed, criteria, 0)
  }

  return (
    <>
      <Typography.Title level={3}>Cari nasabah</Typography.Title>
      <Card size="small" style={{ marginBottom: 16 }}>
        <Form<SearchForm> layout="vertical" initialValues={last?.typed} onFinish={submit} autoComplete="off">
          <Row gutter={24}>
            <Col span={12}>
              <Form.Item name="cifNumber" label="Nomor CIF" rules={[fits((t) => CIF_NUMBER.test(t), 'Nomor CIF terdiri dari 10 angka.')]}>
                <Input autoComplete="off" inputMode="numeric" />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="nik" label="NIK" rules={[fits((t) => /^\d{16}$/.test(t), 'NIK terdiri dari 16 angka.')]}>
                <Input autoComplete="off" inputMode="numeric" />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item name="npwp" label="NPWP badan usaha" rules={[fits((t) => /^\d{16}$/.test(t), 'NPWP terdiri dari 16 angka.')]}>
                <Input autoComplete="off" inputMode="numeric" />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item
                name="name"
                label="Huruf awal nama"
                rules={[fits((t) => t.length >= 3 && t.length <= 200, 'Isi paling sedikit 3 huruf awal nama.')]}
              >
                <Input autoComplete="off" />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item
                name="birthDate"
                label="Tanggal lahir"
                rules={[fits((t) => parseDate(t) !== null, 'Isi tanggal sebagai hh/bb/tttt.')]}
              >
                <Input autoComplete="off" placeholder="hh/bb/tttt" />
              </Form.Item>
            </Col>
          </Row>
          <Button type="primary" htmlType="submit" loading={searching}>
            Cari
          </Button>
        </Form>
      </Card>
      {problem && <Alert type="error" showIcon title={problem} style={{ marginBottom: 16 }} />}
      {last && (
        <Table<CustomerRow>
          rowKey="cifNumber"
          size="small"
          loading={searching}
          dataSource={last.result.content}
          locale={{
            emptyText: (
              <Empty
                description={
                  isHq(staff)
                    ? 'Tidak ada nasabah yang cocok.'
                    : `Tidak ada nasabah yang cocok. Pencarian hanya mencakup cabang Anda (${staff.branchCode}).`
                }
              />
            ),
          }}
          pagination={{
            current: last.result.page + 1,
            pageSize: PAGE_SIZE,
            total: last.result.totalElements,
            showSizeChanger: false,
            showTotal: (total) => `${total} nasabah`,
            onChange: (page) => void search(last.typed, last.criteria, page - 1),
          }}
          columns={[
            { title: 'Nomor CIF', dataIndex: 'cifNumber', render: (cif: string) => <Link to={`/customers/${cif}`}>{cif}</Link> },
            { title: 'Nama', dataIndex: 'fullName' },
            {
              title: 'Jenis',
              dataIndex: 'legalForm',
              render: (form: string | null, row) => (row.customerType === 'ENTITY' ? (LEGAL_FORMS[form ?? ''] ?? form) : 'Perorangan'),
            },
            { title: 'Tanggal lahir', dataIndex: 'birthDate', render: (date: string | null) => (date ? formatDate(date) : NOTHING) },
            { title: 'NIK', dataIndex: 'nik', render: (nik: string | null) => nik ?? NOTHING },
            { title: 'NPWP', dataIndex: 'npwp', render: (npwp: string | null) => npwp ?? NOTHING },
            { title: 'Cabang', dataIndex: 'homeBranchCode' },
            {
              title: 'Risiko',
              dataIndex: 'riskLevel',
              render: (level: CustomerRow['riskLevel']) => <Tag color={RISK_COLORS[level]}>{RISK_LEVELS[level]}</Tag>,
            },
          ]}
        />
      )}
    </>
  )
}
