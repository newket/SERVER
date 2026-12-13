dependencies {
    implementation(project(":newket-application"))
    implementation(project(":newket-client"))
    implementation(project(":newket-core"))
    implementation(project(":newket-domain"))
    implementation(project(":newket-infra"))
    implementation(project(":newket-scheduler"))

    //mongo
    implementation("org.springframework.boot:spring-boot-starter-data-mongodb")

    // webclient
    implementation("org.springframework.boot:spring-boot-starter-webflux")

    // coroutine
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")

    // prometheus
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")

}
tasks {
    bootJar {
        isEnabled = true
    }
    jar {
        isEnabled = true
    }
}