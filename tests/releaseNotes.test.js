import test from 'node:test'
import assert from 'node:assert/strict'
import { h } from 'vue'
import { renderToString } from 'vue/server-renderer'
import ReleaseNotes from '../src/components/ReleaseNotes.js'

function render(source) {
  return renderToString(h(ReleaseNotes, { source }))
}

test('更新说明按层级渲染标题、段落、列表与快捷键', async () => {
  const html = await render([
    '# 工作台', '', '版本说明', '## 导航', '- **快速查找**：按 `Ctrl+K`',
    '- **按 `Esc` 退出**', '1. 打开目录', '2. 检查更新', '结束'
  ].join('\r\n'))
  assert.match(html, /<h3>工作台<\/h3><p>版本说明<\/p><h4>导航<\/h4>/)
  assert.ok(html.includes('<ul><li><strong>快速查找</strong>：按 <code>Ctrl+K</code></li><li><strong>按 <code>Esc</code> 退出</strong></li></ul>'))
  assert.ok(html.includes('<ol><li>打开目录</li><li>检查更新</li></ol><p>结束</p>'))
})

test('校验值和截断的围栏代码保持原文，不解析其中的 Markdown', async () => {
  const html = await render('```text\nabc123\n# **示例**\n```\n说明\n```\n- 内容')
  assert.ok(html.includes('<pre><code>abc123\n# **示例**</code></pre>'))
  assert.ok(html.includes('<p>说明</p><pre><code>- 内容</code></pre>'))
})

test('远程说明的 HTML、图片和链接均不能创建可执行或外部资源节点', async () => {
  const html = await render('# <img src=x>\n- **<script>示例</script>**\n[链接](https://example.org)\n```\n</code><iframe>\n```')
  assert.doesNotMatch(html, /<(?:script|img|iframe|a)\b/i)
  assert.ok(html.includes('&lt;img src=x&gt;'))
  assert.ok(html.includes('&lt;/code&gt;&lt;iframe&gt;'))
})
