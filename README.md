# Kantodo

[English](./README_EN.md) | 中文

Android 待办应用。除了任务、重复和提醒，还带一个睡眠守护：到睡觉时间把屏幕变灰并定时锁屏，到起床时间恢复。

## 功能

- 一句话添加任务，例如 `每隔三天晚上8点 背单词 30分钟 提前10分钟提醒 #英语`
- 重复规则可以排除工作日、休息日或节假日，遇到时跳过、顺延或提前
- 有时长的任务先签到，时间走完才算完成
- 到点弹窗，熄屏时点亮屏幕，没有动静会再次提醒
- 临时调整今天的时间，后面的任务可以一起顺延
- 专注计时，离开应用自动暂停
- 缺勤、睡眠和应用使用统计，数据只存在本机
- 导入导出 ics、csv 和纯文本

睡眠守护需要 root，通过 KernelSU 模块实现。没有 root 时其他功能不受影响。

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

没有 root 的模拟器可以用 `guard/android-ksu/emulator.sh <序列号>` 运行守护脚本，配合调试版使用。

## 目录

| 目录 | 内容 |
| :--- | :--- |
| `core` | 任务、重复规则、文字识别、统计和睡眠检测，纯 Kotlin |
| `androidApp` | Android 应用 |
| `guard/android-ksu` | KernelSU 模块 |
| `guard/macos` | macOS 灰屏原型 |

## 说明

- 支持 Android 12 及以上，arm64。液态玻璃效果需要 Android 13
- 工作日和节假日按中国大陆的放假安排计算
- 灰屏期间不能提前解除，七天内可以强制关闭两晚
- 模块出现异常时，开机动画出现后连按三次以上音量减键进入 KernelSU 安全模式，模块会被停用
