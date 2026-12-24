package com.example.water_meter.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.water_meter.R
import com.example.water_meter.ble.BleClient
import com.example.water_meter.data.Prefs
import com.example.water_meter.protocol.Protocol
import com.example.water_meter.protocol.hexToBytes
import com.example.water_meter.protocol.toHex
import java.io.ByteArrayOutputStream
import java.util.Calendar

class ControlActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ADDRESS = "address"
        const val EXTRA_NAME = "name"
        const val EXTRA_NUMBER = "deviceNumber"
        const val EXTRA_RAW = "raw"
    }

    private lateinit var statusText: TextView
    private lateinit var deviceText: TextView
    private lateinit var usageText: TextView
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var btnOpen: Button
    private lateinit var btnClose: Button
    private lateinit var btnEnd: Button
    private lateinit var btnHistory: Button
    private lateinit var btnRehandshake: Button
    private lateinit var btnDisconnect: Button

    private lateinit var ble: BleClient
    private var params: com.example.water_meter.data.WaterParams? = null
    private var sessionKey: ByteArray = ByteArray(0)
    private var tokenKey: ByteArray = ByteArray(0)
    private var deviceNumber: Int = 0
    private var address: String = ""
    private var deviceName: String = ""
    private var connected = false
    private var ready = false
    private var valveOpen = false
    private var expected = -1

    private val handler = Handler(Looper.getMainLooper())
    private val rxBuffer = ByteArrayOutputStream()
    private val logBuf = StringBuilder()

    private val timeoutRunnable = Runnable {
        if (expected != -1) {
            val e = expected
            expected = -1
            log("等待 0x%02X 响应超时".format(e))
            statusText.text = "等待响应超时"
        }
    }

    private val bleListener = object : BleClient.Listener {
        override fun onReady() {
            connected = true
            // 连接成功才记为“上次使用设备”，只保留最新一个编号
            Prefs.setLastDeviceNumber(this@ControlActivity, deviceNumber)
            log("服务就绪，1 秒后发送握手")
            handler.postDelayed({ sendToken() }, 1000)
        }

        override fun onNotify(data: ByteArray) {
            handleRaw(data)
        }

        override fun onDisconnected() {
            connected = false
            ready = false
            setButtons()
            statusText.text = "蓝牙已断开"
            log("蓝牙已断开")
        }

        override fun onError(message: String) {
            log("错误：$message")
            statusText.text = message
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_control)

        statusText = findViewById(R.id.statusText)
        deviceText = findViewById(R.id.deviceText)
        usageText = findViewById(R.id.usageText)
        logText = findViewById(R.id.logText)
        logScroll = findViewById(R.id.logScroll)
        btnOpen = findViewById(R.id.btnOpen)
        btnClose = findViewById(R.id.btnClose)
        btnEnd = findViewById(R.id.btnEnd)
        btnHistory = findViewById(R.id.btnHistory)
        btnRehandshake = findViewById(R.id.btnRehandshake)
        btnDisconnect = findViewById(R.id.btnDisconnect)

        address = intent.getStringExtra(EXTRA_ADDRESS).orEmpty()
        deviceName = intent.getStringExtra(EXTRA_NAME).orEmpty()
        deviceNumber = intent.getIntExtra(EXTRA_NUMBER, 0)
        val raw = hexToBytes(intent.getStringExtra(EXTRA_RAW).orEmpty())
        if (address.isEmpty()) {
            finish()
            return
        }
        title = deviceName.ifEmpty { "连接水表" }

        params = Prefs.load(this)
        val p = params!!
        sessionKey = Protocol.newSessionKey()
        tokenKey = Protocol.buildTokenKey(
            deviceNumber,
            Protocol.advertisDataForToken(raw, p.advMode)
        )

        deviceText.text = "设备：$deviceName\n地址：$address\n编号：$deviceNumber\n" +
            "广播：${raw.toHex()}"

        btnOpen.setOnClickListener { if (ready) sendOnOff(1) else toast("尚未完成握手") }
        btnClose.setOnClickListener { if (ready) sendOnOff(0) else toast("尚未完成握手") }
        btnEnd.setOnClickListener { if (ready) sendEndUse() else toast("尚未完成握手") }
        btnHistory.setOnClickListener {
            if (connected && ready) sendHistory() else toast("尚未就绪")
        }
        btnRehandshake.setOnClickListener {
            if (connected) sendToken() else toast("尚未连接")
        }
        btnDisconnect.setOnClickListener { disconnectAndFinish() }

        setButtons()

        ble = BleClient(this, bleListener)
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null) {
            statusText.text = "设备不支持蓝牙"
            return
        }
        try {
            ble.connect(adapter.getRemoteDevice(address))
            statusText.text = "正在连接…"
            log("开始连接 $address")
        } catch (e: SecurityException) {
            statusText.text = "缺少蓝牙连接权限"
            log("缺少蓝牙连接权限")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        if (::ble.isInitialized) ble.disconnect()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (valveOpen && ready && connected) {
            disconnectAndFinish()
        } else {
            super.onBackPressed()
        }
    }

    private fun disconnectAndFinish() {
        if (valveOpen && ready && connected) {
            log("阀门仍开启，先发送关阀再断开")
            statusText.text = "正在关阀并断开…"
            try {
                sendOnOff(0)
            } catch (_: Exception) {
            }
            handler.postDelayed({
                try {
                    ble.disconnect()
                } catch (_: Exception) {
                }
                connected = false
                ready = false
                valveOpen = false
                finish()
            }, 800)
        } else {
            try {
                ble.disconnect()
            } catch (_: Exception) {
            }
            connected = false
            ready = false
            valveOpen = false
            log("已断开连接")
            finish()
        }
    }

    private fun setButtons() {
        btnOpen.isEnabled = ready
        btnClose.isEnabled = ready
        btnEnd.isEnabled = ready
        btnHistory.isEnabled = ready
        btnRehandshake.isEnabled = connected
    }

    private fun send(frame: ByteArray, label: String) {
        log("TX[$label] ${frame.toHex()}")
        ble.write(frame)
    }

    private fun expect(cmd: Int) {
        expected = cmd
        handler.removeCallbacks(timeoutRunnable)
        handler.postDelayed(timeoutRunnable, 8000)
    }

    private fun sendToken() {
        send(Protocol.buildToken(sessionKey, tokenKey, Calendar.getInstance()), "握手")
        expect(0x8F)
    }

    private fun sendHistory() {
        val p = params ?: return
        send(Protocol.buildHistory(deviceNumber, p.userId, sessionKey), "历史")
        expect(0x86)
    }

    private fun sendUnitPrice() {
        val p = params ?: return
        send(
            Protocol.buildUnitPrice(
                p.workMode, p.pulses, p.waterVolume, p.unitPrice,
                p.ladderPrice0, p.ladderPrice1, p.ladderWater0, p.ladderWater1,
                p.outTime, sessionKey
            ),
            "单价"
        )
        expect(0x81)
    }

    private fun sendUserData() {
        val p = params ?: return
        send(
            Protocol.buildUserData(deviceNumber, p.userId, p.balance, p.prepay, sessionKey),
            "用户"
        )
        expect(0x82)
    }

    private fun sendOnOff(on: Int) {
        val p = params ?: return
        send(Protocol.buildOnOff(deviceNumber, p.userId, on, sessionKey), if (on == 1) "开阀" else "关阀")
        expect(0x84)
    }

    private fun sendEndUse() {
        val p = params ?: return
        send(Protocol.buildEndUse(deviceNumber, p.userId, sessionKey), "结束用水")
        expect(0x83)
    }

    private fun handleRaw(data: ByteArray) {
        log("RX ${data.toHex()}")
        rxBuffer.write(data)
        val buf = rxBuffer.toByteArray()
        rxBuffer.reset()
        var offset = 0
        while (buf.size - offset >= 20) {
            val frame = buf.copyOfRange(offset, offset + 20)
            offset += 20
            handleFrame(frame)
        }
        if (offset < buf.size) {
            rxBuffer.write(buf, offset, buf.size - offset)
        }
    }

    private fun handleFrame(encrypted: ByteArray) {
        val r = try {
            Protocol.decryptFrame(encrypted, sessionKey)
        } catch (e: Exception) {
            log("解密失败：${e.message}")
            return
        }
        if ((r[0].toInt() and 0xFF) != 0x03) {
            log("未知帧头：${r[0].toInt() and 0xFF}")
            return
        }
        val b = IntArray(20) { r[it].toInt() and 0xFF }
        val cmd = b[1]
        if (expected == cmd) {
            expected = -1
            handler.removeCallbacks(timeoutRunnable)
        }

        when (cmd) {
            0x8F -> {
                if (b[2] != 0) {
                    showError(b[2])
                    return
                }
                log("握手成功 硬件版本 ${b[4]}.${b[5]} 软件版本 ${b[6]}.${b[7]}")
                if (b[8] > 0) {
                    sendHistory()
                } else {
                    sendUnitPrice()
                }
            }
            0x86 -> {
                val uid = le32(b, 2)
                val money = le16(b, 6)
                val pulses = le16(b, 10)
                val date = "20%02X-%02X-%02X %02X:%02X:%02X".format(
                    b[12], b[13], b[14], b[15], b[16], b[17]
                )
                log("历史记录：用户 $uid，金额 ${money / 100.0} 元，脉冲 $pulses，时间 $date")
                sendUnitPrice()
            }
            0x81 -> {
                if (b[2] == 0) {
                    log("单价设置成功")
                    sendUserData()
                } else {
                    showError(b[2])
                }
            }
            0x82 -> {
                if (b[2] == 0) {
                    log("用户数据设置成功，可以开阀/关阀")
                    ready = true
                    statusText.text = "已就绪"
                    setButtons()
                } else {
                    showError(b[2])
                }
            }
            0x84 -> {
                if (b[2] != 0) {
                    showError(b[2])
                } else if (b[3] == 0) {
                    valveOpen = false
                    log("关阀成功")
                    statusText.text = "已就绪（阀门关闭）"
                } else {
                    valveOpen = true
                    log("开阀成功")
                    statusText.text = "已就绪（阀门开启）"
                }
            }
            0x83 -> {
                if (b[2] != 0) {
                    showError(b[2])
                    return
                }
                val uid = le32(b, 7)
                val money = le16(b, 11)
                val balance = le16(b, 13)
                val pulses = le16(b, 15)
                valveOpen = false
                val p = params
                val liters = if (p != null && p.pulses > 0) pulses.toDouble() / p.pulses else 0.0
                val text = "结束用水：用户 $uid，消费 ${money / 100.0} 元，" +
                    "余额 ${balance / 100.0} 元，脉冲 $pulses（%.2f 升）".format(liters)
                log(text)
                usageText.text = text
            }
            0x07 -> {
                log("设备请求结束应答（0x07），发送 0x87")
                send(Protocol.buildOverUserData(sessionKey), "应答0x87")
            }
            0x87 -> log("收到 0x87 应答")
            0xA0 -> log("收到 0xA0 应答")
            else -> log("收到响应 0x%02X".format(cmd))
        }
    }

    private fun showError(code: Int) {
        val msg = Protocol.ERROR_MESSAGES[code] ?: "未知错误"
        log("设备返回错误 $code：$msg")
        statusText.text = "错误 $code：$msg"
        ready = false
        setButtons()
    }

    private fun le16(b: IntArray, off: Int): Int = (b[off] and 0xFF) or ((b[off + 1] and 0xFF) shl 8)

    private fun le32(b: IntArray, off: Int): Int =
        (b[off] and 0xFF) or ((b[off + 1] and 0xFF) shl 8) or
            ((b[off + 2] and 0xFF) shl 16) or ((b[off + 3] and 0xFF) shl 24)

    private fun log(line: String) {
        val time = android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis())
        logBuf.append(time).append(' ').append(line).append('\n')
        if (logBuf.length > 20000) {
            logBuf.delete(0, logBuf.length - 16000)
        }
        logText.text = logBuf.toString()
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
