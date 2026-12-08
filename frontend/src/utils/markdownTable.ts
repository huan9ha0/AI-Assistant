/** 聊天回答中的安全表格块，不承载或解析 HTML。 */
export type MarkdownContentBlock = MarkdownTextBlock | MarkdownTableBlock

export interface MarkdownTextBlock {
  type: 'text'
  content: string
}

export interface MarkdownTableBlock {
  type: 'table'
  headers: string[]
  rows: string[][]
}

/**
 * 解析聊天回答中的 Markdown 管道表格。
 *
 * 仅将完整的“表头 + 分隔行”识别为表格；流式返回中的未完成行保留为文本，
 * 后续增量到达后会基于完整内容重新解析，不会丢失字符。
 */
export function parseMarkdownTableContent(content: string): MarkdownContentBlock[] {
  const lines = content.replace(/\r\n?/g, '\n').split('\n')
  const blocks: MarkdownContentBlock[] = []
  const textLines: string[] = []

  const flushText = () => {
    if (textLines.length > 0) {
      blocks.push({ type: 'text', content: textLines.join('\n') })
      textLines.length = 0
    }
  }

  for (let index = 0; index < lines.length; index += 1) {
    const headers = parseTableRow(lines[index])
    const divider = parseTableRow(lines[index + 1] ?? '')
    if (!headers || !divider || headers.length !== divider.length || !divider.every(isTableDivider)) {
      textLines.push(lines[index])
      continue
    }

    flushText()
    const rows: string[][] = []
    index += 2
    while (index < lines.length) {
      const row = parseTableRow(lines[index])
      if (!row || row.length !== headers.length) break
      rows.push(row)
      index += 1
    }
    blocks.push({ type: 'table', headers, rows })
    index -= 1
  }

  flushText()
  return blocks
}

function isTableDivider(cell: string): boolean {
  return /^:?-{3,}:?$/.test(cell.trim())
}

function parseTableRow(line: string): string[] | undefined {
  if (!line.includes('|')) return undefined

  const cells: string[] = []
  let cell = ''
  let escaped = false
  for (const character of line.trim()) {
    if (escaped) {
      cell += character === '|' || character === '\\' ? character : `\\${character}`
      escaped = false
    } else if (character === '\\') {
      escaped = true
    } else if (character === '|') {
      cells.push(cell.trim())
      cell = ''
    } else {
      cell += character
    }
  }
  if (escaped) cell += '\\'
  cells.push(cell.trim())

  if (line.trimStart().startsWith('|')) cells.shift()
  if (line.trimEnd().endsWith('|')) cells.pop()
  return cells.length > 0 ? cells : undefined
}
