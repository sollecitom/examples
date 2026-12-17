plugins {
    id("sollecitom.kotlin-test-support-conventions")
}

dependencies {
    testImplementation(libs.swissknife.core.utils)
    testImplementation(libs.swissknife.core.test.utils)
    testImplementation(libs.swissknife.test.utils)
    testImplementation(libs.swissknife.ddd.domain)
    testImplementation(libs.swissknife.correlation.core.domain)
    testImplementation(libs.swissknife.logging.standard.slf4j.configuration)

//    implementation(libs.swissknife.protected.value.factory.aes)
//    implementation(libs.swissknife.cryptography.implementation.bouncy.castle)
//    implementation(libs.pillar.protected.value.domain)

    testImplementation(libs.swissknife.ddd.test.utils)
}