# Video ad pods

An ad pod is an ad break of several videos in a row, like a TV commercial break: one request, one load, one show,
2–6 videos. Each video is sold separately, has its own impression and its own price; the user sees
"Ad 1 of 3", "Ad 2 of 3"...

```kotlin
val adBreak = VideoAd(context, "mid_roll")              // or rewarded = true
adBreak.pod = VideoPod(maxAds = 3, maxDurationSec = 60)
adBreak.listener = object : VideoAdListener {
    override fun onLoaded(ad: VideoAd) { /* ad.adCount videos are ready */ }
    override fun onPodAdStarted(ad: VideoAd, index: Int, count: Int) {}   // index from 0
    override fun onImpression(ad: VideoAd) {}            // once per video
    override fun onRewarded(ad: VideoAd) { giveReward() } // rewarded: after the last video
    override fun onDismissed(ad: VideoAd) {}
}
adBreak.load()
if (adBreak.isReady) adBreak.show(activity)
```

```java
VideoAd adBreak = new VideoAd(activity, "mid_roll");
adBreak.setPod(new VideoPod(3, 60));
```

`VideoPod(maxAds, maxDurationSec)`: 2–6 ads, 10–180 seconds; values outside are brought into range.

## What the user sees

| | Skippable pod | Rewarded pod |
|---|---|---|
| Counter | "Ad 2 of 3" next to the "Ad" label | same |
| Skip / close | after the skip offset (≤ 5 s) the button moves on to the next video; on the last one it closes | ✕ always there; closing asks first and gives no reward |
| Countdown | "Skip in N" for this video | seconds left in the whole break |
| A video that cannot play | left out, the break goes on | left out, the reward still comes after the last playable video |
| "Why this ad?" | about the video now playing; a reported video is skipped | same |

The next video is prepared while the current one plays, so there is no pause between them.

## How the SSP fills it

The SDK sends `placement.pod = { maxAds, maxDurationSec }`. The SSP asks every partner in its own OpenRTB version:

| Partner's version | Request |
|---|---|
| 2.6 | one imp with a dynamic pod: `video.podid`, `maxseq`, `poddur`, `slotinpod`; the partner may return several bids, with `dur` and `slotinpod` |
| 2.3, 2.4, 2.5 | one imp per slot (ids `1`...`N`), each with `maxduration` = its share of the pod |
| 3.0 | one item per slot |

Then it builds the break from all bids of all partners:

- highest price first, at most `maxAds` videos within `maxDurationSec` (the bid's `dur`, else the VAST `Duration`);
- never two videos of the same advertiser (`adomain`) or the same creative: competitive separation;
- a bid that asks for the first slot (`slotinpod = 1`) plays first, `-1` plays last;
- first-price apps pay each bid; second-price apps pay, per slot, the next lower bid not in the break + $0.01,
  never under the floor;
- bids that did not make it get the loss notice.

The answer keeps the first video at the top level and lists the whole break under `pod`, so SDKs that know nothing
about pods (older Android versions, iOS 1.2) still play the first video.
