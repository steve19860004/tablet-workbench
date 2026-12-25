#!/bin/bash
mkdir -p shots; A="adb shell"
adb install -r Shizuku.apk; adb install -r app.apk; adb install -r player.apk; adb install -r player2.apk
$A pm grant tw.local.workbench moe.shizuku.manager.permission.API_V23
$A pm grant tw.local.workbench android.permission.POST_NOTIFICATIONS
$A appops set tw.local.workbench SYSTEM_ALERT_WINDOW allow
LIB=$($A pm path moe.shizuku.privileged.api | sed 's/package://; s#/base.apk##' | tr -d '\r')
$A "$LIB/lib/x86_64/libshizuku.so"; sleep 4
adb logcat -G 8M; adb logcat -c
python3 ci/test.py
echo "=== LOGCAT"
adb logcat -d | grep -E ' [WEI] Workbench| E AndroidRuntime|FATAL|ANR in|tw.local.workbench.*(died|crash|Exception)|InputDispatcher.*(ANR|focused)' | tail -80
exit 0
