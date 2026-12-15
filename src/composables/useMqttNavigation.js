import { computed, watch } from 'vue'
import { IO_DOWN, IO_UP } from '../utils/simulatedIo.js'
import { METER_DOWN, METER_UP } from '../utils/simulatedMeter.js'

export const labels = { early: '极早期', meter: '电表', io: 'I/O', '': '空闲' }
const sessionStates = { RUNNING: '模拟中', CONNECTING: '连接中', FAILED: '连接失败' }
export const sessionLabel = state => sessionStates[state] || state || '未启动'
export const fixedTopics = {
  meter: { sub: METER_DOWN, pub: METER_UP },
  io: { sub: IO_DOWN, pub: IO_UP }
}

// 只切换视图，不重建草稿和会话；选中网关与当前编辑对象的实际归属分开处理。
export function useMqttNavigation(early, editor, lab, work) {
  const { selectedGatewayKey, activeDevice } = editor
  const { gatewayType, bindings, selectedMeter, tab, boundGateway, activeMeter, io } = lab
  const currentKind = computed(() => gatewayType(selectedGatewayKey.value))
  const currentEntity = computed(() => tab.value === 'io' ? 'io' : selectedMeter.value)
  const entityName = computed(() => early.value ? activeDevice.value?.name
    : tab.value === 'io' ? 'I/O 模块' : activeMeter.value.name)
  const title = computed(() => early.value ? '极早期协议模拟' : '电表与 I/O 模拟')
  const routeGateway = computed(() => early.value ? editor.deviceGateway.value : boundGateway.value)
  const routeName = computed(() => work.namedGateway(routeGateway.value?.key))
  const destination = computed(() => ({ name: early.value ? 'meter-io-mqtt' : 'early-modbus-mqtt' }))
  const otherPage = computed(() => !!currentKind.value && (early.value !== (currentKind.value === 'early')))
  const choices = computed(() => [
    ...Object.entries(editor.meters.value).map(([key, m]) => ({ key, name: m.name, model: m.model })),
    { key: 'io', name: 'I/O 模块', model: io.value.model }
  ])
  function pickEntity(key) {
    if (key === 'io') lab.switchTab('io')
    else {
      lab.selectedMeter.value = key
      lab.switchTab('meter')
    }
  }
  function followGateway(key) {
    if (gatewayType(key) === 'io') pickEntity('io')
    if (gatewayType(key) === 'meter') {
      pickEntity(bindings.value[selectedMeter.value] === key ? selectedMeter.value
        : bindings.value.dc === key ? 'dc' : 'ac')
    }
  }
  // 只在切页或选中网关变化时跟随绑定，轮询不能重置手动选择。
  watch(early, isEarly => {
    if (isEarly) {
      if (currentKind.value === 'early' && activeDevice.value?.gatewayKey !== selectedGatewayKey.value) {
        editor.selectGateway(editor.activeGateway.value)
      } else if (currentKind.value !== 'early' && activeDevice.value?.gatewayKey) {
        work.chooseDevice(activeDevice.value.id)
      }
    } else if (currentKind.value === 'io' || currentKind.value === 'meter') {
      followGateway(selectedGatewayKey.value)
    } else if (boundGateway.value) {
      selectedGatewayKey.value = boundGateway.value.key
    }
  }, { immediate: true })
  watch([selectedGatewayKey, currentKind], ([key]) => {
    if (!early.value && boundGateway.value?.key !== key) followGateway(key)
  })
  return { title, currentKind, currentEntity, choices, pickEntity, followGateway, entityName,
    routeGateway, routeName, destination, otherPage }
}
