# Battery access on Android 11 / ColorOS 11.1

The previous Settings row opened only Android's generic battery-optimization list. When the OEM list omits an installed app, that does not prove the app is already exempt. Observatory 0.5.1 reads the current package's status with PowerManager.isIgnoringBatteryOptimizations, reports unknown if the query fails, and displays Android exemption separately from device-specific background restrictions.

From Settings → Access → Battery optimization, an explicitly selected Request battery exemption action opens Android's per-app consent dialog (ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS with package:dev.observatory.probe.release). The manifest declares REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, which is required to request the system dialog; it does not grant the exemption. No automatic request is made at startup, and exemption is optional. If the dialog cannot be resolved, the app tries its own application-details screen and then the system list. Returning to Observatory refreshes actual status, rather than assuming the user granted anything.

OPPO's official ColorOS 11–11.1 path: Settings → App management → App list → Observatory → Battery usage → Allow background activity. The app-info link opens the exact current package, useful when two Observatory versions coexist. That OEM setting is separate; Android's API does not verify it. A system exemption may help the core local collector when Doze delays work, but can cost battery and does not guarantee scheduling, background execution or immunity from force-stop. The user can decline or revoke it at any time. No hidden persistence, root, accessibility workaround or vendor-private activity is used.

Primary sources:
- Android Doze/App Standby and acceptable exemption requests: https://developer.android.com/training/monitoring-device-state/doze-standby
- Android Settings intent actions: https://developer.android.com/reference/android/provider/Settings#ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
- Android PowerManager status: https://developer.android.com/reference/android/os/PowerManager#isIgnoringBatteryOptimizations(java.lang.String)
- OPPO ColorOS 11–11.1 support path: https://support.oppo.com/ma/answer/?aid=neu1280

The package remains dev.observatory.probe.release. 0.5.1 uses versionCode 7 and is intended to be signed with the existing owner release certificate, preserving app data and settings. A test-only signature must not be distributed as an update.
