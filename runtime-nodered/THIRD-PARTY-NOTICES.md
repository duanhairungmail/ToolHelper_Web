# 独立编排环境组件与许可

本组件由ToolHelper_Web独立构建，不使用原ToolHelper便携包或旧发布仓库。

| 直接组件 | 固定版本 | 许可 | 发布来源 |
| --- | --- | --- | --- |
| Node.js | 22.23.5 | MIT（及其随附第三方声明） | nodejs.org官方发行 |
| Node-RED | 5.0.10 | Apache-2.0 | npm: node-red |
| Express | 4.22.3 | MIT | npm: express |
| 串口节点 | 2.0.3 | Apache-2.0 | npm: node-red-node-serialport |
| Modbus节点 | 5.62.1 | BSD-3-Clause | npm: node-red-contrib-modbus |

精确传递依赖、来源与integrity以package-lock.json为准。Modbus传递依赖
`@openp4nr/modbus-serial`使用该发布者的Cloudsmith来源，已取得用户确认。
串口使用随包发布的原生N-API绑定；构建必须验证实际加载，不能仅以npm安装成功判定兼容。

构建产物保留Node的LICENSE及所有依赖原始LICENSE/NOTICE文件，并生成COMPONENTS.json。
本清单不能替代各组件及传递依赖各自的许可条件。发布时应一并分发这些文件。

最终运行只需要随附的Node，不执行npm或在线安装节点。开发构建使用官方Node22配套npm，
通过`npm ci --ignore-scripts`复现lockfile，不运行任意第三方安装脚本。
