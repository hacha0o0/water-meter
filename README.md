# 水控表 BLE 客户端（Android + Windows PC）

“智能水控系统”水表控制端的两个客户端版本，本地运行、不联网、不登录。
协议来自对小程序 `wxe895a215a8311771`（v7）的反编译结果，两个客户端使用同一套 20 字节帧协议。

## 项目结构

| 目录 | 平台 | 技术栈 | 说明 |
| --- | --- | --- | --- |
| [`app/`](app/) | Android | Kotlin + 原生 BLE + CameraX/ML Kit | 手机端，支持实时扫码、蓝牙扫描与阀门控制 |
| [`pc/`](pc/) | Windows | Java 17 + Swing + SimpleJavaBLE | 桌面端，支持图片扫码、exe 打包与同样的控制流程 |

两个项目各自独立构建：

- Android：见 [`app/README.md`](app/README.md)
- Windows PC：见 [`pc/README.md`](pc/README.md)

## 功能概览

- 扫描周边设备，记住上次使用的设备编号
- 扫码连接（Android 实时相机扫码 / PC 选择图片识别）
- 手动输入编号并自动匹配设备
- 自动握手：`0x0F` → 历史记录（可选）→ `0x01` 单价 → `0x02` 用户数据
- 开阀、关阀、结束用水、查询历史、重新握手、断开
- 参数本地保存：用户 ID、余额、预消费、工作模式、脉冲系数、单价、阶梯价、超时、广播数据模式
- 关闭连接时若阀门仍开启，先发送关阀帧再释放连接

## 发布包

预编译的 Android APK 和 Windows exe 见
[Releases](https://github.com/q123456753212-glitch/water-meter/releases)。

- Windows 安装版：`WaterMeter-1.0.0-setup.exe`
- Windows 绿色版：`WaterMeter-1.0.0-portable-windows-x64.zip`
- Android 调试版：`water_meter-1.0.0-debug.apk`

## 协议速查

`[03][cmd][16 字节密文载荷][CRC16 lo][CRC hi]`（20 字节帧）

- CRC16-XMODEM 覆盖前 18 字节，明文附在帧尾
- 只有 `[2..17]` 被 AES-128-ECB/NoPadding 加密
- 握手 tokenKey = `"ZSKJ-SKJ"`(8) + 设备编号 LE32 + 广播厂商数据前 4 字节
- 会话 key = `"ZSKJ-SKJ"` + 8 个随机字节（0~99），随 `0x0F` 下发

## 注意

