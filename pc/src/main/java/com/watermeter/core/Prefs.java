package com.watermeter.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * 本地参数存储。PC 端不再使用 Android SharedPreferences，
 * 改为用户目录下的 water_prefs.properties 文件。
 *
 * <p>可通过系统属性 {@code watermeter.prefs} 指定配置文件路径。</p>
 */
public final class Prefs {

    private static final Object LOCK = new Object();
    private static final String KEY_LAST_DEVICE_NUMBER = "lastDeviceNumber";

    private Prefs() {
    }

    private static Path storePath() {
        String override = System.getProperty("watermeter.prefs");
        if (override != null && !override.isBlank()) {
            return Path.of(override);
        }
        return Path.of(System.getProperty("user.home"), ".water_meter_win", "water_prefs.properties");
    }

    private static Properties read() {
        Properties properties = new Properties();
        Path path = storePath();
        if (!Files.isRegularFile(path)) {
            return properties;
        }
        try (InputStream in = Files.newInputStream(path)) {
            properties.load(in);
        } catch (IOException ignored) {
            // 读取失败时使用默认值，避免因本地配置损坏导致程序无法启动
        }
        return properties;
    }

    private static boolean write(Properties properties) {
        Path path = storePath();
        try {
            Path parent = path.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = path.resolveSibling(path.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                properties.store(out, "water_meter_win preferences");
            }
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicMoveFailed) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static int getInt(Properties properties, String key, int defaultValue) {
        String value = properties.getProperty(key);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public static WaterParams load() {
        synchronized (LOCK) {
            Properties properties = read();
            WaterParams defaults = WaterParams.defaults();
            return new WaterParams(
                    getInt(properties, "userId", defaults.userId()),
                    getInt(properties, "balance", defaults.balance()),
                    getInt(properties, "prepay", defaults.prepay()),
                    getInt(properties, "workMode", defaults.workMode()),
                    getInt(properties, "pulses", defaults.pulses()),
                    getInt(properties, "waterVolume", defaults.waterVolume()),
                    getInt(properties, "unitPrice", defaults.unitPrice()),
                    getInt(properties, "ladderPrice0", defaults.ladderPrice0()),
                    getInt(properties, "ladderPrice1", defaults.ladderPrice1()),
                    getInt(properties, "ladderWater0", defaults.ladderWater0()),
                    getInt(properties, "ladderWater1", defaults.ladderWater1()),
                    getInt(properties, "outTime", defaults.outTime()),
                    getInt(properties, "advMode", defaults.advMode())
            );
        }
    }

    public static boolean save(WaterParams params) {
        synchronized (LOCK) {
            Properties properties = read();
            properties.setProperty("userId", Integer.toString(params.userId()));
            properties.setProperty("balance", Integer.toString(params.balance()));
            properties.setProperty("prepay", Integer.toString(params.prepay()));
            properties.setProperty("workMode", Integer.toString(params.workMode()));
            properties.setProperty("pulses", Integer.toString(params.pulses()));
            properties.setProperty("waterVolume", Integer.toString(params.waterVolume()));
            properties.setProperty("unitPrice", Integer.toString(params.unitPrice()));
            properties.setProperty("ladderPrice0", Integer.toString(params.ladderPrice0()));
            properties.setProperty("ladderPrice1", Integer.toString(params.ladderPrice1()));
            properties.setProperty("ladderWater0", Integer.toString(params.ladderWater0()));
            properties.setProperty("ladderWater1", Integer.toString(params.ladderWater1()));
            properties.setProperty("outTime", Integer.toString(params.outTime()));
            properties.setProperty("advMode", Integer.toString(params.advMode()));
            return write(properties);
        }
    }

    public static boolean reset() {
        return save(WaterParams.defaults());
    }

    /** 上次成功连接（读取）的设备编号；没有记录返回 null。 */
    public static Integer lastDeviceNumber() {
        synchronized (LOCK) {
            Properties properties = read();
            int value = getInt(properties, KEY_LAST_DEVICE_NUMBER, -1);
            return value >= 0 ? value : null;
        }
    }

    /** 只保留一个：每次连接成功后覆盖。 */
    public static boolean setLastDeviceNumber(int number) {
        synchronized (LOCK) {
            Properties properties = read();
            properties.setProperty(KEY_LAST_DEVICE_NUMBER, Integer.toString(number));
            return write(properties);
        }
    }
}
