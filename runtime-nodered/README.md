# Node-RED 可选运行环境

本目录维护 ToolHelper 专用宿主、安全桥接及按需安装脚本。发布包只携带这些项目代码；Node.js 与 Node-RED 不随主包分发。ToolHelper 在用户主动初始化/更新时，从 nodejs.org 下载私有 Node.js，并从 npm 官方源获取最新版正式 Node-RED，再通过既有 Java 安全校验、快照与事务切换部署。

## 开发测试夹具

以下固定版本仅用于本地可复现构建与集成测试，不限制正式用户安装的 Node-RED 版本。

| 组件 | 版本 | 许可 |
| --- | --- | --- |
| Node.js | 22.23.5 | MIT及随附声明 |
| Node-RED | 5.0.10 | Apache-2.0 |
| Express | 4.22.3 | MIT |
| node-red-node-serialport | 2.0.3 | Apache-2.0 |
| node-red-contrib-modbus | 5.62.1 | BSD-3-Clause |

用户已确认以上依赖及Modbus传递依赖的发布者Cloudsmith来源。精确传递依赖和integrity见 `package-lock.json`，许可说明见 `THIRD-PARTY-NOTICES.md`。不会执行在线安装节点或Function外部模块。

## 开发构建

首版只支持Windows x64。开发者需要PowerShell 7；脚本使用 `ConvertFrom-Json -AsHashtable`，不支持Windows PowerShell 5.1。最终用户无需预先安装 Node.js/npm；初始化时使用 Windows 自带 Windows PowerShell 5.1 在应用数据目录执行按需安装。

在项目根目录执行：

```powershell
pwsh -File runtime-nodered/build-runtime.ps1
```

脚本在项目 `.runtime/` 内取得官方Node ZIP并验证固定SHA-256，使用其配套npm执行 `npm ci --ignore-scripts`，保留许可证，实际加载串口N-API及Modbus传递依赖。不会修改全局Node/npm。构建端的PowerShell/npm代理由各自生效配置决定，与Java外挂下载器分开。

已缓存全部依赖时可使用：

```powershell
pwsh -File runtime-nodered/build-runtime.ps1 -Offline
```

| 目录 | 用途 |
| --- | --- |
| `.runtime/nodered-tools/` | 官方Node ZIP与构建工具 |
| `.runtime/npm-cache/` | 独立npm缓存 |
| `.runtime/nodered-builds/<UUID>/` | 每次干净构建目录，含COMPONENTS.json |
| `.runtime/nodered-artifacts/` | 完整ZIP与release.json，供Java准备环境 |

开发脚本生成的固定版本 ZIP 只供本地集成测试，不作为 ToolHelper Release 附件，也不作为正式用户下载源。正式安装会查询 npm `node-red/latest`，固定候选版本后使用随 Node.js 提供的 npm 安装所需依赖（禁用依赖安装脚本），验证 Node-RED、Modbus 与串口原生绑定可加载，并生成本地候选 ZIP。Java 再检查 ZIP 大小与 SHA-256、解压路径、必需文件及条目配额，成功后才快照并事务切换；失败保留旧安装及流程数据。

## 本机使用

在项目根目录启动Java（开发时另启动Vite）：

```powershell
mvn -f backend-java/pom.xml spring-boot:run
```

打开工具的 `/tools/nodered` 页面，点击“初始化并打开工作台”。主界面提供导入、导出、Debug、部署范围与部署；维护操作集中在设置。已有部署流程的启动需要确认，可能重新连接设备或执行节点。

导入使用官方对话框，不自动部署。导入到当前流程时，节点通常先跟随鼠标，点击画布完成放置后才标记未部署。部署仍使用官方校验、凭据与revision冲突处理，结果超时不会重放。普通流程JSON不等于凭据备份。

默认数据根 `.runtime/local-data`；设置 `TOOLHELPER_DATA_ROOT` 或 `toolhelper.data-root` 时以实际配置为准：

```text
plugins/nodered/current/       程序及安装清单
plugins/nodered/staging/       候选程序
plugins/nodered/backup/        程序切换备份
nodered/user-data/             flows.json、flows_cred.json、隐藏配置与库等
nodered/managed/secrets.json   稳定credentialSecret、独立HTTP调用密钥
nodered/snapshots/<任务ID>/    完整user-data、managed和安装版本
nodered/process.json           PID、启动时间、执行路径、实例ID和端口
```

更新前先停机、校验候选ZIP、保存完整快照再切换，完成后保持停止。移除只处理已识别程序，保留数据和密钥；发现未知安装文件会阻止更新/移除。已有 `flows_cred.json` 时缺少稳定密钥会阻断启动，禁止自动生成新密钥冒充恢复。

程序切换的中断由事务记录恢复；恢复异常显示 `NODERED_RECOVERY_REQUIRED` 并保留证据，不自动覆盖用户数据。恢复旧版本时应同时核对对应完整数据快照；当前不提供自动覆盖数据的回退按钮。

## 认证与进程边界

- 宿主显式只监听 `127.0.0.1`，验证Host、Origin及来源站点；管理API沿用Java本机会话。
- 单次引导票据30秒，编辑器会话30分钟、内存保存，与Java token独立。官方编辑器消费入口token并清理地址；其本地认证存储可能仍保留短期token，到期或宿主退出失效。
- HTML、Admin API、WebSocket分别验证；WebSocket到期主动断开。页面重新连接不会自动部署，未部署修改可能丢失，需先确认。
- `/internal`只接受独立控制token，拒绝Origin；控制配置经Java标准输入传给宿主，命令行和process.json不含token。
- HTTP In使用 `/http` 路径，需独立 `X-ToolHelper-Flow-Key`。这不能限制流程自行创建的TCP/UDP/WebSocket监听；这些节点的地址和访问控制由流程作者配置。
- Function、Exec、文件节点具有当前进程账户权限，Node-RED不是运行不可信流程的沙箱。
- 日常管理只识别当前受管实例。Windows JDK可能无法读取命令行参数；同一Java创建的Process对象、启动时间及执行路径共同作为归属证据。Java异常退出后若归属证据不足，显示 `OWNERSHIP_UNKNOWN`，不会杀掉同名Node或启动第二实例。请人工核对process.json中的PID、时间与路径，停止确认为本工具的残留进程，再刷新；不要批量结束node.exe。
- 切换页面和关浏览器不停机；Java正常退出调用 `RED.stop()`。强制结束或断电不保证正常收尾，停止超时会报告并处理受管进程树。

## 验收

2026-11-29在项目内隔离目录和Java18088完成：

- 独立ZIP校验/安装，真实宿主启动、实例握手、正常停止；串口原生绑定加载及串口/Modbus节点注册。
- 未认证HTML/Admin/WebSocket拒绝、错误Origin拒绝、单次票据消费、会话过期单元测试、HTTP In独立密钥。
- 实际Admin v2部署与409冲突；本机HTTP响应、MQTT 3.1.1/QoS0报文夹具双向收发、Modbus TCP独立MBAP夹具读取寄存器值4242。
- 浏览器正式页面导入、未部署标记、原生部署校验提示及确认、真实Debug消息 `phase15-ok`、有效JSON导出、刷新自动恢复连接、页面停止引擎。
- Java管理API更新前完整快照、运行中更新拒绝、移除后数据/密钥保留、重新准备及启动。

未完成真实串口硬件收发、生产MQTT/Modbus设备、浏览器画布拖线/鼠标放置/下载文件全部操作、长时间30分钟到期重连及崩溃故障注入。不以原生库加载替代硬件验收，也不以模拟Broker夹具代表所有MQTT认证/QoS兼容性。

自动化入口（从项目根目录运行；真实宿主路径换成当前构建目录）：

```powershell
npm test
npm run build
mvn -f backend-java/pom.xml test package
mvn -f backend-java/pom.xml '-Dtest=NodeRedProcessIntegrationTest' '-Dtoolhelper.nodered.integration=true' test

$env:NODERED_TEST_HOST = '<绝对构建目录>/app/host/server.cjs'
& '.runtime/nodered-tools/node-v22.23.5-win-x64/node.exe' --test runtime-nodered/tests/security.test.cjs runtime-nodered/tests/host.integration.cjs
```

管理集成测试会在显式指定的 `.runtime/nodered-acceptance` 下更新/移除/重装**隔离环境**，拒绝其他数据根；不要指向正式数据：

```powershell
java -jar backend-java/target/toolhelper-local-service-0.1.0.jar --server.port=18088 --toolhelper.data-root=.runtime/nodered-acceptance --logging.file.name=.runtime/nodered-acceptance/logs/service.log
# 另一终端执行
$env:NODERED_TEST_SERVICE = 'http://127.0.0.1:18088'
& '.runtime/nodered-tools/node-v22.23.5-win-x64/node.exe' --test runtime-nodered/tests/management.integration.cjs
```
