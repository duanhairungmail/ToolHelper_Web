import { h } from 'vue'

// 仅识别发布说明使用的 Markdown 子集。正文只作为 Vue 文本节点，
// 不解释 HTML、链接和图片，也不将来自 Release 的内容用作标签名或属性。
function inline(text) {
  const nodes = []
  let start = 0
  for (const match of text.matchAll(/`([^`\n]+)`|\*\*([^*\n]+)\*\*/g)) {
    if (match.index > start) nodes.push(text.slice(start, match.index))
    const [, code, bold] = match
    nodes.push(code === undefined ? h('strong', inline(bold)) : h('code', code))
    start = match.index + match[0].length
  }
  if (start < text.length) nodes.push(text.slice(start))
  return nodes
}

export default function ReleaseNotes({ source }) {
  const blocks = []
  let paragraph = []
  let list = null
  let code = null

  function flush() {
    if (paragraph.length) blocks.push(h('p', inline(paragraph.join('\n'))))
    if (list) blocks.push(h(list.type, list.items))
    paragraph = []
    list = null
  }

  for (const line of source.split(/\r\n?|\n/)) {
    // 先处理围栏，避免校验值和示例命令被当成标题或列表。
    if (code !== null) {
      if (line.trim() === '```') {
        blocks.push(h('pre', [h('code', code.join('\n'))]))
        code = null
      } else code.push(line)
      continue
    }
    const heading = /^ {0,3}(#{1,6})\s+(.+)$/.exec(line)
    const item = /^ {0,3}([-+*]|\d+\.)\s+(.+)$/.exec(line)
    if (!line.trim()) {
      flush()
    } else if (/^ {0,3}```/.test(line)) {
      flush()
      code = []
    } else if (heading) {
      flush()
      // 页面与“更新说明”已占用 h1、h2。
      blocks.push(h('h' + Math.min(6, heading[1].length + 2), inline(heading[2])))
    } else if (item) {
      const type = item[1].endsWith('.') ? 'ol' : 'ul'
      if (list?.type !== type) {
        flush()
        list = { type, items: [] }
      }
      list.items.push(h('li', inline(item[2])))
    } else {
      if (list) flush()
      paragraph.push(line)
    }
  }
  // 服务端对正文限长，末尾被截断的代码仍按纯文本展示。
  if (code !== null) blocks.push(h('pre', [h('code', code.join('\n'))]))
  flush()
  return h('article', { class: 'release-notes' }, blocks)
}

ReleaseNotes.props = { source: { type: String, required: true } }
