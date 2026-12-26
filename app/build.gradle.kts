// Импорт целевой версии байт-кода JVM для компилятора Kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Подключаемые Gradle-плагины модуля приложения
plugins {
    id("com.android.application") // Основной плагин Android-приложения (AGP 9.0+ включает встроенную поддержку Kotlin)
}

// Основные настройки сборки Android
android {
    namespace = "com.devalexbyte.rawloom" // Пространство имён для генерируемого класса R и BuildConfig
    compileSdk = 36                       // Версия Android SDK для компиляции (Android 16)

    // Параметры по умолчанию для всех вариантов сборки
    defaultConfig {
        applicationId = "com.devalexbyte.rawloom" // Уникальный идентификатор приложения в Google Play и на устройстве
        minSdk = 29                               // Минимальная поддерживаемая версия Android (Android 10)
        targetSdk = 36                            // Целевая версия Android, под поведение которой адаптировано приложение (Android 16)
        versionCode = 1                           // Внутренний целочисленный номер версии (увеличивается на +1 при каждой загрузке в Play Console)
        versionName = "1.0.1"                     // Отображаемая пользователю версия (видна на экране «О приложении» и в Google Play)

        // Раннер для запуска инструментальных (UI) тестов на устройстве/эмуляторе
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Архитектуры процессоров, под которые собирается нативная библиотека LibRaw (JNI)
        ndk {
            abiFilters += listOf(
                "arm64-v8a",   // Современные 64-битные ARM-смартфоны (основная архитектура)
                "armeabi-v7a", // 32-битные ARM-устройства
                "x86_64"       // 64-битные эмуляторы Android Studio на ПК
            )
        }

        // Флаги компилятора C++20 и параметры CMake для нативного модуля rawloom_native
        externalNativeBuild {
            cmake {
                cppFlags += listOf(
                    "-std=c++20",   // Стандарт языка C++20 для JNI-моста и нативной обработки
                    "-O3",          // Максимальная оптимизация скорости декодирования RAW
                    "-fexceptions"  // Поддержка C++ исключений (требуется для LibRaw)
                )
                arguments += listOf("-DANDROID_STL=c++_shared") // Динамическая стандартная библиотека C++ (libc++_shared.so)
            }
        }
    }

    // Включаемые функции генерации кода AGP
    buildFeatures {
        viewBinding = true // Генерация ViewBinding-классов для всех XML-разметок (res/layout)
        buildConfig = true // Генерация класса BuildConfig (используется для флага ADS_ENABLED и версии)
    }

    // Типы сборки (релизная и отладочная)
    buildTypes {
        release {
            isMinifyEnabled = true     // Включает R8: удаление неиспользуемого кода и обфускацию
            isShrinkResources = true   // Удаляет неиспользуемые ресурсы (картинки, разметки, строки) для уменьшения размера APK/AAB
            // Временно скрываем рекламу в релизе до привязки боевых ID AdMob
            buildConfigField("boolean", "ADS_ENABLED", "false")
            // Правила R8/ProGuard: стандартные правила Android + пользовательские (включая -keep для JNI)
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false    // Отключает обфускацию в отладке для быстрой сборки и читаемых стектрейсов
            // Включаем тестовый показ рекламы AdMob в debug-сборке
            buildConfigField("boolean", "ADS_ENABLED", "true")
        }
    }

    // Привязка скрипта CMake для сборки нативной библиотеки librawloom_native.so
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt") // Путь к главному CMakeLists.txt
            version = "3.22.1"                         // Версия CMake из Android SDK
        }
    }

    // Версия Java для компиляции исходников и генерации байт-кода
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_23 // Синтаксис Java 23 в исходном коде
        targetCompatibility = JavaVersion.VERSION_23 // Совместимость выходного Java-байт-кода с JVM 23
    }

    // Настройки упаковки итогового APK/AAB
    packaging {
        resources {
            // Исключаем дублирующиеся файлы лицензий из META-INF сторонних библиотек
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Имя итогового файла сборки (AGP сам добавит -release/-debug и расширение .apk/.aab)
base {
    archivesName.set("rawloom-${android.defaultConfig.versionName}")
}

// Настройки компилятора Kotlin
kotlin {
    compilerOptions {
        // Целевая версия JVM-байт-кода для Kotlin (совпадает с compileOptions)
        jvmTarget.set(JvmTarget.JVM_23)
    }
}

// Внешние зависимости модуля приложения
dependencies {
    val lifecycleVersion = "2.11.1"

    // AndroidX Core и компоненты интерфейса (выровнены под Android 16 / API 36)
    implementation("androidx.core:core-ktx:1.18.0")                         // Kotlin-расширения для базовых API Android и WindowInsets
    implementation("androidx.appcompat:appcompat:1.8.0")                    // Поддержка AppCompatActivity, Toolbar и совместимых тем
    implementation("com.google.android.material:material:1.14.0")           // Компоненты Material 3 (Slider, MaterialCardView, MaterialSwitch, диалоги)
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")      // Гибкая вёрстка экранов через ConstraintLayout
    implementation("androidx.activity:activity-ktx:1.13.1")                 // enableEdgeToEdge, Activity Result API (SAF выбор фото/LUT) и делегат viewModels()
    implementation("androidx.exifinterface:exifinterface:1.4.2")            // Чтение EXIF-метаданных камеры (модель, ISO, выдержка, диафрагма, ориентация)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0") // Корутины Android (Dispatchers.Main/IO/Default для фонового декодирования и экспорта)

    // Жизненный цикл и корутины
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:$lifecycleVersion")       // lifecycleScope и DefaultLifecycleObserver (жизненный цикл UI и баннера AdMob)
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:$lifecycleVersion")     // ViewModel и viewModelScope для хранения состояния проявки и Undo/Redo
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")          // Асинхронные операции и работа с потоками (Dispatchers.IO/Main)

    // Монетизация Google AdMob
    implementation("com.google.android.gms:play-services-ads:24.3.0")       // Адаптивный нижний баннер и межстраничная реклама Interstitial

    // Тестирование
    testImplementation("junit:junit:4.13.2")                                // Локальные unit-тесты на JVM
    androidTestImplementation("androidx.test.ext:junit:1.2.1")              // JUnit-расширения для инструментальных Android-тестов
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1") // Инструментальные UI-тесты Espresso
}
