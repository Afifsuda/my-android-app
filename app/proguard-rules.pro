# Pertahankan method JNI Rust agar tidak dihapus/diacak oleh R8
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.afif.nativeide.NativeCore { *; }
-keep class com.afif.nativeide.MainActivity { *; }

# Bridge & external SDKs
-keepattributes *Annotation*
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
