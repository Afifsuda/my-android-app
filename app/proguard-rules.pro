# Pertahankan method JNI agar tidak dihapus/diacak oleh R8 saat release build
-keepclasseswithmembernames class * {
    native <methods>;
}
-keep class com.example.rustapp.MainActivity { *; }
