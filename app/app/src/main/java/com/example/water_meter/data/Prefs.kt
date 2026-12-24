package com.example.water_meter.data

import android.content.Context
import android.content.SharedPreferences

/** 本地参数（无服务端，全部手动配置）。 */
data class WaterParams(
    val userId: Int = 1,
    val balance: Int = 100000,
    val prepay: Int = 1000,
    val workMode: Int = 32,
    val pulses: Int = 100,
    val waterVolume: Int = 1000,
    val unitPrice: Int = 400,
    val ladderPrice0: Int = 0,
    val ladderPrice1: Int = 0,
    val ladderWater0: Int = 0,
    val ladderWater1: Int = 0,
    val outTime: Int = 16,
    val advMode: Int = 0
)

object Prefs {
    private const val NAME = "water_prefs"

    private fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun load(ctx: Context): WaterParams {
        val p = sp(ctx)
        val d = WaterParams()
        return WaterParams(
            userId = p.getInt("userId", d.userId),
            balance = p.getInt("balance", d.balance),
            prepay = p.getInt("prepay", d.prepay),
            workMode = p.getInt("workMode", d.workMode),
            pulses = p.getInt("pulses", d.pulses),
            waterVolume = p.getInt("waterVolume", d.waterVolume),
            unitPrice = p.getInt("unitPrice", d.unitPrice),
            ladderPrice0 = p.getInt("ladderPrice0", d.ladderPrice0),
            ladderPrice1 = p.getInt("ladderPrice1", d.ladderPrice1),
            ladderWater0 = p.getInt("ladderWater0", d.ladderWater0),
            ladderWater1 = p.getInt("ladderWater1", d.ladderWater1),
            outTime = p.getInt("outTime", d.outTime),
            advMode = p.getInt("advMode", d.advMode)
        )
    }

    fun save(ctx: Context, w: WaterParams) {
        sp(ctx).edit()
            .putInt("userId", w.userId)
            .putInt("balance", w.balance)
            .putInt("prepay", w.prepay)
            .putInt("workMode", w.workMode)
            .putInt("pulses", w.pulses)
            .putInt("waterVolume", w.waterVolume)
            .putInt("unitPrice", w.unitPrice)
            .putInt("ladderPrice0", w.ladderPrice0)
            .putInt("ladderPrice1", w.ladderPrice1)
            .putInt("ladderWater0", w.ladderWater0)
            .putInt("ladderWater1", w.ladderWater1)
            .putInt("outTime", w.outTime)
            .putInt("advMode", w.advMode)
            .apply()
    }

    fun reset(ctx: Context) {
        save(ctx, WaterParams())
    }

    private const val KEY_LAST_DEVICE_NUMBER = "lastDeviceNumber"

    /** 上次成功读取（连接）的设备编号；没有记录返回 null。 */
    fun lastDeviceNumber(ctx: Context): Int? {
        val v = sp(ctx).getInt(KEY_LAST_DEVICE_NUMBER, -1)
        return if (v >= 0) v else null
    }

    /** 只保留一个：每次连接成功后覆盖。 */
    fun setLastDeviceNumber(ctx: Context, number: Int) {
        sp(ctx).edit().putInt(KEY_LAST_DEVICE_NUMBER, number).apply()
    }
}
