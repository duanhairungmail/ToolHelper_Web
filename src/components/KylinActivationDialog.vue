<script setup>
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { kylinLabel } from '../composables/useKylinOps.js'
import Icon from './KylinIcon.vue'
const props = defineProps({ mode: String, form: Object, task: Object, qrUrl: String, running: Boolean, pending: Boolean,
  uncertain: Boolean, submitted: Boolean, target: String, error: Object })
const emit = defineEmits(['close', 'start', 'submit', 'cancel', 'export', 'refresh'])
const dialog = ref(null), large = ref(false), now = ref(Date.now())
const clock = setInterval(() => { now.value = Date.now() }, 1000)
onUnmounted(() => clearInterval(clock))
watch(() => props.mode, async mode => { await nextTick(); if (mode && !dialog.value?.open) dialog.value?.showModal() }, { immediate: true })
const waiting = computed(() => props.task?.step === 'WAITING_CODE' && props.running)
const seconds = computed(() => Math.max(0, Math.ceil((Date.parse(props.task?.expiresAt) - now.value) / 1000)) || 0)
const fields = computed(() => [['stationName', '变电站名称', 128], ['serialNumber', '服务序列号', 128], ['activationKey', '激活密钥', 512],
  ...(props.mode === 'export' ? [['activationCode', '激活码', 512]] : [])])
const locked = computed(() => props.running || props.uncertain || props.pending)
const started = computed(() => props.mode === 'activate' && (!!props.task || props.uncertain))
const stage = computed(() => !started.value ? 1 : waiting.value || props.task?.step === 'GETTING_QR' ? 2 : 3)
</script>

<template>
  <dialog ref="dialog" class="activation-dialog workbench-dialog wide-dialog" aria-labelledby="activation-title" @cancel.prevent="!locked && emit('close')">
    <header class="dialog-header"><div><div class="section-eyebrow">TOOLHELPER / {{ mode === 'export' ? 'EXPORT' : 'ACTIVATION' }}</div><h2 id="activation-title">{{ mode === 'export' ? '导出激活信息' : '密钥激活' }}</h2></div><button class="icon-button" aria-label="关闭激活窗口" :disabled="locked" @click="emit('close')"><Icon name="close" /></button></header>
    <div v-if="mode === 'activate'" class="activation-steps" aria-label="激活步骤"><span :class="{ current: stage === 1 }" :aria-current="stage === 1 ? 'step' : undefined"><b>1</b>填写信息</span><i></i><span :class="{ current: stage === 2 }" :aria-current="stage === 2 ? 'step' : undefined"><b>2</b>扫码获取激活码</span><i></i><span :class="{ current: stage === 3 }" :aria-current="stage === 3 ? 'step' : undefined"><b>3</b>激活与检测</span></div>
    <p class="dialog-subtitle wrap">目标：{{ target }}</p>
    <template v-if="!started || mode === 'export'">
      <p v-if="mode === 'activate'" class="dialog-subtitle">确认后获取目标系统的二维码，用手机微信扫码取得激活码，再回到本窗口提交。</p>
      <p v-else class="dialog-subtitle">可补录变电站名称、服务序列号、激活密钥及激活码；主机 SN 由目标系统自动绑定，无需手工填写。补录不会执行激活。</p>
      <form @submit.prevent="mode === 'export' ? emit('export') : emit('start')">
        <div class="form-grid">
          <label v-for="[field, title, limit] in fields" :key="field" :class="{ 'full-width': mode === 'activate' && field === 'activationKey' }"><span>{{ title }}{{ mode === 'activate' || ['stationName', 'serialNumber'].includes(field) ? '（必填）' : '' }}</span>
            <input v-model="form[field]" :type="field === 'activationKey' && mode === 'activate' ? 'password' : 'text'" :maxlength="limit"
              :required="mode === 'activate' || ['stationName', 'serialNumber'].includes(field)" :disabled="locked" autocomplete="off">
          </label>
        </div>
        <div class="inline-note"><Icon name="info" :size="16" /><span>{{ mode === 'activate' ? '服务序列号预填目标 KEY，不同时再次确认。主机 SN 自动绑定，已激活系统不可再次激活；续期或取消激活请手动操作。' : '文件包含明文激活密钥和激活码，仅保留当前页面当前连接的单条记录。' }}</span></div>
        <p v-if="error" role="alert" class="feedback error wrap">{{ error.message }}<br>{{ error.code }}<template v-if="error.requestId"> · {{ error.requestId }}</template></p>
        <footer class="dialog-footer"><span><Icon name="lock" :size="13" />{{ mode === 'export' ? '导出前将再次确认明文内容' : '沿用当前连接的 sudo 凭据' }}</span><div class="button-row"><button type="button" class="button" :disabled="locked" @click="emit('close')">取消</button><button class="button primary" :disabled="locked"><Icon :name="mode === 'export' ? 'download' : 'arrow'" :size="16" />{{ mode === 'export' ? '导出.xlsx' : '确定并获取二维码' }}</button></div></footer>
      </form>
    </template>
    <template v-else>
      <div class="activation-task-status"><span class="badge" :class="uncertain ? 'amber' : running ? 'indigo' : task?.status === 'SUCCEEDED' ? 'green' : 'neutral'" role="status">{{ uncertain ? '请求结果待确认' : kylinLabel(task?.step) }}</span><button type="button" class="button ghost compact" :disabled="pending" @click="emit('refresh')"><Icon name="refresh" :size="15" />刷新状态</button></div>
      <p v-if="uncertain" class="dialog-subtitle">请刷新状态查询原任务，勿重复启动。</p>
      <p class="dialog-subtitle wrap">{{ task?.message }}</p>
      <template v-if="waiting && seconds > 0">
        <div class="qr-layout" :class="{ 'qr-expanded': large }"><div class="qr-area"><template v-if="qrUrl"><img :src="qrUrl" alt="当前目标系统的注册信息二维码" :class="{ large }"><button type="button" class="button ghost compact" @click="large = !large"><Icon name="expand" :size="15" />{{ large ? '缩小二维码' : '放大二维码' }}</button></template><p v-else>正在读取二维码图片；可点击“刷新状态”重试读取。</p></div><div class="qr-instructions"><span class="badge indigo">等待用户扫码</span><h3>用微信扫码，获取激活码</h3><ol><li>扫描本次目标系统二维码</li><li>在微信页面输入激活密钥</li><li>将生成的激活码填入下方</li></ol><form @submit.prevent="emit('submit')"><label>微信生成的激活码（必填）<input v-model="form.activationCode" maxlength="512" required autocomplete="off" :disabled="pending || submitted" placeholder="填写微信生成的激活码" /></label><button class="button primary full-width" :disabled="pending || submitted || !qrUrl">{{ submitted ? '已提交，等待结果' : '提交激活码并激活' }}<Icon name="arrow" :size="16" /></button></form><p class="qr-countdown"><Icon name="clock" :size="14" />等待剩余 {{ Math.floor(seconds / 60) }}分{{ seconds % 60 }}秒</p></div></div>
      </template>
      <p v-else-if="waiting" class="inline-note">二维码等待时间已结束，请刷新任务状态核对，不要使用旧二维码。</p>
      <p v-if="error" role="alert" class="feedback error wrap">{{ error.message }}<br>{{ error.code }}<template v-if="error.requestId"> · {{ error.requestId }}</template></p>
      <footer class="dialog-footer"><span>提交不自动重试</span><button v-if="running" class="button danger-text" :disabled="pending || task?.status === 'CANCELLING'" @click="emit('cancel')">取消并停止后续步骤</button><button v-else class="button" :disabled="pending || uncertain" @click="emit('close')">关闭</button></footer>
      <div class="inline-note"><Icon name="info" :size="16" />扫码前不会跳过二维码步骤。提交激活码后，取消或断线无法保证撤销许可变更，请重新激活检测。</div>
    </template>
  </dialog>
</template>

<style scoped src="../assets/styles/kylin-workbench.css"></style>
