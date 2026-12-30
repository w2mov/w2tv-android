#!/usr/bin/env bash
# Tira as capturas do app W2TV no emulador. Uso: screenshots.sh tv|celular
set -x
KIND="$1"
mkdir -p shots
P=br.com.w2tv.app
shot() { sleep "$2"; adb exec-out screencap -p > "shots/${KIND}-$1.png"; }
adb install -r w2tv.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell settings put system screen_off_timeout 1800000
if [ "$KIND" = "celular" ]; then adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 0; fi
# 1) tela inicial (abertura + carregamento)
adb shell am start -n $P/.SplashActivity
shot 1-inicio 45
echo "----- tela atual -----"; adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | head -3 || true
echo "----- log do app -----"; adb logcat -d | grep -iE "w2tv|ActivityTaskManager|ActivityManager: (Process|Kill)|WindowManager.*w2tv|AndroidRuntime|DEBUG" | tail -60 || true
# 1b) TV: anda pela fileira "Novos episódios" (efeito do card parado no começo e o "Mostrar mais" no fim)
if [ "$KIND" = "tv" ]; then
  adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 2
  for i in 1 2 3; do adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1; done
  shot 1b-fileira-meio 2
  for i in 1 2 3 4 5 6 7; do adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 1; done
  shot 1c-fileira-fim 2
  adb shell input keyevent KEYCODE_DPAD_UP; sleep 1; adb shell input keyevent KEYCODE_DPAD_UP; sleep 2
fi
# 2) tela inicial rolada (fileiras)
if [ "$KIND" = "celular" ]; then adb shell input swipe 540 1900 540 900 800; sleep 2; else for i in 1 2 3 4; do adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; done; fi
shot 2-fileiras 6
# 2b) menu ☰ (tecla Menu do controle)
adb shell input keyevent KEYCODE_MENU
shot 2b-menu 3
adb shell input keyevent KEYCODE_BACK; sleep 1
# 3) tela do programa W2CAST
adb shell am start -a android.intent.action.VIEW -d "https://w2tv.com.br/#/programa/0" -n $P/.LinkActivity
shot 3-programa 20
adb shell input keyevent KEYCODE_DPAD_DOWN; adb shell input keyevent KEYCODE_DPAD_DOWN
shot 4-programa-grade 6
# 5) busca
adb shell am start -a android.intent.action.SEARCH -n $P/.LinkActivity --es query "W2CAST"
shot 5-busca 15
adb shell input keyevent KEYCODE_BACK; sleep 2
shot 5b-busca-sem-teclado 3
# 6) player (último vídeo do canal)
adb shell am start -a android.intent.action.VIEW -d "https://w2tv.com.br/#/programa/1" -n $P/.LinkActivity
sleep 15
adb shell input keyevent KEYCODE_DPAD_DOWN; sleep 1; adb shell input keyevent KEYCODE_DPAD_CENTER
shot 6-player 30
adb shell input keyevent KEYCODE_DPAD_UP
shot 7-player-botoes 3
ls -la shots
echo "----- erros do app (se tiver) -----"; adb logcat -d -s AndroidRuntime:E | tail -40 || true

echo "----- live -----"; adb logcat -d -s W2TV-Live | tail -20 || true
