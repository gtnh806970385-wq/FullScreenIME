plugins {
    id("java-library")
}

tasks.named<JavaCompile>("compileJava") {
    options.release.set(8)
}

