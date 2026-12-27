# VIVO耳机控制（手表版）

在 **OPPO Watch** 上直接控制 **vivo TWS 4** 耳机的小工具：
不用掏手机，在手表上就能看电量、切降噪、开关空间音频和游戏模式、查找耳机。

> 非官方第三方作品，与 vivo、OPPO、Google 均无关联。
> 耳机与手表的品牌、商标归各自权利人所有。

| 主界面 | 底部 EdgeButton |
|---|---|
| ![主界面](screenshots/main.png) | ![底部](screenshots/bottom.png) |

## 功能

- 左 / 右耳机与充电盒电量（含充电状态）
- 降噪三档：关闭 / 通透 / 降噪，降噪强度可调
- 3D 全景音频（空间音频）开关
- 游戏模式（低延迟）开关
- 查找耳机（响铃）、重新连接
- 佩戴状态图随耳机状态变化（在盒 / 戴左 / 戴右 / 都戴）
- 底部「刷新电量」为谷歌官方 Wear OS Material 3 **EdgeButton**，
  贴圆屏底部弧线，滚动接近末尾时升起
- 隐藏日志页：长按耳机名进入，方便排查协议问题

## 适用设备

- 手表：OPPO Watch X3 mini（OWW263，Android 11 / API 30，466×466 圆屏）实测；
  其他 Android 11+ 圆屏手表理论上可运行，未逐一验证
- ⚠️ **本应用仅在 OPPO Watch X3 mini 上经过测试，不保证在其他机型上能正常使用；
  界面按圆屏设计，方形手表未做适配。**
- 耳机：vivo TWS 4 实测；同协议家族的 vivo / iQOO TWS 可能可用，未验证
- 前提：耳机已先在手表系统蓝牙中完成配对（本 App 不负责扫描配对）

## 安装

1. 下载 Release 中的 APK（或按下文自行构建）；
2. 手表开启 ADB 调试并连接电脑；
3. 执行 `adb install -r VIVO耳机控制-v10.1-debug.apk`；
4. 在手表上打开「VIVO耳机控制」，等待自动连接耳机。

## 工作原理（简版）

耳机除了音频通道，还开了一条经典蓝牙串口通道（RFCOMM/SPP）。
本 App 连接 vivo 私有服务 UUID，通过 GAIA 风格的私有二进制协议
与耳机通信：发查询/设置帧，收应答与主动上报帧。
不需要 vivo 账号、不联网、不依赖 GMS。

协议实现移植自开源项目
[NobleS205/vivotwscontrollerforwin11](https://github.com/NobleS205/vivotwscontrollerforwin11)，
遵循 **GPL-3.0-only** 开源协议；本项目作为其衍生作品，
同样以 GPL-3.0-only 开源（见文末「开源与致谢」）。

详细原理（帧格式、命令号规律、连接流程、界面实现、官方套件说明）
见 [docs/项目原理详解.md](docs/项目原理详解.md)。

## 构建

环境：JDK 17、Android SDK（platform 35、build-tools 35.0.0）。

```bash
./gradlew assembleDebug
# 产物：build/outputs/apk/debug/
```

说明：

- 工程采用非标准目录布局（源码在 `src/`、资源在 `res/`、
  Manifest 在根目录），已在 `build.gradle.kts` 的 sourceSets 中声明，
  用 Android Studio 打开时请留意；
- 仓库**不包含**签名 keystore。本地放有自己的 `debug.keystore`
  （别名 debug、密码 android）时构建会自动使用它，
  否则使用 Android 默认 debug 签名；
- `local.properties`（SDK 路径）不入库，请按本机环境自行生成。

技术栈：Java（主体界面与蓝牙逻辑）+ Kotlin / Jetpack Compose
（官方 Wear Compose Material 3 EdgeButton），
`androidx.wear.compose:compose-material3:1.5.0`。

## 已知问题

- debug 包未开启代码压缩，APK 体积偏大（约 24 MB）；
- 启动时若耳机未配对/蓝牙未开，不会自动重试，需手动点「重新连接」；
- targetSdk 30，在 Android 12+ 手表上可能需要适配新蓝牙权限；
- 佩戴状态图含官方素材，见第三方声明。

## 开源与致谢

本项目为 **GPL-3.0-only** 衍生作品，详见 [LICENSE](LICENSE)
与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

- 协议移植自 [NobleS205/vivotwscontrollerforwin11](https://github.com/NobleS205/vivotwscontrollerforwin11)（GPL-3.0-only）
- 协议命令表参考 [Zhaoyi-ya/TWS-Pods-PC](https://github.com/Zhaoyi-ya/TWS-Pods-PC)
- 状态插画整理方式参考 FLuoXue/VivoPodsManager（GPL-3.0）
- 图标基于 Google Material Symbols（Apache-2.0）
