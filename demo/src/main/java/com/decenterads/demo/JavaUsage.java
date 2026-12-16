package com.decenterads.demo;

import android.app.Activity;
import android.app.Application;
import android.util.Log;
import android.view.ViewGroup;

import com.decenterads.sdk.AdError;
import com.decenterads.sdk.AdErrorCode;
import com.decenterads.sdk.BannerListener;
import com.decenterads.sdk.BannerSize;
import com.decenterads.sdk.BannerView;
import com.decenterads.sdk.DecenterAds;
import com.decenterads.sdk.InterstitialAd;
import com.decenterads.sdk.InterstitialListener;
import com.decenterads.sdk.VideoAd;
import com.decenterads.sdk.VideoAdListener;

/** The same API from Java. */
final class JavaUsage {
    private JavaUsage() {}

    static void start(Application app) {
        DecenterAds.setDebugLogging(true);
        DecenterAds.start(app, "my-app", "https://ssp.decenterads.com");
        DecenterAds.runDoctor(app, report -> Log.d("Doctor", report.toString()));
    }

    static BannerView banner(Activity activity, ViewGroup container) {
        BannerView banner = new BannerView(activity, "home_banner", BannerSize.BANNER_320x50);
        banner.setListener(new BannerListener() {
            @Override
            public void onFailed(BannerView b, AdError error) {
                Log.w("Ads", AdErrorCode.describe(error.code) + ": " + error.message);
            }
        });
        container.addView(banner);
        banner.load();
        return banner;
    }

    static InterstitialAd interstitial(Activity activity) {
        InterstitialAd ad = new InterstitialAd(activity, "game_end");
        ad.setListener(new InterstitialListener() {
            @Override
            public void onLoaded(InterstitialAd loaded) {
                if (loaded.isReady()) loaded.show(activity);
            }
        });
        ad.load();
        return ad;
    }

    static VideoAd rewarded(Activity activity, Runnable giveReward) {
        VideoAd video = new VideoAd(activity, "extra_life", true);
        video.setListener(new VideoAdListener() {
            @Override
            public void onRewarded(VideoAd ad) {
                giveReward.run();
            }
        });
        video.load();
        return video;
    }
}
