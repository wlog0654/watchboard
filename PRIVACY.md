# 隐私与发布前检查

默认演示只读取 examples 中的合成样本。Android 演示包在构建时去掉联网权限。在线模式的库存和百分比服务会收到请求及来源 IP。手机本地 SQLite 记录采样时间、百分比或失败状态，持续累积，卸载前请自行导出。CSV 和图表也可能暴露使用时间。

可选聊天模块只比较指定应用、标题和界面标志下可见的接收消息。内存中保留用于比较的摘要，本机偏好设置保存变化状态和时间。聊天原文不进入 CSV。无障碍权限允许读取屏幕内容，界面匹配不等于验证对方身份。打开会话可能产生已读回执。无需该功能时关闭看板并在系统设置撤销权限。

电脑端只有显式使用 `--live --push` 才会把用户标识、应用令牌、商品页地址和提醒文案发给 Pushover。请在单独的进程环境中注入凭据。Android 配置会编入 APK，可以提取，禁止写入秘密。配置中只接受免登录 HTTPS 地址，不接受查询参数。

## 发布流程

1. 私有配置只放在 `.local/config.json`。私有数据、截图、安装包、签名材料、设备标识和调试转储放在仓库外。不要用真实截图替换合成图。
2. 检查 `git status --short --untracked-files=all`、`git diff --cached` 和全部待发布提交。忽略规则无法撤回已提交的内容。
3. 运行离线测试和 `python tools/review.py --zip`。该工具比较路径白名单，检查常见密钥形态、邮件地址、IP、绝对路径和 URL，再从当前工作树逐个读取公开文件。ZIP 不包含 Git 历史、私有目录或构建输出。
4. 解压到空目录重跑测试，人工复核文件名、文档、示例、域名、图片和提交者身份。静态规则无法识别所有昵称、编码形式和业务指纹。若有泄漏，先停止发布并撤销相关凭据。
5. 确认发布包中包含 [MIT 许可证](LICENSE) 和版权声明。

## English

The offline demo uses synthetic fixtures. Live requests disclose the source IP to the configured services. SQLite stores timestamps and percentage readings or failure markers on the phone. CSV exports and charts can reveal usage patterns.

Optional accessibility access can expose on-screen content. The adapter compares digests in memory and stores change state and detection time locally. Window labels cannot authenticate a sender. Revoke access when unused. Desktop push sends the user key, application token, page URL and alert text to Pushover only with `--live --push`.

Keep private configuration in the ignored local directory. Never embed secrets in APKs. Before publishing, review staged changes, commit identity and history. Run `python tools/review.py --zip`, inspect the archive and test a fresh extraction. Pattern checks cannot detect every identifier. Include the [MIT License](LICENSE) and copyright notice in distribution packages.
