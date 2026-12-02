plugins {
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    compileOnly("androidx.annotation:annotation-jvm:1.9.1")
    compileOnly("com.google.errorprone:error_prone_annotations:2.36.0")
}
