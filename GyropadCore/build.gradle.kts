plugins {
    kotlin("jvm") version "2.0.21"
}
repositories { mavenCentral() }
kotlin { jvmToolchain(17) }
dependencies {
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
dependencies { testImplementation("org.junit.jupiter:junit-jupiter:5.11.3") }
