<script setup lang="ts">
import DOMPurify from 'dompurify'
import { Marked, Renderer } from 'marked'
import { computed } from 'vue'
import { formatFieldValue, getFieldLabel, shouldDisplayField } from '@/utils/fieldDisplay'

const props = defineProps<{ content: string }>()

const markdown = new Marked({
  breaks: true,
  gfm: true,
  renderer: {
    html() { return '' },
    table(table) {
      return `<div class="answer-table-scroll">${Renderer.prototype.table.call(this, table)}</div>`
    },
    code({ text, lang }) {
      const language = lang?.trim().split(/\s+/, 1)[0]?.toLowerCase()
      if (language === 'json' || language === 'jsonc' || (!language && looksLikeJson(text))) {
        return renderJson(text)
      }
      return false
    }
  }
})

const renderedContent = computed(() => {
  const html = looksLikeJson(props.content) ? renderJson(props.content) : markdown.parse(props.content, { async: false })
  return DOMPurify.sanitize(html, {
    ALLOWED_TAGS: [
      'a', 'blockquote', 'br', 'code', 'dd', 'del', 'div', 'dl', 'dt', 'em', 'h1', 'h2',
      'h3', 'h4', 'h5', 'h6', 'hr', 'li', 'ol', 'p', 'pre', 'strong', 'table',
      'tbody', 'td', 'th', 'thead', 'tr', 'ul'
    ],
    ALLOWED_ATTR: ['class', 'href', 'start', 'title'],
    ALLOW_DATA_ATTR: false
  })
})

function looksLikeJson(text: string) {
  return /^\s*(?:\{\s*(?:"|\})|\[\s*\{)/.test(text)
}

function escapeText(text: string) {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

/** 使用业务标签呈现结构化回答，过滤内部字段和未映射字段。 */
function renderBusinessValue(value: unknown, depth = 0, field?: string): string {
  if (value == null || depth > 6) return ''
  if (Array.isArray(value)) {
    const items = value.map((item) => renderBusinessValue(item, depth + 1, field)).filter(Boolean)
    return items.length ? `<ul>${items.map((item) => `<li>${item}</li>`).join('')}</ul>` : ''
  }
  if (typeof value === 'object') {
    const items = Object.entries(value).map(([key, item]) => {
      if (!shouldDisplayField(key)) return ''
      const label = getFieldLabel(key)
      if (typeof label !== 'string' || !/\p{Script=Han}/u.test(label)) return ''
      const content = renderBusinessValue(item, depth + 1, key)
      return content ? `<dt>${escapeText(label)}</dt><dd>${content}</dd>` : ''
    }).join('')
    return items ? `<dl>${items}</dl>` : ''
  }
  const label = typeof value === 'boolean' && !field ? (value ? '是' : '否') : formatFieldValue(value, field)
  if (field && /(?:Status|Type)$|^status$/.test(field) && /^[A-Z][A-Z_]+$/.test(label)) return '待确认'
  return escapeText(label)
}

function renderJson(text: string) {
  try {
    return renderBusinessValue(JSON.parse(text)) || '<p>没有可展示的业务字段。</p>'
  } catch {
    return '<p>暂时无法展示这段业务数据。</p>'
  }
}
</script>

<template>
  <div class="assistant-markdown-content" v-html="renderedContent" />
</template>

<style scoped>
.assistant-markdown-content {
  color: #292524;
  min-width: 0;
  font-size: 16px;
  line-height: 1.8;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.assistant-markdown-content > :deep(:first-child) { margin-top: 0; }
.assistant-markdown-content > :deep(:last-child) { margin-bottom: 0; }

.assistant-markdown-content :deep(p),
.assistant-markdown-content :deep(ul),
.assistant-markdown-content :deep(ol),
.assistant-markdown-content :deep(dl),
.assistant-markdown-content :deep(blockquote),
.assistant-markdown-content :deep(pre),
.assistant-markdown-content :deep(.answer-table-scroll) { margin: 0 0 12px; }

.assistant-markdown-content :deep(h1),
.assistant-markdown-content :deep(h2),
.assistant-markdown-content :deep(h3),
.assistant-markdown-content :deep(h4) {
  margin: 20px 0 8px;
  color: #1c1917;
  font-weight: 650;
  line-height: 1.35;
}

.assistant-markdown-content :deep(h1) { font-size: 20px; }
.assistant-markdown-content :deep(h2) { font-size: 18px; }
.assistant-markdown-content :deep(h3) { font-size: 16px; }
.assistant-markdown-content :deep(h4) { font-size: 14px; }
.assistant-markdown-content :deep(ul),
.assistant-markdown-content :deep(ol) { padding-left: 22px; }
.assistant-markdown-content :deep(li + li) { margin-top: 3px; }
.assistant-markdown-content :deep(dt) { font-weight: 600; }
.assistant-markdown-content :deep(dd) { margin: 2px 0 8px 16px; }

.assistant-markdown-content :deep(blockquote) {
  padding: 8px 12px;
  border-left: 3px solid #a8a29e;
  color: #57534e;
  background: #fafaf9;
}

.assistant-markdown-content :deep(code) {
  padding: 2px 5px;
  border-radius: 3px;
  color: #44403c;
  background: #f5f5f4;
  font-family: "SFMono-Regular", Consolas, "Liberation Mono", monospace;
  font-size: 0.9em;
}

.assistant-markdown-content :deep(pre) {
  overflow-x: auto;
  padding: 12px;
  border: 1px solid #e7e5e4;
  border-radius: 8px;
  background: #fafaf9;
}

.assistant-markdown-content :deep(pre code) { padding: 0; background: transparent; }

.assistant-markdown-content :deep(a) {
  color: #44403c;
  text-decoration-color: #a8a29e;
  text-underline-offset: 3px;
}

.assistant-markdown-content :deep(a:hover) { color: #000; }

.assistant-markdown-content :deep(.answer-table-scroll) {
  overflow-x: auto;
  border: 1px solid #e7e5e4;
  border-radius: 8px;
}

.assistant-markdown-content :deep(table) {
  width: 100%;
  border-collapse: separate;
  border-spacing: 0;
  color: #44403c;
  font-size: 14px;
}

.assistant-markdown-content :deep(th),
.assistant-markdown-content :deep(td) {
  min-width: 88px;
  padding: 8px 10px;
  border-right: 1px solid #e7e5e4;
  border-bottom: 1px solid #e7e5e4;
  text-align: left;
  vertical-align: top;
  white-space: nowrap;
}

.assistant-markdown-content :deep(th) {
  color: #292524;
  background: #f5f5f4;
  font-weight: 600;
}

.assistant-markdown-content :deep(th:last-child),
.assistant-markdown-content :deep(td:last-child) { border-right: 0; }
.assistant-markdown-content :deep(tbody tr:last-child td) { border-bottom: 0; }

@media (prefers-reduced-motion: no-preference) {
  .assistant-markdown-content :deep(a) { transition: color 160ms ease; }
}
</style>
