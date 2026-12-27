# ToolHelper_Web

调试工具助手 Web 版，将远程连接、数据库连接、接口验证、设备调试及运维工具集中到统一工作台。

项目基于 Vue 3 和 Vite，采用 Composition API、Vue Router 和组件化布局。已有 20 个工具入口，具体范围与验收限制见下表。阶段15接入独立构建的 Node-RED 引擎、官方编辑器和 Java 本机生命周期管理。

> 已实现工具的具体范围与验收限制见下表。数据库功能已使用隔离 MySQL/PostgreSQL 实例验证；接口验证已使用获授权的局域网目标实测登录、13 个 GET、设备/MQTT 查询及六类表格导出；MAC 查询已核对两个授权目标的 IP/MAC。Druid 按历史未授权漏洞复测，授权目标的 13 个端点均被业务平台登录拦截，结论为“本次未复现：全部检查端点的匿名访问已拦截”。外挂连接的实际认证和会话结果在外挂中查看；远程四协议真实服务验收仍待完成。Node-RED 已通过本机隔离流程验收，真实串口设备仍待验证。

当前外挂功能仅支持 **Windows x64 当前登录用户的桌面会话**。Java、浏览器和外挂必须位于同一台电脑；将 Java 部署到远端服务器不能打开浏览器所在电脑的外挂。运行、接口及验收说明见 [Java 本机服务文档](backend-java/README.md)。

## 打包发布（Windows x64）

打包脚本和启动器源码仅保存在打包电脑的 `packaging/` 目录中，克隆仓库后需要另行准备。以下步骤适用于已备好该目录的电脑。

先安装 [PowerShell 7](https://learn.microsoft.com/powershell/scripting/install/install-powershell-on-windows)，再双击 `packaging/release.bat` 选择打包模式。入口会查找标准安装目录及 `PATH`，Windows 自带的 PowerShell 5.1 不能替代。

- **正式打包**：输入版本号（回车沿用 `VERSION`）。有未提交改动时，脚本会列出文件；在另一窗口手动提交，回到这里按回车复查。工作树干净且提交中的 `VERSION` 与所选版本一致后才开始构建。等待时输入 `Q` 可取消，已写入的 `VERSION` 会保留。
- **本地试打包**：输入临时候选版本（如 `1.0.1-rc.1`），可用当前未提交的代码打包，不修改 `VERSION`。

菜单会在写入版本号前检查本项目的前端服务，构建脚本在 `npm ci` 前再次检查。发现占用时，可在原终端按 Ctrl+C 后输入 `R` 复查，也可输入 `Y` 关闭列出的 Vite 服务并继续。直接回车取消打包。无法确认属于本项目 Vite 的占用需要手动处理。

成功后自动打开 `release/`，窗口暂停以便查看结果。两种模式都不会覆盖同版本产物，也不会提交、上传或推送。也可以在仓库根目录直接运行构建脚本：

```powershell
pwsh -File packaging/release.ps1
```

正式发布要求 Git 工作树干净；本地验证候选可运行 `pwsh -File packaging/release.ps1 -AllowDirty`，清单会记录脏工作区状态。脚本使用 `npm ci`、运行测试并构建主 ZIP；Node-RED 不混入主包，随包仅携带宿主与安装脚本。脚本只生成本地产物，不上传或发布到 GitHub。

脚本运行前端测试/构建、Java 测试/打包、构建带 `public/logo.png` 图标的入口与卸载程序、下载并校验 Eclipse Temurin Java 21 JRE，并检查 JAR 内静态页面与版本元数据。脚本不会触发 Node-RED 构建。

验收通过后，从 `release/` **只上传以下两个文件**到 GitHub Release（以 v1.0.0 为例）：

- `ToolHelper_Web_v1.0.0.zip`：应用主包。
- `ToolHelper_Web_v1.0.0.zip.sha256`：对应主包的 SHA-256 校验文件。

外置 `ToolHelper_Web_v<版本>-manifest.json` 仅供本地核对和归档，不上传。Node-RED 组件资产（包括旧的 `*-NodeRED-assets` 目录）及其他构建产物也不上传。

用户数据默认位于 `%LOCALAPPDATA%\ToolHelper_Web`。主 ZIP 不预装 Node-RED、远程外挂或数据库外挂；后两者沿用应用内按需下载，Node-RED 仅在用户选择初始化/更新时由 ToolHelper 从 nodejs.org 与 npm 官方源获取最新版并部署到私有目录。
## 技术栈

| 项目 | 当前实现 |
| --- | --- |
| 前端框架 | Vue 3.5，单文件组件与 `<script setup>` |
| 路由 | Vue Router 4，HTML5 History 模式 |
| 构建工具 | Vite 7、`@vitejs/plugin-vue` 6 |
| 开发语言 | JavaScript，ES Modules |
| 全局状态 | Vue `reactive` + `provide/inject`，未引入 Pinia |
| 样式 | 原生 CSS、CSS 变量、Grid/Flex 和媒体查询 |
| 请求基础 | 原生 `fetch`、内存 session、业务错误码与请求标识 |
| 本机后端 | Java 21、Maven、Spring Boot 4.2.0 |
| 插件解压 | Apache Commons Compress 1.28.0，TAR.GZ / ZIP |
| 任务与存储 | 单任务互斥、JSON 元数据、切换记录；不依赖数据库 |
| 依赖管理 | npm，使用 `package-lock.json` 锁定依赖 |

前端未引入 UI 组件库。Node-RED 的独立 Node.js 宿主及依赖位于 `runtime-nodered/`，与 Vue 的依赖分开维护。

## 版本更新

点击左侧目录底部的“关于与更新”可进入 `/tools/version-update`，旁边显示当前版本。窄屏先点击左上角菜单按钮。

进入页面即可离线查看当前版本的随包说明，不会自动查询 GitHub。检查到新版后默认展示新版说明，可切回当前版本；同版本优先展示 GitHub 返回的完整说明。说明支持 Markdown 标题、段落、列表、粗体、行内代码和围栏代码块，不执行 HTML 或加载外部资源。

发版前请在 `src/config/release-notes/<版本号>.md` 维护本版变更（例如 `1.1.0.md`，不带 `v` 前缀），随前端一起构建。打包后才能确定的 ZIP 大小和 SHA-256 放在 GitHub Release 正文中。没有精确匹配的随包说明时会提示该版本未提供说明，不借用其他版本的内容。

点击“检查更新”查询项目 GitHub 正式版。发现更高版本后，先确认“下载并校验更新”，再确认“应用更新并重启”。应用前请结束工具任务、串口、MQTT 和 Node-RED 等活动会话。启动器验证新服务就绪后会重新打开版本页，显示更新结果。新服务未通过健康检查时尝试回滚，恢复状态无法确认时会提示保留备份并查看日志。

自动更新适用于由支持更新的启动器运行、安装清单可验证且目录可写的 Windows x64 ZIP 安装。已有的 `1.0.1` 发布包需首次手动升级到包含新启动器的完整 ZIP。开发环境可检查版本。开发构建读取根目录 `VERSION`，发布脚本使用实际打包版本，包括通过 `-Version` 指定的版本。

用户数据存放于 `%LOCALAPPDATA%\ToolHelper_Web`，文件替换范围由安装清单限定。更新任务和事务记录分别位于该目录下的 `data\app-update` 和 `state`，启动器日志为 `logs\launcher.log`。SHA-256 用于验证安装包完整性。

## 工具入口与实现状态

默认首页为工作台 `/`，展示工具搜索、常用工具与最近使用。各工具的原有地址可直接访问。

左侧目录按分类展开或折叠。按 Ctrl+B 可收起或展开菜单，窄屏改为抽屉。按 Ctrl+K 可按名称、分类或协议查找工具，用方向键选择、回车打开，Esc 关闭。macOS 可用 ⌘ 代替 Ctrl。

顶部固定“工具总览”，其他标签随访问打开，同一工具不会重复添加。关闭当前标签时优先切换到右侧标签，否则切换到左侧；取消离开则保留原标签。标签仅用于路由切换，不额外缓存页面或启动后台任务，刷新后只保留总览和当前页面。

工具页右上角和最近使用记录中的星标可加入或移出常用，也可在“管理常用”中批量修改。最近使用支持列表和网格视图。浏览器 localStorage 仅保存常用工具 ID 和最近 8 个工具的 ID、访问时间；旧记录无时间时显示“—”。禁用存储时仅本页有效。

| 工具 | 路由 | 当前实现 |
| --- | --- | --- |
| 远程外挂连接 | `/tools/remote` | Java 插件管理、真实状态与任务轮询、四协议参数传递；下载和更新跟随 electerm 官方最新正式版，安装后可直接提交带参连接 |
| 数据库外挂连接 | `/tools/database` | Java 管理 DBX 下载、启动、更新、删除、打开目录；MySQL/PostgreSQL 带参连接，密码显式选择本次传递 |
| 极早期接口验证 | `/tools/api` | Java 登录、固定接口串行验证、全量设备ID/MQTT主题查询、Cron自动检测、清空日志、当前表格xlsx/docx导出；不建立MQTT订阅连接 |
| 极早期协议模拟 | `/tools/early-modbus-mqtt` | 设备概览、模拟网关、寄存器与线圈编辑、报文预览与活动；Java 连接 MQTT 3.1.1 TCP Broker，多网关按绑定设备应答 FC 01/03/04；操作说明见 backend-java/README.md |
| 电表与 I/O 模拟 | `/tools/meter-io-mqtt` | 与极早期协议模拟共享网关列表和会话，超过 4 个网关时列表内滚动；两块电表可共用网关，I/O 独占网关，支持 FE 地址、FC01/02/05/0F、运行状态回读与按版本应用 |
| 获取设备 MAC 地址 | `/tools/mac` | Java 查询 Windows 本机 IPv4 邻居映射；JSON 台账编辑/保存、单行/批量通信、取消、复制、选择行列导出 xlsx/docx |
| Node-RED 可视化编排 | `/tools/nodered` | 独立 Node.js/Node-RED 环境、官方画布、原生导入/导出/部署/Debug、Java启停与更新快照；Windows x64，真实串口待验收 |
| Druid 漏洞检测 | `/tools/druid` | Java 固定13项只读规则、显式批量/取消、脱敏证据、可选单组Druid凭据验证、按目标/列导出xlsx/docx；不覆盖全部CVE |
| 环境检测 | `/tools/software-environment` | 通过共享 SSH 会话只读检查目录、版本、数据盘、命令、进程及端口。通过「现场准备」独立确认或设置 root 密码。 |
| 软件安装 | `/tools/software` | Java 双层 ZIP 检查、样本比对、模板参数和容量预览。按主机授权、执行计划及脚本摘要控制执行。 |
| 软件卸载 | `/tools/software-uninstall` | 查看主机快照，预览三种卸载模式和数据保护要求。仅允许核实双端回执的受管安装执行卸载。 |
| 安装验证 | `/tools/software-verify` | 只读复查进程及监听状态，业务可用性仍需独立验证。 |
| 操作记录 | `/tools/software-history` | 服务端最近 30 条检查及执行任务（内存）与本次页面操作日志。 |
| KylinOS 运维策略 | `/tools/kylin` | Java SSH/SFTP、主机指纹、七项策略检测、变更预览/确认/备份/恢复；用户提供补丁的扫描/上传安装/验证、微信扫码密钥激活与xlsx导出，真实写入验收待完成 |
| 基本串口调试 | `/tools/serial` | Java 本机串口枚举、参数与流控、文本/HEX收发、校验、定时发送和有界内存报文；真实设备未验收 |
| 极早期 Modbus 调试 | `/tools/modbus` | Java 模拟串口实现申弘/南瑞怡和扫描、读取、轮询及确认式南瑞复位；真实设备未验收 |
| 群 Ping | `/tools/ping` | Vue 目标解析与任务进度页；Java 本机服务解析 IPv4/CIDR/末段范围、调用系统 Ping、取消任务并导出 CSV/XLSX；无 ICMP 回复只标“无响应”，不等同于离线 |
| Cron 表达式 | `/tools/cron` | Java 校验与生成：Spring六段/五段兼容子集、模板、字段解释、IANA时区与夏令时、未来执行时间分页预览及复制；只计算，不创建调度任务 |
| SQL 语句生成与格式化 | `/tools/sql` | Java MySQL/PostgreSQL 五类结构化生成、受限保真格式化、UTF-8导入/复制/.sql下载；不连接或执行数据库 |
| AES 加密/解密 | `/tools/aes` | Java AES CBC/ECB/CTR/GCM加解密、编码与密钥校验、结果复制/下载、显式旧ToolHelper解密兼容 |

## 软件安装与卸载联调

- 点击「软件安装 → 选择安装包」，直接从电脑选择 ZIP（最大 2 GiB）。浏览器将文件传给本机 Java 服务，自动识别、校验、匹配。无需配置目录或手动导入清单。检查通过后点击「确认选择」，取消或检查失败不会替换原包。
- `PUT /api/v1/software/packages/upload` 沿用本机来源和会话校验，使用已知长度的二进制流。临时文件放在数据根目录 `software/incoming/`，内层数据库 ZIP 还需占用 Java 临时目录空间。检查结束后释放临时文件。服务端仅保留检查记录用于预览，不修改原文件、不传至远程站端。
- 服务端默认读取 `backend-java/src/main/resources/software/reference.json`。可将同格式文件放入数据根目录的 `software/catalogs/reference.json`，用独立核实的 `--toolhelper.software.catalog-sha256=摘要` 启动。配置后校验不通过将阻止服务启动。参考清单只登记样本，不提供脚本授权或签名发布。
- 「版本适配清单」可查看已登记版本和摘要，用「对比 JSON」在浏览器内预览正式参考清单的增删与变更。预览不会更新服务端清单或授予执行权限。
- 连接管理沿用 KylinOS 主机指纹和 SSH 会话。环境检测与安装验证只读取用户可见状态。打开「环境检测 → 现场准备」或「软件安装 → root 密码 → 修改」，选择「现场已完成」只记录人工确认。选择「本次设置 root 密码」会调用 `POST /api/v1/software/root-password/prepare`，检查主机并取得五分钟内一次有效的确认标识。核对目标和指纹，分别输入普通用户 sudo 密码与两次新密码，勾选确认后由 `POST /api/v1/software/root-password` 通过独立 SSH 终端执行 `sudo passwd root`。仅限明确授予 `root-password` 的独占主机、指纹和用户。未知提示、连接异常或缺少成功回执时需现场核对，不自动重试。切换连接会清除准备状态。
- 预览自动刷新主机检查。安装和卸载计划五分钟内一次有效。确认安装会重传原文件，Java 校验摘要后分块 SFTP 上传并校验远端摘要。上传与解压后，第 4 步「设置目录可执行权限」独立执行 `chmod +x -R /data/usershare/firestation`。范围包括新解压的普通文件，沿用脚本的 `umask 077`。脚本核对任务目录、设备号、inode、属主和挂载，拒绝链接与特殊文件，检查关键程序可执行后才生成配置并安装。卸载单独复核双端回执、服务注册和目标 IP。

### 执行边界和验收

原版已在指定麒麟独占测试机通过 YDY-2025060001 极早期基础安装和彻底卸载。新版改密与递归授权仅经过隔离测试，尚未在该机实测。开发机只为该目标部署了授权文件和脚本。页面不能自行授权，未开放自动重启。

- 运行时从数据根下读取 `software/deployment.json` 和 `software/adapters/station.sh`。发行方独立核定的前者 SHA-256 由启动配置 `toolhelper.software.approval-sha256` 固定。后者要求 LF 换行，内容摘要需匹配审核文件。审核文件字段为 `fingerprint`、`username`、`version`、`packageSha256`、`adapterSha256`、`operations`、`reserveMiB`。按授权登记操作（install、keep、backup、purge、root-password），余量必须大于零。配置缺失、摘要不符、目标不符或权限不足时不可继续。此机制是本机离线摘要固定，未实现签名发布系统。
- 通过 dedicatedHost 限定独占主机 IPv4 和端口 22。该主机的 allowAllInstallOptions 为 true 时开放两套系统及各自支持的配置，缺省时仅允许极早期基础安装。此机经确认允许厂商初始化工具短时使用应用口令参数。其他主机仍需 /proc 进程隔离。确认框中的 sudo 密码按次通过本机执行请求头 X-ToolHelper-Sudo 编码传入，经 SSH 标准输入交给 sudo，不保存。数据库直接使用 gs_initdb，兼容库链接仅在安装树内创建，EMQX 由站端接管。
- 安装成功后本机回执写入 `software/receipts/`，远端在安装目录外保存回执和系统文件摘要。历史安装没有这些凭据时拒绝接管。卸载前须手工退出桌面客户端。保留模式将整棵安装树迁至独立保留目录。备份模式在停服后创建冷备、比对摘要并解压到隔离目录逐项比较。保留或备份目录为 `/data/usershare/backup-任务标识`。文件比对不能证明数据库可以启动，备份模式需另行验证数据库恢复。独占测试机已开放三种受管卸载模式供手动测试，只有彻底卸载通过实机验收。
- 任务期间按阶段读取状态。取消只在安全边界生效，部分变更或 SSH 结果不明须检查现场，不自动回滚或重试。当前任务记录存在服务进程内，重启不恢复运行中的作业。
- 可用 `mvn -f backend-java/pom.xml test "-Dsoftware.sample=安装包绝对路径" "-Dtest=PackageInspectorTest,SoftwareHttpTest,StationDeploymentTest,RootPasswordSshTest"` 复核文档样本和本机 HTTP 契约。

## 环境要求

- Node.js：满足 `^20.19.0 || >=22.12.0`，与当前 Vite 及其 Vue 插件的要求一致。
- npm：用于安装依赖和执行项目脚本。
- 外挂功能另需 Java 21、Maven 3.9+、Windows x64；本机须能访问对应官方源（Node.js、npm、DBX/electerm GitHub Releases），DBX 还需可用的 WebView2 Runtime。

可先检查本机环境：

```bash
node --version
npm --version
```

## 快速开始

```bash
git clone https://github.com/duanhairungmail/ToolHelper_Web.git
cd ToolHelper_Web
npm ci
npm run dev
```

浏览器访问 `http://127.0.0.1:5173`，根路径打开工作台。另开终端在项目根目录启动 Java：

```powershell
mvn -f backend-java/pom.xml spring-boot:run
```

默认 API 为 `127.0.0.1:18081`，Vite 将 `/api` 代理到该服务；未启动 Java 时远程页面明确显示“本机服务不可用”。端口被占用时启动失败，不自动换端口。

升级 Java 功能后，需要启动新 Java 后端（已有实例则先重启），才能加载新增 API；仅刷新前端不能更新运行中的 Java 代码。远程和数据库页面先选择协议或数据库类型，展开表单后填写连接参数。MySQL 默认端口 `3306`，PostgreSQL 为 `5432`。未安装时可先填写普通参数，再从插件管理区下载。点击“外挂连接”提交参数，“启动外挂”仅打开客户端。

密码默认不传，DBX 可能继续要求认证。勾选“本次传递密码”后，密码随本次连接发给 DBX，发起时清空表单，不自动重试、不写入浏览器存储。**密码会进入 DBX 进程命令行，本机有权限的程序可能读取，URI 编码不是加密。** 不接受该限制时，请在 DBX 中完成认证。

下载和更新 DBX 都使用 [GitHub 官方最新正式版](https://github.com/t8y2/dbx/releases/latest)的 Windows x64 便携 ZIP。通过官方 SHA-256 和包内结构校验后才安装；最新版缺包或校验失败会提示原因。安装后界面同时显示发行标签和包内版本。更新或删除前需要退出 DBX，完整 `data`（包括存在时的密钥文件）会保留。未来版本的带参连接仍需单独核对。

插件、下载暂存、任务和日志默认保存在本项目的 `.runtime/local-data/`，日志为 `.runtime/local-data/logs/service.log`。VS Code 和 Maven 启动使用项目根目录作为工作目录；JAR 命令也需在项目根目录执行。

外挂版本检查及下载默认跟随本机系统代理规则：有适用的 HTTP 代理时使用代理，没有适用代理时直连，不要求用户安装代理软件。控制台和服务日志中的 `mode=HTTP_PROXY` / `mode=DIRECT` 表示实际选择的路由；代理软件自身的规则由该软件处理。配置与限制见 [下载网络策略](backend-java/README.md#下载网络策略)。

已有本地项目时，直接在项目根目录执行 `npm ci` 和 `npm run dev`。有意调整依赖后，应同步提交更新后的 `package.json` 与 `package-lock.json`。

### 阶段15：Node-RED 可视化编排

重启 Java 后打开 `/tools/nodered`，点击“初始化并打开工作台”。本机已准备独立组件时，Java会完成校验、安装、启动和编辑器接入；已有环境则显示“打开工作台”。用户无需另装 Node.js/npm 或设置第二套编辑器密码。首次安装若提示 `NODERED_BUILD_REQUIRED`，开发者先按 [独立组件构建说明](runtime-nodered/README.md) 准备本项目产物。

主界面保留官方节点栏、画布和侧栏，上方提供导入、导出、Debug及三种原生部署范围。导入后先检查节点，再部署；原生“导入到当前流程”可能需要点击画布放置节点。部署成功表示引擎接受流程，设备连接结果在节点状态及 Debug 中查看。

“设置”中管理引擎启停、版本、npm 官方 Node-RED 更新、数据目录和日志。更新需先停止，保存完整快照后切换程序，并保持停止；移除环境保留流程与凭据。刷新、切换页面或关闭浏览器不停止已部署流程；正常关闭 Java 会尝试正常停机。编辑器会话过期后可重新连接，不自动重放部署。

程序默认在 `.runtime/local-data/plugins/nodered/current/`，数据在 `.runtime/local-data/nodered/user-data/`，密钥和完整快照分别在其同级 `managed/`、`snapshots/`。普通 JSON 导出不包含完整凭据备份。HTTP In 仅监听回环地址，调用 `/http/...` 时需携带独立 `X-ToolHelper-Flow-Key`，可在高级设置查看。Function、Exec等节点使用本机进程权限，仅运行可信流程。

用户选择初始化/更新时，ToolHelper 查询 npm 官方 `node-red` 包的 `latest` 正式版本，并在本机私有暂存目录安装；Node.js 22.23.5 从 nodejs.org 下载并按固定 SHA-256 校验。安装完成后构建本地候选 ZIP，经现有安全解压、快照与事务切换流程部署，不依赖 ToolHelper GitHub Release 附件。独立宿主、版本清单、构建与验收说明见 [runtime-nodered/README.md](runtime-nodered/README.md)。

### 阶段12：SQL 语句生成与格式化

访问 `/tools/sql`，在“SQL 生成”和“SQL 格式化”之间切换。页面参数区与代码区均采用浅色背景，生成页左侧填写参数、右侧预览；格式化页左侧输入、右侧输出，窄屏上下排列。代码区提供行号与辅助着色，大结果以纯文本显示；复制和下载均使用服务返回的原始SQL。五类表单分别保留模块内存草稿，刷新清空，不保存 SQL 历史。原设计 demo 已移除。

- MySQL / PostgreSQL 支持 SELECT、单行 INSERT、带 WHERE 的 UPDATE / DELETE、受控 CREATE TABLE。值明确区分字符串、数值、布尔和 NULL；数值按字符串传输，保留大整数和精确小数。空字符串不自动转换 NULL。
- MySQL 转义选项须与目标库 `sql_mode` 一致；PostgreSQL 生成字符串使用 `E'...'`。名称按原样引用，不自动转换大小写；LIKE 区分普通文本“包含”与原始通配模式。UPDATE / DELETE 不提供无 WHERE 生成选项。
- 格式化支持关键字大/小写、2/4 空格缩进；按原 token 回放字符串、名称与注释，结构变化时明确拒绝。首版不支持存储过程、客户端命令、模板/参数占位符、hint/可执行注释及 MySQL 双引号语法；部分合法 SQL 因引擎规范化也会被拒绝。
- 支持 UTF-8 `.sql` 导入、复制、下载，以及生成结果送入格式化。原文最多256 KiB、50条语句、50000 token、64层括号，输出最多1 MiB；工作线程2、等待队列4、响应预算3秒。超时不返回迟到结果，不保证强制结束解析。

后端锁定 `com.alibaba:druid:1.2.28`，仅使用 SQL 文本解析与排版，未启用连接池或监控；Apache 2.0 许可及来源保留在后端 `META-INF`。工具不校验数据库表结构，也不保证任意数据库版本的执行兼容性。接口、边界和配置见 [Java 文档阶段12](backend-java/README.md#15-阶段12sql-语句生成与格式化)。

### 阶段7：KylinOS密钥激活

沿用 `/tools/kylin` 的 SSH 指纹和 sudo 临时缓存。点击“激活检测”，显示检查对象、结果、说明、服务序列号、激活密钥、主机SN码；未激活展示试用期到期时间，已激活展示技术服务到期时间。序列号从 `/etc/.kyinfo` 的 KEY/key 读取，激活密钥仅来自当前页面记录，无记录显示“无”。主机SN由目标系统在激活时自动绑定，不要求手工填写。

“密钥激活”先检测目标，明确未激活才开放流程。填写变电站名称、服务序列号和原始激活密钥后，确认启动 `sudo kylin-system-verify`。主机SN由目标系统自动绑定，不需要填写。序列号预填检测所得KEY；输入不同时提示差异，用户明确确认后继续。Java通过固定PTY命令接收目标 `qrencode` 的XPM像素并转换PNG供Web展示，不重建注册信息。用户用手机微信扫码、输入原始密钥、取得生成的激活码，再在同一弹窗提交；等待最长10分钟，期间保持原进程。原始密钥不会代替激活码发送给目标。

旧版命令直接使用内置序列号、不单独提示输入序列号；只有它与填写值一致才能提交激活码，否则停止并提示人工核对。已激活目标禁止再次激活；续期及取消激活仍需手动操作。提交只允许一次，响应丢失查询原任务，失败不自动重试。取消或断线不能撤销已发生的许可变更。命令返回已核实成功标记、退出0且重新检测已激活，才显示成功。

检测后可点击“导出激活信息”补录并生成 `.xlsx`，固定五列：变电站名称、服务序列号、激活密钥、激活码、主机SN码。结果表中的密钥默认掩码显示，可手动显示；导出包含明文密钥和激活码，导出前再次确认。主机SN列说明由目标系统自动绑定，不要求填写。当前连接只保留单条页面记录，断开、更换连接或离开页面清除，不保存历史台账。

阶段7已完成隔离SSH交互和接口测试；正式页面的激活资料与导出表单已检查，二维码步骤及激活码提交的浏览器验收尚待完成。真实注册二维码的微信扫描与许可激活仍待验证。目标命令脚本与qrencode XPM格式已只读核对，不能据此宣称真实激活已验收。技术边界及测试记录见 [Java文档第12节](backend-java/README.md#12-阶段7kylinos密钥激活)。

### 阶段6：KylinOS运维策略

打开 `/tools/kylin`，点击“连接管理”填写 SSH 目标，先探测并通过可信渠道核对主机指纹，再显式信任和连接。Java使用Apache MINA SSHD 2.20.1（用户已批准）直接连接，不加载本机私钥，也不复用外挂代理或其他工具登录态。SSH密码提交后清空；非root操作首次输入sudo密码，验证后在当前页面及SSH连接内临时复用，密码通过stdin传递，不进入shell命令或持久存储。

左侧按状态筛选策略，右侧默认打开“日志优化”。参数区并排显示表单默认值和拟修改值；Java 的检查结果提供文件和服务状态，没有逐项返回主机参数。切换策略时分别保留输入草稿与最近检查结果；更换连接后清空。使用“检查结果”“变更与备份”“操作记录”查看详情。“还原输入”只重置当前策略的表单，恢复主机配置需单独预览并确认。

sudo默认验证当前SSH登录用户的密码，通常不是root密码。例如以`jzq`连接时，首次操作填写`jzq`的sudo密码；验证成功后，后续扫描与部署自动复用，免密sudo可留空。密码仅在当前页面内存中保留，15分钟未成功扫描或生成计划、断开/更换连接、sudo认证失败、刷新或离开页面后清除，也可点击“清除已记住密码”。未提供密码、认证失败、授权不足或要求交互终端会分别提示具体错误。2026-11-25已在指定Kylin测试机验证sudo提权及五组文件/服务状态读取；尚未据此确认真实部署、卸载或服务启停验收通过。

- 七项功能：系统激活只读检测；定时重启默认带临时LightDM自动登录；日志保留策略部署/立即清理；x11vnc部署/启停；openGauss配置替换/reload；组件补丁扫描/修复/验证；14类系统优化。激活校验、更新、审计、LVM及会话自启动均可勾选优化，执行前展示影响并确认；会话项同时禁用入口并结束固定残留进程。
- 所有策略变更先生成具体计划，核对文件内容、权限、服务动作和影响后确认执行。计划5分钟内一次有效，执行前复查状态；断线、超时或部分失败不自动重试。恢复也需要预览和确认，目标被外部修改时拒绝覆盖。
- 正式页面采用主机状态栏、连接管理弹窗、功能导航和操作工作区；窄屏导航横向滚动。工作区保留扫描、部署、卸载、验证，VNC另有启动/停止，日志另有立即清理；检查结果、任务状态、历史备份和当前会话操作记录集中展示。点击变更按钮自动准备确认弹窗，详情可展开，无需选择操作下拉框或手动生成预览。sudo密码在当前连接内临时复用；取消计划不清除已验证的连接凭据，部署仍须明确确认，不持久化密码。
- 卸载恢复到本工具首次变更前的状态，保留原有配置；后端按文件/服务追溯最初备份及最新回执，重复部署不会只退回上一版本。无变更记录、回执缺失或外部修改冲突时拒绝猜测卸载。系统优化对应“恢复优化”；高级入口仍可选择指定历史备份。
- 定时重启部署不会立即重启，cron按目标时区运行。触发时写入独立LightDM临时配置，新启动后等待指定用户X11会话、最多60秒后清理；真实自动登录时序尚待验收。清理服务故障可能残留配置，页面明确提示。
- 日志立即清理不安装定时计划；先统计固定范围数量/容量，不截断活跃日志，已删除内容不能恢复。VNC默认127.0.0.1，需明确填写LAN地址才改变监听，不自动开放防火墙。旧x86_64资产已固定摘要，目标运行依赖仍要检查，没有aarch64版。
- openGauss 使用用户提供的模板限制监听地址和来源 CIDR、移除 trust，其他模板参数也会整体替换，部署前请核对全文。仅适配 openGauss 6.0.1 和固定数据目录。部署后，仅调整授权来源可点“重新加载配置”。调整监听 IPv4 后，在维护窗口点“重启数据库服务”，核对主机和中断影响后再确认。重启读取服务器已保存的配置，现有连接将断开。
- 漏洞检测支持“扫描 → 修复确认 → 上传安装 → 验证”。内置用户提供的`kylin-offline-upgrade_1.0.0.33-0k1.11_amd64.deb`，仅升级Kylin V10 amd64上健康、未hold且低于此版本的已安装组件。上传后核对SHA256、包元数据及dpkg预检；安装保留现有conffile，不自动安装依赖或重启系统。包维护脚本会启用并重启离线升级服务，请安排维护窗口。验证复查版本、包配置/审计和服务运行/自启；按提供的补丁版本判定，尚无独立厂商公告/CVE映射。软件包升级不提供一键回滚。

本机信任/备份索引位于项目数据根的`kylin/`，远程原文件备份位于`/var/lib/toolhelper/operations/<备份ID>/`。恢复不撤销已发生的重启、删除日志或进程内存变化。

2026-12-04 正式工作台移植验证：前端全量127项通过，生产构建通过。浏览器使用正式源码连接本机隔离模拟接口，检查了指纹与连接入口、断开后重新显示连接表单、sudo状态、部署预览/取消与模拟任务完成、VNC口令长度限制、只读优化项、历史备份恢复预览、补丁结果、激活与导出表单及桌面/窄屏布局，控制台无错误或警告。本轮未连接真实SSH目标或执行真实部署；模拟二维码与激活码回填的浏览器验收尚待授权。

2026-11-25最新增量验证：Java定向回归54项、前端53项通过，生产构建及JAR打包成功。SSH/SFTP隔离测试覆盖实际补丁字节上传、安装预检失败中止、一次性确认、版本未变化及服务异常不能判成功。授权目标只读检查显示当前版本`1.0.0.33-0k1.9`、包审计正常、服务运行且自启，低于提供的补丁；本轮未向真机上传或安装。真实systemd/LightDM/openGauss配置生效及远程写策略仍待验收。Windows NIO2夹具关闭时仍可见异步`Executor has been shut down`，测试断言及进程退出正常，不能据此认定长期连接稳定性已验收。详见 [Java文档第11节](backend-java/README.md#11-阶段6kylinos运维策略)。

### 阶段 5：Druid 监控暴露与访问控制检测

打开 `/tools/druid`，点击“开始检测”，填写完整的监控根 URL 或 `index.html`；支持应用上下文、自定义监控根、HTTP/HTTPS 和 IPv4/DNS。批量模式每行一个 URL，最多 100 个，不展开网段、端口范围或自动猜测目录。检测对象为 Alibaba Druid 数据库连接池的监控端点。

左侧切换任务记录和检测目标，右侧按复核优先级展示脱敏结果，支持按结论筛选、搜索名称或路径、展开判定依据和查看整改建议。勾选目标用于导出，可选择全部或已选目标、报告列与脱敏详情。窄屏使用下拉框切换目标。正式页面使用 Java API，不依赖 Demo 数据。

2026-12-04 蓝白主题正式移植验证：前端全量 130 项通过，删除 Demo 后生产构建通过。浏览器使用正式构建连接本机隔离模拟接口，检查了 Druid 历史任务、404/超时/业务登录拦截结论、端点证据、凭据表单、导出选项、26 个目标分页及停止操作，以及 KylinOS 功能导航、连接管理、激活结果和导出表单；桌面与窄屏布局通过，控制台无错误或警告。本轮未连接真实扫描目标或 SSH，未执行真实部署或激活；报告导出参数及下载调用由前端测试覆盖，未重新验收 Office 排版。Druid Demo 源码 `demos/druid-workbench` 和独立产物 `.runtime/druid-workbench-demo-dist` 已删除，正式页面不依赖这两个目录。

- 默认匿名，只请求固定的 13 个只读端点；HTML 页面可访问不等于数据泄露，JSON 需匹配已适配结构及字段。页面显示识别、访问、规则风险和执行进度，失败或未知不会显示为安全。
- 对照业主表格中的 `Alibaba druid index.html未授权` 类型复测用户填写的服务。页面、逐端点详情和报告统一显示复测结论：仍存在匿名监控接口/页面暴露、本次匿名访问已拦截、路径未发现或无法判断。任一暴露优先报告；全部13项明确拦截才判本次未复现，部分超时、未知或未执行不得当作已修复。
- 可选单目标、单组 Druid 独立凭据验证，先跑匿名基线，再验证已识别的登录机制；不使用口令字典、不复用阶段 3 的业务 Token。密码提交后清空，不保存或自动重放；HTTP 明文传输需当次确认。
- Java 默认直连，不沿用插件下载代理；保留 TLS 校验和同源受限跳转。默认最多 4 个不同 origin 并发、同 origin 串行，请求 5 秒/目标 30 秒，每目标最多 16 次请求、响应体最多 1 MiB。
- 支持停止、进度、详情、复制整改建议、选择目标/列导出 `.xlsx` / `.docx`，可附脱敏端点详情。清空只影响本模块已结束结果，不调用目标重置。结果仅内存保留 30 分钟/最多 20 个任务，Java 重启清空且不自动重发。
- 业务登录后的访问能力与匿名暴露是不同结论。已适配的业务 402 拦截会单独标注，普通 402 仍保留 HTTP 异常；不会把业务网关拦截误写为 Druid 自身鉴权通过。

2026-11-25 验证：前端 39 项通过，Vue 构建通过。后端在402判定修正前全量111项无失败（2项可选外挂实包跳过）；修正后最新全量112项为109通过、1错误、2跳过，错误来自原有electerm恢复测试中的Windows目录移动 `AccessDeniedException`，未改动该模块。授权目标的全部13个端点均被业务平台登录拦截，本轮未发送目标凭据、未复现匿名数据暴露；不能据此宣称目标整体安全。报告已通过 ZIP/XML 和 openpyxl/python-docx 内容读回；当前环境缺少 LibreOffice，Office 实际排版仍待验收。最终定向回归、打包、接口及限制见 [Java 文档第10节](backend-java/README.md#10-阶段5druid-监控暴露与访问控制检测)。

复测结论补充验证：Java 32项定向回归、前端39项、生产构建和JAR打包通过。2026-11-25再次通过本功能检查授权服务，13/13项HTTP402且匹配业务登录拦截签名，汇总为 `BLOCKED`，页面和两类报告一致；本次匿名检查未复现历史未授权暴露，不将结论扩大为系统整体安全。使用更新功能前需重启Java服务。

### 阶段 4：设备 MAC 地址与台账

打开 `/tools/mac`，点击“新增设备”并填写 IPv4，再点击行内“通信”或“全部通信”。Java 和浏览器应位于用户本机，Windows 需具备 Windows PowerShell 和 NetTCPIP 查询命令。无须安装 Access/ACE 或 JNA。

- 根据实际出站路由和接口查询完整 IP 的邻居映射，经过网关的跨网段目标明确提示不可用，不填入网关 MAC。支持本机接口地址；不支持主机名、IPv6、IP 范围和网段扫描。
- 一次一个批次，最多 1000 行、4 个不同 IP 并发、单目标截止时间 10 秒；相同 IP 合并查询，空 IP 跳过，错误保留在对应行。支持停止并清理实际子进程。
- 区分已观察映射、缓存映射与查询失败。缓存或历史值不能证明设备当前在线；代理 ARP 返回的地址也不保证属于目标物理网卡。
- 点击概览数字筛选台账，点击分布方格定位设备。所有 IP 地址有效且前三段相同时，方格显示尾号，否则使用台账序号。点击设备行查看详情、编辑或删除，窄屏下详情在弹窗中显示。
- 台账支持搜索和站点、状态筛选，每页 50 条。表头勾选当前页，选择跨页保留。“全部通信”和导出“全部设备”均包含筛选范围外的记录。
- 重新加载的观察值标为历史记录。重查一台设备不清除其他行的结果。运行日志展示每次查询的统计，清空日志保留台账。
- 新增、编辑、删除及查询只更新内存草稿，点击“保存台账”才写入 `.runtime/local-data/device-mac/records.json`。保存使用版本校验，冲突不覆盖。查询时禁用编辑、保存和导出，切换工具保留草稿。刷新或关闭浏览器会丢弃未保存草稿。
- 复制 MAC/整行，按全部或所选行导出 `.xlsx` / `.docx`，可选择列，序号必选。MAC 与长序列号按文本导出。服务重启保留已保存台账、清空内存任务，不自动重发查询。

配置、接口、限制与实际设备验收记录详见 [Java 本机服务文档](backend-java/README.md#9-阶段4设备-mac-查询与台账)。

### 阶段 3：极早期接口验证

`/tools/api` 提供“验证结果”“设备 ID”“MQTT 主题”“站点信息管理”“网关管理”“设备管理”“报警信号与I/O”“系统设置”八个同级标签。后五项共用接口验证的站端登录和连接 ID。连接原版站端可选 AES-CBC 和“站端表单”。切换账号或目标后重新读取数据。

当前站点支持读取及修改站点名称与 MQTT 凭据。网关与极早期 A/B 型设备支持新增、修改、删除；先解除仍在使用的网关和输出口关联。I/O 页按实际通道保存报警阈值与设备集合；系统设置可分别修改当前账号复位验证码、采集任务 Quartz Cron、告警参考阈值。每次保存前确认目标，提交后重新查询目标对象。站端超时或回读不一致时先重新读取，避免重复写入。

打开 `/tools/api`，点击“登录目标”，填写主机、端口及本次凭据。登录后点击标题旁的连接地址可退出或更换目标。凭据支持明文或旧版 AES-256-CBC，登录格式可选 POST JSON 或旧版查询参数，不会在失败后自动切换。默认 HTTPS，只有明确确认可信网络后才允许 HTTP，固定 AES 不能保护 HTTP 链路。

- 开始验证：默认 13 个 GET，三个复位/写入 POST 默认不选、手动执行前二次确认，自动检测始终禁止 POST。HTTP 200 不等于业务成功，页面区分业务码成功与业务未确认。
- 验证结果：点击概览数字筛选状态，点击耗时柱或表格行查看接口详情。未执行的接口单独统计，不计入平均耗时。
- 获取设备 ID / MQTT 主题：切到相应标签页，点击获取按钮读取全部分页，支持搜索和复制 ID 或主题。MQTT 主题查询不连接 MQTT broker。后端默认每页读取 100 条，上限 1000 页/100000 条，异常或超限不发布部分结果。
- 自动检测：5/6 字段 Cron，拒绝年份字段；Java 串行执行，上一轮未结束则跳过触发点，保留最近 10 个完成轮次统计。离开页面继续，Java 重启停止；Token 失效后停止并要求手动登录。
- 运行日志：点击清空按钮只清日志，保留表格和任务。表格每页显示 50 条，导出为 `.xlsx` 或 `.docx` 时包含当前标签页的全部记录，包括筛选范围外的数据。

目标 Token 只存在 Java 内存，页面不显示 Token，密码提交后立即清空且不用于自动续登。同一 Java 进程一次只支持一个目标，换目标/失败登录/登出清除旧结果；刷新页面可接续当前任务。Java 访问验证目标时直连，外挂下载仍按原系统代理策略执行。

2026-11-24 阶段 3 验证：前端 **26 项通过**；Java **87 项中 86 项通过、1 项 electerm 可选实包测试跳过**，DBX 可选实包测试已运行；Vue 构建与 Java 打包通过。通过获授权的 HTTP 8088 目标实测登录、4 条设备/主题、13 个 GET（5 项已识别业务码成功，8 项仅确认 HTTP 成功），以及六类导出；浏览器确认 Excel 下载、清空只清日志与接口选择。未调用真实复位/写入 POST，真实 Token 到期和长期调度仍待验收；Office 排版尚未完成视觉验收。详细契约见 [Java 文档第 8 节](backend-java/README.md#8-阶段-3极早期接口验证)。

### 可用脚本

| 命令 | 用途 |
| --- | --- |
| `npm run dev` | 启动 Vite 开发服务 |
| `npm run build` | 执行生产构建，输出到 `dist/` |
| `npm run preview` | 本地预览已有的生产构建产物 |
| `npm test` | 使用 Node 内建 test runner 验证插件、接口验证、MAC及Druid的请求、任务、密码、选择与清空行为 |

开发及预览服务均监听 `127.0.0.1:5173`。API 代理额外检查客户端 loopback 地址；不要向局域网或公网暴露本机进程管理接口。Vite 已排除后端、缓存和运行数据目录的文件监视，避免 Windows 切换安装目录时被占用。

已添加前端请求/状态测试及后端业务/HTTP 测试，未新增 lint 或类型检查工具。自动化测试通过不等于远程认证、GUI 或实际服务已验收。

2026-11-23 阶段 2 验证：前端 17 项通过；后端 66 项中 65 项通过、1 项 electerm 可选实包验收跳过，本次 DBX 实包验收已运行；Vue 构建和 Java 可执行 JAR 打包通过。真实数据库验证使用项目内的独立测试实例，没有修改用户原有业务数据库。TLS 握手、真实跨发行版数据迁移、缺失 WebView2 等场景仍待验收。

## 项目结构

```text
ToolHelper_Web/
├── backend-java/                     # electerm / DBX / 接口验证 / MAC / Druid Java 本机服务
│   ├── pom.xml
│   └── src/{main,test}/
├── public/
│   ├── favicon.ico
│   └── logo.png
├── src/
│   ├── assets/
│   │   ├── logo.png
│   │   └── styles/main.css            # 当前应用实际加载的全局样式
│   ├── components/
│   │   ├── AppHeader.vue              # 当前工具标题、描述与顶部操作
│   │   ├── AppNavigation.vue          # 顶部标签与菜单快捷键
│   │   ├── AppSidebar.vue             # 左侧分组目录与移动端抽屉
│   │   ├── ToolDialog.vue             # 搜索、管理常用与快捷键说明
│   │   ├── AppStatusBar.vue           # 全局状态提示
│   │   ├── BasePanel.vue              # 公共内容面板
│   │   ├── DatabaseTool.vue           # DBX 数据库连接入口
│   │   ├── ConnectionWorkbench.vue    # 协议选型、参数表单、插件管理与日志
│   │   ├── DruidScanTool.vue          # Druid 检测、进度、详情与报告导出
│   │   ├── LogDrawer.vue              # 公共日志抽屉
│   │   ├── RemoteTool.vue             # 真实远程外挂管理与连接表单
│   │   ├── SqlTool.vue                # SQL生成/格式化双页签与输入输出
│   │   └── ToolContent.vue            # 各工具的内容分支与交互逻辑
│   ├── composables/useLogDrawer.js    # 日志与抽屉状态复用
│   ├── composables/useManagedPlugin.js # 两个插件共用状态、任务接续与轮询
│   ├── composables/useRemotePlugin.js  # electerm 页面适配
│   ├── composables/useDatabasePlugin.js # DBX 页面适配
│   ├── composables/useDatabaseConnection.js # 连接字段与本次密码生命周期
│   ├── composables/useSql.js          # SQL内存草稿、请求取消与结果失效
│   ├── api/pluginClient.js            # 共用受控 API 与内存 session
│   ├── api/{remotePlugin,databasePlugin}.js # 固定插件 API 入口
│   ├── api/sql.js                     # SQL本机会话与文本处理API
│   ├── config/tools.js                # 工具定义与分组
│   ├── layouts/AppLayout.vue          # 工作台布局
│   ├── router/index.js                # 根据工具配置生成路由
│   ├── stores/app.js                  # 状态栏消息
│   ├── stores/navigation.js           # 导航数据、常用与最近使用
│   ├── views/HomeView.vue             # 工作台首页
│   ├── utils/
│   │   ├── format.js                  # SQL 字符串转义、时间格式化辅助函数
│   │   └── request.js                 # 基础 JSON 请求封装
│   ├── views/ToolView.vue             # 根据路由装配工具页面
│   ├── App.vue                       # 根路由出口
│   ├── main.js                       # 应用初始化
│   └── style.css                     # 旧版 iframe 容器样式，当前未引用
├── .env                              # 公共基础配置
├── .env.production                   # 公共生产配置
├── .gitignore
├── index.html                        # Vite HTML 入口
├── LICENSE
├── package.json
├── package-lock.json
├── tests/                            # Node 内建测试，无额外前端测试依赖
├── README.md
├── server.mjs                        # 遗留静态服务，默认 HTML 入口当前缺失
└── vite.config.js
```

`node_modules/`、`dist/`、`backend-java/target/`、`.m2-cache/`、`.runtime/`、日志和 `*.local` 文件已由 `.gitignore` 排除。真实用户数据、官方插件包和临时测试数据不应提交到 Git。

## 架构与开发入口

### 页面组织

`src/config/tools.js` 是工具名称、分组、关键词和页面文案的统一来源，路由、工作台与左侧目录都会读取它。

```text
tools.js ──→ router/index.js ──→ HomeView.vue / ToolView.vue
         └─→ stores/navigation.js ──→ AppSidebar.vue / AppNavigation.vue / HomeView.vue / ToolDialog.vue
```

所有工具路由当前共用 `ToolView.vue`，由路由的 `meta.tool` 确定当前工具，版本更新页使用 `VersionUpdateView.vue`，其他工具通过 `toolId` 选择 `ToolContent.vue` 中对应的内容分支。

### 状态与公共能力

- `stores/app.js`：通过 `reactive` 定义共享状态，由入口注入；组件使用 `useAppStore()` 获取。当前管理状态栏消息。
- `ToolContent.vue`：按工具ID装配独立组件，仍保留部分未接入服务的演示分支。
- `RemoteTool.vue` / `DatabaseTool.vue`：分别通过插件 composable 和 API 模块接入 Java；共用 `useManagedPlugin.js` 与 `api/pluginClient.js`。其他已实现工具使用各自组件、composable 与 API 模块。
- `SqlTool.vue` → `useSql.js` / `api/sql.js` → Java `SqlController` / `sql` 包：生成和格式化均由本机服务完成，不访问数据库；页面修改输入会使旧结果失效。
- Java 的 `plugin/common` 复用官方传输、安装事务、进程基础操作与管理流程；`plugin/electerm`、`plugin/dbx` 分别限定包结构和连接参数。两个插件共用数据根锁和任务互斥，发行缓存与资产选择隔离，同域名限流冷却共享。
- `useLogDrawer.js`：管理日志数组、展开状态、追加与清空操作；`LogDrawer.vue` 负责展示。
- `utils/request.js`：处理 JSON、超时和业务错误，保留错误码及请求标识；副作用请求失败不会自动重放。
- `assets/styles/main.css`：统一定义主题变量、布局、表单、面板、弹窗与响应式样式。

### 新增或完善工具

1. 在 `src/config/tools.js` 中维护工具配置；新增配置后会同步生成路由、分类菜单和工作台入口。
2. 在 `ToolContent.vue` 对应分支实现页面与交互，避免把演示状态提示当作实际业务结果。
3. 通用界面和可复用状态逻辑分别放入现有 `components/` 与 `composables/` 层。
4. 接入实际服务时，明确接口、错误处理及运行环境，再接入请求封装或所需的本地服务。
5. 执行生产构建并验证受影响工具，同时更新本 README 中的实现状态。

## 环境配置

当前 `.env` 与 `.env.production` 仅声明 `VITE_APP_TITLE`，源码尚未读取该变量；浏览器标签标题目前由 `index.html` 的 `<title>` 定义。

Vite 的 `VITE_` 前缀变量可进入前端产物，不应用于保存密码、令牌或私钥。本地专用配置可使用已被忽略的 `*.local` 文件，但不要将敏感值暴露为前端变量。

## 构建与部署

```bash
npm run build
npm run preview
```

仅预览界面时可使用 `npm run preview`。外挂功能推荐将前端构建产物打入 Java JAR，在本机同源访问：

```powershell
npm run build
mvn -f backend-java/pom.xml clean package
java -jar backend-java/target/toolhelper-local-service-0.1.0.jar
```

随后访问 `http://127.0.0.1:18081`。Maven 在资源阶段复制已有 `dist/`；修改前端后必须重新构建前端并打包 Java。需要单独托管前端时，静态页面仍须通过本机服务及受控代理调用 API，不能把本机能力直接部署成公网服务。

Windows 下重新打包前，先退出正在运行该目标 JAR 的 Java 实例，避免文件占用；不要结束其他 Java 进程。运行与构建需同时进行时，可从 JAR 副本启动隔离验收服务。

路由使用 HTML5 History 模式，服务器需要在直接访问 `/tools/remote` 等前端路由时回退到 `index.html`。例如，在静态站点根目录指向 `dist/` 的 Nginx 站点中，可配置：

```nginx
location / {
    try_files $uri $uri/ /index.html;
}
```

当前 Vite 未配置子路径部署的 `base`，路由也未指定子路径基址。如果部署在 `/ToolHelper_Web/` 等子路径，需要同时调整资源基址、路由基址及服务器回退规则。

### 遗留静态服务

`server.mjs` 是独立的遗留静态服务，仅提供 `public/` 中的文件，不提供业务 API，也不用于托管 Vue 的 `dist/` 构建产物。当前 npm 脚本均不依赖它，Vue 应用也不会通过 iframe 加载旧版页面。

该服务的根路径仍指向 `toolhelper-interface-demo.html`，但当前 `public/` 中已无此文件，因此直接启动它并访问根路径会返回 404。运行当前项目请使用上文的 `npm run dev` 或 `npm run build` 后的 `npm run preview`。

## 许可证

本项目采用 Apache License 2.0，详见 [LICENSE](LICENSE)。
