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

# A mouse with a wheel, plugged in through Android's own hid tool. Buttons, x, y, wheel; then keys from a keyboard.
MOUSE='[5,1,9,2,161,1,9,1,161,0,5,9,25,1,41,3,21,0,37,1,149,3,117,1,129,2,149,1,117,5,129,3,5,1,9,48,9,49,9,56,21,129,37,127,117,8,149,3,129,6,192,192]'
KEYS='[5,1,9,6,161,1,5,7,25,224,41,231,21,0,37,1,117,1,149,8,129,2,149,1,117,8,129,3,149,6,117,8,21,0,37,101,5,7,25,0,41,101,129,0,192]'
reg() { echo "{\"id\":$1,\"command\":\"register\",\"name\":\"$2\",\"vid\":$3,\"pid\":1,\"descriptor\":$4}"; echo "{\"id\":$1,\"command\":\"delay\",\"duration\":3000}"; }
rep() { echo "{\"id\":$1,\"command\":\"report\",\"report\":[$2]}"; echo "{\"id\":$1,\"command\":\"delay\",\"duration\":$3}"; }
# mouse <name>: plays the reports given on standard input, takes the picture while the mouse is still plugged in.
mouse() {
  ( reg 1 "Test mouse" 4660 "$MOUSE"; reg 2 "Test keyboard" 4661 "$KEYS"; cat; sleep 8 ) | adb shell hid - > "out/hid-$1.txt" 2>&1 &
  sleep 14; shot "mouse-$1"; said "mouse-$1"; wait $!; crashes "mouse-$1"
}
open -a android.intent.action.VIEW -t application/pdf -d file:///sdcard/Download/pages.pdf -n $P/.PdfActivity; sleep 5
shot pdf-before; said pdf-before; shows pdf-before 'Page 1 of 5'
{ rep 1 0,1,1,0 300; for i in 1 2; do rep 1 0,0,0,255 600; done; } | mouse pdf-wheel
shows mouse-pdf-wheel 'Page 3 of 5'
{ rep 1 0,1,1,0 300; rep 2 1,0,0,0,0,0,0,0 300; for i in 1 2 3 4 5 6; do rep 1 0,0,0,1 150; done; rep 2 0,0,0,0,0,0,0,0 300; } | mouse pdf-ctrl-wheel
shows mouse-pdf-ctrl-wheel 'Page 3 of 5'
cmp -s out/mouse-pdf-wheel.png out/mouse-pdf-ctrl-wheel.png && fail 'Ctrl and the wheel do not zoom the PDF'
open -a android.intent.action.VIEW -t image/png -d file:///sdcard/Download/photo.png -n $P/.PhotoActivity; sleep 5
shot photo-before
{ rep 1 0,1,1,0 300; for i in 1 2 3 4 5; do rep 1 0,0,0,1 150; done; } | mouse photo-wheel
cmp -s out/photo-before.png out/mouse-photo-wheel.png && fail 'The wheel does not zoom the photo'
open -n $P/.FilesActivity; sleep 5; shot files-before
{ rep 1 0,1,1,0 300; rep 1 2,0,0,0 120; rep 1 0,0,0,0 300; } | mouse files-right-click

# The video player is the part made of machine code: it must load and draw moving pictures.
open -a android.intent.action.VIEW -t video/mp4 -d file:///sdcard/Download/clip.mp4 -n $P/.PlayerActivity
sleep 8; shot video-1; sleep 3; shot video-2; crashes video
cmp -s out/video-1.png out/video-2.png && fail "The video picture does not move"
adb logcat -d > out/logcat.txt
grep -E "UnsatisfiedLinkError|dlopen failed" out/logcat.txt | grep -i "vlc\|voyager" && fail "The video library does not load"
[ $FAILED = 0 ] && echo "Everything opened."
exit $FAILED
