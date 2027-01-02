import type { EditorKind } from '../editorKind.ts'
import { EntityForm } from './EntityForm.tsx'
import { placeOf, toEntity, toEntityForm, type EntityFormValues } from './formValues.ts'
import { entityDifferences } from './labels.ts'
import type { EntityData } from './types.ts'

export const ENTITY: EditorKind<EntityData, EntityFormValues> = {
  bodyKey: 'entity',
  Form: EntityForm,
  toData: toEntity,
  toForm: toEntityForm,
  differences: entityDifferences,
  placeOf,
  number: { field: 'npwp', label: 'NPWP', takenCode: 'NPWP_TAKEN' },
  identity: ['name', 'licences'],
  duplicates: {
    title: 'Mungkin badan usaha ini sudah menjadi nasabah',
    why: 'Nama atau nomor izinnya sama. Jika memang badan usaha yang berbeda,',
    different: 'badan usaha yang berbeda',
  },
}
