# 水控表 PC 客户端（water_meter_win）

把 Android 版 `water_meter` 移植到 Windows 桌面端：Java 17 + Swing + SimpleJavaBLE，
本地运行、不联网、不登录。协议、握手流程、参数和界面结构均沿用原 Android 版。

## 目录结构（UI 与代码分两个包）

```text
src/main/java/com/watermeter
├── ui/                       # 界面层（Swing）
│   ├── MainFrame.java        # 主窗口，对应 MainActivity
│   ├── ControlFrame.java     # 控制窗口，对应 ControlActivity
│   ├── SettingsDialog.java   # 参数设置，对应 SettingsActivity
│   └── QrScanDialog.java     # 图片扫码，对应 ScanActivity
└── core/                     # 代码层（协议、BLE、存储）
    ├── Protocol.java         # 20 字节帧、AES、CRC16、握手/开关阀等
    ├── Hex.java              # 十六进制工具
    ├── WaterParams.java      # 参数数据
    ├── Prefs.java            # 本地参数存储
    ├── DeviceItem.java       # 扫描设备
    ├── BleScanner.java       # BLE 扫描（SimpleJavaBLE）
    ├── BleClient.java        # BLE 连接、通知、写队列
    └── QrDecoder.java        # ZXing 图片扫码
```

`com.watermeter.ui` 只放界面与交互，`com.watermeter.core` 放可独立测试的业务逻辑。

## 环境

- Windows 10/11，64 位 JDK 17 或更高版本
- 电脑蓝牙适配器（BLE）
- Maven 3.8+
- 原 Android 版使用的 JDK 17 / Android SDK / Gradle 已不再需要

> SimpleJavaBLE 自带 Windows x64 原生库；请使用 64 位 JDK，32 位 JVM 下 Windows BLE 不可用。

## 构建与运行

```bat
cd pc
mvn clean package
java -jar target\water_meter_win-1.0-SNAPSHOT.jar
```

在 IDE 中运行时，启动类为：

```text
com.watermeter.ui.MainFrame
```

也可以直接使用 Maven：

```bat
mvn exec:java
```

单元测试（协议参考向量、本地参数读写）：

```bat
mvn test
```

## Windows exe 打包

已生成两种 exe 产物，打包内容自带 Java 17 运行库，目标电脑无需另装 JDK：

```text
dist\
├── WaterMeter\WaterMeter.exe                  # 绿色免安装版（整个 WaterMeter 文件夹一起拷贝）
├── WaterMeter-1.0.0-portable-windows-x64.zip  # 绿色版压缩包
└── WaterMeter-1.0.0-setup.exe                 # 安装版 exe（可选安装目录，创建开始菜单和桌面快捷方式）
```

直接运行绿色版（在 `pc` 目录下）：

```bat
dist\WaterMeter\WaterMeter.exe
```

重新打包 exe（需要 JDK 17 的 `jpackage`；生成安装版还需要 WiX Toolset 3.x）：

```powershell
cd pc
.\package-exe.ps1
```

脚本会先执行 `mvn clean package`，再生成绿色版目录、绿色版压缩包；如果 `PATH` 中有 WiX 的
`candle.exe` / `light.exe`，还会顺带生成安装版 `dist\WaterMeter-1.0.0-setup.exe`，否则跳过安装版。

手动执行时的关键步骤是先把 fat jar 复制到 `target\jpackage-input`，然后使用：

```bat
jpackage --type app-image --name WaterMeter --app-version 1.0.0 ^
  --input target\jpackage-input --main-jar water_meter_win-1.0-SNAPSHOT.jar ^
  --main-class com.watermeter.ui.MainFrame ^
  --icon packaging\water_meter.ico ^
  --add-modules java.base,java.desktop ^
  --java-options "-Dfile.encoding=UTF-8" ^
  --dest dist
```

生成安装版时把 `--type app-image` 换成 `--type exe`，并加上
`--win-dir-chooser --win-menu --win-shortcut --win-per-user-install`。

## 功能对应关系

- **主窗口**：扫描 / 停止扫描、显示周边 BLE 设备、记住上次使用设备、扫码连接、手动输入编号、参数设置。
- **扫码连接**：PC 端改为选择二维码 / 条形码图片，用 ZXing 识别；识别出的 `=` 后数字作为设备编号，自动扫描名称中数字匹配的设备并连接。
- **连接流程**：连接后自动开启 FFF1 通知并完成握手：
  `0x0F` →（有历史则 `0x06` → `0x86`）→ `0x01` 单价 → `0x02` 用户数据。
- **控制窗口**：开阀 / 关阀 / 结束用水 / 查询历史 / 重新握手 / 断开，显示收发十六进制日志。
- **关闭行为**：若阀门仍开启，先发送 `0x04 0` 关阀，再断开并释放连接。
- **参数存储**：原 SharedPreferences 改为用户目录文件：

  ```text
  %USERPROFILE%\.water_meter_win\water_prefs.properties
  ```

  可用 `-Dwatermeter.prefs=路径` 覆盖。

## 协议

与原 Android 版完全一致（20 字节帧）：

```text
[03][cmd][16 字节密文载荷][CRC16 lo][CRC hi]
```

- CRC16-XMODEM 覆盖前 18 字节，明文附在帧尾。
- 只有 `[2..17]` 被 AES-128-ECB/NoPadding 加密。
- 握手 tokenKey = `"ZSKJ-SKJ"`(8) + 设备编号 LE32 + 广播厂商数据前 4 字节。
- 会话 key = `"ZSKJ-SKJ"` + 8 个随机字节（0~99），随 `0x0F` 下发给设备。
- 协议参考向量沿用原工程 `ProtocolTest`，并已通过测试。

## 与 Android 版的差异

- **扫码方式**：Android 使用 CameraX + ML Kit 实时取景；PC 端不依赖摄像头，改为选择图片识别（二维码和一维条码均可）。
- **BLE 后端**：Android 使用系统 `BluetoothGatt`；PC 端使用 [SimpleJavaBLE](https://github.com/simpleble/simpleble)（Windows WinRT 后端）。
- **服务过滤**：原版扫描时按 FFF0 服务过滤；SimpleBLE 的 Java 接口不暴露广播服务 UUID，因此列表显示周边 BLE 设备，连接时再校验 FFF0/FFF1。
- **广播数据模式 2**：WinRT 后端不提供原始 AD 记录，模式 2 使用由厂商数据重建的广播记录前 4 字节；默认模式 0 和模式 1 不受影响。
- **权限**：PC 端不需要 Android 的蓝牙/定位/相机运行时权限。

## 免责声明

本项目仅供学习、研究和个人合法测试使用，不提供任何明示或暗示的担保。使用者应自行确认对所操作的设备拥有合法使用权限，并遵守所在地法律法规及设备管理方的相关规定。因使用、修改或分发本项目产生的任何直接或间接后果，均由使用者自行承担，项目作者及贡献者不承担任何责任。禁止将本项目用于任何未经授权的设备控制、数据获取或其他违法用途。
