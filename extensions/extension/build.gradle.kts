extension {
    name = "extensions/watchlater.mpe"
}

android {
    namespace = "app.watchlater.morphe.extension"

    defaultConfig {
        minSdk = 26
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    compileOnly(project(":morphe-stubs"))
    compileOnly(libs.annotation)
    testImplementation(project(":morphe-stubs"))
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
