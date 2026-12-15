<script setup>
import { ref } from 'vue'
import ConnectionWorkbench from './ConnectionWorkbench.vue'
import { useRemotePlugin } from '@/composables/useRemotePlugin'

function useRemoteConnection(dispatch) {
  const protocol = ref('')
  const host = ref('')
  const port = ref(null)
  const username = ref('')
  const formError = ref('')

  function connect() {
    formError.value = ''
    if (!host.value.trim() || !Number.isInteger(port.value) || port.value < 1 || port.value > 65535
        || (protocol.value !== 'VNC' && !username.value.trim())) {
      formError.value = '请填写 IP 地址、1～65535 的端口和用户名（VNC 用户名可选）。'
      return
    }
    return dispatch('connect', {
      protocol: protocol.value, host: host.value.trim(), port: port.value, username: username.value.trim()
    })
  }
  return { protocol, host, port, username, formError, connect }
}
</script>

<template>
  <ConnectionWorkbench client="electerm" title="远程外挂连接" :use-plugin="useRemotePlugin" :use-connection="useRemoteConnection"/>
</template>
