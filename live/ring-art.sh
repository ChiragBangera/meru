#!/bin/sh
# Packs the pictures RingArt drew into the widget's stored animations. Needs img2webp and cwebp.
set -e
res="$(cd "$(dirname "$0")" && pwd)/src/main/res/drawable-nodpi"
mkdir -p "$res"
img2webp -loop 0 -lossy -q 45 -m 6 -sharp_yuv -d 50 "$1"/rest/*.png -o "$res/ring_rest_loop.webp" &
img2webp -loop 0 -lossy -q 45 -m 6 -sharp_yuv -d 33 "$1"/speaking/*.png -o "$res/ring_speaking_loop.webp" &
img2webp -loop 0 -lossy -q 45 -m 6 -sharp_yuv -d 33 "$1"/done/*.png -o "$res/ring_done_loop.webp" &
cwebp -quiet -q 80 "$1"/rest/00.png -o "$res/ring_rest_still.webp"
cwebp -quiet -q 80 "$1"/speaking/00.png -o "$res/ring_speaking_still.webp"
cwebp -quiet -q 80 "$1"/done/00.png -o "$res/ring_done_still.webp"
cwebp -quiet -q 80 "$1"/off/00.png -o "$res/ring_off_still.webp"
wait
ls -l "$res"
