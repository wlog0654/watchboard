# Watchboard

**简体中文** · [English](README.en.md)

把一台闲置 Android 手机变成常亮看板，跟踪商品库存和一个百分比指标。库存恢复时可以让系统时钟响铃。百分比按时间保存在手机里，可导出 CSV，在电脑上画图。

**Android 8+ · Python 3.10+ · 默认离线 · 无需云服务器**

[运行与配置](docs/setup.md) · [数据约定与故障处理](docs/contracts.md) · [隐私与发布](PRIVACY.md) · [Agent 入口](AGENTS.md) · [机器可读索引](project.json)

## 个人使用 · 先看效果

下面是仓库内 9 个合成样本生成的图。橙线标记一次查询失败，左右两段曲线之间留空。这样能区分服务中断和真实的 0%。

![演示数据的百分比曲线，橙线处为一次失败](docs/example.svg)

在仓库根目录运行下面三条命令。只需要 Python 标准库，不读取本地私有配置，不访问网络。

```sh
python tools/board.py
python tools/chart.py
python -m unittest discover -s tests -v
```

第一条命令应返回以下 JSON。第二条生成 `build/demo.svg`，用浏览器打开即可。

```json
{"available": false, "mode": "offline", "rate_percent": 68.5}
```

## 选择运行方式

| 我想做什么 | 从哪里开始 | 运行时会发生什么 |
| --- | --- | --- |
| 让旧手机长期显示状态 | [构建 Android 应用](docs/setup.md#android) | 黑底、自动旋转、桌面小组件。开启响铃并接电后，前台界面保持常亮 |
| 只看库存 | [电脑端](docs/setup.md#desktop) | 单次查询或循环，外部推送单独开启 |
| 分析历史 | [CSV 导出与画图](docs/contracts.md#history) | 只在本地读取导出文件，生成独立 SVG |
| 观察某个聊天的可见回复是否变化 | [可选聊天模块](docs/setup.md#chat) | 默认构建不注册该服务。启用后仅显示变化状态，不发送消息 |

首次试用建议先运行离线演示。需要接入自己的数据时，将 [配置示例](examples/config.example.json) 复制到 `.local/config.json`，替换商品标识和三个 HTTPS 地址。示例域名无法用于在线模式。

- **手机**　`python tools/build.py` 生成不含联网权限的演示 APK。加上 `--live` 会把本地配置编入在线 APK。两种包都需要[自行签名](docs/setup.md#android)，请勿把密钥放入配置。
- **电脑**　`python tools/monitor.py --live` 查询一次库存。持续查询另加 `--loop`，按 Ctrl+C 停止。仅在显式使用 `--push` 时发送外部推送。
- **历史**　在应用的「设置与桌面小组件」中导出 CSV，运行 `python tools/chart.py path/to/export.csv`，用浏览器打开 `build/history.svg`。图表时间为 UTC。

## 运行原理

```mermaid
flowchart LR
    A[库存 JSON] --> B[校验商品与售罄标志]
    B --> C[手机看板与小组件]
    B --> D[可选系统计时器]
    E[百分比 JSON] --> F[独立采样]
    F --> C
    F --> G[(本地 SQLite)]
    G --> H[CSV]
    H --> I[离线 SVG]
```

库存默认约 30 秒一次，百分比在每次请求完成约 15 秒后再次采样。两条任务独立运行。缺货、无法查询、有货分别处理。计时器交给系统后，连续有货不会重复响铃。只有确认缺货后，下次补货才会再次提醒。

**边界**　短于采样间隔的变化可能错过。断网、省电策略和时钟应用都会影响实际提醒。使用前请确认数据源允许查询，按对方规则调整频率。本项目不提供站点、账号、交易或自动下单功能。

## Agent 接入与开发

先读 [AGENTS.md](AGENTS.md)，再从 [project.json](project.json) 的 `entrypoints` 定位源码。按顺序执行 `offline_checks` 中的参数数组，把第一条命令的 JSON 与 `expected_demo` 比较。测试和文件审计均应以退出码 0 结束。

| 任务 | 起点 | 需要保持的行为 |
| --- | --- | --- |
| 新增库存状态 | [Android 校验](android/src/StockResponse.java) · [Python 校验](tools/board.py) | 字段冲突时进入重试，不误报有货 |
| 修改采样或图表 | [采样器](android/src/RateSampler.java) · [图表](tools/chart.py) | 保留真实零值、重复值和失败断点 |
| 修改可选聊天模块 | [变化检测](android/src/ReplyWatch.java) · [构建脚本](tools/build.py) | 默认不注册服务，不发消息，不保存原文 |

可以直接交给 Agent 的示例任务：

> 用合成样例验证库存标志冲突时不会提醒。先读 AGENTS.md 和 project.json，补一条回归测试，运行所有离线检查，报告改动和未验证的行为。不要联网、读取私人配置或操作设备。

提交前运行 `python tools/review.py` 检查[公开文件清单](public-files.json)，并人工复核差异。真实配置、APK、历史记录和签名材料应留在仓库外。详见[隐私说明](PRIVACY.md)。

## 许可证

本项目采用 [MIT 许可证](LICENSE)。分发软件副本或其实质性部分时，请保留版权声明和许可声明。
