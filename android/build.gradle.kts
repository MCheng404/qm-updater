// AGP 9.x 自带内建 Kotlin 支持（AGP 9.5.3 内建 KGP 2.5.x）。
// Miuix 0.9.5-rc06 / Compose Multiplatform 1.13.0 依赖 Kotlin 2.5.0，因此在此显式对齐 KGP 版本。
// 注意：只能向上覆盖；若需低于 AGP 内建版本，须先在 gradle.properties 加 android.builtInKotlin=false。
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
        classpath("org.jetbrains.kotlin:kotlin-serialization:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
    // Compose 编译器插件版本必须与 Kotlin 版本严格一致
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
