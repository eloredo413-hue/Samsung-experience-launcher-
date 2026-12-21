# Stringfall

An original rhythm game that turns your own MP3s into songs to play. Notes slide down a
rosewood neck toward chrome strike pads. Tap each pad as its note reaches it, and hold through
long notes. The look is a glossy rock stage in the style of console music games from around
2012: a lighting truss, amp stacks, silver frets, pick-shaped notes, flames on every hit.

Stringfall is its own game, not a copy of any existing one. It has its own name, art, colours
and Surge mechanic, and it comes with no songs: it plays the MP3s already on the phone.

Runs on Android 4.0 (API 14) and up, phones from 2011 to today.

## Playing

* **Songs**: every MP3 the phone's media library knows about, plus any in `Music`, `Download`
  or `Downloads`. **Open MP3…** picks one file. Your best grade on each difficulty appears
  beside each song.
* **Difficulty**: Easy uses 3 pads, Medium 4 and Hard 5. Harder levels keep more of the song's
  hits and put them closer together.
* **Scoring**: hits are Perfect (within 45 ms), Good (90 ms) or OK (140 ms). Every 10 hits in a
  row raise the multiplier, up to x4. Held notes score for as long as you hold them.
* **Surge**: hits fill the gold tube on the right. When it's full, tap it (or press Space or
  Menu) for 10 seconds of double points.
* **Keys**: 1–5, A S D F G, H J K L ; or the D-pad play the pads.
* **Settings**: note speed, and audio delay. If notes reach the line before you hear them,
  raise the delay. Bluetooth headphones usually need 150–250 ms.

## How the notes are made

There are no hand-made charts. The first time you play a song, Stringfall listens to it.

1. A trimmed MP3 decoder (JLayer, LGPL; see `src/javazoom`) reads each 13 ms slice of the
   song, and Stringfall measures the energy in 8 frequency bands. The decoder skips audio
   synthesis entirely: on a desktop computer a 50-second song takes 0.14 s.
2. Sudden rises in energy are the song's hits. An adaptive threshold keeps the clear ones,
   and the tempo and beat grid come from how those hits repeat.
3. Each hit picks a pad by its pitch (low sounds to the left, bright sounds to the right).
   Sounds that keep ringing become held notes, and big broad hits on Medium and Hard become
   chords.

Play starts as soon as enough of the song has been read, so long songs don't keep you waiting.
The result is cached, so the second play starts at once. **Settings → Forget analysed songs**
clears that cache.

On the desktop, against synthesised test songs with known hits, every note matched a real hit
within 35 ms, with a mean error of 3.5 ms, and the tempo came out exactly right.

## On Android 4.0 in Early Android

[Early Android](../classic/README.md) runs Android 4.0, and Stringfall runs inside it:

1. In Early Android, with 4.0 off, use **Add music (MP3)…** to copy songs onto its SD card.
2. Use **Add app (APK)…** and pick `Stringfall.apk`.
3. Start 4.0. Once the home screen shows, open **Terminal** from the menu and type
   `pm install -r /sdcard/Download/Stringfall.apk`.
4. Stringfall is now in the app drawer.

The emulated 4.0 phone reads songs more slowly than a real one, at about real time, so the
first play of a song waits a little longer before it starts. After that it's cached.

## Speed

Everything is drawn in software, so it runs the same on a 2011 phone and an emulated one.
The static scenery is painted once. Outlined lettering, the score digits, the dial and the
chrome trims are cached as images, so a frame allocates nothing and Android 4.0's garbage
collector rarely pauses play. On the emulated Android 4.0 phone, a frame takes about 9 ms
(it used to take 30), and the game holds 60 frames a second. If a device still takes more
than 24 ms a frame, Stringfall drops the stage light beams and some sparks for the rest of the song.

## Building

```
MIN_SDK=14 TARGET_SDK=28 ./build-app.sh rhythm Stringfall.apk
```

The code avoids anything newer than Android 4.0 (no lambdas, and no newer APIs unless guarded by
`SDK_INT`). It asks for storage permission at run time only on Android 6.0 and up.
