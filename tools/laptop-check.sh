#!/bin/bash
# Installs the laptop APK on a running x86-64 Android 13 (the version Waydroid uses), opens every
# screen, plays a video, and drives it with a virtual USB mouse. Pictures and logs go to out/.
# Usage: tools/laptop-check.sh Voyager-v<version>-laptop.apk
set -u
APK=$1
P=app.voyager
FAILED=0
mkdir -p out
fail() { echo "::error::$1"; FAILED=1; }
shot() { adb exec-out screencap -p > "out/$1.png"; }
crashes() {
  adb logcat -d -b crash > "out/crash-$1.txt"
  if grep -q "Process: $P" "out/crash-$1.txt"; then fail "Voyager crashed: $1"; cat "out/crash-$1.txt"; adb logcat -b crash -c; fi
}
# The words on the screen, for checking what a click or a turn of the wheel did.
said() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml | grep -o 'text="[^"]\+"' > "out/$1.txt"; }
shows() { grep -q "$2" "out/$1.txt" && echo "$1: $2" || { fail "$1 does not show: $2"; head -40 "out/$1.txt"; }; }
open() { adb shell am start -W "$@" | grep -E "Status|Activity|Error"; }

adb root >/dev/null; adb wait-for-device
adb shell getprop ro.product.cpu.abilist
adb install -g "$APK" || { fail "The APK does not install"; exit 1; }
adb shell appops set $P MANAGE_EXTERNAL_STORAGE allow
adb shell settings put global window_animation_scale 0
adb logcat -c; adb logcat -b crash -c

ffmpeg -v error -y -f lavfi -i testsrc=size=1280x720:rate=30 -f lavfi -i sine=frequency=440 -t 20 -c:v libx264 -pix_fmt yuv420p -c:a aac out/clip.mp4
ffmpeg -v error -y -f lavfi -i testsrc=size=1600x900 -frames:v 1 out/photo.png
python3 - <<'PY'
# A five-page PDF, by hand: a big number on each page.
objs = ["<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Count 5/Kids[%s]>>" % " ".join("%d 0 R" % (4 + 2 * i) for i in range(5)),
        "<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>"]
for i in range(5):
    s = "BT /F 300 Tf 200 300 Td (%d) Tj ET" % (i + 1)
    objs += ["<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Resources<</Font<</F 3 0 R>>>>/Contents %d 0 R>>" % (5 + 2 * i),
             "<</Length %d>>stream\n%s\nendstream" % (len(s), s)]
out, at = "%PDF-1.4\n", []
for n, o in enumerate(objs):
    at.append(len(out)); out += "%d 0 obj\n%s\nendobj\n" % (n + 1, o)
x = len(out)
out += "xref\n0 %d\n0000000000 65535 f \n" % (len(objs) + 1) + "".join("%010d 00000 n \n" % a for a in at)
out += "trailer<</Size %d/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF" % (len(objs) + 1, x)
open("out/pages.pdf", "w").write(out)
PY
for f in clip.mp4 photo.png pages.pdf; do adb push out/$f /sdcard/Download/ >/dev/null; done
rm -f out/clip.mp4 out/photo.png out/pages.pdf

for a in Home Files Photo Pdf Editor PdfTools PdfMaker Write Calendar Notes Draw WidgetMaker DesignEditor StickerMaker; do
  open -n $P/.${a}Activity; sleep 5; shot "screen-$a"; crashes "$a"
done

# A mouse with a wheel and a keyboard's Ctrl key, plugged in through Android's own uinput tool.
# Events are Linux's own numbers: 2 0 x and 2 1 y move, 2 8 n turns the wheel, 1 273 is the right button, 1 29 is Ctrl.
reg() { echo "{\"id\":$1,\"command\":\"register\",\"name\":\"$2\",\"vid\":4660,\"pid\":$1,\"bus\":\"usb\",\"configuration\":[$3]}"; }
rep() { echo "{\"id\":$1,\"command\":\"inject\",\"events\":[$2,0,0,0]}"; sleep "$(printf '%d.%03d' $(($3 / 1000)) $(($3 % 1000)))"; }
# mouse <name> <function>: waits until Android has the mouse, plays the function's events, and takes
# the picture while the mouse is still plugged in.
mouse() {
  rm -f out/played
  ( reg 1 "Test mouse" '{"type":100,"data":[1,2]},{"type":101,"data":[272,273,274]},{"type":102,"data":[0,1,8]}'
    reg 2 "Test keyboard" '{"type":100,"data":[1]},{"type":101,"data":[1,16,17,18,19,20,21,29,30,31,44,57]}'
    for i in $(seq 20); do
      sleep 1; [ "$(adb shell dumpsys input < /dev/null | grep -c 'Test mouse\|Test keyboard')" -ge 4 ] && break
    done
    sleep 2; "$2"; touch out/played; sleep 10 ) | adb shell uinput - > "out/input-$1.txt" 2>&1 &
  while [ ! -e out/played ]; do sleep 0.5; done
  sleep 1; shot "mouse-$1"; said "mouse-$1"; wait $!; cat "out/input-$1.txt"; crashes "mouse-$1"
}
open -a android.intent.action.VIEW -t application/pdf -d file:///sdcard/Download/pages.pdf -n $P/.PdfActivity; sleep 5
shot pdf-before; said pdf-before; shows pdf-before 'Page 1 of 5'
pdf_wheel() { rep 1 2,0,5,2,1,5 300; for i in 1 2; do rep 1 2,8,-1 600; done; }
mouse pdf-wheel pdf_wheel
shows mouse-pdf-wheel 'Page 3 of 5'
pdf_ctrl_wheel() { rep 1 2,0,5,2,1,5 300; rep 2 1,29,1 300; for i in 1 2 3 4 5 6; do rep 1 2,8,1 150; done; rep 2 1,29,0 300; }
mouse pdf-ctrl-wheel pdf_ctrl_wheel
shows mouse-pdf-ctrl-wheel 'Page 3 of 5'
# A mouse and keyboard were unplugged and plugged in between these two: the page must have stayed.
cmp -s out/mouse-pdf-wheel.png out/mouse-pdf-ctrl-wheel.png && fail 'Ctrl and the wheel do not zoom the PDF'
open -a android.intent.action.VIEW -t image/png -d file:///sdcard/Download/photo.png -n $P/.PhotoActivity; sleep 5
shot photo-before
photo_wheel() { rep 1 2,0,5,2,1,5 300; for i in 1 2 3 4 5; do rep 1 2,8,1 150; done; }
mouse photo-wheel photo_wheel
cmp -s out/photo-before.png out/mouse-photo-wheel.png && fail 'The wheel does not zoom the photo'
# Right click in Home, held in the middle of a tool's card: it is pinned or let go, as when held.
open -f 0x10008000 -n $P/.HomeActivity; sleep 5; said home-before; shot home-before
home_right_click() { rep 1 2,0,-120,2,1,-60 200; rep 1 2,0,-120,2,1,-60 300; rep 1 1,273,1 120; rep 1 1,273,0 300; }
mouse home-right-click home_right_click
# Home shows Write as one of its four tools until a right click takes the one under the pointer away.
[ "$(grep -cE '"(Files|Write|Calendar|Notes)"' out/home-before.txt)" = 4 ] && [ "$(grep -cE '"(Files|Write|Calendar|Notes)"' out/mouse-home-right-click.txt)" = 3 ] \
  && echo "home-right-click: a tool was let go" || fail "A right click on Home does nothing"

# The video player is the part made of machine code: it must load and draw moving pictures.
open -a android.intent.action.VIEW -t video/mp4 -d file:///sdcard/Download/clip.mp4 -n $P/.PlayerActivity
sleep 8; shot video-1; sleep 3; shot video-2; crashes video
cmp -s out/video-1.png out/video-2.png && fail "The video picture does not move"
adb logcat -d > out/logcat.txt
grep -E "UnsatisfiedLinkError|dlopen failed" out/logcat.txt | grep -i "vlc\|voyager" && fail "The video library does not load"
[ $FAILED = 0 ] && echo "Everything opened."
exit $FAILED
