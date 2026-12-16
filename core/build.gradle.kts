plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    // 测试用的文字直接取自应用的字符串资源
    inputs.dir("../androidApp/src/main/res").withPathSensitivity(PathSensitivity.RELATIVE)
}
