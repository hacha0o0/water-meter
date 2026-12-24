package com.watermeter.core;

/**
 * 本地水表参数（无服务端，全部手动配置）。
 * 金额单位均为“分”，脉冲系数单位为“脉冲/升”。
 */
public record WaterParams(
        int userId,
        int balance,
        int prepay,
        int workMode,
        int pulses,
        int waterVolume,
        int unitPrice,
        int ladderPrice0,
        int ladderPrice1,
        int ladderWater0,
        int ladderWater1,
        int outTime,
        int advMode
) {

    public static WaterParams defaults() {
        return new WaterParams(
                1,          // userId
                100000,     // balance
                1000,       // prepay
                32,         // workMode
                100,        // pulses
                1000,       // waterVolume
                400,        // unitPrice
                0,          // ladderPrice0
                0,          // ladderPrice1
                0,          // ladderWater0
                0,          // ladderWater1
                16,         // outTime
                0           // advMode
        );
    }
}
