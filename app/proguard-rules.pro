-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Gomobile callbacks use these exported interface methods at runtime.
-keep class libtailscale.** { *; }
-keep class com.cctv.rumah.CctvApplication { *; }
-keep class com.cctv.rumah.TailscaleVpnService { *; }