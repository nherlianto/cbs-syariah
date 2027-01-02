import { Alert, Spin, Typography } from 'antd'
import { Link, useParams } from 'react-router'
import { useStaff } from '../auth/useStaff.ts'
import { CustomerEditor } from './CustomerEditor.tsx'
import { useCustomer } from './useCustomer.ts'

export function ChangePage() {
  const { cifNumber = '' } = useParams()
  return (
    <>
      <p>
        <Link to={`/customers/${cifNumber}`}>Kembali ke data nasabah</Link>
      </p>
      <Typography.Title level={3}>Ubah data nasabah</Typography.Title>
      <Editor key={cifNumber} cifNumber={cifNumber} />
    </>
  )
}

function Editor({ cifNumber }: { cifNumber: string }) {
  const staff = useStaff()
  const state = useCustomer(cifNumber)

  if (state.status === 'loading') return <Spin />
  if (state.status === 'error') return <Alert type="error" showIcon title={state.message} />
  const { customer, homeBranchCode } = state.customer
  // Someone who is also HQ can read other branches' customers, and still not change them.
  if (homeBranchCode !== staff.branchCode) {
    return <Alert type="error" showIcon title={`Hanya staf cabang ${homeBranchCode} yang dapat mengubah data nasabah ini.`} />
  }
  return (
    <>
      <Typography.Paragraph type="secondary">CIF {cifNumber}</Typography.Paragraph>
      <CustomerEditor
        target={{ method: 'PUT', path: `/api/customers/${cifNumber}` }}
        initial={customer}
        before={customer}
        sendLabel="Periksa perubahan"
        sentTitle="Perubahan terkirim"
        sentActions={<Link to={`/customers/${cifNumber}`}>Kembali ke data nasabah</Link>}
      />
    </>
  )
}
