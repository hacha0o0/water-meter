package com.example.water_meter.ui

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.water_meter.R
import com.example.water_meter.data.Prefs
import com.example.water_meter.data.WaterParams

class SettingsActivity : AppCompatActivity() {

    private lateinit var etUserId: EditText
    private lateinit var etBalance: EditText
    private lateinit var etPrepay: EditText
    private lateinit var etWorkMode: EditText
    private lateinit var etPulses: EditText
    private lateinit var etWaterVolume: EditText
    private lateinit var etUnitPrice: EditText
    private lateinit var etLadderPrice0: EditText
    private lateinit var etLadderPrice1: EditText
    private lateinit var etLadderWater0: EditText
    private lateinit var etLadderWater1: EditText
    private lateinit var etOutTime: EditText
    private lateinit var etAdvMode: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        title = "参数设置"

        etUserId = findViewById(R.id.etUserId)
        etBalance = findViewById(R.id.etBalance)
        etPrepay = findViewById(R.id.etPrepay)
        etWorkMode = findViewById(R.id.etWorkMode)
        etPulses = findViewById(R.id.etPulses)
        etWaterVolume = findViewById(R.id.etWaterVolume)
        etUnitPrice = findViewById(R.id.etUnitPrice)
        etLadderPrice0 = findViewById(R.id.etLadderPrice0)
        etLadderPrice1 = findViewById(R.id.etLadderPrice1)
        etLadderWater0 = findViewById(R.id.etLadderWater0)
        etLadderWater1 = findViewById(R.id.etLadderWater1)
        etOutTime = findViewById(R.id.etOutTime)
        etAdvMode = findViewById(R.id.etAdvMode)

        fill(Prefs.load(this))

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            save()
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<Button>(R.id.btnReset).setOnClickListener {
            Prefs.reset(this)
            fill(Prefs.load(this))
            Toast.makeText(this, "已恢复默认", Toast.LENGTH_SHORT).show()
        }
    }

    private fun fill(p: WaterParams) {
        etUserId.setText(p.userId.toString())
        etBalance.setText(p.balance.toString())
        etPrepay.setText(p.prepay.toString())
        etWorkMode.setText(p.workMode.toString())
        etPulses.setText(p.pulses.toString())
        etWaterVolume.setText(p.waterVolume.toString())
        etUnitPrice.setText(p.unitPrice.toString())
        etLadderPrice0.setText(p.ladderPrice0.toString())
        etLadderPrice1.setText(p.ladderPrice1.toString())
        etLadderWater0.setText(p.ladderWater0.toString())
        etLadderWater1.setText(p.ladderWater1.toString())
        etOutTime.setText(p.outTime.toString())
        etAdvMode.setText(p.advMode.toString())
    }

    private fun save() {
        val d = WaterParams()
        Prefs.save(
            this,
            WaterParams(
                userId = etUserId.intOr(d.userId),
                balance = etBalance.intOr(d.balance),
                prepay = etPrepay.intOr(d.prepay),
                workMode = etWorkMode.intOr(d.workMode),
                pulses = etPulses.intOr(d.pulses),
                waterVolume = etWaterVolume.intOr(d.waterVolume),
                unitPrice = etUnitPrice.intOr(d.unitPrice),
                ladderPrice0 = etLadderPrice0.intOr(d.ladderPrice0),
                ladderPrice1 = etLadderPrice1.intOr(d.ladderPrice1),
                ladderWater0 = etLadderWater0.intOr(d.ladderWater0),
                ladderWater1 = etLadderWater1.intOr(d.ladderWater1),
                outTime = etOutTime.intOr(d.outTime),
                advMode = etAdvMode.intOr(d.advMode)
            )
        )
    }

    private fun EditText.intOr(def: Int): Int = text.toString().trim().toIntOrNull() ?: def
}
