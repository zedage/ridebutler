import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { kotlin("jvm"); application }

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation(project(":core"))
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
tasks.test { useJUnitPlatform() }
application { mainClass = "io.github.zedage.routecompanion.cli.MainKt"; applicationName = "routecompanion" }
