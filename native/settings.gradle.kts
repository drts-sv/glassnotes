// Нативный путь GlasNote, этап 2: экран записи на Compose.
// Отдельный проект рядом с текущей сборкой на WebView: пакет com.glassnotes.dev,
// ставится на телефон ВМЕСТЕ с боевым GlasNote (com.glassnotes.app) и его не трогает.
// На этапе 5 пакет станет com.glassnotes.app, а оболочка WebView уйдёт.
pluginManagement {
    repositories {
        // dl.google.com из этой сети недоступен, а кэш Gradle вычистили — без зеркала
        // сборка падает «Plugin com.android.application not found». Зеркало первое, origin — запас.
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
    }
}

rootProject.name = "GlasNoteNative"
include(":app")
