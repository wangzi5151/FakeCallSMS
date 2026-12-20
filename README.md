# 模拟来电短信 (FakeCallSMS)

> 📦 **本项目已归档（Archived）· 2026-12-20**
> 仓库已转为只读，停止功能更新与 issue 维护。已有源码、Release 安装包（[v1.1.0](../../releases/tag/v1.1.0)）仍可正常下载使用；如需继续开发请自行 Fork。

在 Android 上**系统级**模拟来电与短信的开源应用：

- **来电**：接入系统 Telecom 框架（self-managed `ConnectionService`），Android 12+ 显示与真实来电一致的**系统全屏来电界面**（接听/拒接按钮由系统渲染），可循环响铃、震动、写入系统通话记录；
- **短信**：按设备权限自动降级的三档实现——root 注入真实 `SMS_RECEIVED` 系统广播 / 写入系统短信数据库（信息应用可见）/ 系统风格通知；
- **定时**：精确闹钟定时触发，重启后自动恢复；
- **Shizuku（可选）**：一键授予运行时权限、免“默认短信应用”写入短信库、放行精确闹钟与全屏 Intent。

> ⚠️ **合规声明**：本项目仅供功能测试、开发调试与亲友间娱乐使用。请勿用于任何欺诈、伪造官方通知、骚扰或其他违法用途；因滥用造成的任何后果由使用者自行承担。

---

## 目录

- [实现原理](#实现原理为什么是系统级)
- [Shizuku 能力矩阵](#shizuku-能力矩阵)
- [构建](#构建)
- [安装与使用](#安装与使用)
- [已知限制](#已知限制)
- [项目结构](#项目结构)

---

## 实现原理（为什么是“系统级”）

### 来电

| 环节 | 实现 | 说明 |
| --- | --- | --- |
| 接入通话框架 | self-managed `PhoneAccount` + `TelecomManager.addNewIncomingCall()` | 官方允许第三方应用使用的来电入口，只需**普通权限** `MANAGE_OWN_CALLS`，系统随后绑定应用的 `ConnectionService` 并回调 `onCreateIncomingConnection()` |
| 来电界面 | Android 12+：`Notification.CallStyle.ForIncomingCall` + 全屏 Intent，由**系统 SystemUI 渲染**接听/拒接界面；Android 8–11：全屏 Intent 拉起应用来电页 | 与真实来电相同的系统级 UI 通道（`USE_FULL_SCREEN_INTENT`） |
| 响铃/震动 | 应用内 `MediaPlayer` 循环播放系统铃声 + `VibrationEffect` 循环震动 + 音频焦点 | self-managed 通话的音频由应用管理 |
| 通话状态 | `Connection.setRinging() → setActive() → setDisconnected()`，接听后显示通话计时界面 | 状态变化同步给系统（状态栏通话图标、前台服务等） |
| 通话记录 | 写入 `CallLog.Calls`（未接/拒接/接通+时长） | 系统电话应用的通话历史中可见，需 `WRITE_CALL_LOG` |
| 后台存活 | `phoneCall` 类型前台服务（Android 14+ 强制要求）+ 系统对通话服务的绑定 | |

### 短信（三档自动降级）

| 档位 | 条件 | 实现 | 效果 |
| --- | --- | --- | --- |
| ① 真·系统广播 | **root 模式 Shizuku** | 应用构造 `SMS-DELIVER` PDU（UCS2，支持中文），以 root 身份 `am broadcast` 注入受保护广播 `android.provider.Telephony.SMS_RECEIVED` | 默认短信应用收到**真实系统短信通知**并自行入库 |
| ② 写系统短信库 | 设为**默认短信应用**，或 **adb/root Shizuku**（`appops set <pkg> write_sms allow`） | `ContentResolver.insert(content://sms/inbox, …)` | 消息进入**系统短信数据库**，信息应用打开即可见 |
| ③ 系统风格通知 | 任何设备 | `MessagingStyle` 高优先级通知 | 外观与系统短信通知一致 |

**为什么普通应用发不了 `SMS_RECEIVED` 广播**：它是 protected broadcast，`ActivityManagerService` 只放行 `ROOT/SYSTEM/PHONE/…` 等 uid（`SHELL=2000` 也会被拒绝），且发送方需持有 signature 级权限 `BROADCAST_SMS` —— 因此该档位必须依赖 root 身份，这正是接入 Shizuku 的价值所在（已对照 AOSP `ActivityManagerService.broadcastIntentLocked` 源码确认）。

**为什么 Shizuku(adb) 就能写短信库**：`SmsProvider` 通过 `setAppOps(OP_READ_SMS, OP_WRITE_SMS)` 做门禁（已对照 AOSP `SmsProvider` 源码确认），而 shell 身份可以执行 `appops set <pkg> write_sms allow`，无需把应用设为默认短信应用。

### Shizuku 能力矩阵

| 能力 | adb 模式 | root 模式 |
| --- | --- | --- |
| `pm grant` 一键授予运行时权限（通知/通话记录/联系人/短信读取） | ✅ | ✅ |
| `appops set write_sms allow` 免默认应用写短信库 | ✅ | ✅ |
| `appops set schedule_exact_alarm allow` 精确闹钟 | ✅ | ✅ |
| `appops set use_full_screen_intent allow` 全屏来电界面（Android 14+ 可能被关） | ✅ | ✅ |
| 注入真实 `SMS_RECEIVED` 系统广播 | ❌（AMS 拒绝 shell） | ✅ |

未安装/未启动 Shizuku 时应用照常工作（走系统权限弹窗 + 默认短信应用 + 本地通知）。

---

## 构建

### 方式一：Android Studio / Gradle（推荐）

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

- JDK 17+，AGP 8.5.2 / Gradle 8.7，`compileSdk 34`，`minSdk 26`，`targetSdk 34`
- 除 Shizuku（Maven Central）外**零第三方依赖**，UI 全部使用 framework 控件

### 方式二：build.sh（无 Gradle / 无 Android Studio）

```bash
bash build.sh
# 产物：dist/FakeCallSMS-debug.apk
```

依赖：JDK 17+、Android SDK（`platforms;android-34`、`build-tools;34.0.0`）、`aapt2`/`zipalign`（PATH 中的原生版本或 SDK 自带）、网络（首次下载 Shizuku AAR，支持 Maven Central / Google Maven / 阿里云镜像多源回退）。

> 在 **arm64 Linux** 上构建时，SDK 自带的 `aapt2`/`zipalign` 是 x86_64 二进制无法运行，脚本会自动优先使用 PATH 中的原生版本（Debian/Ubuntu：`apt install aapt zipalign`）。

### 方式三：发行版（release）

```bash
# 1. 准备签名（已配置好则跳过）：根目录放 keystore.properties（已 gitignore，勿提交）
#    storeFile=release.keystore
#    storePassword=***
#    keyAlias=release
#    keyPassword=***
# 2. 构建
./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk（已签名、无 debuggable）
```

正式发行产物统一发布在 [Releases](../../releases) 页面。

### CI

推送后 GitHub Actions（[.github/workflows/build.yml](.github/workflows/build.yml)）会同时跑 Gradle 与 `build.sh` 两条构建链，APK 以 Artifact 形式提供下载。

---

## 安装与使用

1. **安装 APK**（debug 签名，需允许未知来源）。
2. **授予权限**：点击「申请权限」（系统弹窗），或安装 [Shizuku](https://shizuku.rikka.app/) 后点击「授权 Shizuku → 一键系统配置」免弹窗授予。
3. **模拟来电**：填写来电号码/显示名（留空自动查联系人）、响铃超时秒数 →「立即来电」或填写延迟后「定时来电」。
   - Android 12+ 锁屏/熄屏时会弹出系统全屏来电界面；
   - 接听后进入通话计时页，挂断/超时未接/拒接都会写入系统通话记录。
4. **模拟短信**：
   - 想要**信息应用真实可见**：点「设为默认短信应用」（系统确认框），或用 Shizuku「一键系统配置」；
   - 有 **root Shizuku** 时自动走系统广播注入，弹出的是真实系统短信通知；
   - 否则显示系统风格通知。
5. **定时任务**：Android 12+ 首次定时会跳转「闹钟和提醒」设置允许精确闹钟（或用 Shizuku 一键放行）；重启后未触发的任务自动恢复。

---

## 已知限制

- 本仓库在**无真机的环境**中开发，经过 Gradle 与 `build.sh` 双路径**编译验证**（产物含正确 badging/签名），但**未做真机回归测试**；不同 OEM ROM 的通知、全屏 Intent、默认短信应用策略可能存在差异，欢迎提 Issue 反馈。
- Android 14+ 上若系统关闭了本应用的“全屏 Intent”，来电界面退化为悬浮通知（可在设置中重新允许，或用 Shizuku 放行）。
- 非 root 的 Shizuku 无法注入 `SMS_RECEIVED` 广播（平台限制），此时走档位②/③。
- “设为默认短信应用”期间，系统真实短信的默认处理方会切换为本应用（本应用不处理真实短信，仅用于写库），用完建议切回。
- 模拟来电走 self-managed 通话，不会占用真实蜂窝通话通道，也不产生任何费用。

---

## 项目结构

```
app/src/main/java/io/github/wangzi5151/fakecallsms/
├── MainActivity.java          # 权限 / 触发 / Shizuku / 状态
├── InCallActivity.java        # 来电接听页（Android 8–11）与通话中页
├── BootReceiver.java          # 重启恢复定时任务
├── call/
│   ├── FakeCallConnectionService.java  # 接入系统 Telecom 的 ConnectionService
│   ├── FakeConnection.java             # 通话连接（状态机）
│   ├── CallController.java             # 来电中枢：响铃/接听/挂断/通知/通话记录
│   ├── CallNotifier.java               # CallStyle 全屏来电通知（12+）与未接来电通知
│   ├── CallActionReceiver.java         # 通知栏接听/拒接/挂断
│   ├── CallScheduler.java              # 定时来电（AlarmManager）
│   └── ScheduledCallReceiver.java
├── sms/
│   ├── SmsController.java     # 三档降级投递 + 系统短信库写入
│   ├── SmsPdu.java            # SMS-DELIVER PDU 构造（UCS2 中文）
│   ├── SmsScheduler.java      # 定时短信
│   └── ScheduledSmsReceiver.java
└── util/
    ├── ShizukuHelper.java     # Shizuku：pm grant / appops / 系统广播注入
    ├── Perm.java Channels.java Contacts.java Prefs.java
```

## License

[MIT](LICENSE)
