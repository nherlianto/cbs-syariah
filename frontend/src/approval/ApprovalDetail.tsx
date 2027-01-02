import { Alert, Button, Descriptions, Input, Modal, Space, Table, Tag, Typography } from 'antd'
import { useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { ApiError, useApi } from '../api/client.ts'
import { messageFor } from '../api/messages.ts'
import { mayMakeCustomers, useStaff } from '../auth/useStaff.ts'
import { peopleToNotice } from '../customer/entity/labels.ts'
import type { EntityData } from '../customer/entity/types.ts'
import { clean } from '../customer/rules.ts'
import type { CustomerData } from '../customer/types.ts'
import { formatDate, formatDateTime } from '../format.ts'
import { compare, type ComparedLine, type ComparedSection } from '../values.ts'
import { ValueSections } from '../ValueSections.tsx'
import { useCorrection } from './correction.ts'
import { describeUnknown, kindOf, STATUS_COLORS, STATUS_LABELS, subjectOf, type Approval, type ApprovalStatus } from './kinds.ts'

type Action = 'approve' | 'reject' | 'withdraw'
const MAX_REASON = 500

const ASK: Record<Action, { title: string; ok: string }> = {
  approve: { title: 'Setujui permintaan ini?', ok: 'Ya, setujui' },
  reject: { title: 'Tolak permintaan ini?', ok: 'Ya, tolak' },
  withdraw: { title: 'Tarik permintaan ini?', ok: 'Ya, tarik' },
}
const DONE: Record<ApprovalStatus, string | null> = {
  PENDING: null,
  APPROVED: 'Permintaan ini sudah disetujui.',
  REJECTED: 'Permintaan ini sudah ditolak.',
  WITHDRAWN: 'Permintaan ini sudah ditarik oleh pembuatnya.',
  EXPIRED: 'Permintaan ini sudah kedaluwarsa dan tidak dapat diputuskan lagi.',
}

/** One Approval Request, with everything it asks for. The only place where one can be decided. */
export function ApprovalDetail({
  approval,
  onChange,
  onClose,
}: {
  approval: Approval
  onChange: (approval: Approval) => void
  onClose: () => void
}) {
  const api = useApi()
  const staff = useStaff()
  const navigate = useNavigate()
  const { correct } = useCorrection()
  const [asking, setAsking] = useState<Action | null>(null)
  const [reason, setReason] = useState('')
  const [sending, setSending] = useState(false)
  const inFlight = useRef(false)
  const [problem, setProblem] = useState<string | null>(null)

  const kind = kindOf(approval)
  const mine = approval.maker === staff.username
  const decidable = approval.status === 'PENDING' && kind !== undefined
  const correctable =
    mine && kind?.isRegistration && mayMakeCustomers(staff) && ['REJECTED', 'WITHDRAWN', 'EXPIRED'].includes(approval.status)
  const cleanReason = clean(reason)
  const reasonFits = cleanReason.length >= 1 && cleanReason.length <= MAX_REASON

  const decide = async (action: Action) => {
    if (inFlight.current) return
    inFlight.current = true
    setSending(true)
    setProblem(null)
    try {
      const body = action === 'reject' ? { reason: cleanReason } : undefined
      onChange(await api<Approval>(`/api/approvals/${approval.id}/${action}`, { method: 'POST', body }))
    } catch (e) {
      if (e instanceof ApiError && e.code === 'NOT_PENDING' && e.requestStatus && e.requestStatus in DONE) {
        const status = e.requestStatus as ApprovalStatus
        setProblem(DONE[status])
        onChange({ ...approval, status })
      } else {
        setProblem(messageFor(e))
      }
    } finally {
      inFlight.current = false
      setSending(false)
      setAsking(null)
    }
  }

  return (
    <>
      <p>
        <Button type="link" style={{ padding: 0 }} onClick={onClose} disabled={sending}>
          Kembali ke daftar
        </Button>
      </p>
      <Typography.Title level={4}>{kind?.label ?? approval.kind}</Typography.Title>
      {problem && <Alert type="error" showIcon title={problem} style={{ marginBottom: 16 }} />}
      <Warnings approval={approval} />
      <Descriptions
        bordered
        size="small"
        column={1}
        style={{ marginBottom: 24 }}
        styles={{ label: { width: 260 } }}
        items={[
          { key: 'id', label: 'Nomor permintaan', children: approval.id },
          ...(kind?.consequence ? [] : [{ key: 'subject', label: 'Atas nama', children: subjectOf(approval) }]),
          { key: 'maker', label: 'Pembuat', children: approval.maker },
          { key: 'madeAt', label: 'Dibuat', children: formatDateTime(approval.madeAt) },
          { key: 'businessDate', label: 'Tanggal bisnis', children: formatDate(approval.businessDate) },
          { key: 'last', label: 'Batas keputusan', children: formatDate(approval.lastDecisionDate) },
          {
            key: 'status',
            label: 'Status',
            children: <Tag color={STATUS_COLORS[approval.status]}>{STATUS_LABELS[approval.status]}</Tag>,
          },
          ...(approval.decidedBy
            ? [
                {
                  key: 'decided',
                  label: 'Diputuskan oleh',
                  children: `${approval.decidedBy}${approval.decidedAt ? `, ${formatDateTime(approval.decidedAt)}` : ''}`,
                },
              ]
            : []),
          ...(approval.reason ? [{ key: 'reason', label: 'Alasan penolakan', children: approval.reason }] : []),
        ]}
      />
      <Asked approval={approval} />

      <Space style={{ marginBottom: 24 }}>
        {decidable && !mine && (
          <>
            <Button type="primary" onClick={() => setAsking('approve')}>
              Setujui
            </Button>
            <Button danger onClick={() => setAsking('reject')}>
              Tolak
            </Button>
          </>
        )}
        {decidable && mine && <Button onClick={() => setAsking('withdraw')}>Tarik permintaan</Button>}
        {correctable && (
          <Button
            type="primary"
            onClick={() => {
              const values = kind.isEntity ? { entity: approval.after as EntityData } : { customer: approval.after as CustomerData }
              correct({ ...values, requestId: approval.id, reason: approval.reason })
              void navigate(kind.isEntity ? '/customers/entities/new' : '/customers/new')
            }}
          >
            Perbaiki dan kirim ulang
          </Button>
        )}
      </Space>

      <Modal
        open={asking !== null}
        title={asking && ASK[asking].title}
        okText={asking && ASK[asking].ok}
        cancelText="Batal"
        confirmLoading={sending}
        okButtonProps={{ danger: asking === 'reject', disabled: asking === 'reject' && !reasonFits }}
        onOk={() => asking && void decide(asking)}
        // The list has to know what became of the request before it is shown again.
        cancelButtonProps={{ disabled: sending }}
        onCancel={() => !sending && setAsking(null)}
      >
        {asking === 'approve' &&
          (kind?.consequence?.(approval) ?? `${kind?.label} atas nama ${subjectOf(approval)} langsung berlaku.`)}
        {asking === 'withdraw' && 'Permintaan yang ditarik tidak dapat diputuskan lagi.'}
        {asking === 'reject' && (
          <>
            <label htmlFor="reason">Alasan penolakan (wajib, paling banyak {MAX_REASON} karakter)</label>
            <Input.TextArea
              id="reason"
              rows={3}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              status={cleanReason.length > MAX_REASON ? 'error' : undefined}
              count={{ show: true, max: MAX_REASON, strategy: (text) => clean(text).length }}
            />
          </>
        )}
      </Modal>
    </>
  )
}

/** What a checker should know before reading the values. */
function Warnings({ approval }: { approval: Approval }) {
  const { before, after } = approval
  const list = (value: unknown) => (Array.isArray(value) ? (value as string[]) : [])
  const others = list(after.differentFrom)
  const isEntity = kindOf(approval)?.isEntity === true
  const owningEntities = isEntity ? list(after.entityOwnersAbove25) : []
  const { pep, byPosition } = isEntity ? peopleToNotice(after) : { pep: [], byPosition: [] }
  const warnings = [
    !kindOf(approval) && {
      key: 'kind',
      title: 'Jenis permintaan ini belum dikenal oleh layar ini, sehingga hanya dapat dibaca.',
    },
    (after.riskLevel === 'HIGH' || before?.riskLevel === 'HIGH') && {
      key: 'risk',
      title:
        after.riskLevel === 'HIGH' ? 'Tingkat risiko nasabah ini tinggi.' : 'Tingkat risiko nasabah ini tinggi sebelum perubahan ini.',
    },
    after.nikFitsBirthDateAndGender === false && {
      key: 'nik',
      title: 'NIK tidak sesuai dengan tanggal lahir atau jenis kelamin. Cocokkan dengan KTP.',
    },
    pep.length > 0 && {
      key: 'pep',
      title: 'Ada PEP, keluarga, atau pihak terkait PEP',
      description: `${pep.join(', ')}. Karena itu tingkat risikonya selalu tinggi.`,
    },
    owningEntities.length > 0 && {
      key: 'owners',
      title: 'Badan usaha lain memiliki lebih dari 25%',
      description: `${owningEntities.join(', ')}. Pastikan orang di baliknya sudah tercatat sebagai pemilik manfaat.`,
    },
    byPosition.length > 0 && {
      key: 'position',
      title: 'Pemilik manfaat hanya berdasarkan jabatan',
      description: `${byPosition.join(', ')}. Pastikan memang tidak ada orang yang memiliki atau mengendalikan badan usaha ini.`,
    },
    others.length > 0 && {
      key: 'others',
      title: isEntity ? 'Mungkin badan usaha yang sama dengan nasabah yang sudah ada' : 'Mungkin orang yang sama dengan nasabah yang sudah ada',
      description: (
        <>
          Pembuat menyatakan bahwa ini {isEntity ? 'badan usaha' : 'orang'} yang berbeda dari CIF{' '}
          {others.map((cif, i) => (
            <span key={cif}>
              {i > 0 && ', '}
              <Link to={`/customers/${cif}`}>{cif}</Link>
            </span>
          ))}
          .
        </>
      ),
    },
    approval.lastError &&
      approval.status === 'PENDING' && {
        key: 'error',
        title: 'Persetujuan terakhir gagal karena sistem lain bermasalah. Tidak ada yang berubah, dan aman untuk menyetujuinya lagi.',
      },
  ]
  return warnings.map(
    (warning) =>
      warning && (
        <Alert
          key={warning.key}
          type="warning"
          showIcon
          style={{ marginBottom: 16 }}
          title={warning.title}
          description={'description' in warning ? warning.description : undefined}
        />
      ),
  )
}

/** Every value asked for, next to the present one when it is a change. */
function Asked({ approval }: { approval: Approval }) {
  const kind = kindOf(approval)
  if (kind?.describeWhole) return <ValueSections sections={kind.describeWhole(approval)} />
  const describe = kind?.describe ?? describeUnknown
  const after = describe(approval.after)
  if (!approval.before) return <ValueSections sections={after} />

  return compare(describe(approval.before), after).map((section) => (
    <Table<ComparedLine>
      key={section.key}
      title={() => (
        <>
          <strong>{section.title}</strong> {section.isItem && <StateTag section={section} />}
        </>
      )}
      rowKey="path"
      size="small"
      pagination={false}
      style={{ marginBottom: 24 }}
      dataSource={section.lines}
      onRow={(row) => ({ style: row.changed ? { background: '#fffbe6' } : undefined })}
      columns={[
        { title: 'Isian', dataIndex: 'label', width: 240 },
        { title: 'Sebelum', dataIndex: 'before', width: '33%' },
        { title: 'Sesudah', dataIndex: 'text' },
        { title: '', width: 90, render: (_, row) => row.changed && <Tag color="gold">Berubah</Tag> },
      ]}
    />
  ))
}

/** What happened to someone in a list of people. */
function StateTag({ section }: { section: ComparedSection }) {
  if (section.state === 'added') return <Tag color="green">Orang ditambahkan</Tag>
  if (section.state === 'removed') return <Tag color="red">Orang dihapus</Tag>
  return section.lines.some((line) => line.changed) && <Tag color="gold">Orang ini berubah</Tag>
}
