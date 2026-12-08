import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'
import ts from 'typescript'

const source = await readFile(new URL('../src/utils/markdownTable.ts', import.meta.url), 'utf8')
const compiled = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2020 }
}).outputText
const { parseMarkdownTableContent } = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString('base64')}`)

test('解析文本与多个 Markdown 管道表格', () => {
  const blocks = parseMarkdownTableContent('处理建议：\n\n| SKU | 仓库 | 批次 | 可用库存 | 建议数量 |\n| --- | --- | --- | ---: | ---: |\n| A-01 | 一号仓 | B-01 | 12 | 20 |\n\n继续关注。\n\n名称 | 状态\n--- | ---\n调拨单 | 已完成')

  assert.deepEqual(blocks, [
    { type: 'text', content: '处理建议：\n' },
    { type: 'table', headers: ['SKU', '仓库', '批次', '可用库存', '建议数量'], rows: [['A-01', '一号仓', 'B-01', '12', '20']] },
    { type: 'text', content: '\n继续关注。\n' },
    { type: 'table', headers: ['名称', '状态'], rows: [['调拨单', '已完成']] }
  ])
})

test('流式未完成行和不可信 HTML 均保留为文本', () => {
  const blocks = parseMarkdownTableContent('| SKU | 数量 |\n| --- | --- |\n| A-01 |\n<img src=x onerror=alert(1)>')

  assert.deepEqual(blocks, [
    { type: 'table', headers: ['SKU', '数量'], rows: [] },
    { type: 'text', content: '| A-01 |\n<img src=x onerror=alert(1)>' }
  ])
})

test('支持单元格中的转义竖线', () => {
  const blocks = parseMarkdownTableContent('| 说明 | 数量 |\n| --- | --- |\n| 调拨\\|采购 |  |\n| C:\\temp | 10 |')

  assert.deepEqual(blocks, [{
    type: 'table',
    headers: ['说明', '数量'],
    rows: [['调拨|采购', ''], ['C:\\temp', '10']]
  }])
})
