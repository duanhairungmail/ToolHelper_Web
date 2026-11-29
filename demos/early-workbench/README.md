# 极早期 Modbus 模拟工作台 Demo

独立的前端交互预览，沿用“电表与 I/O 模拟”的卡片风格。示例包含两个网关、三台设备，刷新后恢复初始数据。

在项目根目录运行（使用项目现有依赖）：

```powershell
node node_modules/vite/bin/vite.js --config demos/early-workbench/vite.config.js
```

浏览器访问 `http://127.0.0.1:5192/`。服务只监听本机。

## 可体验内容

- 网关添加、复制、删除和主题配置。
- 多设备切换、绑定和解除绑定，目标网关地址冲突时自动分配空闲地址。
- 输入寄存器、保持寄存器、线圈以及版本信息编辑，枚举选择和故障多选。
- 正常、火警、故障场景模板及实时 Modbus RTU 报文预览。
- 本地演示会话开始、应用草稿、停止和活动记录。

Demo 通过独立草稿复用现有协议字段与 CRC 计算，不挂载 MQTT/API 运行器；填写的 Broker 和主题仅供界面演示，不产生真实连接或收发。

## 构建检查

```powershell
node node_modules/vite/bin/vite.js build --config demos/early-workbench/vite.config.js
```

构建产物位于 `.runtime/early-workbench-demo-dist`，不替换正式应用的构建目录。
