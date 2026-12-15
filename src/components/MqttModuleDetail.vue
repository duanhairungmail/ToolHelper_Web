<script setup>
import { computed } from 'vue'
import { sessionLabel } from '../composables/useMqttNavigation.js'
import Icon from './ApiValidationIcon.vue'
const props = defineProps({ lab: Object, routeName: String, topics: Object })
defineEmits(['bind'])
const { tab, io, activeMeter, boundSession, boundGateway, locked } = props.lab
const meter = computed(() => tab.value === 'meter')
const voltage = computed(() => activeMeter.value.fields.find(f => f.key === 'voltage').value)
</script>

<template>
  <section class="sheet detail-card">
    <div class="line">
      <h2><Icon name="server" :size="18"/>设备详情</h2>
      <span class="line badge" :class="boundSession?.state === 'FAILED' ? 'fault' : boundSession?.state === 'RUNNING' ? 'normal' : boundGateway ? 'http' : 'fault'">
        <i></i>{{ boundSession ? sessionLabel(boundSession.state) : boundGateway ? '已绑定' : '未绑定' }}
      </span>
    </div>
    <div class="identity line">
      <div>
        <h3>{{ meter ? activeMeter.name : 'I/O 模块' }}</h3>
        <div class="subdued">{{ meter ? activeMeter.model : io.model }} · 地址 {{ meter ? activeMeter.address : '254' }}</div>
        <button class="text" :disabled="locked" @click="$emit('bind')"><Icon name="link" :size="14"/>{{ routeName }}<Icon name="chevron" :size="13"/></button>
      </div>
      <svg class="detector push" viewBox="0 0 150 104" aria-hidden="true">
        <defs>
          <linearGradient id="shell" x2=".3" y2="1"><stop stop-color="#fff"/><stop offset="1" stop-color="#dfe9fa"/></linearGradient>
        </defs>
        <ellipse cx="78" cy="97" rx="54" ry="5" fill="#d5e1f5"/>
        <g v-if="meter">
          <rect x="42" y="6" width="77" height="92" rx="7" fill="#c0d3ed" stroke="#a7bed9"/>
          <rect x="36" y="4" width="77" height="92" rx="6" fill="url(#shell)" stroke="#9eb6d6"/>
          <g v-for="y in [13,87]" :key="y">
            <g v-for="x in [49,66,83,100]" :key="x">
              <circle :cx="x" :cy="y" r="5" fill="#90a7c4"/><path :d="'M'+(x-2)+' '+(y+2)+'l4 -4'" stroke="white" stroke-width="1.5"/>
            </g>
          </g>
          <rect x="40" y="24" width="69" height="50" rx="4" fill="#fff" stroke="#b7cae5"/>
          <rect x="45" y="29" width="59" height="22" rx="3" fill="#16355e"/>
          <text x="99" y="44" fill="#9cfcdd" text-anchor="end" font-family="monospace" font-size="11">{{ String(voltage).slice(0,6) }} V</text>
          <path d="M45 57H104" stroke="#3774d4" stroke-width="3"/>
          <circle cx="96" cy="65" r="3" fill="#11a77a"/><text x="46" y="68" font-size="8" fill="#294f84">{{ activeMeter.model }}</text>
        </g>
        <g v-else>
          <rect x="13" y="18" width="127" height="74" rx="6" fill="#9cadd1"/>
          <rect x="9" y="13" width="127" height="74" rx="6" fill="url(#shell)" stroke="#9db5d5"/>
          <rect x="15" y="29" width="115" height="42" rx="4" fill="#214576"/>
          <text x="73" y="53" text-anchor="middle" fill="white" font-size="10">JY-DAM0404</text>
          <g v-for="(name,i) in ['inputs','outputs']" :key="name">
            <g v-for="n in 8" :key="n">
              <rect :x="n*14" :y="i ? 74 : 7" width="13" height="17" rx="1" fill="#26958b"/>
              <circle :cx="n*14+6.5" :cy="i ? 83 : 15" r="3.6" fill="#b1e0d7"/>
            </g>
            <circle v-for="(on,k) in io[name]" :key="name+k" :cx="42+20*k" :cy="i ? 63 : 37" r="3" :fill="on ? i ? '#ffd183' : '#54e7ba' : '#7492b4'"/>
          </g>
        </g>
      </svg>
    </div>
    <div class="fixed-caption line"><Icon name="lock" :size="13"/>固定主题 <span class="push">{{ boundGateway?.brokerUrl || '尚未配置连接' }}</span></div>
    <div class="topics">
      <div class="line"><b class="sub">SUB</b><code>{{ topics.sub }}</code></div>
      <div class="line"><b class="pub">PUB</b><code>{{ topics.pub }}</code></div>
    </div>
  </section>
</template>
