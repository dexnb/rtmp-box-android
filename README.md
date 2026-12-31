# RTMP Box · 内置 RTMP 服务的 ARMv7 安卓应用

一个**独立**的 Android 应用（不需要 OBS for Android 插件）：打开应用就自动启动内置
RTMP 服务，OBS 可以推流到本机 `localhost` 或局域网，应用内直接播放观看，也可以让
VLC 等设备拉流。

## 功能

- 打开应用即自动启动 RTMP 服务，默认端口 `1935`（应用内可改）。
- 监听 `0.0.0.0`：支持本机（`127.0.0.1`）和局域网/热点（所有可用 IPv4）。
- **不需要串流密钥**：服务端把推流端和观看端都归一到同一路流，OBS 的串流密钥留空
  或任意填写都能推；观看路径与推流路径无需一致，也不做密钥匹配。
- 应用内嵌 LibVLC 低延迟播放器，自动检测到推流后直接显示视频画面（硬解 + 250ms
  缓存）。
- 自动列出每个 IP 的「OBS 推流地址」和「观看地址」，一键复制。
- 端口默认 1935，可在应用内修改并自动重启服务（失败会恢复旧端口）。
- 前台服务保持运行：切到 OBS 或其它应用时服务仍在；通知栏提供停止按钮；从最近
  任务划掉会停止服务。
- 过滤蜂窝、VPN、隧道接口，只展示可被局域网访问的地址。
- **遥控器 / 电视友好**：方向键移动焦点、OK 确认、焦点高亮；串流画面按 OK 或点
  “全屏”按钮进入全屏，按 OK / 返回退出全屏。
- **横屏支持**：旋转屏幕后画面高度自动适配；适合手机横屏、电视盒子和
  Android TV。
- **Android TV 入口**：提供 Leanback 启动入口和 320×180 电视横幅，可出现在
  Android TV 桌面。
- 侧载 APK，仅包含 `armeabi-v7a`（ARMv7 / 32 位）。

## 安装

1. 从 [Releases](https://github.com/dexnb/rtmp-box-android/releases) 下载
   `RTMPBox-<版本>-armv7.apk`。
2. 允许浏览器/文件管理器“安装未知来源应用”，点击 APK 安装。
3. 需要 Android 8.0（API 26）或更高，且设备支持 32 位 ARM（`armeabi-v7a`）。

Release APK 使用项目固定的发布签名密钥（保存在仓库 Actions Secrets 中），后续版本
可以覆盖安装，不需要先卸载旧版本。

电视盒子 / Android TV 可用 U 盘或电视端文件管理器侧载；安装后桌面会显示
“RTMP Box”横幅。

## 使用

1. 打开 **RTMP Box**，应用会自动启动服务，状态显示“RTMP 服务运行中”。
2. 在 OBS 中设置（**本机推流**用 `127.0.0.1`，**其它设备**用面板显示的局域网 IP）：
   - 服务器：`rtmp://<IP>:1935/live`
   - 串流密钥：留空；如果 OBS 要求必填，随便填一个字符即可（应用不校验）。
3. 开始推流后，应用内视频区会自动播放。
4. VLC 或其它播放器用面板上的「观看地址」：
   - 本机：`rtmp://127.0.0.1:1935/live/play`
   - 局域网：`rtmp://<局域网IP>:1935/live/play`
5. 需要换端口时，点“修改端口”，输入 1024–65535 后点“应用”。如果服务正在运行
   会中断并重启，推流端需要重新连接新端口。

> 服务端只接受一路推流（一个发布者），但支持多个观看者（最多 64 个）。
> 观看地址里的 `/live/play` 只是路径，不是需要保密或匹配的密钥。

### 电视遥控器

- 打开应用后焦点默认在串流画面上：按 **OK** 进入全屏；按返回退出全屏。
- 方向键可移动焦点到“全屏”“修改端口”“停止服务”“复制”等按钮；按 OK 确认。
- 也可以按方向键上移到右上角“全屏”按钮。
- 全屏时方向键无副作用，按 **OK** 或 **返回** 退出；系统栏会自动隐藏。
- 横屏时视频高度自动放大，仍可进入全屏铺满屏幕。
- 主界面没有输入框，方向键导航不会被软键盘打断；只有打开“修改端口”对话框时
  才会弹出输入法。

## 降低延迟

延迟主要来自三处：**OBS 编码器缓冲 + RTMP/TCP 传输 + 播放器缓存**。本应用已经：

- 播放器硬解、LibVLC 网络缓存降到 250ms，并关闭时钟抖动/同步；
- 服务端直接转发收到的帧，没有额外转码或缓冲。

想进一步降低延迟，建议：

1. OBS 输出设置里把关键帧间隔（Keyframe Interval）设为 **1 秒**；如果编码器有
   `tune=zerolatency`，启用它。
2. 外部 VLC 播放时把网络缓存调低，例如
   `vlc --network-caching=200 rtmp://<IP>:1935/live/play`，或在 VLC 首选项里把
   “网络缓存”改到 200ms 左右。
3. 使用 5GHz Wi-Fi / 靠近路由器；不要用移动数据网络。

RTMP over TCP 本身不是“超低延迟”协议，端到端通常仍在数百毫秒到 1 秒左右；上述
调整能明显改善，但无法做到和本地显示器一样的零延迟。

## 端口与后台

- 默认端口 `1935`，改动后写入应用设置，下次启动沿用。
- 服务运行在**前台服务**里，切到 OBS、锁屏后进程优先级仍较高；通知栏会显示
  “RTMP 服务运行中”，可点“停止服务”。
- 从最近任务里划掉应用（或系统回收）会停止服务；重新打开应用会重新自动启动。
- 部分国产系统会额外限制后台，若需要长时间后台服务，请把本应用加入电池优化
  白名单 / 允许后台运行。

## 构建

环境要求：

- JDK 21
- Android SDK：platform `android-36`、build-tools `36.0.0`
- Android NDK `27.0.12077973`
- CMake `3.22.1`
- Gradle 9.9.4（仓库自带 wrapper）

发布签名（可选）：在仓库 Actions Secrets 中配置
`RTMPBOX_KEYSTORE_BASE64`（PKCS12 密钥库的 base64）与
`RTMPBOX_KEYSTORE_PASSWORD`，别名固定为 `rtmpbox`。未配置时回退到调试签名。

```bash
./gradlew :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

GitHub Actions（`.github/workflows/build.yml`）会在 push/tag 时自动安装 SDK 并
构建 armv7 APK；推送 `v*` 标签会自动创建 Release。另一个工作流
`.github/workflows/rtmp-smoke.yml` 用宿主 FFmpeg 验证：“不同串流密钥可推拉”
以及空路径推流的诊断。

## 验证状态

- 服务端逻辑：宿主 FFmpeg 推流（一个密钥）→ 播放（另一个密钥）通过，证明密钥被
  忽略。
- APK：由 GitHub Actions 使用官方 Android SDK/NDK 完整编译，构建时会检查 APK 内
  只含 `armeabi-v7a`、minSdk 26、JNI 符号导出正常，并用 `apksigner` 校验签名。
- FFmpeg 推流/拉流测试还确认：不同密钥、观看地址不带路径、推流地址带空路径
  都可以正常工作。
- **尚未在真实 ARMv7 安卓设备或电视盒子上做运行验证**。请真机确认 OBS 推流、
  应用内画面、VLC 拉流、后台与通知行为，以及遥控器焦点 / 全屏 / 横屏 / TV 桌面
  入口。

## 已知限制

- 仅 `armeabi-v7a`；不支持 64 位 arm64 设备（除非设备兼容 32 位）。
- RTMP 没有鉴权、没有加密：请只在可信 Wi-Fi/热点中使用，不要暴露到公网。
- 单路流、一个发布者；不录制、不转码、不提供 HLS/RTMP 鉴权。
- 换端口或停止服务会断开当前推流和观看连接。
- 应用内播放器使用 LibVLC，APK 体积较大（约 22MB）。
- 不支持系统“开机自启”，只保证**打开应用**后自动启动。
- 尚未在 Android TV 真机验证遥控器、全屏和 Leanback 入口的最终交互。

## 许可

- 应用自身代码：GPL-2.0-or-later（见 [LICENSE](LICENSE)）
- `rtmp-cpp`：MIT License（见
  [app/src/main/cpp/rtmp-cpp/LICENSE](app/src/main/cpp/rtmp-cpp/LICENSE)）
- `org.videolan.android:libvlc-all:3.6.5`：GNU LGPL v2.1
  （见 [LICENSES/libvlc-LGPL-2.1.txt](LICENSES/libvlc-LGPL-2.1.txt)）
- VLC / VideoLAN 是 VideoLAN 组织的商标；本项目与 VideoLAN 无关联。
