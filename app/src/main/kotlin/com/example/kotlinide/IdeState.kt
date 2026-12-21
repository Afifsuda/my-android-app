package com.example.kotlinide

import java.util.concurrent.ConcurrentHashMap

data class IdeTab(val path: String, val name: String)

class IdeState {
    val files = ConcurrentHashMap<String, String>()
    val tabs = mutableListOf<IdeTab>()
    @Volatile var activeTabIndex = 0
    @Volatile var explorerOpen = false
    @Volatile var explorerAnim = 0f
    @Volatile var isDark = false
    @Volatile var editorScrollY = 0f
    @Volatile var treeScrollY = 0f

    init {
        files["MainActivity.kt"] = """package com.example.kotlinide

fun main() {
    println("Hello from KotlinIDE OpenGL ES 3.0!")
    // Tap editor to open keyboard, tap '=' for Explorer
}
"""
        files["shaders/sdf.frag"] = """#version 300 es
precision highp float;
// SDF Rounded Box Ubershader
float sdRoundedBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
"""
        files["README.md"] = "# KotlinIDE\nNative Android IDE rendered with OpenGL ES 3.0 SDF Ubershader.\n"
        tabs.add(IdeTab("MainActivity.kt", "MainActivity.kt"))
        tabs.add(IdeTab("shaders/sdf.frag", "sdf.frag"))
    }

    fun activePath(): String = tabs.getOrNull(activeTabIndex)?.path ?: "MainActivity.kt"
    fun activeContent(): String = files[activePath()] ?: ""

    fun updateActiveContent(text: String) {
        files[activePath()] = text
    }

    fun openFile(path: String) {
        val existing = tabs.indexOfFirst { it.path == path }
        if (existing >= 0) {
            activeTabIndex = existing
        } else {
            tabs.add(IdeTab(path, path.substringAfterLast('/')))
            activeTabIndex = tabs.lastIndex
        }
        editorScrollY = 0f
    }
}
