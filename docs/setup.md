# 运行与配置

所有命令在仓库根目录执行。Python 3.10 以上即可运行命令行工具，构建 Android 应用另需本地工具链。默认命令不需要网络、凭据和手机。

## 离线与在线

- `python tools/board.py` 校验示例并打印单行 JSON。库存为缺货，百分比为 68.5。
- `python tools/chart.py` 从合成历史生成 `build/demo.svg`。
- 若要对接自己的服务，新建 `.local`，把 [示例](../examples/config.example.json) 复制到 `.local/config.json`。替换三条 HTTPS 地址和商品标识。示例域名会被在线模式拒绝。保持 `chat` 为 null 即可禁用聊天。
- `stock_url` 和 `rate_url` 必须分别符合[数据约定](contracts.md)。`page_url` 是推送中打开的页面。数据源格式不同可在自己的服务端转换，请勿把登录凭据打进安装包。

<a id="android"></a>
## Android

安装 JDK 17、Android SDK Platform 34 和 Build Tools 35.0.0。设置 `JAVA_HOME` 与 `ANDROID_HOME` 指向各自根目录。构建脚本直接调用 SDK 工具，最低 API 26，目标 API 33。

```sh
python tools/build.py
```

产物为 `build/demo-unsigned.apk`。演示包读取固定的合成样本，单独存储演示记录。只有显式执行 `python tools/build.py --live` 才会读取私有配置并生成 `build/live-unsigned.apk`。不要公开该文件。两种变体共用应用 ID，不能并排安装。切换模式请先停止监控，备份数据。

**安装前签名**　将 Build Tools 目录加入 PATH。用你自己的密钥签名，密码在工具提示时输入。如果没有密钥，可以将下例中的文件建在仓库外的个人目录里。密钥丢失会影响后续覆盖安装。

```sh
keytool -genkeypair -keystore ../watchboard-local.p12 -storetype PKCS12 -alias local -keyalg RSA -keysize 3072 -validity 3650
apksigner sign --ks ../watchboard-local.p12 --out build/demo.apk build/demo-unsigned.apk
apksigner verify build/demo.apk
```

将签名后的 APK 传到自己的设备上手动安装。在线包替换上述输入、输出文件名即可。默认仅查看。首次启动按需授予通知和精确闹钟权限。打开「设置与桌面小组件」选择小组件或切换响铃。响铃模式需要允许后台启动时钟，测试会真实触发系统计时器。点击「停止监控」结束采样，已交给系统的计时器需在时钟应用中取消。

<a id="desktop"></a>
## 电脑端

```sh
python tools/monitor.py
python tools/monitor.py --live
python tools/monitor.py --live --loop
```

第一行离线演示，第二行联网查一次库存，第三行持续查询到 Ctrl+C。电脑端不采集百分比。只运行一个循环，避免重复请求。若另加 `--push`，需通过环境变量提供 `PUSHOVER_USER_KEY` 和 `PUSHOVER_APP_TOKEN`。紧急推送可能每 30 秒重复一次，最多 15 分钟。只有服务确认接收后才写本地去重标记。

<a id="chat"></a>
## 可选聊天看板

此模块依赖目标应用的无障碍节点布局，默认关闭。将 [示例对象](../examples/chat.example.json) 填入本地配置的 `chat`，按目标界面替换包名、会话 HTTPS 链接、标题、按钮描述和接收消息特征文本。重新构建在线包。用户需手动在应用内开启看板，并在系统设置授予无障碍权限。

服务只在目标包窗口中寻找标题、界面标志和最靠下的接收消息。首次匹配建立基线，后续内容变化显示本地检测时间。没有发送消息、点击会话控件或自动交易的逻辑。消息编辑可能触发变化，重复内容、滚动、窗口切换、相同标题、语言变化和断网都可能影响判断。看板打开会让目标会话处于前台。点击看板返回，停用时请一并撤销系统权限。
