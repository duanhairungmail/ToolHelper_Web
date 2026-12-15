<script setup>
import Icon from './ApiValidationIcon.vue'
defineProps({ row: { type: Object, required: true }, busy: Boolean })
defineEmits(['copy', 'copy-ip', 'edit', 'remove'])
</script>

<template>
  <div class="device" aria-live="polite">
    <div class="line"><h3>{{ row.name }}</h3><span :class="['state-label', row.state]">{{ row.label }}</span></div>
    <div class="identity">
      <div class="line"><span class="subdued">IP</span><code>{{ row.ip || '—' }}</code>
        <button v-if="row.ip" class="icon push" aria-label="复制 IP" title="复制 IP" @click="$emit('copy-ip')"><Icon name="copy" :size="15"/></button>
      </div>
      <div class="line"><span class="subdued">MAC</span><code>{{ row.mac || '—' }}</code>
        <button v-if="row.mac" class="icon push" aria-label="复制 MAC" title="复制 MAC" @click="$emit('copy', true)"><Icon name="copy" :size="15"/></button>
      </div>
      <small v-if="row.mac && !row.result?.observation" class="history">上方为历史观察值</small>
    </div>
    <dl class="facts">
      <dt>所属站点</dt><dd>{{ row.station || '—' }}</dd>
      <dt>设备型号</dt><dd>{{ row.record.deviceModel || '—' }}</dd>
      <dt>设备序列号</dt><dd>{{ row.record.serialNumber || '—' }}</dd>
      <dt>安装位置</dt><dd>{{ row.record.location || '—' }}</dd>
      <template v-if="row.observed"><dt>读取时间</dt><dd>{{ new Date(row.observed.checkedAt).toLocaleString() }}</dd></template>
    </dl>
    <div v-if="row.observed" class="source line subdued">
      <Icon name="network" :size="14"/>{{ row.observed.source === 'LOCAL_INTERFACE' ? '本机网卡' : 'Windows 邻居表' }} · 接口 {{ row.observed.interfaceIndex }} · {{ row.observed.neighborState }}
    </div>
    <div v-else-if="row.record.lastObservation" class="hint history">
      原 IP {{ row.record.lastObservation.ipAddress }} 的历史 MAC 为 {{ row.record.lastObservation.macAddress }}，与当前 IP 不同。
    </div>
    <div v-if="row.result && !row.result.observation" :class="['hint', row.state]">{{ row.result.message || row.label }}</div>
    <div v-else-if="row.state === 'cached' || row.state === 'history'" :class="['hint',row.state]">
      {{ row.observed?.status === 'CACHED_MAPPING' ? '缓存映射' : '历史记录' }}不能证明设备当前在线。
    </div>
    <div class="detail-actions line">
      <button class="text" :disabled="busy" @click="$emit('edit')"><Icon name="edit" :size="15"/>编辑设备</button>
      <button class="text" @click="$emit('copy', false)"><Icon name="copy" :size="15"/>复制整行</button>
      <button class="icon push" :disabled="busy" aria-label="删除设备" title="删除设备" @click="$emit('remove')"><Icon name="clear"/></button>
    </div>
  </div>
</template>

<style scoped>
.line,button {display:flex;align-items:center;gap:8px}
.push {margin-left:auto}
button {border:0;background:none;color:var(--brand);min-height:28px;justify-content:center}
button:disabled {opacity:.52;cursor:not-allowed}
button.icon {color:var(--sub);width:28px;flex:none;padding:0}
button:hover:not(:disabled) {color:var(--brand);background:#eef4ff;border-radius:6px}
code {font-family:Consolas,monospace;min-width:0}
.subdued,dt {color:var(--sub);font-size:12px}
.ok {color:var(--ok)}
.cached {color:var(--cached)}
.fail {color:var(--fail)}
.idle {color:var(--idle)}
.history {color:#7354ab}
.state-label {margin-left:auto;border-radius:6px;background:color-mix(in srgb,currentColor 8%,white);padding:3px 9px;font-size:12px;white-space:nowrap}
h3,dd {margin:0}
.device {margin-top:12px;overflow-wrap:anywhere}
.device h3 {font-size:17px}
.identity {margin:12px 0 14px;padding:8px 10px 8px 13px;border-radius:8px;background:var(--soft)}
.identity .subdued {width:34px;flex:none}
.identity code {font-size:14px}
.identity .line:last-child code {font-weight:600;letter-spacing:.25px}
.facts {display:grid;grid-template-columns:max-content 1fr;gap:6px 18px;align-items:baseline;margin:0}
.facts dd {font-size:13px;font-weight:500;margin:0}
.source {margin-top:10px}
.hint {background:color-mix(in srgb,currentColor 7%,white);font-size:12px;padding:8px 10px;margin-top:10px;border-radius:6px}
.detail-actions {padding-top:9px;margin-top:12px;border-top:1px solid var(--line);gap:16px}
.detail-actions .text {font-size:13px;padding:0;gap:6px}
.detail-actions button:last-child:hover {color:var(--fail);background:#ffefef}
@container validation (max-width:380px) {
  .identity code {font-size:13px}
  .detail-actions {gap:10px}
}
</style>
