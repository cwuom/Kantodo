# Kantodo

[English](./README_EN.md) | 中文

Android 待办应用。除了任务、重复和提醒，还带一个睡眠守护：到睡觉时间把屏幕变灰并定时锁屏，到起床时间恢复。

<p align="center">
  <img src="./docs/screenshots/zh/today.webp" width="24%" alt="今天">
  <img src="./docs/screenshots/zh/add.webp" width="24%" alt="添加任务">
  <img src="./docs/screenshots/zh/plan.webp" width="24%" alt="计划">
  <img src="./docs/screenshots/zh/focus.webp" width="24%" alt="专注">
</p>
<p align="center">
  <img src="./docs/screenshots/zh/stats.webp" width="24%" alt="统计">
  <img src="./docs/screenshots/zh/sleep.webp" width="24%" alt="睡眠">
  <img src="./docs/screenshots/zh/hold.webp" width="24%" alt="强制锁定">
  <img src="./docs/screenshots/zh/lock.webp" width="24%" alt="锁定界面">
</p>

## 功能

- 一句话添加任务，口语、中英文数字混写和多余的空格都能识别
- 界面和识别支持简体中文、繁体中文、英语、日语、韩语、西班牙语、法语、德语、葡萄牙语和俄语
- 重复规则可以排除工作日、休息日或节假日，遇到时跳过、顺延或提前
- 有时长的任务先签到，时间走完才算完成
- 到点弹窗，熄屏时点亮屏幕，没有动静会再次提醒
- 临时调整今天的时间，后面的任务可以一起顺延
- 专注计时，离开应用自动暂停
- 缺勤、睡眠和应用使用统计，数据只存在本机
- 导入导出 ics、csv 和纯文本

输入和识别结果的例子：

| 输入 | 标题 | 时间 |
| :--- | :--- | :--- |
| `每天下午五点 30 叫我吃饭` | 吃饭 | 每天 17:30 |
| `每隔三天晚上8点 背单词 30分钟 提前10分钟提醒 #英语` | 背单词 | 每 3 天 20:00，时长 30 分钟 |
| `早上七点和晚上七点提醒我吃药` | 吃药 | 7:00、19:00，分成两件 |
| `remind me to call mom every Friday at 6pm` | call mom | 每周五 18:00 |

## 睡眠检测

<p align="center">
  <img src="./docs/screenshots/zh/night.webp" width="24%" alt="单晚详情">
  <img src="./docs/screenshots/zh/trend.webp" width="24%" alt="睡眠趋势">
  <img src="./docs/screenshots/zh/advice.webp" width="24%" alt="今晚的作息和建议">
  <img src="./docs/screenshots/zh/measures.webp" width="24%" alt="睡眠指标">
</p>
<p align="center">
  <img src="./docs/screenshots/zh/nights.webp" width="24%" alt="每晚的记录">
  <img src="./docs/screenshots/zh/naps.webp" width="24%" alt="白天小睡">
  <img src="./docs/screenshots/zh/use.webp" width="24%" alt="应用使用占比">
  <img src="./docs/screenshots/zh/apps.webp" width="24%" alt="各应用用时">
</p>

不用戴手环，也不用手动开始。应用从亮屏、解锁和应用使用记录里推算几点睡着、几点醒。

- 每晚按时长、准时、中途醒来和睡前用手机打分，列出每次醒来的时间和原因
- 统计平均作息、睡眠欠账、规律程度、休息日时差和作息类型
- 找出哪些应用让你晚睡，以及没睡够对第二天的影响
- 按最近的作息给出今晚几点躺下，差得多时每晚提前一点
- 白天小睡也会记录，拿不准的会询问
- 认错的晚上可以改时间，也可以不计入统计

装了守护模块时，还会参考手机有没有移动、屏幕有没有人碰，看着视频睡着也能认出来。手机放在一边去看电视，仍可能被当成睡着。

截图里的数据都是演示用的。

## 安装

在 [Releases](https://github.com/cwuom/Kantodo/releases) 下载 APK，需要 Android 12 以上的 arm64 手机。有 KernelSU 时可以再刷入守护模块，重启后生效。

## 睡眠守护

有两种运行方式，应用会自动选择，规则相同。

| | KernelSU 模块 | 免 root |
| :--- | :--- | :--- |
| 执行者 | 系统里的守护进程 | 应用自己的无障碍服务 |
| 变灰 | 系统色彩校正 | 见下表 |
| 锁屏、强制锁定 | 支持 | 支持，需要打开无障碍服务 |
| 应用被停止后 | 继续执行 | 停止执行 |

免 root 时按已有的权限选择变灰的办法：

| 办法 | 条件 | 效果 |
| :--- | :--- | :--- |
| 色彩校正 | 在电脑上授权一次 | 黑白 |
| 系统模式 | Android 15 以上，允许勿扰权限 | 黑白，不拦截通知 |
| 灰色遮罩 | 无 | 颜色变淡 |

色彩校正的授权命令：

```sh
adb shell pm grant moe.ouom.kantodo android.permission.WRITE_SECURE_SETTINGS
```

无障碍服务只接收界面切换事件，用来判断前台是哪个应用，没有读取屏幕内容的权限。

- 从文件安装时，Android 13 以上需要先在应用信息的右上角菜单里允许受限制的设置
- 部分系统会自行关闭无障碍服务，发生时应用会发通知。把应用加入电池优化白名单可以减少这种情况
- 开启了 Android 高级保护的手机可能不允许使用这类无障碍服务
- 如果在变灰期间强行停止应用，重新打开一次即可恢复。用色彩校正时不要在变灰期间卸载，否则要到系统设置里手动关掉色彩校正

## 构建

需要 JDK 17 以上和 Android SDK 37。

```sh
./gradlew :androidApp:assembleRelease
```

守护模块需要 Android NDK，产物在 `guard/android-ksu/build/`：

```sh
sh guard/android-ksu/pack.sh
```

## 测试

```sh
./gradlew :core:test
python3 guard/android-ksu/test/sim-test.py
```

正则在 Android 上用的是另一套引擎，`core/android-test.sh <序列号>` 在设备上再跑一遍 `core` 的测试。

没有 root 的模拟器可以用 `guard/android-ksu/emulator.sh <序列号>` 运行守护脚本，配合调试版使用。不运行时走免 root 方式。

## 目录

| 目录 | 内容 |
| :--- | :--- |
| `core` | 任务、重复规则、文字识别、统计和睡眠检测，纯 Kotlin |
| `androidApp` | Android 应用 |
| `guard/android-ksu` | KernelSU 模块 |
| `guard/macos` | macOS 灰屏原型 |

## 说明

- 支持 Android 12 及以上，arm64。液态玻璃效果需要 Android 13
- 中国大陆的放假和调休安排可以在设置里开关，关闭时工作日按周一到周五计算
- 灰屏期间不能提前解除，七天内可以强制关闭两晚
- 模块出现异常时，开机动画出现后连按三次以上音量减键进入 KernelSU 安全模式，模块会被停用
