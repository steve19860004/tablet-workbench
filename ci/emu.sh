#!/bin/bash
# 模擬平板上的實測：裝 Shizuku、開手勢、跑一次完整流程，每步截圖
set -x
mkdir -p shots; A="adb shell"
shot(){ adb exec-out screencap -p > shots/$1.png; }
adb install -r Shizuku.apk; adb install -r app.apk
$A pm grant tw.local.workbench moe.shizuku.manager.permission.API_V23
$A pm grant tw.local.workbench android.permission.POST_NOTIFICATIONS
$A appops set tw.local.workbench SYSTEM_ALERT_WINDOW allow
$A settings put global window_animation_scale 1
LIB=$($A pm path moe.shizuku.privileged.api | sed 's/package://; s#/base.apk##' | tr -d '\r')
$A "$LIB/lib/x86_64/libshizuku.so"; sleep 4
adb logcat -c
$A wm size; $A wm density
$A am start -n tw.local.workbench/.MainActivity; sleep 5; shot 01_main
python3 ci/tap.py 啟用工作台; sleep 3; shot 02_enabled
$A am start -a android.settings.SETTINGS; sleep 3
$A am start -n com.android.chrome/com.google.android.apps.chrome.Main; sleep 4
$A am start -a android.intent.action.MAIN -c android.intent.category.APP_CONTACTS; sleep 3
$A am start -a android.settings.SETTINGS; sleep 3; shot 03_before
read W H < <($A wm size | tail -1 | grep -oE '[0-9]+x[0-9]+' | tr x ' ')
$A dumpsys window windows | grep -A12 '工作台角落' | grep -E 'frame|Frame' | head -3
read CX CY < <(python3 ci/corner.py)
$A input swipe $CX $CY $((CX-300)) $((CY-200)) 250; sleep 1; shot 04_opening; sleep 5; shot 05_open
$A am stack list | grep -E 'RootTask|taskId'
$A dumpsys activity activities | grep -E 'ResumedActivity|mFocusedApp' | head
adb logcat -d | grep -iE "Workbench|AndroidRuntime|tw.local|shizuku" | tail -80
