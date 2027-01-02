import { Alert, Button, Empty, Flex, Select, Table, Tabs, Tag, Typography } from 'antd'
import { useEffect, useState } from 'react'
import { useLocation, useSearchParams } from 'react-router'
import { useApi } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { checksRequests, useStaff } from '../auth/useStaff.ts'
import type { Page } from '../customer/types.ts'
import { formatDate, formatDateTime } from '../format.ts'
import { ApprovalDetail } from './ApprovalDetail.tsx'
import { kindOf, STATUS_COLORS, STATUS_LABELS, subjectOf, type Approval, type ApprovalStatus } from './kinds.ts'

type List = 'TO_CHECK' | 'MADE_BY_ME'
const PAGE_SIZE = 20

export function ApprovalsPage() {
  const staff = useStaff()
  const [params, setParams] = useSearchParams()
  const { key } = useLocation()
  const asked = params.get('list')
  const list: List = asked === 'TO_CHECK' || asked === 'MADE_BY_ME' ? asked : checksRequests(staff) ? 'TO_CHECK' : 'MADE_BY_ME'

  return (
    <>
      <Typography.Title level={3}>Persetujuan</Typography.Title>
      <Tabs
        activeKey={list}
        onChange={(next) => setParams({ list: next }, { replace: true })}
        items={[
          { key: 'TO_CHECK', label: 'Perlu saya periksa' },
          { key: 'MADE_BY_ME', label: 'Permintaan saya' },
        ]}
      />
      {/* A new visit starts at the list again, also when the menu is chosen while a request is open. */}
      <Inbox key={key} list={list} />
    </>
  )
}

/** One list. It loads when opened and when asked, and never by itself: each listing is audited. */
function Inbox({ list }: { list: List }) {
  const api = useApi()
  const [status, setStatus] = useState<ApprovalStatus | undefined>(list === 'TO_CHECK' ? 'PENDING' : undefined)
  const [page, setPage] = useState(0)
  const [refresh, setRefresh] = useState(0)
  const [loading, setLoading] = useState(true)
  const [result, setResult] = useState<Page<Approval> | null>(null)
  const [problem, setProblem] = useState<string | null>(null)
  const [openId, setOpenId] = useState<number | null>(null)
  const [decided, setDecided] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    const query = new URLSearchParams({ list, page: String(page), size: String(PAGE_SIZE) })
    if (status) query.set('status', status)
    api<Page<Approval>>(`/api/approvals?${query}`, { signal: controller.signal })
      .then((answer) => {
        // The last page is gone once everything on it has been decided.
        if (answer.content.length === 0 && page > 0) {
          setPage(Math.max(0, Math.min(page, Math.ceil(answer.totalElements / PAGE_SIZE)) - 1))
          return
        }
        setResult(answer)
        setProblem(null)
        setLoading(false)
      })
      .catch((e: unknown) => {
        if (controller.signal.aborted) return
        setResult(null)
        setProblem(messageFor(e))
        setLoading(false)
      })
    return () => controller.abort()
  }, [api, list, status, page, refresh])

  const reload = () => {
    setLoading(true)
    setRefresh((n) => n + 1)
  }

  const open = result?.content.find((approval) => approval.id === openId)
  if (open && result) {
    return (
      <ApprovalDetail
        approval={open}
        onChange={(changed) => {
          setDecided(true)
          setResult({ ...result, content: result.content.map((other) => (other.id === changed.id ? changed : other)) })
        }}
        onClose={() => {
          setOpenId(null)
          // The pages have shifted. Leaving the request out here would hide one from the next page.
          if (decided) {
            setDecided(false)
            reload()
          }
        }}
      />
    )
  }

  return (
    <>
      <Flex justify="space-between" style={{ marginBottom: 16 }}>
        {list === 'MADE_BY_ME' ? (
          <Select
            aria-label="Status"
            style={{ width: 200 }}
            value={status ?? 'ALL'}
            onChange={(value: ApprovalStatus | 'ALL') => {
              setLoading(true)
              setPage(0)
              setStatus(value === 'ALL' ? undefined : value)
            }}
            options={[{ value: 'ALL', label: 'Semua status' }, ...Object.entries(STATUS_LABELS).map(([value, label]) => ({ value, label }))]}
          />
        ) : (
          <span />
        )}
        <Button onClick={reload} loading={loading}>
          Muat ulang
        </Button>
      </Flex>
      {problem && <Alert type="error" showIcon title={problem} />}
      {!problem && (
        <Table<Approval>
          rowKey="id"
          size="small"
          loading={loading}
          dataSource={result?.content}
          locale={{
            emptyText: (
              <Empty description={list === 'TO_CHECK' ? 'Tidak ada permintaan yang menunggu Anda.' : 'Tidak ada permintaan.'} />
            ),
          }}
          pagination={{
            current: page + 1,
            pageSize: PAGE_SIZE,
            total: result?.totalElements ?? 0,
            showSizeChanger: false,
            onChange: (next) => {
              setLoading(true)
              setPage(next - 1)
            },
          }}
          columns={[
            { title: 'Jenis', render: (_, a) => kindOf(a)?.label ?? a.kind },
            { title: 'Atas nama', render: (_, a) => subjectOf(a) },
            { title: 'Pembuat', dataIndex: 'maker' },
            { title: 'Dibuat', dataIndex: 'madeAt', render: formatDateTime },
            { title: 'Batas keputusan', dataIndex: 'lastDecisionDate', render: formatDate },
            { title: 'Status', dataIndex: 'status', render: (s: ApprovalStatus) => <Tag color={STATUS_COLORS[s]}>{STATUS_LABELS[s]}</Tag> },
            {
              title: '',
              render: (_, a) => (
                <Button type="link" size="small" onClick={() => setOpenId(a.id)} aria-label={`Buka permintaan ${a.id}`}>
                  Buka
                </Button>
              ),
            },
          ]}
        />
      )}
    </>
  )
}
