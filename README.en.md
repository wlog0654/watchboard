# Watchboard

[简体中文](README.md) · **English**

Turn a spare Android phone into an always-on dashboard for inventory and a percentage metric. Let the system clock sound a timer when stock returns. Keep samples on the phone, export a CSV, and plot it locally.

**Android 8+ · Python 3.10+ · Offline by default · No cloud server required**

[Personal setup](#personal-setup) · [Agent workflow](#agent-workflow) · [Privacy](PRIVACY.md#english) · [Agent instructions](AGENTS.md) · [Machine-readable index](project.json)

## Try it offline

The chart below comes from nine synthetic samples. The orange line marks a failed request. A gap in the curve preserves the distinction between a failed reading and a genuine zero.

![Synthetic rate history with a gap at the failed reading](docs/example.svg)

From the repository root, run these commands with Python 3.10 or newer. They use the standard library, skip private configuration and make no network requests.

```sh
python tools/board.py
python tools/chart.py
python -m unittest discover -s tests -v
```

The first command prints the following JSON. The second writes `build/demo.svg`. Open it in a browser.

```json
{"available": false, "mode": "offline", "rate_percent": 68.5}
```

## Personal setup

| Goal | First step | What to expect |
| --- | --- | --- |
| Use a spare phone | Build the Android app below | Black background, rotation and a home-screen widget. The foreground display stays awake while charging in alarm mode. |
| Check inventory from a computer | Run `python tools/monitor.py` | One offline check by default. Live polling and push each require explicit flags. |
| Plot an export | Run `python tools/chart.py path/to/export.csv` | Open `build/history.svg`. Times are in UTC. |
| Detect changes to visible replies | Read [Optional chat](#optional-chat) | The default build registers no accessibility service. |

### Build the Android app

Install JDK 17, Android SDK Platform 34 and Build Tools 35.0.0. Set `JAVA_HOME` and `ANDROID_HOME` to the respective installation directories. Put the JDK bin and Build Tools directories on PATH.

```sh
python tools/build.py
```

This produces `build/demo-unsigned.apk` with fixed synthetic inputs and no internet permission. Sign the APK with your own key before transferring it to a phone. Run the first line only if you need a new key. Keep the key outside the repository and enter passwords at the prompts.

```sh
keytool -genkeypair -keystore ../watchboard-local.p12 -storetype PKCS12 -alias local -keyalg RSA -keysize 3072 -validity 3650
apksigner sign --ks ../watchboard-local.p12 --out build/demo.apk build/demo-unsigned.apk
apksigner verify build/demo.apk
```

The Android UI is in Chinese. Tap **启动监控** to start and **停止监控** to stop. Under **设置与桌面小组件**, select **添加桌面小组件** for the widget or **导出通过率 CSV** to export the full history. Exports overlap, so avoid concatenating successive snapshots. Grant notification and exact alarm access as needed. Alarm mode also requires permission to launch the system clock from the background. The timer test makes a real sound.

### Connect your own data

Create `.local/config.json` from [the template](examples/config.example.json). Replace the slug and all three HTTPS URLs. The reserved example domains cannot be used live. Keep `chat` set to null unless you want the optional module. URLs must have no credentials, query or fragment.

- [Inventory](examples/stock.json) requires a matching `data.slug`. Available states are `in_stock`, `low_stock` and `unlimited` with boolean `is_sold_out` set to false. The unavailable state is `out_of_stock` with true. Conflicts trigger a retry.
- [Metric](examples/rate.json) requires `code` equal to zero and a numeric `data.passRate` from 0 through 100.
- The page URL opens the item from a desktop push. Use only endpoints you have permission to query.

Run `python tools/build.py --live` to generate `build/live-unsigned.apk`. Use the same signing steps with the live filenames. Configuration is recoverable from an APK. Keep private builds local. Both variants share an application ID. Stop monitoring and export your data before switching.

On a computer, `python tools/monitor.py --live` makes one inventory request. Add `--loop` to repeat until Ctrl+C. Only add `--push` if you want emergency Pushover notifications and have set `PUSHOVER_USER_KEY` and `PUSHOVER_APP_TOKEN` in the process environment.

### Optional chat

Replace the null chat field with your own version of [the example](examples/chat.example.json) before building live. The adapter uses a package name, HTTPS conversation link, window title, menu description and incoming-message marker. Enable it manually in the app and grant accessibility access on the device. It compares visible content and records local detection time. It sends no messages. Opening a chat may mark messages as read. Scrolling, UI changes and duplicate titles can cause false detections.

## How it works

```mermaid
flowchart LR
    A[Inventory JSON] --> B[Validate item and stock flag]
    B --> C[Dashboard and widget]
    B --> D[Optional clock timer]
    E[Metric JSON] --> F[Independent sampler]
    F --> C
    F --> G[(Local SQLite)]
    G --> H[CSV]
    H --> I[Offline SVG]
```

The app normally checks inventory every 30 seconds. The metric sampler waits about 15 seconds after each request finishes. After handing a timer to the clock, the app waits for confirmed unavailability before rearming. Brief changes can fall between checks. Network failures, power management and clock settings can delay or suppress alerts.

## Agent workflow

Read [AGENTS.md](AGENTS.md), then use the `entrypoints` map in [project.json](project.json). Run the `offline_checks` argument arrays in order from the repository root. Compare the first JSON result with `expected_demo`. Each command should exit with code zero.

| Change | Start here | Preserve |
| --- | --- | --- |
| Inventory contract | [Android](android/src/StockResponse.java) and [Python](tools/board.py) | Conflicting fields never trigger availability |
| Metric or chart | [Sampler](android/src/RateSampler.java) and [SVG renderer](tools/chart.py) | Zero, repeated samples and gaps at errors |
| Optional chat | [Detector](android/src/ReplyWatch.java) and [build](tools/build.py) | No default service, sending or persisted message bodies |

Example task for an agent:

> Read AGENTS.md and project.json. Add a synthetic regression test showing that contradictory stock flags cannot trigger an alert. Run the offline checks and report changes and untested behavior. Do not use the network, private configuration or devices.

Run `python tools/review.py` to check the [public file list](public-files.json). Review the diff manually before publication. Keep private builds, exports, credentials and signing material out of version control.

## License

Watchboard is licensed under the [MIT License](LICENSE). Include the copyright and permission notices in all copies or substantial portions of the software.
