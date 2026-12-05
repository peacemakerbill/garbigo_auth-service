package com.garbigo.auth.security;

import com.garbigo.auth.enums.DeviceStatus;
import com.garbigo.auth.enums.RiskLevel;

public final class SignInNoticePolicy {

    public enum Notice {
        NONE,
        NEW_DEVICE,
        UNTRUSTED_DEVICE,
        SUSPICIOUS,
        EVERY_SIGN_IN
    }

    public record Settings(
            boolean loginEmailNotifications,
            boolean newDeviceAlerts,
            boolean notifyUntrustedDevices,
            boolean suspiciousLoginAlerts,
            boolean notifyEverySignIn) {
    }

    private SignInNoticePolicy() {
    }

    public static Notice decide(Settings settings, DeviceStatus deviceStatus, RiskLevel risk,
                                boolean recentlyNotifiedSameFingerprint, boolean recentSuspiciousAlert) {

        if (settings.suspiciousLoginAlerts() && risk != RiskLevel.LOW) {
            if (!recentSuspiciousAlert) {
                return Notice.SUSPICIOUS;
            }
            if (!settings.notifyEverySignIn()) {
                return Notice.NONE;
            }
        }

        if (!settings.loginEmailNotifications()) {
            return Notice.NONE;
        }

        // Every sign-in is announced, on a trusted device too and with no waiting time between two on the same device.
        if (settings.notifyEverySignIn()) {
            return deviceStatus == DeviceStatus.NEW && settings.newDeviceAlerts() ? Notice.NEW_DEVICE : Notice.EVERY_SIGN_IN;
        }

        if (recentlyNotifiedSameFingerprint) {
            return Notice.NONE;
        }

        if (deviceStatus == DeviceStatus.NEW && settings.newDeviceAlerts()) {
            return Notice.NEW_DEVICE;
        }

        if (deviceStatus == DeviceStatus.RECOGNIZED && settings.notifyUntrustedDevices()) {
            return Notice.UNTRUSTED_DEVICE;
        }

        return Notice.NONE;
    }
}
