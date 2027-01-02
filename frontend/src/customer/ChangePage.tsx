import { Alert, Spin, Typography } from 'antd'
import { Link, useParams } from 'react-router'
import { useStaff } from '../auth/useStaff.ts'
import { CustomerEditor } from './CustomerEditor.tsx'
import { ENTITY } from './entity/entity.ts'
import { INDIVIDUAL } from './individual.ts'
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
  const record = state.customer
  const { homeBranchCode } = record
  // Someone who is also HQ can read other branches' customers, and still not change them.
  if (homeBranchCode !== staff.branchCode) {
    return <Alert type="error" showIcon title={`Hanya staf cabang ${homeBranchCode} yang dapat mengubah data nasabah ini.`} />
  }
  const texts = {
    sendLabel: 'Periksa perubahan',
    sentTitle: 'Perubahan terkirim',
    sentActions: <Link to={`/customers/${cifNumber}`}>Kembali ke data nasabah</Link>,
  }
  return (
    <>
      <Typography.Paragraph type="secondary">CIF {cifNumber}</Typography.Paragraph>
      {record.customerType === 'ENTITY' ? (
        <CustomerEditor
          kind={ENTITY}
          target={{ method: 'PUT', path: `/api/customers/entities/${cifNumber}` }}
          initial={record.entity}
          before={record.entity}
          {...texts}
        />
      ) : (
        <CustomerEditor
          kind={INDIVIDUAL}
          target={{ method: 'PUT', path: `/api/customers/${cifNumber}` }}
          initial={record.customer}
          before={record.customer}
          {...texts}
        />
      )}
    </>
  )
}
