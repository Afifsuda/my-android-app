# Pertahankan method JNI Rust agar tidak dihapus/diacak oleh R8
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.afif.nativeshader.NativeCore { *; }
-keep class com.afif.nativeshader.MainActivity { *; }

# Bridge & external SDKs
-keepattributes *Annotation*
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
