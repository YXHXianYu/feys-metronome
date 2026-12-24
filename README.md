<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/logo-dark.png" />
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/logo-light.png" />
  <img src="docs/assets/logo-dark.png" alt="Feys节拍器 Logo" width="210" />
</picture>

**轻量级 Android 侧边悬浮节拍器** — 专为架子鼓基本功练习与边看视频/谱面跟练打造。

[下载最新 Release APK](https://github.com/YXHXianYu/feys-metronome/releases/latest)

</div>

---

## 界面预览

<p align="center">
  <img src="docs/assets/preview-app.jpg" alt="主界面预览" width="280" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/preview-overlay.jpg" alt="侧边悬浮窗预览" width="280" />
</p>

<p align="center">
  <sub>左：全屏主界面与侧边收起胶囊 &nbsp;|&nbsp; 右：桌面/任意应用上方的悬浮控制卡片</sub>
</p>

---

## 核心特性

- **高精度音频引擎（48 kHz `AudioTrack` PCM）**
  - 按采样点精确计时，长时间练习零累积漂移；动态调整速度、拍号、细分和强弱不断拍；
  - 专注清晰的**木鱼**音色，**不抢占系统 AudioFocus**（可边看 B 站视频或放伴奏边叠节拍器），并支持独立软件音量；
  - 耳机拔出或蓝牙断开时自动暂停（`ACTION_AUDIO_BECOMING_NOISY`），防止外放社死；
  - 播放时前台服务 + `PARTIAL_WAKE_LOCK` 保活，切后台或息屏稳拍不断。
- **极简侧边悬浮窗**
  - **收起态胶囊**：自动吸附左右边缘、支持上下拖动并记忆位置、兼容 Android 10+ 防侧滑返回误触；实时显示拍点 LED、当前 BPM、剩余定时与一键启停；
  - **展开态卡片**：紧凑窄版设计，不抢占底层应用焦点（`FLAG_NOT_FOCUSABLE`），支持图钉固定与横竖屏自适应；支持 `-1 / +1`、滑条、点击 BPM 直接输入、`TAP` 测速与快捷定时。
- **TAP 自动起拍同步（可在主面板开关）**
  - 暂停状态下首次按下 `TAP` 记为第 1 拍，第 2 拍起自动计算速度并入拍循环，继续连按可实时校准 BPM 与相位，方便看视频或鼓谱时随时把节拍器对齐加入。
- **定时练习模式**
  - 快捷档位 `∞ 持续 / 1m / 3m / 5m`（主界面支持自定义分钟），倒计时结束时在小节收尾处响一声轻柔提示音后自动停止。
- **GitHub Release 应用内自动更新**
  - 免限流探测 `releases/latest`，支持可选 HTTP/SOCKS 代理并自动回退直连，下载后经 `checksums.txt` SHA-256 校验并拉起系统覆盖安装。

---

## 安装与更新

1. 前往 [Releases](https://github.com/YXHXianYu/feys-metronome/releases/latest) 下载最新的 `feys-metronome-android-*.apk` 安装；
2. 首次打开后，点击右上角「**悬浮窗**」授予“显示在其他应用上层”权限即可启用侧边悬浮胶囊；
3. 后续有新版本发布时，App 启动会自动检测更新（也可点右上角 `⚙` 手动检查或配置代理）。

## 本地构建

```bash
./gradlew assembleRelease
```
