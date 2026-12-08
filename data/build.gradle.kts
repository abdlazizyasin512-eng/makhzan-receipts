import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("app.cash.sqldelight")
}

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    sourceSets {
        main { kotlin.srcDir("src/sqldelightAdapter/kotlin") }   // محوّل SqlDelight لواجهة SqlDb
        test { kotlin.srcDir("src/testJdbc/kotlin") }            // مشغّل الاختبار عبر sqlite-jdbc
    }
}
// ملفات الترحيل تُقرأ في الاختبارات من classpath، ولا تُشحن داخل التطبيق
sourceSets.named("test") { resources.srcDir("src/main/sqldelight") }

sqldelight {
    databases {
        create("MakhzanDb") {
            packageName.set("makhzan.db")
            deriveSchemaFromMigrations.set(true)   // المصدر الوحيد للمخطط هو ملفات .sqm
            verifyMigrations.set(true)
        }
    }
}

dependencies {
    implementation(project(":core"))
    api("app.cash.sqldelight:runtime:2.4.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.xerial:sqlite-jdbc:3.50.3.0")
}
