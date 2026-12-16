# The JavaScript bridge of ad creatives (MRAID) is called by name from WebView.
-keepclassmembers class com.decenterads.sdk.AdWebView$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
