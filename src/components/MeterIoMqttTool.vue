<script setup>
import { computed } from 'vue'
import { useEarlyModbusMqtt } from '../composables/useEarlyModbusMqtt.js'
import { useMqttModbusSession } from '../composables/useMqttModbusSession.js'
import { useMeterIoWorkbench, bitmask, hexByte } from '../composables/useMeterIoWorkbench.js'
const editor = useEarlyModbusMqtt()
const runtime = useMqttModbusSession(editor)
const { sessions, busy, error, ready, username, password, meterSupported, ioSupported, ioExternalUpdate, loadIoRunning, active: activeSession, refresh } = runtime
const { ioPreviewMode, tab, selectedMeter, showConfig, bindingOpen, bindingTarget, commandChannel, commandValue, io, meters, gateways, gateway,
  selectedGateway, bindings, activeMeter, boundGateway, boundSession, dirty, locked, topics, ioError, validationError, frame,
  gatewayType, deviceCount, compatible, switchTab, chooseMeter, openBinding, bind, unbind, addGateway, removeGateway, toggleRun, apply, preview, control, allInputs } = useMeterIoWorkbench(editor, runtime)
const logs = editor.logs
const runningCount = computed(() => sessions.value.length)
const received = computed(() => sessions.value.filter(s => ['meter', 'io'].includes(s.kind)).reduce((sum, s) => sum + (s.received || 0), 0))
const replied = computed(() => sessions.value.filter(s => ['meter', 'io'].includes(s.kind)).reduce((sum, s) => sum + (s.published || 0), 0))
</script>

<template>
  <main class="meter-io-workbench">
        <div class="page-title"><div><div class="eyebrow">DEVICE SIMULATOR</div><h1>电表与 I/O 模拟<span>工作台</span></h1><p>让测量数据与开关状态，成为可以直接操作的设备。</p></div><div class="page-metrics"><span><strong>03</strong>模拟设备</span><i></i><span><strong>{{ String(gateways.length).padStart(2, '0') }}</strong>MQTT 网关</span></div></div>

        <div class="demo-notice"><span class="info-icon">i</span><span>电表通过现有 Java 服务进行 MQTT 查询应答；I/O 接收 MQTT 查询与继电器控制，按运行状态应答。</span><span class="notice-label">MQTT / LOCAL</span></div>

        <section class="card gateway-card">
          <header class="card-header"><div class="card-title"><span class="icon-box blue">⇄</span><div><h2>MQTT 网关</h2><p>{{ deviceCount(gateway.key) }} 台设备绑定当前网关 · {{ runningCount }} 个 MQTT 会话运行中</p></div></div><div class="header-actions"><button :disabled="locked || gateways.length >= 8" @click="addGateway()">添加网关</button><button :disabled="locked || gateways.length >= 8" @click="addGateway(true)">复制当前</button><button class="danger" :disabled="locked || gateways.length === 1" @click="removeGateway">删除</button><select v-model="selectedGateway" aria-label="选择网关"><option v-for="g in gateways" :key="g.key" :value="g.key">{{ g.name }} → {{ deviceCount(g.key) }} 台设备</option></select><span class="status" :class="{ running: activeSession?.state === 'RUNNING' }"><i></i>{{ activeSession?.state || '未连接' }}</span></div></header>
          <div v-if="showConfig" class="gateway-config">
            <label class="broker"><span>Broker 地址</span><input v-model="gateway.brokerUrl" :disabled="!!activeSession || busy || !ready" aria-label="Broker 地址" placeholder="tcp://主机:1883"></label>
            <label><span>Client ID（留空自动生成）</span><input v-model="gateway.clientId" :disabled="!!activeSession || busy || !ready" aria-label="Client ID"></label>
            <label class="qos"><span>QoS</span><select v-model="gateway.qos" :disabled="!!activeSession || busy || !ready" aria-label="QoS"><option>0</option><option>1</option><option>2</option></select></label>
            <button class="run-button" :class="{ stop: ['meter', 'io'].includes(activeSession?.kind) }" :disabled="busy || (!ready && !activeSession) || (activeSession ? !['meter', 'io'].includes(activeSession.kind) : gatewayType(gateway.key) === 'io' ? !ioSupported : !editor.gatewayMeterCount(gateway.key) || !meterSupported)" @click="toggleRun"><span>{{ activeSession ? '■' : '▶' }}</span>{{ ['meter', 'io'].includes(activeSession?.kind) ? '停止当前网关' : gatewayType(gateway.key) === 'io' ? '连接 I/O 网关' : '连接电表网关' }}</button>
          </div>
          <div v-if="showConfig" class="gateway-config credentials"><label><span>用户名（可选）</span><input v-model="username" :disabled="!!activeSession || busy || !ready" aria-label="MQTT 用户名" autocomplete="off"></label><label><span>密码（连接后清空）</span><input v-model="password" :disabled="!!activeSession || busy || !ready" type="password" aria-label="MQTT 密码" autocomplete="new-password"></label><button @click="refresh" :disabled="busy">刷新状态</button></div>
          <p v-if="error" class="validation-error" role="alert">{{ error }}</p>
          <p v-if="ready && !meterSupported" class="protocol-note">当前后端未声明支持电表，请更新 Java 服务后连接。</p>
          <p v-if="gatewayType(gateway.key) === 'early'" class="protocol-note">当前网关绑定极早期设备，请前往极早期协议模拟页管理；绑定电表会解除其设备关联并保留草稿。</p>
          <p v-if="gatewayType(gateway.key) === 'io'" class="protocol-note">固定 FE 地址；FC01 读取输出、FC02 读取输入，收到 FC05/0F 控制后更新运行输出。</p>
          <p v-if="activeSession" class="protocol-note">运行版本 {{ activeSession.version }} · 过滤 {{ activeSession.filtered || 0 }} · 丢弃 {{ activeSession.dropped || 0 }} · {{ activeSession.error }}</p>
          <div class="gateway-footer"><div class="topic"><span class="tag sub">SUB</span><code>{{ topics.sub }}</code><span class="tag pub">PUB</span><code>{{ topics.pub }}</code><span v-if="topics.example" class="topic-example">I/O 路由待核对</span></div><button class="text-button" @click="showConfig = !showConfig">{{ showConfig ? '收起配置 ↑' : '展开配置 ↓' }}</button></div>
        </section>

        <div class="section-tabs" role="tablist" aria-label="模拟类型"><button role="tab" :aria-selected="tab === 'meter'" :class="{ selected: tab === 'meter' }" @click="switchTab('meter')"><span class="tab-icon">ϟ</span>电表模拟<span class="count">2</span></button><button role="tab" :aria-selected="tab === 'io'" :class="{ selected: tab === 'io' }" @click="switchTab('io')"><span class="tab-icon">⌘</span>I/O 模拟<span class="count">1</span></button><span class="tab-hint">切换页签保留草稿与 MQTT 会话</span></div>

        <div class="device-layout" :class="{ 'io-layout': tab === 'io' }">
          <section class="card device-list"><header class="small-header"><h2>{{ tab === 'meter' ? '模拟电表' : '模拟 I/O 模块' }}</h2><span>{{ tab === 'meter' ? '02' : '01' }}</span></header>
            <template v-if="tab === 'meter'"><button v-for="(m, type) in meters" :key="type" class="device-item" :class="{ selected: selectedMeter === type }" @click="chooseMeter(type)"><div class="device-symbol amber">ϟ</div><div><strong>{{ m.name }}</strong><small>{{ m.model }}</small><span>{{ gateways.find(g => g.key === bindings[type])?.name || '未绑定' }}<b>·</b>地址 {{ m.address }}</span></div><span class="selection-dot"></span></button></template>
            <div v-else class="device-item selected"><div class="device-symbol teal">⌘</div><div><strong>1# I/O 模块</strong><small>JY-DAM0404</small><span>{{ boundGateway?.name || '未绑定' }}<b>·</b>地址 {{ io.address }}</span></div><span class="selection-dot"></span></div>
            <div class="route-box"><div class="route-label">设备路由</div><strong>{{ tab === 'meter' ? activeMeter.model : 'JY-DAM0404' }}</strong><span class="route-line"><i></i><i></i><i></i></span><strong class="gateway-name">{{ boundGateway?.name || '尚未绑定网关' }}</strong><small>{{ boundGateway ? boundGateway.brokerUrl || '未填写 Broker' : '请先绑定一个网关' }}</small><button class="outline-button" :disabled="locked" @click="openBinding">{{ boundGateway ? '更换绑定网关' : '绑定网关' }} <span>↗</span></button>
              <div v-if="bindingOpen" class="binding-picker"><label>选择目标网关<select v-model="bindingTarget" aria-label="绑定目标网关"><option value="" disabled>请选择</option><option v-for="g in gateways" :key="g.key" :value="g.key" :disabled="!compatible(g.key)">{{ g.name }}{{ !compatible(g.key) ? '（已绑定其他类型）' : editor.gatewayDeviceCount(g.key) ? '（将解除极早期设备绑定）' : '' }}</option></select></label><div><button class="primary" :disabled="!bindingTarget" @click="bind">确认绑定</button><button @click="bindingOpen = false">取消</button></div></div>
              <button v-if="boundGateway" class="text-button unbind" :disabled="locked" @click="unbind">解除绑定</button>
            </div>
            <p class="list-note">{{ locked ? '确认服务状态并停止全部 MQTT 会话后可修改绑定。' : '一个设备仅绑定一个网关；两块电表可共用网关，I/O 使用独立空网关。' }}</p>
          </section>

          <section class="card editor-card">
            <header class="card-header editor-heading"><div class="card-title"><span class="icon-box" :class="tab === 'meter' ? 'amber' : 'teal'">{{ tab === 'meter' ? 'ϟ' : '⌘' }}</span><div><h2>{{ tab === 'meter' ? `${activeMeter.model} · 数据编辑` : 'JY-DAM0404 · 通道状态' }}</h2><p>{{ tab === 'meter' ? '手动编辑测量值，应用到运行版本后用于下一次 MQTT 查询' : '四路光耦输入 / 四路继电器输出 · Modbus RTU' }}</p></div></div><span class="draft-state" :class="{ dirty }"><i></i>{{ boundSession ? dirty ? '有未应用修改' : `运行版本 · v${boundSession.version}` : '本地数据草稿' }}</span></header>

            <template v-if="tab === 'meter'">
              <div class="measurement-grid"><label v-for="field in activeMeter.fields" :key="`${selectedMeter}-${field.key}`" class="measurement"><span>{{ field.label }}<code>{{ field.address }}</code></span><div><input :value="field.value" @input="field.value = $event.target.value" type="number" :step="field.step" :aria-label="`${activeMeter.model} ${field.label}`"><span>{{ field.unit }}</span></div></label></div>
              <label v-if="selectedMeter === 'dc'" class="baud-field">波特率原始特征字（0–65535）<input :value="activeMeter.baudRateRaw" type="number" min="0" max="65535" aria-label="波特率原始特征字" @input="activeMeter.baudRateRaw = $event.target.value"></label>
              <div class="encoding-note"><span>兼容配置</span><p>旧监测程序兼容编码 <code>firesys-legacy-v1</code><small>固定地址：直流 1 / 交流 2；与现有电表模拟保持一致。</small></p></div>
            </template>

            <template v-else>
              <div class="io-toolbar"><span class="model-chip">4 DI / 4 DO</span><label>从站地址 <input :value="254" readonly aria-label="I/O 从站地址"></label><span>254 / FE · 旧监测软件兼容</span></div>
              <div class="io-columns"><div class="io-group"><div class="group-title"><span><i class="dot teal-dot"></i>输入信号 <small>DI</small></span><div><button class="text-button" @click="allInputs(true)">全部有效</button><button class="text-button" @click="allInputs(false)">全部无效</button></div></div><p>点击开关，模拟外部触点输入</p><div class="channels"><div v-for="(value, index) in io.inputs" :key="index" class="channel" :class="{ on: value }"><div class="channel-top"><strong>IN{{ index + 1 }}</strong><span>{{ String(index + 1).padStart(2, '0') }}</span></div><button role="switch" :aria-checked="value" :aria-label="`输入 IN${index + 1}`" class="toggle" @click="io.inputs[index] = !value"><i></i></button><div class="channel-bottom">{{ value ? '输入有效' : '输入无效' }}<code>1000{{ index + 1 }}</code></div></div></div><div class="bit-row"><span>输入位图</span><code>{{ [...io.inputs].reverse().map(v => v ? '1' : '0').join(' ') }}</code><strong>0x{{ hexByte(bitmask(io.inputs)) }}</strong></div></div>
              <div class="io-group output-group"><div class="group-title"><span><i class="dot amber-dot"></i>继电器输出 <small>DO</small></span><span class="read-label">控制结果</span></div><p>通过下方编辑输出草稿，应用后用于监测软件回读</p><div class="channels"><div v-for="(value, index) in io.outputs" :key="index" class="channel output" :class="{ energized: value }"><div class="channel-top"><strong>OUT{{ index + 1 }}</strong><span>{{ String(index + 1).padStart(2, '0') }}</span></div><div class="relay-glyph"><i></i><span></span><i></i></div><div class="channel-bottom"><span><i class="lamp" :class="{ lit: value }"></i>{{ value ? '继电器闭合' : '继电器断开' }}</span><code>0000{{ index + 1 }}</code></div></div></div><div class="bit-row"><span>输出位图</span><code>{{ [...io.outputs].reverse().map(v => v ? '1' : '0').join(' ') }}</code><strong>0x{{ hexByte(bitmask(io.outputs)) }}</strong></div></div></div>
              <div class="control-strip"><div><strong>修改输出草稿</strong><small>本地设置模拟器状态；不会下发真实设备控制</small></div><select v-model="commandChannel" aria-label="控制通道"><option v-for="n in 4" :key="n" :value="String(n - 1)">OUT{{ n }} · 第{{ n }}路</option></select><select v-model="commandValue" aria-label="控制动作"><option value="on">闭合</option><option value="off">断开</option></select><button class="primary" :disabled="!!ioError" @click="control">修改草稿 <span>→</span></button></div>
              <p class="protocol-note">输入与输出独立；旧监测软件的四路状态来自输出 FC01，修改输入只影响 FC02。</p>
            </template>
            <p v-if="tab === 'io' && ioExternalUpdate" class="protocol-note">监测软件已更新运行输出；当前草稿保留，应用前请加载运行值并重新编辑。</p>
            <button v-if="tab === 'io' && boundSession" class="outline-button" :disabled="busy" @click="loadIoRunning()">加载运行值</button>
            <p v-if="tab === 'io' && !ioSupported" class="protocol-note">当前后端未声明 I/O 能力，仅可本地预览；请更新 Java 服务。</p>
            <p v-if="validationError" class="validation-error" role="alert">{{ validationError }}</p>
            <footer class="editor-footer"><span>{{ tab === 'io' ? dirty ? 'I/O 有未应用修改；实际应答使用运行值' : 'I/O 草稿预览；应用后用于 MQTT 查询应答' : dirty ? '有未应用修改，实际应答仍使用运行版本' : '切换工具保留草稿，刷新页面重置未应用数据' }}</span><button class="primary" :disabled="busy || !(tab === 'io' ? ioSupported : meterSupported) || boundSession?.state !== 'RUNNING' || !!validationError" @click="apply">应用当前网关数据 <span>↗</span></button></footer>
          </section>
        </div>

        <div class="bottom-grid"><section class="card activity-card"><header class="card-header"><div class="card-title"><span class="icon-box lavender">≋</span><div><h2>模拟活动</h2><p>MQTT 事件、数据应用与本地预览记录</p></div></div><div class="activity-counts"><span>MQTT 收到 <b>{{ received }}</b></span><span>MQTT 发布 <b>{{ replied }}</b></span></div></header><div class="activity-list"><div v-for="(entry, index) in logs.slice(0, 12)" :key="`${entry.time}-${index}`" class="activity-row"><time>{{ entry.time }}</time><span class="log-kind" :class="{ command: entry.kind === '控制' }">{{ entry.kind }}</span><p>{{ entry.message }}</p></div></div><div class="activity-footer"><i></i>计数来自真实电表与 I/O 会话；本地编辑和预览不计入收发</div></section>
        <section class="card packet-card"><header class="card-header"><div class="card-title"><span class="icon-box dark-icon">⌗</span><div><h2>报文预览</h2><p>{{ frame.label }}</p></div></div><select v-if="tab === 'io'" v-model="ioPreviewMode" aria-label="I/O 预览功能"><option value="outputs">FC01 输出回读</option><option value="inputs">FC02 输入读取</option><option value="single">FC05 单路控制</option><option value="allOn">FC0F 全开</option><option value="allOff">FC0F 全关</option></select><button class="preview-button" :disabled="!!validationError" @click="preview()">预览查询应答 ↗</button></header><div class="packet-body"><div class="packet-row"><span><b>TX</b>查询 / 控制请求</span><code>{{ frame.request }}</code></div><div class="packet-divider"></div><div class="packet-row"><span><b>RX</b>设备应答</span><code>{{ frame.response }}</code></div><div class="packet-bottom"><span><i></i>CRC16 · 低字节在前</span><span>{{ frame.source }}</span></div></div></section></div>
        <p class="protocol-note">MQTT 会话由当前模拟页面续租；离开两个模拟工具后停止续租，后端在 60 秒内释放连接。刷新页面恢复运行快照，未应用草稿会重置。</p>
        <footer class="page-footer"><span><i></i>电表与 I/O MQTT 查询应答</span><span>TOOLHELPER / DEVICE LAB</span></footer>
  </main>
</template>

<style scoped>
.meter-io-workbench{max-width:1500px;margin:0 auto;color:#25334a;font-size:13px;min-width:0}
*{box-sizing:border-box}
button,input,select{font:inherit}
button{cursor:pointer;border:1px solid #e0e6ed;border-radius:6px;background:#fff;color:#5f6e82;padding:7px 11px;white-space:nowrap}
button:hover:not(:disabled){border-color:#8eafcf;color:#286ba6;background:#f8fbff}
button:disabled{opacity:.4;cursor:not-allowed}
button:focus-visible{outline:3px solid #80b9fb;outline-offset:3px}
input,select{width:100%;min-width:0;height:35px;padding:0 10px;border:1px solid #dfe5ed;border-radius:6px;background:#fff;color:#36465c}
input:disabled,select:disabled{background:#f5f7fa;color:#8b97a6}
code{font-family:Consolas,monospace}
h1,h2,p{margin:0}
.credentials{border-top:1px solid #eff2f6;padding-top:14px}
.credentials label{max-width:280px}
.baud-field{display:grid;gap:6px;margin:0 20px 16px;font-size:10px;color:#8391a5;max-width:280px}
.unbind{margin-top:10px}
.validation-error,.activity-row p{overflow-wrap:anywhere}
.gateway-card .card-header{flex-wrap:wrap}
.gateway-config{flex-wrap:wrap}
.gateway-config label{flex-basis:150px}

.page-title{display:flex;align-items:center;justify-content:space-between;margin-bottom:23px}
.eyebrow{font-size:9px;letter-spacing:2px;color:#8ba0ba;margin-bottom:8px}
h1{font-size:25px;font-weight:650;letter-spacing:-.7px;color:#243650}
h1>span{font-size:10px;border:1px solid #dae4ef;color:#7e92aa;border-radius:4px;vertical-align:middle;padding:3px 7px;margin-left:13px;font-weight:400;letter-spacing:1px}
.page-title p{font-size:11px;color:#929eae;margin-top:10px}
.page-metrics{display:flex;gap:24px;align-items:center}
.page-metrics>span{display:grid;gap:5px;color:#98a5b6;font-size:9px;min-width:55px}
.page-metrics strong{font:27px Consolas,monospace;color:#587397;font-weight:400;letter-spacing:-1px}
.page-metrics>i{height:30px;width:1px;background:#dfe5ed}
.demo-notice{display:flex;align-items:center;gap:10px;padding:11px 14px;background:#eef4fc;border:1px solid #dfE9f6;border-radius:7px;margin-bottom:20px;color:#7890ad;font-size:10px;line-height:1.7}
.info-icon{border:1px solid #98b6d7;border-radius:50%;height:14px;width:14px;display:grid;place-items:center;font-family:Georgia,serif;flex-shrink:0;font-size:10px}
.notice-label{font:8px Consolas,monospace;letter-spacing:1px;margin-left:auto;white-space:nowrap;color:#96aac1}
.card{background:#fff;border:1px solid #e1e7ee;border-radius:9px;box-shadow:0 3px 12px #273b5703;min-width:0}
.card-header{display:flex;align-items:center;justify-content:space-between;padding:18px 20px;gap:14px}
.card-title{display:flex;align-items:center;gap:11px;min-width:0}
.icon-box{height:33px;width:33px;border-radius:8px;display:grid;place-items:center;font-size:20px;flex-shrink:0}
.blue{background:#edf5ff;color:#4e8ad3}
.amber{background:#fff5e5;color:#c7953c}
.teal{background:#e9f8f4;color:#38a389}
.lavender{background:#f1effc;color:#9381c4}
.dark-icon{background:#edf0f5;color:#7588a2}
h2{font-size:12px;font-weight:600}
.card-title p{margin-top:5px;font-size:9px;color:#9da8b8;line-height:1.5}
.header-actions{display:flex;align-items:center;gap:7px;font-size:10px;flex-wrap:wrap;justify-content:flex-end}
.header-actions button{font-size:10px;padding:6px 9px}
.header-actions select{width:153px;height:29px;font-size:10px}
.danger{color:#b48282}
.status{display:flex;align-items:center;gap:6px;font-size:9px;color:#9ba7b7;padding-left:6px;min-width:62px}
.status i,.draft-state i{width:5px;height:5px;border-radius:50%;background:#b2bdcb}
.status.running{color:#399d84}
.status.running i{background:#42ae91;box-shadow:0 0 0 3px #eaf8f2}
.gateway-config{display:flex;gap:15px;align-items:flex-end;padding:0 20px 19px}
.gateway-config label{flex:1;min-width:0}
.gateway-config .broker{flex:1.6}
.gateway-config .qos{max-width:70px}
.gateway-config label>span{display:block;margin-bottom:7px;font-size:10px;color:#8391a5}
.gateway-config input{font:11px Consolas,"Microsoft YaHei",monospace}
.run-button{height:35px;background:#377bcb;color:#fff;border-color:#377bcb;font-size:10px;padding:0 16px;box-shadow:0 3px 5px #397ecc16;display:flex;gap:9px;align-items:center}
.run-button:hover:not(:disabled){background:#2d6ab3;color:#fff;border-color:#2d6ab3}
.run-button>span{font-size:9px}
.run-button.stop{background:#fff6f2;color:#c47e62;border-color:#f2d9cb}
.gateway-footer{display:flex;gap:12px;align-items:center;justify-content:space-between;border-top:1px solid #eff2f6;padding:11px 20px;background:#fcfdff;border-radius:0 0 9px 9px}
.topic{display:flex;align-items:center;gap:9px;flex-wrap:wrap;font-size:10px;min-width:0}
.topic code{font-size:10px;color:#8a9ab0;overflow-wrap:anywhere}
.tag{font:9px Consolas,monospace;letter-spacing:.3px;border-radius:3px;padding:3px 5px}
.tag.sub{color:#5794cf;background:#edf4fd}
.tag.pub{color:#4aa98d;background:#edf8f4;margin-left:14px}
.topic-example{font-size:9px;color:#b69b72}
.text-button{border:0;background:transparent;padding:0;color:#9caabc;font-size:9px}
.text-button:hover:not(:disabled){background:transparent;border-color:transparent}
.section-tabs{display:flex;align-items:center;border-bottom:1px solid #e0e6ee;gap:25px;margin:23px 0 19px}
.section-tabs>button{position:relative;display:flex;align-items:center;gap:9px;padding:0 4px 15px;border:0;border-radius:0;background:none;color:#91a0b3;font-size:13px}
.section-tabs>button.selected{color:#3777c7;font-weight:600}
.section-tabs>button.selected:after{content:'';position:absolute;bottom:-1px;left:0;right:0;height:3px;background:#3c80d4;border-radius:3px 3px 0 0}
.tab-icon{font-size:20px}
.count{font:9px Consolas,monospace;padding:2px 5px;border-radius:4px;background:#e9edf3;color:#97a6b9;margin-left:3px}
.selected .count{background:#e4eefc;color:#6594d2}
.tab-hint{margin-left:auto;font-size:9px;color:#586273;padding-bottom:13px}
.device-layout{display:grid;grid-template-columns:237px minmax(0,1fr);gap:18px}
.small-header{display:flex;justify-content:space-between;align-items:center;padding:18px 17px;border-bottom:1px solid #f0f2f5}
.small-header h2{font-size:11px}
.small-header>span{font:10px Consolas,monospace;color:#a0aebf}
.device-list{padding-bottom:15px;align-self:start}
.device-layout.io-layout .device-list{align-self:stretch}
.device-item{display:flex;align-items:center;gap:10px;width:calc(100% - 22px);margin:11px;border:1px solid #e8edf3;border-radius:7px;padding:13px 10px;text-align:left;color:#60728b;white-space:normal;background:white}
.device-item.selected{background:#f4f8ff;border-color:#bcd3f1;box-shadow:0 0 0 1px #edf4ff}
.device-symbol{width:31px;height:37px;display:grid;place-items:center;border-radius:5px;font-size:23px;flex-shrink:0}
.device-item strong{display:block;font-size:11px;font-weight:500;color:#4c6584}
.device-item small{display:block;font:9px Consolas,monospace;margin-top:5px;color:#8e9eb3}
.device-item div>span{display:block;font-size:9px;color:#98a9bc;margin-top:9px}
.device-item b{padding:0 7px;font-weight:400;color:#586273}
.selection-dot{width:9px;height:9px;border:1px solid #d1dae5;border-radius:50%;margin-left:auto;flex-shrink:0}
.selected .selection-dot{border:3px solid #5a95dc;background:#fff}
.route-box{margin:22px 17px 0;border-top:1px dashed #e4e9f0;padding-top:17px;display:flex;flex-direction:column;align-items:flex-start}
.route-label{font-size:9px;letter-spacing:1px;color:#9dabbc;margin-bottom:14px}
.route-box>strong{font:11px Consolas,monospace;color:#5b7493;font-weight:500}
.route-line{display:flex;flex-direction:column;gap:3px;margin:8px 0 8px 3px}
.route-line i{height:3px;width:3px;border-radius:50%;background:#bccce0}
.route-box .gateway-name{font:11px "Microsoft YaHei",sans-serif;color:#5f88ba}
.route-box>small{font:9px Consolas,monospace;color:#a5b2c3;margin:8px 0 17px;overflow-wrap:anywhere;max-width:100%}
.outline-button{font-size:10px;width:100%;text-align:left;color:#6388b5;border-color:#d6e2f0;padding:8px 10px}
.outline-button span{float:right}
.list-note{font-size:9px;color:#a4afbe;line-height:1.8;padding:17px 17px 0}
.binding-picker{width:100%;margin-top:10px;padding:10px;background:#f7faff;border:1px solid #e2ebf6;border-radius:5px;font-size:10px;color:#8095b0}
.binding-picker select{margin:8px 0;height:30px;font-size:10px}
.binding-picker>div{display:flex;gap:6px}
.binding-picker button{font-size:10px;padding:5px 9px}
.editor-heading{border-bottom:1px solid #edf1f5;padding-bottom:17px}
.draft-state{font-size:9px;display:flex;gap:6px;align-items:center;color:#a0adbe;white-space:nowrap}
.draft-state.dirty{color:#c59a52}
.draft-state.dirty i{background:#d3aa63}
.measurement-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:23px 18px;padding:23px 22px 21px}
.measurement>span{display:flex;flex-direction:column;gap:5px;color:#73849c;font-size:10px}
.measurement code{font:8px Consolas,monospace;color:#586273}
.measurement>div{display:flex;align-items:baseline;border-bottom:1px solid #e1e8f0;padding:8px 0 9px;gap:5px}
.measurement input{border:0;border-radius:0;box-shadow:none;font:23px "Segoe UI",sans-serif;color:#3d587b;padding:0;height:32px;background:transparent;font-weight:350;letter-spacing:-.5px}
.measurement input:focus{box-shadow:none}
.measurement>div:focus-within{border-bottom-color:#5b96df}
.measurement>div>span{font-size:9px;color:#a9b5c4;white-space:nowrap}
.encoding-note{margin:3px 22px 18px;background:#fafbfe;border:1px solid #edf1f7;border-radius:5px;padding:11px 12px;display:flex;gap:14px;align-items:flex-start}
.encoding-note>span{font-size:8px;color:#9aaac0;border:1px solid #e1e7f0;border-radius:3px;padding:2px 5px;white-space:nowrap}
.encoding-note p{color:#8e9fb5;font-size:9px;line-height:1.7}
.encoding-note code{font-size:8px;margin-left:5px;color:#99abc1}
.encoding-note small{display:block;font-size:8px;color:#acb8c8}
.editor-footer{padding:14px 20px;border-top:1px solid #eef2f6;display:flex;align-items:center;justify-content:space-between;gap:10px}
.editor-footer>span{font-size:9px;color:#a4afbe}
.primary{background:#3b7dcb;color:#fff;border-color:#3b7dcb;font-size:10px;padding:8px 13px}
.primary:hover:not(:disabled){background:#306cb3;border-color:#306cb3;color:white}
.primary>span{margin-left:12px}
.validation-error{color:#b97160;background:#fff5f0;font-size:10px;margin:0 20px 12px;padding:9px;border-radius:4px}
.io-toolbar{padding:16px 21px 0;display:flex;align-items:center;gap:18px;font-size:9px;color:#a0aebf}
.model-chip{font:9px Consolas,monospace;background:#edf8f4;color:#5caa91;padding:4px 7px;border-radius:4px}
.io-toolbar label{display:flex;align-items:center;gap:7px}
.io-toolbar input{width:54px;height:25px;font:10px Consolas,monospace}
.io-toolbar>span:last-child{margin-left:auto}
.io-columns{display:grid;grid-template-columns:1fr 1fr;gap:20px;padding:21px}
.group-title{display:flex;justify-content:space-between;align-items:center;gap:7px}
.group-title>span:first-child{display:flex;gap:6px;align-items:center;color:#647d97;font-size:11px}
.dot{width:5px;height:5px;border-radius:50%;display:inline-block}
.teal-dot{background:#4ab293}
.amber-dot{background:#d5ac60}
.group-title small{font:8px Consolas,monospace;color:#adbac9;margin-left:4px}
.group-title>div{display:flex;gap:10px}
.group-title .text-button{font-size:8px}
.io-group>p{font-size:8px;color:#a6b3c3;margin-top:8px;margin-bottom:13px}
.read-label{font-size:8px;color:#586273}
.channels{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:9px}
.channel{padding:12px;border:1px solid #e8edf3;border-radius:6px;background:#fcfdff}
.channel.on{background:#f3fbf8;border-color:#c4e5d9}
.channel-top{display:flex;align-items:center;justify-content:space-between}
.channel-top strong{font:11px Consolas,monospace;color:#7e92a9}
.channel-top>span{font:8px Consolas,monospace;color:#586273}
.channel.on .channel-top strong{color:#3f9d83}
.toggle{display:block;width:32px;height:18px;padding:2px;border:0;border-radius:20px;background:#dce3eb;margin-top:15px;margin-bottom:14px;position:relative}
.toggle>i{display:block;width:14px;height:14px;background:#fff;border-radius:50%;box-shadow:0 1px 3px #55708a19;transition:transform .18s}
.channel.on .toggle{background:#4caf93}
.channel.on .toggle>i{transform:translateX(14px)}
.toggle:hover:not(:disabled){background:#c6d5e5}
.channel.on .toggle:hover{background:#379e82}
.channel-bottom{display:flex;justify-content:space-between;align-items:center;color:#b0bbc9;gap:3px;flex-wrap:wrap;font-size:8px}
.on .channel-bottom{color:#78b6a4}
.channel-bottom code{font-size:8px;color:#586273}
.bit-row{display:flex;align-items:center;gap:10px;margin-top:12px;font-size:8px;color:#a9b5c4}
.bit-row code{font-size:9px;letter-spacing:1px;color:#8ca89f}
.bit-row strong{font:9px Consolas,monospace;margin-left:auto;color:#9caec0;font-weight:400}
.relay-glyph{height:18px;display:flex;align-items:center;margin-top:15px;margin-bottom:14px;padding:0 9px}
.relay-glyph i{height:5px;width:5px;border:1px solid #b9c4d1;border-radius:50%;background:white;position:relative}
.relay-glyph i:after{content:'';position:absolute;top:1px;height:1px;width:11px;background:#bac5d3}
.relay-glyph i:first-child:after{right:4px}
.relay-glyph i:last-child:after{left:4px}
.relay-glyph>span{display:block;width:24px;height:1px;background:#aebdce;transform:rotate(-30deg);transform-origin:left center;transition:transform .2s}
.energized{background:#fffbf3;border-color:#eddbb6}
.energized .relay-glyph>span{transform:rotate(0);background:#c9a35d}
.energized .channel-top strong{color:#b59150}
.lamp{display:inline-block;width:4px;height:4px;border-radius:50%;background:#bec7d3;margin-right:4px;vertical-align:middle}
.lamp.lit{background:#cca257;box-shadow:0 0 0 2px #f7ebd4}
.energized .channel-bottom{color:#bc9c66}
.control-strip{margin:0 21px;display:flex;align-items:center;gap:8px;background:#f8fafd;border:1px solid #e9eef5;border-radius:6px;padding:12px}
.control-strip>div{margin-right:auto}
.control-strip strong{display:block;font-size:10px;color:#7e91a8;font-weight:500}
.control-strip small{display:block;font-size:8px;color:#a7b4c5;margin-top:5px}
.control-strip select{width:106px;height:31px;font-size:9px}
.control-strip select+select{width:65px}
.control-strip button{height:31px;padding:0 10px;font-size:9px}
.control-strip button>span{margin-left:5px}
.protocol-note{margin:11px 21px 16px;color:#a3afbf;font-size:8px;line-height:1.8}
.bottom-grid{display:grid;grid-template-columns:1fr 1fr;gap:18px;margin-top:18px}
.bottom-grid .card-header{padding:16px 18px}
.activity-counts{display:flex;gap:12px;font-size:8px;color:#a1adbd}
.activity-counts b{font:12px Consolas,monospace;color:#6a87ab;margin-left:4px}
.activity-list{padding:0 18px;height:152px;overflow:auto}
.activity-row{display:flex;align-items:baseline;gap:10px;border-bottom:1px solid #f1f4f8;padding:10px 0}
.activity-row time{font:9px Consolas,monospace;color:#a6b4c5;white-space:nowrap;min-width:45px}
.log-kind{font-size:8px;background:#f0f4fa;color:#7f9bc0;border-radius:3px;padding:2px 5px;white-space:nowrap}
.log-kind.command{color:#b69454;background:#fff7e6}
.activity-row p{font-size:9px;color:#899cb6;line-height:1.6;overflow-wrap:anywhere;min-width:0}
.activity-footer{padding:11px 18px;color:#b0bccb;font-size:8px;border-top:1px solid #f1f4f8;display:flex;align-items:center;gap:6px}
.activity-footer i{width:4px;height:4px;background:#b1bece;border-radius:50%}
.preview-button{font-size:9px;color:#7f94b1;padding:6px 9px;background:#f9fbfe}
.packet-body{margin:0 12px 12px;background:#fff;border:1px solid #e6ebf2;border-radius:7px;padding:17px 18px 12px;min-height:186px}
.packet-row>span{font-size:8px;color:#71819a;display:flex;align-items:center;gap:9px}
.packet-row b{font:9px Consolas,monospace;color:#4776b2;background:#edf4ff;padding:2px 5px;border-radius:3px}
.packet-row:nth-of-type(3) b{color:#318b73;background:#eaf6f1}
.packet-row code{display:block;font:10px/1.9 Consolas,monospace;letter-spacing:.5px;color:#425570;overflow-wrap:anywhere;word-break:break-all;margin-top:9px}
.packet-divider{height:1px;background:#e9edf3;margin:13px 0}
.packet-bottom{display:flex;justify-content:space-between;gap:8px;border-top:1px solid #e9edf3;margin-top:13px;padding-top:10px;color:#7489a6;font-size:8px}
.packet-bottom>span:first-child{display:flex;align-items:center;gap:6px}
.packet-bottom i{width:4px;height:4px;background:#64ac99;border-radius:50%}
.page-footer{display:flex;justify-content:space-between;align-items:center;font-size:8px;color:#b0bccc;padding:18px 0 0}
.page-footer>span:first-child{display:flex;align-items:center;gap:7px}
.page-footer i{height:5px;width:5px;border-radius:50%;background:#a9bfce}
.page-footer>span:last-child{font:8px Consolas,monospace;letter-spacing:1.3px}

@media(min-width:1600px){.measurement-grid{gap:30px 26px;padding-top:29px;padding-bottom:27px}
.measurement input{font-size:28px}
.device-layout{grid-template-columns:260px minmax(0,1fr)}
.io-columns{gap:30px}
.channel{padding:15px}
.channel-bottom{font-size:9px}
}

@media(max-width:1200px){.card-header{padding:15px}
.header-actions{gap:5px}
.header-actions button{padding:5px 7px;font-size:9px}
.header-actions select{width:135px}
.card-title p{font-size:8px}
.device-layout{grid-template-columns:207px minmax(0,1fr);gap:13px}
.bottom-grid{gap:13px}
.measurement-grid{grid-template-columns:repeat(2,minmax(0,1fr));gap:17px 24px}
.io-columns{gap:13px;padding:17px 15px}
.control-strip{margin:0 15px}
.control-strip small{max-width:140px;line-height:1.7}
.channel{padding:10px}
.channel-bottom code{display:none}
.activity-counts{gap:7px}
.gateway-footer{padding:10px 15px}
.topic{gap:7px}
.topic code{font-size:9px}
.topic-example{font-size:8px}
.header-actions .status{font-size:8px}
.tab-hint{font-size:8px}
}

@media(max-width:960px){.card-header{flex-wrap:wrap}
.gateway-card .header-actions{margin-left:auto}
.io-columns{gap:20px}
.bottom-grid{grid-template-columns:1fr 1fr}
.gateway-config{padding-left:15px;padding-right:15px}
.run-button{padding:0 11px}
.topic-example{width:100%}
.tab-hint{max-width:180px;text-align:right}
.activity-card .card-header{flex-wrap:nowrap}
.activity-counts{display:none}
.card-title h2{font-size:11px}
}

@media(max-width:680px){.page-title{align-items:flex-start}
.page-title h1{font-size:22px}
.page-title p{font-size:10px;max-width:220px;line-height:1.8}
.page-title h1>span{display:none}
.page-metrics{gap:12px}
.page-metrics strong{font-size:22px}
.page-metrics>span{min-width:38px;font-size:8px}
.notice-label{display:none}
.demo-notice{font-size:9px;padding:10px}
.header-actions{width:100%;justify-content:flex-start;gap:6px;margin-top:4px}
.header-actions select{flex:1;min-width:100px}
.header-actions .status{margin-left:auto}
.gateway-config{flex-wrap:wrap;gap:12px}
.gateway-config .broker{flex-basis:100%}
.gateway-config label{flex-basis:45%}
.gateway-config .qos{flex-basis:50px}
.gateway-config .run-button{margin-left:auto}
.gateway-footer{align-items:flex-start}
.topic{gap:7px}
.topic .tag.pub{margin-left:0}
.topic code{width:calc(100% - 39px);font-size:8px}
.gateway-footer .text-button{padding-top:4px}
.tab-hint{display:none}
.section-tabs{gap:24px}
.device-layout{grid-template-columns:1fr;gap:14px}
.device-list{display:grid;grid-template-columns:1fr 1fr;gap:0;padding-bottom:0}
.small-header{grid-column:1/-1;padding:13px 15px}
.device-item{margin:10px 6px;width:calc(100% - 12px);gap:7px;padding:11px 8px}
.device-item strong{font-size:10px}
.device-item .device-symbol{width:26px;font-size:20px}
.route-box{grid-column:1/-1;flex-direction:row;flex-wrap:wrap;align-items:center;gap:8px;margin:0 13px;padding:11px 0}
.route-label{margin:0;font-size:8px}
.route-box>strong{font-size:9px}
.route-line{flex-direction:row;margin:0}
.route-box .gateway-name{font-size:9px}
.route-box>small{display:none}
.route-box>.outline-button{width:auto;margin-left:auto;font-size:9px;padding:5px 8px}
.outline-button>span{margin-left:6px}
.list-note{grid-column:1/-1;padding:0 13px 11px;font-size:8px}
.binding-picker{width:100%;margin-top:0}
.editor-heading{padding:15px}
.editor-heading .draft-state{margin-left:auto;font-size:8px}
.measurement-grid{padding:19px;gap:20px}
.measurement input{font-size:24px}
.encoding-note{margin:0 15px 15px}
.encoding-note code{display:block;margin-left:0}
.editor-footer{padding:12px 15px}
.editor-footer>span{font-size:8px;max-width:150px;line-height:1.7}
.editor-footer .primary{font-size:9px;padding:8px 10px}
.editor-footer .primary>span{margin-left:5px}
.bottom-grid{grid-template-columns:1fr;gap:14px;margin-top:14px}
.io-columns{grid-template-columns:1fr;padding:16px;gap:22px}
.channels{grid-template-columns:repeat(4,minmax(0,1fr));gap:6px}
.channel{padding:9px 7px}
.channel-top strong{font-size:10px}
.channel-top>span{display:none}
.channel-bottom{font-size:7px;line-height:1.5}
.relay-glyph{padding:0 5px}
.relay-glyph>span{width:17px}
.control-strip{flex-wrap:wrap;padding:11px}
.control-strip>div{width:100%;margin-bottom:3px}
.control-strip small{max-width:none}
.control-strip select{flex:1}
.control-strip select+select{max-width:70px}
.io-toolbar>span:last-child{display:none}
.protocol-note{font-size:8px}
.page-footer>span:last-child{display:none}
}


</style>
