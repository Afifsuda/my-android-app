# ProGuard rules untuk CloudIDE WebView + JavascriptInterface
-keepattributes *Annotation*
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.afif.cloudide.AndroidBridge { *; }
