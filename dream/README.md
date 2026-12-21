# Dream '22

An AI picture app for current Android phones (Android 5.0 and up, built for Android 10+).
You type what you want, and it gives back a picture that looks like AI art from
2022: smeary, dreamy and over-saturated, with melted faces and the odd 3×3 grid.

## How it works

1. **The drawing is done online.** The app sends your prompt to the free
   [Pollinations](https://pollinations.ai) text-to-image service
   (`image.pollinations.ai`) and downloads the picture. That service runs a
   *current* model. No 2022 model runs in this app or on your phone.
2. **The 2022 look is added on the phone.** Each style adds the stock phrases
   people put in prompts back then (for example "trending on artstation, octane render")
   and runs the picture through filters written for this app. The filters are
   melt and warp noise, painterly smearing, low-resolution upscaling, glow, tinting,
   grain and heavy JPEG.

| Style | Looks like |
|---|---|
| Mini grid | A 3×3 grid of small, melted variations on a white sheet |
| Dreamy v3 | Soft, glowing, painterly concept art |
| Diffusion 1.4 | A 512 px picture from an early diffusion model, with smudged details and JPEG noise |
| CLIP dream | Swirly, mirrored, neon-saturated output like the earliest guided-model art |

The style names describe a look. The app does not use those models.

## Limits

* It needs an internet connection.
* Without a key, the free service allows **one picture every 45 seconds** for each network.
  If you hit that limit, the app shows a countdown and tries again by itself.
  If you have a Pollinations API key, you can enter it under **API key** to lift
  the limit. The key is stored only on the phone.

## Privacy

Your prompt is sent to pollinations.ai with `private=true`, which asks the service not to list
the picture in its public feed. Nothing else is sent. The app has no account and no
analytics. Saved pictures go to `Pictures/Dream22`.

## Build

```bash
MIN_SDK=21 TARGET_SDK=29 ./build-app.sh dream Dream22.apk
# -> out/Dream22.apk
```
