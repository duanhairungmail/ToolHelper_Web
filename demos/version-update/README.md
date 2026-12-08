# 版本更新 Demo

独立的前端预览。侧栏底部展示当前版本，点击可回到版本更新页。初始版本读取仓库根目录的 `VERSION`，更新说明与目标版本使用演示数据。

在项目根目录运行：

```powershell
node node_modules/vite/bin/vite.js --config demos/version-update/vite.config.js
```

预览地址为 `http://127.0.0.1:5193/`。使用右上角的“演示场景”，再点击“检查更新”，可体验发现新版本、已是最新版本与检查失败。模拟安装完成后，侧栏和页面上的版本号会同时变化。切换场景或刷新页面会重置演示数据。

构建检查：

```powershell
node node_modules/vite/bin/vite.js build --config demos/version-update/vite.config.js
```

构建产物位于 `.runtime/version-update-demo-dist`。检查、下载和安装均在前端模拟。
