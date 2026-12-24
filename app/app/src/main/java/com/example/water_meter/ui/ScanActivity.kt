package com.example.water_meter.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.example.water_meter.R
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 扫码页：CameraX 取景 + ML Kit 条码识别（二维码 / 一维条码都能识别），
 * 结果通过 [EXTRA_RESULT] 返回给 MainActivity。
 * 另外支持从相册选一张图片识别，作为摄像头识别不了时的兜底。
 */
class ScanActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_RESULT = "result"
    }

    private lateinit var previewView: PreviewView
    private lateinit var hintText: TextView

    private var cameraProvider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var scanner: BarcodeScanner? = null
    private var executor: ExecutorService? = null

    @Volatile
    private var finished = false

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            toast("需要相机权限才能扫码，可先从相册选择图片")
            hintText.text = "没有相机权限，请从相册选择图片"
        }
    }

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) decodeImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_scan)
        title = "扫码连接"

        previewView = findViewById(R.id.previewView)
        hintText = findViewById(R.id.hintText)
        scanner = BarcodeScanning.getClient()
        executor = Executors.newSingleThreadExecutor()

        findViewById<Button>(R.id.btnPick).setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        analysis?.clearAnalyzer()
        cameraProvider?.unbindAll()
        scanner?.close()
        executor?.shutdown()
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetResolution(android.util.Size(1280, 960))
                    .build()
                imageAnalysis.setAnalyzer(executor!!) { image -> analyze(image) }
                analysis = imageAnalysis

                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis
                )
            } catch (e: Exception) {
                toast("相机启动失败：${e.message}")
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(image: ImageProxy) {
        val media = image.image
        if (media == null || finished) {
            image.close()
            return
        }
        val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
        scanner?.process(input)
            ?.addOnSuccessListener { barcodes ->
                val value = barcodes.firstOrNull { !it.rawValue.isNullOrEmpty() }?.rawValue
                if (value != null && !finished) {
                    finished = true
                    returnResult(value)
                }
            }
            ?.addOnCompleteListener { image.close() }
    }

    private fun decodeImage(uri: Uri) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (maxDim / sample > 2000) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
            if (bitmap == null) {
                toast("图片读取失败")
                return
            }
            val input = InputImage.fromBitmap(bitmap, 0)
            scanner?.process(input)
                ?.addOnSuccessListener { barcodes ->
                    val value = barcodes.firstOrNull { !it.rawValue.isNullOrEmpty() }?.rawValue
                    if (value != null) {
                        finished = true
                        returnResult(value)
                    } else {
                        toast("图片里没有识别到二维码 / 条形码")
                    }
                }
                ?.addOnFailureListener { toast("识别失败：${it.message}") }
        } catch (e: Exception) {
            toast("图片读取失败：${e.message}")
        }
    }

    private fun returnResult(value: String) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, value))
        finish()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
