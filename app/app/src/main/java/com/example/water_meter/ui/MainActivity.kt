package com.example.water_meter.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelUuid
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.water_meter.R
import com.example.water_meter.ble.DeviceItem
import com.example.water_meter.data.Prefs
import com.example.water_meter.protocol.Protocol
import com.example.water_meter.protocol.toHex

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var btnScan: Button
    private lateinit var deviceAdapter: DeviceAdapter
    private lateinit var deviceList: RecyclerView
    private lateinit var lastSection: View
    private lateinit var lastDevice: TextView

    private val bluetoothManager by lazy {
        getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    }
    private val found = LinkedHashMap<String, DeviceItem>()
    private var scanning = false
    private var targetDeviceNumber: Int? = null
    private var pendingScanAfterEnable = false

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            runOnUiThread { onDeviceFound(result) }
        }

        override fun onScanFailed(errorCode: Int) {
            runOnUiThread {
                scanning = false
                btnScan.text = "开始扫描"
                statusText.text = "扫描失败：$errorCode"
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) {
            if (pendingScanAfterEnable) {
                pendingScanAfterEnable = false
                startScan()
            }
        } else {
            toast("需要蓝牙权限才能扫描设备")
        }
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            if (pendingScanAfterEnable) {
                pendingScanAfterEnable = false
                startScan()
            }
        } else {
            pendingScanAfterEnable = false
            toast("蓝牙未开启")
        }
    }

    private val qrLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val content = result.data?.getStringExtra(ScanActivity.EXTRA_RESULT)
            if (!content.isNullOrEmpty()) handleQr(content)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        title = "水控表"

        statusText = findViewById(R.id.statusText)
        btnScan = findViewById(R.id.btnScan)
        deviceList = findViewById(R.id.deviceList)
        lastSection = findViewById(R.id.lastSection)
        lastDevice = findViewById(R.id.lastDevice)
        lastDevice.setOnClickListener { connectLastDevice() }

        deviceAdapter = DeviceAdapter { item -> connect(item) }
        deviceList.layoutManager = LinearLayoutManager(this)
        deviceList.adapter = deviceAdapter

        findViewById<Button>(R.id.btnQr).setOnClickListener {
            qrLauncher.launch(Intent(this, ScanActivity::class.java))
        }
        findViewById<Button>(R.id.btnManual).setOnClickListener { askManualNumber() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        btnScan.setOnClickListener {
            if (scanning) {
                stopScan()
                statusText.text = "已停止扫描"
            } else {
                targetDeviceNumber = null
                ensurePermissions { startScan() }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        stopScan()
    }

    override fun onResume() {
        super.onResume()
        refreshLastDevice()
    }

    /** 有记录才显示“上次使用设备”，没有就整块隐藏。 */
    private fun refreshLastDevice() {
        val number = Prefs.lastDeviceNumber(this)
        if (number == null) {
            lastSection.visibility = View.GONE
        } else {
            lastSection.visibility = View.VISIBLE
            lastDevice.text = "编号 $number（点击连接）"
        }
    }

    private fun connectLastDevice() {
        val number = Prefs.lastDeviceNumber(this) ?: return
        targetDeviceNumber = number
        statusText.text = "上次设备编号 $number，正在扫描匹配设备…"
        ensurePermissions { startScan() }
    }

    private fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun ensurePermissions(action: () -> Unit) {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            action()
        } else {
            pendingScanAfterEnable = true
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        val adapter = bluetoothManager.adapter
        if (adapter == null) {
            toast("此设备不支持蓝牙")
            return
        }
        if (!adapter.isEnabled) {
            pendingScanAfterEnable = true
            try {
                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (e: SecurityException) {
                toast("请先开启蓝牙")
            }
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            toast("无法获取 BLE 扫描器")
            return
        }
        found.clear()
        deviceAdapter.submit(emptyList())
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(Protocol.SERVICE_UUID))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(listOf(filter), settings, scanCallback)
            scanning = true
            btnScan.text = "停止扫描"
            statusText.text = "正在扫描（服务 FFF0）…"
        } catch (e: SecurityException) {
            toast("缺少蓝牙扫描权限")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!scanning) return
        scanning = false
        btnScan.text = "开始扫描"
        try {
            bluetoothManager.adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun onDeviceFound(result: ScanResult) {
        val record = result.scanRecord
        val name = record?.deviceName
            ?: try {
                result.device.name
            } catch (e: Exception) {
                null
            } ?: ""
        val raw = record?.bytes ?: ByteArray(0)
        val digits = name.filter { it.isDigit() }
        val number = if (digits.isNotEmpty()) digits.toIntOrNull() else null
        val item = DeviceItem(result.device.address, name, result.rssi, number, raw)
        found[result.device.address] = item
        deviceAdapter.submit(found.values.sortedByDescending { it.rssi })

        val target = targetDeviceNumber
        if (target != null && number == target) {
            stopScan()
            connect(item)
        }
    }

    private fun connect(item: DeviceItem) {
        val number = targetDeviceNumber ?: item.deviceNumber
        if (number == null) {
            toast("未识别设备编号，请先扫码或手动输入编号")
            return
        }
        stopScan()
        val intent = Intent(this, ControlActivity::class.java)
        intent.putExtra(ControlActivity.EXTRA_ADDRESS, item.address)
        intent.putExtra(ControlActivity.EXTRA_NAME, item.name)
        intent.putExtra(ControlActivity.EXTRA_NUMBER, number)
        intent.putExtra(ControlActivity.EXTRA_RAW, item.rawScan.toHex())
        startActivity(intent)
    }

    private fun handleQr(content: String) {
        val number = parseDeviceNumber(content)
        if (number == null) {
            toast("二维码中没有设备编号：$content")
            return
        }
        targetDeviceNumber = number
        statusText.text = "二维码编号 $number，正在扫描匹配设备…"
        ensurePermissions { startScan() }
    }

    private fun parseDeviceNumber(content: String): Int? {
        val last = content.substringAfterLast('=', content)
        val digits = last.filter { it.isDigit() }
        val all = digits.ifEmpty { content.filter { it.isDigit() } }
        return all.toIntOrNull()
    }

    private fun askManualNumber() {
        val edit = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "设备编号（数字）"
        }
        AlertDialog.Builder(this)
            .setTitle("手动输入设备编号")
            .setView(edit)
            .setPositiveButton("确定") { _, _ ->
                val number = edit.text.toString().filter { it.isDigit() }.toIntOrNull()
                if (number == null) {
                    toast("请输入数字")
                } else {
                    targetDeviceNumber = number
                    statusText.text = "目标编号 $number，正在扫描匹配设备…"
                    ensurePermissions { startScan() }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
