package com.dt17.miunlock;

import java.lang.reflect.Field;

public final class AppConfig {

    private AppConfig() {
    }

    public static String getFirebaseApiKey() {
        return getBuildConfigValue("FIREBASE_API_KEY");
    }

    public static String getXiaomiHmacKeyHex() {
        return getBuildConfigValue("XIAOMI_HMAC_KEY_HEX");
    }

    private static String getBuildConfigValue(String fieldName) {
        try {
            Class<?> buildConfig = Class.forName("com.dt17.miunlock.BuildConfig");
            Field field = buildConfig.getField(fieldName);
            Object value = field.get(null);
            if (value instanceof String && !((String) value).isEmpty()) {
                return (String) value;
            }
            throw new IllegalStateException("Missing " + fieldName
                + ". Configure private.properties before building.");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Build configuration field " + fieldName
                + " is unavailable. Use the Gradle build with private.properties configured.", e);
        }
    }
}
