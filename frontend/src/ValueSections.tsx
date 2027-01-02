import { Descriptions } from 'antd'
import type { Line } from './values.ts'

/** Values to read, in groups. */
export function ValueSections({ sections }: { sections: { title: string; lines: Line[] }[] }) {
  return sections.map((section) => (
    <Descriptions
      key={section.title}
      title={section.title}
      bordered
      size="small"
      column={1}
      style={{ marginBottom: 24 }}
      styles={{ label: { width: 260 } }}
      items={section.lines.map((line) => ({ key: line.path, label: line.label, children: line.text }))}
    />
  ))
}
