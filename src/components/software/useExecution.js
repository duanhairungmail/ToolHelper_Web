import { computed, onMounted, onUnmounted, ref, shallowRef } from 'vue'
import { softwareApi as api } from '../../api/software.js'

export function useExecution({ plan, connection, ready, report, notice, open, record }) {
  const sudoPassword = ref('')
  const selectedFile = shallowRef(null)
  const confirmed = ref(false), irreversible = ref(false), targetIp = ref('')
  const execution = ref(null), submitting = ref(false), stopping = ref(false), pollError = ref('')
  const executing = computed(() => submitting.value || execution.value?.status === 'RUNNING')
  const canExecute = computed(() => plan.value?.executable && confirmed.value && !executing.value &&
    (plan.value.options.operation !== 'install' || (ready.value && selectedFile.value)) &&
    (!plan.value.recheckIp || targetIp.value === connection.value?.host) &&
    (plan.value.options.mode !== 'purge' || irreversible.value))
  let timer, disposed = false
  function follow(job) {
    if (disposed || !job || job.operation === 'inspect') return
    clearTimeout(timer)
    const offset = execution.value?.id === job.id ? execution.value.logs.length : 0
    for (const line of job.logs.slice(offset)) record(job.name+' · '+line, 'info')
    execution.value = job
    if (job.status !== 'RUNNING') {
      stopping.value = false
      report.value = null
      return
    }
    timer = setTimeout(() => poll(job.id), 1000)
  }
  async function poll(id) {
    try {
      const job = id ? await api.task(id) : await api.active()
      pollError.value = ''
      follow(job)
    } catch (e) { pollError.value = e.message }
  }
  onMounted(() => poll())
  onUnmounted(() => { disposed = true; clearTimeout(timer) })
  async function submit() {
    if (!canExecute.value) return
    const request = { planId:plan.value.planId, confirmed:confirmed.value, rootPrepared:ready.value,
      targetIp:targetIp.value, irreversible:irreversible.value }
    const file = plan.value.options.operation === 'install' ? selectedFile.value : null
    submitting.value = true
    notice.value = ''
    const credential = sudoPassword.value
    sudoPassword.value = ''
    open('')
    plan.value = null
    try { follow(await api.execute(request,file,credential)) }
    catch (e) { notice.value = e.message; record(e.message,'error'); await poll() }
    finally { submitting.value = false }
  }
  async function stop() {
    stopping.value = true
    try { await api.cancel(execution.value.id) }
    catch (e) { notice.value = e.message; stopping.value = false }
  }
  return { sudoPassword, selectedFile, confirmed, irreversible, targetIp, execution, submitting, stopping,
    pollError, executing, canExecute, poll, submit, stop }
}
