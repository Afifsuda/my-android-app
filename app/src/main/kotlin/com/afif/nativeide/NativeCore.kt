package com.afif.nativeide

object NativeCore {
    init {
        System.loadLibrary("cloudide_core")
    }

    external fun nativeInit(): String
    external fun nativeValidatePackage(pkg: String): Boolean
    external fun nativeCountLines(text: String): Int
    external fun nativeSearchAll(text: String, query: String): String
    external fun nativeHighlight(text: String, ext: String): String
    external fun nativeGetFileList(): String
    external fun nativeReadFile(path: String): String
    external fun nativeWriteFile(path: String, content: String): Boolean
    external fun nativeCreateFile(path: String): Boolean
    external fun nativeDeleteFile(path: String): Boolean
    external fun nativeClearFiles(): Boolean
    external fun nativeSetServerRoot(path: String): Boolean
    external fun nativeStartServer(port: Int): Boolean
    external fun nativeTriggerReload(): Boolean
    external fun nativeStopServer(): Boolean
    external fun nativeUndo(path: String): String
    external fun nativeRedo(path: String): String
    external fun nativeCanUndo(path: String): Boolean
    external fun nativeCanRedo(path: String): Boolean
}
