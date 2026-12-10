# 保留 WebView JavascriptInterface 方法，防止 R8 混淆或裁剪
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
