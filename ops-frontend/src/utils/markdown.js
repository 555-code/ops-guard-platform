/**
 * 极简安全 Markdown 渲染器：先严格 HTML 转义防止 XSS，再转换常见块级与行内语法
 */
function escapeHtml(raw) {
  return String(raw || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function formatInline(text) {
  return text
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/(^|[^*])\*([^*]+)\*(?!\*)/g, '$1<em>$2</em>')
}

export function renderSafeMarkdown(markdown) {
  if (!markdown) return ''
  const escaped = escapeHtml(markdown)
  const lines = escaped.split(/\r?\n/)
  const out = []
  let inCodeBlock = false
  let inList = false
  let listTag = 'ul'

  const closeList = () => {
    if (inList) {
      out.push(`</${listTag}>`)
      inList = false
    }
  }

  for (const line of lines) {
    if (line.trim().startsWith('```')) {
      closeList()
      if (!inCodeBlock) {
        out.push('<pre><code>')
        inCodeBlock = true
      } else {
        out.push('</code></pre>')
        inCodeBlock = false
      }
      continue
    }
    if (inCodeBlock) {
      out.push(`${line}\n`)
      continue
    }

    const trimmed = line.trim()
    if (!trimmed) {
      closeList()
      continue
    }

    if (/^[-*_]{3,}$/.test(trimmed)) {
      closeList()
      out.push('<hr />')
    } else if (trimmed.startsWith('#### ')) {
      closeList()
      out.push(`<h4>${formatInline(trimmed.slice(5))}</h4>`)
    } else if (trimmed.startsWith('### ')) {
      closeList()
      out.push(`<h3>${formatInline(trimmed.slice(4))}</h3>`)
    } else if (trimmed.startsWith('## ')) {
      closeList()
      out.push(`<h2>${formatInline(trimmed.slice(3))}</h2>`)
    } else if (trimmed.startsWith('# ')) {
      closeList()
      out.push(`<h2>${formatInline(trimmed.slice(2))}</h2>`)
    } else if (trimmed.startsWith('&gt; ')) {
      closeList()
      out.push(`<blockquote>${formatInline(trimmed.slice(5))}</blockquote>`)
    } else if (/^[-*]\s+/.test(trimmed)) {
      if (!inList || listTag !== 'ul') {
        closeList()
        listTag = 'ul'
        out.push('<ul>')
        inList = true
      }
      out.push(`<li>${formatInline(trimmed.replace(/^[-*]\s+/, ''))}</li>`)
    } else if (/^\d+\.\s+/.test(trimmed)) {
      if (!inList || listTag !== 'ol') {
        closeList()
        listTag = 'ol'
        out.push('<ol>')
        inList = true
      }
      out.push(`<li>${formatInline(trimmed.replace(/^\d+\.\s+/, ''))}</li>`)
    } else {
      closeList()
      out.push(`<p>${formatInline(trimmed)}</p>`)
    }
  }

  closeList()
  if (inCodeBlock) out.push('</code></pre>')
  return out.join('')
}
