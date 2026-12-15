<script setup>
import Icon from './ApiValidationIcon.vue'
defineProps({ item: { type: Object, required: true } })
defineEmits(['copy'])
</script>
<template>
  <div class="detail" aria-live="polite">
    <div class="line"><h3>{{ item.name }}</h3><span :class="['state-label', item.state]">{{ item.label }}</span></div>
    <div class="path">
      <div class="line"><code :class="item.method">{{ item.method }}</code>
        <button class="push icon" aria-label="复制接口路径" @click="$emit('copy', item.path)"><Icon name="copy" :size="14"/></button>
      </div>
      <code>{{ item.path }}</code>
    </div>
    <dl>
      <div><dt>HTTP 状态</dt><dd :class="{fail: item.httpStatus >= 400}">{{ item.httpStatus ?? '—' }}</dd></div>
      <div><dt>耗时</dt><dd>{{ item.duration }}</dd></div>
      <div><dt>可达性</dt><dd>{{ item.reachable ? '可达' : '未确认' }}</dd></div>
    </dl>
    <div :class="['message', item.state]"><Icon :name="item.state"/>{{ item.message || item.label }}</div>
  </div>
</template>

<style scoped>
.detail {margin-top:18px}
.line {display:flex;align-items:center;gap:8px;flex-wrap:wrap}
h3 {margin:0;font-size:18px}
.ok,.GET {color:var(--ok)}
.http {color:var(--http)}
.fail {color:var(--fail)}
.skipped {color:var(--sub)}
.POST {color:#a55c00}
.state-label {margin-left:auto;border-radius:6px;padding:3px 9px;font-size:12px;white-space:nowrap}
.state-label,.message {background:color-mix(in srgb,currentColor 8%,white)}
.path {margin:14px 0;background:var(--soft);padding:4px 8px 10px 12px;border-radius:7px}
.path code {overflow-wrap:anywhere;font:13px/1.55 Consolas,monospace}
.path code:first-child {font-weight:700}
.icon {display:grid;place-items:center;margin-left:auto;width:28px;height:28px;color:var(--sub);border:0;background:none}
.icon:hover {color:var(--brand)}
dl {display:flex;justify-content:space-between;margin:16px 0}
dt {font-size:12px;color:var(--sub)}
dd {font-weight:600;font-size:15px;margin:3px 0 0}
.message {display:flex;gap:8px;padding:12px;font-size:13px;line-height:1.65;border-radius:8px;overflow-wrap:anywhere}
.message svg {margin-top:3px;flex:none}
</style>
