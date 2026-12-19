// Template Project: MyAndroidApp (Kotlin)
window.PROJECT_TEMPLATES = window.PROJECT_TEMPLATES || {};
window.PROJECT_TEMPLATES.kotlin = {
  "id": "kotlin",
  "label": "MyAndroidApp",
  "badge": "Kotlin",
  "branch": "main",
  "storageKey": "ide_project_state_kotlin_v3",
  "defaultPath": "app/src/main/kotlin/com/example/app/MainActivity.kt",
  "files": {
    ".github/workflows/build-apk.yml": "name: Build Android APK\n\non:\n  workflow_dispatch:\n\npermissions:\n  contents: write\n\njobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - name: Checkout code\n        uses: actions/checkout@v4\n\n      - name: Set up JDK 17\n        uses: actions/setup-java@v4\n        with:\n          java-version: '17'\n          distribution: 'temurin'\n\n      - name: Set up Gradle\n        uses: gradle/actions/setup-gradle@v4\n        with:\n          gradle-version: '9.5.0'\n          cache-read-only: false\n\n      - name: Restore Debug Keystore\n        env:\n          KEYSTORE_B64: ${{ secrets.DEBUG_KEYSTORE_BASE64 }}\n        run: |\n          mkdir -p ~/.android\n          if [ -z \"$KEYSTORE_B64\" ]; then\n            echo \"::error::Secret DEBUG_KEYSTORE_BASE64 belum diisi! Tambahkan secret tersebut di Settings > Secrets and variables > Actions agar APK selalu memakai kunci permanen dan bisa di-update tanpa uninstall.\"\n            exit 1\n          fi\n          echo \"$KEYSTORE_B64\" | base64 --decode > ~/.android/debug.keystore\n\n      - name: Build Release APK (arm64)\n        run: gradle assembleRelease --build-cache --no-daemon\n\n      - name: Upload APK to GitHub Release\n        uses: softprops/action-gh-release@v2\n        with:\n          tag_name: build-${{ github.run_number }}\n          name: Release APK #${{ github.run_number }}\n          make_latest: true\n          files: app/build/outputs/apk/release/app-release.apk\n          generate_release_notes: true\n",
    "app/src/main/kotlin/com/example/app/MainActivity.kt": "package com.example.app\n\nimport android.os.Bundle\nimport androidx.activity.ComponentActivity\nimport androidx.activity.compose.setContent\nimport androidx.compose.foundation.layout.fillMaxSize\nimport androidx.compose.material3.MaterialTheme\nimport androidx.compose.material3.Surface\nimport androidx.compose.material3.Text\nimport androidx.compose.runtime.Composable\nimport androidx.compose.ui.Modifier\nimport com.example.app.ui.theme.MyAndroidAppTheme\n\nclass MainActivity : ComponentActivity() {\n    override fun onCreate(savedInstanceState: Bundle?) {\n        super.onCreate(savedInstanceState)\n        setContent {\n            MyAndroidAppTheme {\n                Surface(\n                    modifier = Modifier.fillMaxSize(),\n                    color = MaterialTheme.colorScheme.background\n                ) {\n                    Greeting(\"Android\")\n                }\n            }\n        }\n    }\n}\n\n@Composable\nfun Greeting(name: String) {\n    Text(text = \"Halo, $name!\")\n}\n",
    "app/src/main/kotlin/com/example/app/ui/theme/Theme.kt": "package com.example.app.ui.theme\n\nimport androidx.compose.material3.MaterialTheme\nimport androidx.compose.material3.lightColorScheme\nimport androidx.compose.runtime.Composable\n\nprivate val LightColors = lightColorScheme(\n    primary = BluePrimary,\n    secondary = SlateSecondary\n)\n\n@Composable\nfun MyAndroidAppTheme(content: @Composable () -> Unit) {\n    MaterialTheme(\n        colorScheme = LightColors,\n        content = content\n    )\n}\n",
    "app/src/main/kotlin/com/example/app/ui/theme/Color.kt": "package com.example.app.ui.theme\n\nimport androidx.compose.ui.graphics.Color\n\nval BluePrimary = Color(0xFF2563EB)\nval SlateSecondary = Color(0xFF475569)\n",
    "app/src/main/res/values/strings.xml": "<resources>\n    <string name=\"app_name\">MyAndroidApp</string>\n</resources>\n",
    "app/src/main/res/values/themes.xml": "<resources>\n    <style name=\"Theme.MyAndroidApp\" parent=\"android:Theme.Material.Light.NoActionBar\" />\n</resources>\n",
    "app/src/main/AndroidManifest.xml": "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n\n    <application\n        android:allowBackup=\"true\"\n        android:label=\"@string/app_name\"\n        android:theme=\"@style/Theme.MyAndroidApp\">\n        <activity\n            android:name=\".MainActivity\"\n            android:exported=\"true\">\n            <intent-filter>\n                <action android:name=\"android.intent.action.MAIN\" />\n                <category android:name=\"android.intent.category.LAUNCHER\" />\n            </intent-filter>\n        </activity>\n    </application>\n</manifest>\n",
    "app/build.gradle.kts": "import org.jetbrains.kotlin.gradle.dsl.JvmTarget\n\nplugins {\n    id(\"com.android.application\")\n    id(\"org.jetbrains.kotlin.android\")\n    id(\"org.jetbrains.kotlin.plugin.compose\")\n}\n\nandroid {\n    namespace = \"com.example.app\"\n    compileSdk = 37\n\n    defaultConfig {\n        applicationId = \"com.example.app\"\n        minSdk = 30\n        targetSdk = 37\n        versionCode = System.getenv(\"GITHUB_RUN_NUMBER\")?.toIntOrNull() ?: 1\n        versionName = \"1.0.${System.getenv(\"GITHUB_RUN_NUMBER\") ?: \"0\"}\"\n        ndk {\n            abiFilters += listOf(\"arm64-v8a\")\n        }\n    }\n\n    buildTypes {\n        release {\n            isMinifyEnabled = true\n            isShrinkResources = true\n            proguardFiles(\n                getDefaultProguardFile(\"proguard-android-optimize.txt\"),\n                \"proguard-rules.pro\"\n            )\n            signingConfig = signingConfigs.getByName(\"debug\")\n        }\n    }\n\n    compileOptions {\n        sourceCompatibility = JavaVersion.VERSION_17\n        targetCompatibility = JavaVersion.VERSION_17\n    }\n\n    buildFeatures {\n        compose = true\n    }\n}\n\nkotlin {\n    compilerOptions {\n        jvmTarget.set(JvmTarget.JVM_17)\n    }\n}\n\ndependencies {\n    val composeBom = platform(\"androidx.compose:compose-bom:2026.08.00\")\n    implementation(composeBom)\n    implementation(\"androidx.core:core-ktx:1.15.0\")\n    implementation(\"androidx.activity:activity-compose:1.9.3\")\n    implementation(\"androidx.compose.ui:ui\")\n    implementation(\"androidx.compose.material3:material3\")\n}\n",
    "app/proguard-rules.pro": "# Aturan ProGuard / R8 dasar untuk Release Build\n-keepattributes SourceFile,LineNumberTable\n-renamesourcefileattribute SourceFile\n",
    "gradle/libs.versions.toml": "[versions]\nkotlin = \"2.0.21\"\nagp = \"8.7.2\"\ncomposeBom = \"2024.10.01\"\n\n[libraries]\nandroidx-compose-bom = { group = \"androidx.compose\", name = \"compose-bom\", version.ref = \"composeBom\" }\n",
    "build.gradle.kts": "plugins {\n    id(\"com.android.application\") version \"9.3.1\" apply false\n    id(\"org.jetbrains.kotlin.android\") version \"2.4.21\" apply false\n    id(\"org.jetbrains.kotlin.plugin.compose\") version \"2.4.21\" apply false\n}\n",
    "settings.gradle.kts": "pluginManagement {\n    repositories {\n        google()\n        mavenCentral()\n        gradlePluginPortal()\n    }\n}\n\ndependencyResolutionManagement {\n    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)\n    repositories {\n        google()\n        mavenCentral()\n    }\n}\n\nrootProject.name = \"MyAndroidApp\"\ninclude(\":app\")\n",
    "gradle.properties": "org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8\norg.gradle.caching=true\norg.gradle.parallel=true\nandroid.useAndroidX=true\nandroid.nonTransitiveRClass=true\nandroid.builtInKotlin=false\nandroid.newDsl=false\nkotlin.code.style=official\n"
  },
  "folders": [
    ".github",
    ".github/workflows",
    "app",
    "app/src/main",
    "app/src/main/kotlin/com/example/app",
    "app/src/main/kotlin/com/example/app/ui/theme",
    "app/src/main/res",
    "app/src/main/res/drawable",
    "app/src/main/res/values",
    "gradle"
  ],
  "expandedFolders": [
    ".github",
    ".github/workflows",
    "app",
    "app/src/main",
    "app/src/main/kotlin/com/example/app",
    "app/src/main/kotlin/com/example/app/ui/theme",
    "app/src/main/res",
    "app/src/main/res/values",
    "gradle"
  ]
};
