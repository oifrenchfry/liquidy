---
name: live-wallpaper
description: Use when someone wants to imagine, make or polish their own live wallpaper for Liquidy (a looping video or GIF).
---

# Make a live wallpaper for Liquidy

Help the person go from an idea to a file they can set on their phone. Ask, show, adjust. They decide when it is done.

## 1. Picture it together
Ask only what you can't guess:
- What should be on screen, and what moves? One slow movement usually works best.
- Calm or lively? Dark or light?
- Should it loop, or play once when the phone wakes?

Describe the idea back in two or three sentences, or draw a rough still, before making anything.

## 2. What works on a phone
- **Format:** MP4 (H.264, `yuv420p`) or GIF. Liquidy also takes motion photos. Sound is muted.
- **Shape:** portrait, at least 1080 x 2400. The screen is filled and the edges are cropped, so keep the subject off the border.
- **Length:** 6 to 15 seconds, 30 frames a second at most. Short files save battery and storage.
- **Readability:** the clock sits in the top third, the dock at the bottom, icons everywhere else. Keep those areas calm, without fine text or hard contrast.
- **Loop:** the last frame must lead into the first. No jumps, no flashing (never more than three flashes a second).
- GIFs are limited to 256 colours and are cut at 30 seconds, so prefer MP4.

## 3. Only use what is yours to use
Own drawings, own footage, or material whose licence allows it (public domain, CC0, or with credit). No company logos,
film or game characters, or another system's wallpapers. No private people without their consent. Write down where each
part came from.

## 4. Make it
Pick whatever the person can run: a phone video editor, Blender, a canvas animation recorded to video, or a script that
renders frames and hands them to ffmpeg.

Turn any clip of `D` seconds into a seamless loop by fading its end into its start (here `D` = 10, fade = 1):

```sh
ffmpeg -i in.mp4 -filter_complex "[0:v]fps=30,split[a][b];[a]trim=start=1,setpts=PTS-STARTPTS[main];[b]trim=end=1,setpts=PTS-STARTPTS[head];[main][head]xfade=transition=fade:duration=1:offset=8" -an -c:v libx264 -pix_fmt yuv420p -crf 20 loop.mp4
```

`offset` is `D - 2 * fade`.

Frames from a script: `ffmpeg -framerate 30 -i frame%04d.png -an -c:v libx264 -pix_fmt yuv420p wallpaper.mp4`

## 5. Check it
Watch it loop three times. Look at a still with a clock and icons over it. Ask the person what to change.

## 6. Put it on the phone
Copy the file to the phone, then in Liquidy: Settings > Appearance > Video Wallpaper, pick the file, and confirm on
Android's preview. Choose Home and lock screen to see it on both.

## 7. Sharing (not open yet)
There is no community collection yet; the plan is in `docs/WALLPAPER-SHARING.md`. Don't upload anything for the person.
