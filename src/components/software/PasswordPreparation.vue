<script setup>
import { computed, ref } from 'vue'
import { softwareApi as api } from '../../api/software.js'

const props = defineProps({ connection: Object, target: String, prepared: String })
const emit = defineEmits(['close', 'prepared', 'busy', 'failed'])
const remote = ref(false), ticket = ref(null), busy = ref(false), error = ref('')
const sudo = ref(''), password = ref(''), repeat = ref(''), confirmed = ref(false)
const valid = computed(() => password.value.trim() && password.value === repeat.value && confirmed.value)

async function proceed() {
  if (busy.value || !props.connection) return
  if (!remote.value) return emit('prepared', '现场已确认')
  busy.value = true
  emit('busy', true)
  error.value = ''
  try {
    if (!ticket.value) {
      const result = await api.preparePassword(props.connection.connectionId)
      if (result.connectionId !== props.connection?.connectionId || result.fingerprint !== props.connection.fingerprint ||
          result.target !== props.target || !result.id) throw new Error('目标已变化，请重新核对连接。')
      ticket.value = result
      return
    }
    if (!valid.value) return
    const { id, connectionId, fingerprint } = ticket.value
    const request = api.changePassword({ id, connectionId, fingerprint, confirmed: true,
      sudoPassword: sudo.value, newPassword: password.value, repeatPassword: repeat.value })
    password.value = repeat.value = sudo.value = ''
    confirmed.value = false
    if ((await request)?.changed !== true) throw new Error('改密结果未确认，请现场核对，勿直接重试。')
    emit('prepared', '本次已设置')
  } catch (failure) {
    error.value = failure.message
    if (ticket.value) emit('failed', failure.message)
    ticket.value = null
  } finally {
    busy.value = false
    emit('busy', false)
  }
}
</script>

<template>
  <div class="dialog-content">
    <strong>目标主机　{{target}}</strong>
    <small>{{connection.fingerprint}}</small>
    <p v-if="error" class="alert" role="alert">{{error}}</p>
    <template v-if="!ticket">
      <p>安装使用普通用户。root 密码设置和 sudo 验证分别处理。</p>
      <label class="mode" :class="{chosen:!remote}"><input type="radio" v-model="remote" :value="false" :disabled="busy"/>现场已完成，仅记录操作人确认</label>
      <label class="mode" :class="{chosen:remote}"><input type="radio" v-model="remote" :value="true" :disabled="busy"/>本次设置 root 密码</label>
    </template>
    <template v-else>
      <p class="alert">将执行 sudo passwd root，原 root 密码会失效，依赖旧密码的登录可能中断。不会开启 root SSH。</p>
      <fieldset class="passwords" :disabled="busy">
        <label>{{connection.username}} 的 sudo 密码<input type="password" v-model="sudo" autocomplete="new-password" maxlength="2048" placeholder="免密 sudo 可留空"/></label>
        <label>root 新密码<input type="password" v-model="password" autocomplete="new-password" maxlength="2048"/></label>
        <label>再次输入新密码<input type="password" v-model="repeat" autocomplete="new-password" maxlength="2048"/></label>
        <span v-if="repeat && password !== repeat" class="red">两次输入不一致</span>
        <label><input v-model="confirmed" type="checkbox"/>已核对主机、指纹和影响，确认修改 root 密码</label>
      </fieldset>
    </template>
  </div>
  <div class="actions">
    <button class="control" :disabled="busy" @click="emit('close')">取消</button>
    <button v-if="prepared && !ticket" class="control" :disabled="busy" @click="emit('prepared','')">撤销确认</button>
    <button class="control" :class="ticket?'danger':'primary'" :disabled="busy || (!!ticket && !valid)" @click="proceed">
      {{busy?'处理中…':ticket?'确认设置':remote?'下一步':'确认已完成'}}
    </button>
  </div>
</template>
<style scoped src="./workbench.css"></style>
<style scoped>
.passwords,.passwords label:has(input[type=password]){display:grid;gap:8px}
.passwords{gap:14px}
</style>
