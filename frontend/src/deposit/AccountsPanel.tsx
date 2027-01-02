import { Alert, Button, Empty, Flex, Table, Typography } from 'antd'
import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { useApi } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { mayOpenAccounts, useStaff } from '../auth/useStaff.ts'
import { formatAmount, formatDate } from '../format.ts'
import type { AccountSummary } from './types.ts'

/** A customer's tabungan, on their record. Give it a key per customer. */
export function AccountsPanel({ cifNumber, homeBranchCode }: { cifNumber: string; homeBranchCode: string }) {
  const api = useApi()
  const staff = useStaff()
  const navigate = useNavigate()
  const [accounts, setAccounts] = useState<AccountSummary[] | null>(null)
  const [problem, setProblem] = useState<string | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    api<AccountSummary[]>(`/api/tabungan?cifNumber=${cifNumber}`, { signal: controller.signal })
      .then(setAccounts)
      .catch((e: unknown) => !controller.signal.aborted && setProblem(messageFor(e)))
    return () => controller.abort()
  }, [api, cifNumber])

  return (
    <section aria-label="Tabungan" style={{ marginBottom: 24 }}>
      <Flex justify="space-between" align="center" style={{ marginBottom: 8 }}>
        <Typography.Title level={5} style={{ margin: 0 }}>
          Tabungan
        </Typography.Title>
        {mayOpenAccounts(staff) && staff.branchCode === homeBranchCode && (
          <Button onClick={() => void navigate(`/customers/${cifNumber}/tabungan/new`)}>Buka tabungan</Button>
        )}
      </Flex>
      {problem ? (
        <Alert type="error" showIcon title={problem} />
      ) : (
        <Table<AccountSummary>
          rowKey="accountNumber"
          size="small"
          loading={accounts === null}
          dataSource={accounts ?? []}
          pagination={false}
          locale={{ emptyText: accounts ? <Empty description="Nasabah ini belum memiliki tabungan." /> : ' ' }}
          columns={[
            { title: 'Nomor rekening', dataIndex: 'accountNumber', render: (n: string) => <Link to={`/tabungan/${n}`}>{n}</Link> },
            { title: 'Produk', dataIndex: 'productName' },
            { title: 'Cabang', dataIndex: 'branchCode' },
            { title: 'Dibuka', dataIndex: 'openedOn', render: formatDate },
            { title: 'Saldo', dataIndex: 'balance', align: 'right', render: formatAmount },
          ]}
        />
      )}
    </section>
  )
}
