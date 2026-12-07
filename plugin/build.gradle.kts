@file:Suppress("UnstableApiUsage")

import nl.javadude.gradle.plugins.license.LicenseExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.util.*

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.20"
    // Not for the portal; this supplies the sources and javadoc jars in the CGP publication.
    id("com.gradle.plugin-publish") version "latest.release"
    id("com.github.hierynomus.license") version "0.16.1"
    id("nebula.maven-apache-license")
}

gradlePlugin {
    website.set("https://github.com/openrewrite/rewrite-gradle-plugin")
    vcsUrl.set("https://github.com/openrewrite/rewrite-gradle-plugin.git")

    plugins {
        create("rewrite") {
            id = "org.openrewrite.rewrite"
            displayName = "Rewrite"
            description = "Automatically eliminate technical debt. " +
                    "Apply OpenRewrite recipes to refactor, migrate, and fix source code across Java, Kotlin, Gradle, XML, YAML, properties, and more. " +
                    "Provides rewriteRun (apply recipes), rewriteDryRun (preview changes as a patch file), and rewriteDiscover (list available recipes) tasks. " +
                    "Configure active recipes and styles through the rewrite DSL or a rewrite.yml file."
            implementationClass = "org.openrewrite.gradle.RewritePlugin"
            tags.set(listOf("rewrite", "refactoring", "remediation", "security", "migration", "java", "checkstyle"))
        }
    }
}

repositories {
    val releasing = project.hasProperty("releasing")

    if (!releasing) {
        mavenLocal {
            mavenContent {
                excludeVersionByRegex(".+", ".+", ".+-rc-?[0-9]*")
            }
        }
    }

    // Read under every name rewrite-build-gradle-plugin accepts, by gradle/maven-central-mirror.gradle
    val codegenomeUsername = gradle.extra["cgpUsername"] as String
    val codegenomePassword = gradle.extra["cgpPassword"] as String
    val codegenomeConfigured = codegenomeUsername.isNotEmpty() && codegenomePassword.isNotEmpty()
    if (codegenomeConfigured) {
        // CGP is the only source of org.openrewrite and io.moderne artifacts
        maven {
            name = "codegenome"
            url = uri("https://artifacts.codegenomeproject.org/maven")
            credentials {
                username = codegenomeUsername
                password = codegenomePassword
            }
            mavenContent {
                includeGroupAndSubgroups("org.openrewrite")
                includeGroupAndSubgroups("io.moderne")
                includeVersionByRegex(".*", ".*", ".*-backpatch-.*")
            }
        }
    }

    mavenCentral {
        mavenContent {
            excludeVersionByRegex(".+", ".+", ".+-rc-?[0-9]*")
            if (codegenomeConfigured) {
                excludeGroupAndSubgroups("org.openrewrite")
                excludeGroupAndSubgroups("io.moderne")
            }
        }
    }

    // The plugin portal proxies Maven Central, so it needs the same exclusion to keep these groups on CGP
    gradlePluginPortal {
        if (codegenomeConfigured) {
            (this as MavenArtifactRepository).content {
                excludeGroupAndSubgroups("org.openrewrite")
                excludeGroupAndSubgroups("io.moderne")
            }
        }
    }
    google()
}

publishing {
    repositories {
        // Region-qualified host, else Gradle's S3 transport defaults to us-east-1 (the bucket is us-west-2).
        maven {
            name = "cgp"
            url = uri("s3://codegenome-artifacts.s3.us-west-2.amazonaws.com/maven")
            credentials(AwsCredentials::class) {
                accessKey = System.getenv("AWS_ACCESS_KEY_ID")
                secretKey = System.getenv("AWS_SECRET_ACCESS_KEY")
                sessionToken = System.getenv("AWS_SESSION_TOKEN")
            }
        }
    }
}

val latest = if (project.hasProperty("releasing")) {
    "latest.release"
} else {
    "latest.integration"
}

configurations.all {
    resolutionStrategy {
        cacheChangingModulesFor(0, TimeUnit.SECONDS)
        cacheDynamicVersionsFor(0, TimeUnit.SECONDS)
        if (name.startsWith("test")) {
            eachDependency {
                if (requested.name == "groovy-xml") {
                    useVersion("3.0.9")
                }
            }
        }
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
    options.isFork = true
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
    }
}

val rewriteDependencies = configurations.create("rewriteDependencies")
configurations.named("compileOnly").configure {
    extendsFrom(rewriteDependencies)
}
configurations.named("testRuntimeOnly").configure {
    extendsFrom(rewriteDependencies)
}

dependencies {
    "rewriteDependencies"(platform("org.openrewrite:rewrite-bom:$latest"))
    "rewriteDependencies"("org.openrewrite:rewrite-core")
    "rewriteDependencies"("org.openrewrite:rewrite-docker")
    "rewriteDependencies"("org.openrewrite:rewrite-hcl")
    "rewriteDependencies"("org.openrewrite:rewrite-java")
    "rewriteDependencies"("org.openrewrite:rewrite-java-25")
    "rewriteDependencies"("org.openrewrite:rewrite-java-21")
    "rewriteDependencies"("org.openrewrite:rewrite-java-17")
    "rewriteDependencies"("org.openrewrite:rewrite-java-11")
    "rewriteDependencies"("org.openrewrite:rewrite-java-8")
    "rewriteDependencies"("org.openrewrite:rewrite-json")
    "rewriteDependencies"("org.openrewrite:rewrite-kotlin")
    "rewriteDependencies"("org.openrewrite:rewrite-toml")
    "rewriteDependencies"("org.openrewrite:rewrite-xml")
    "rewriteDependencies"("org.openrewrite:rewrite-yaml")
    "rewriteDependencies"("org.openrewrite:rewrite-properties")
    "rewriteDependencies"("org.openrewrite:rewrite-protobuf")
    "rewriteDependencies"("org.openrewrite:rewrite-groovy")
    "rewriteDependencies"("org.openrewrite:rewrite-gradle")
    "rewriteDependencies"("org.openrewrite:rewrite-polyglot:$latest")
    "rewriteDependencies"("org.openrewrite.gradle.tooling:model")
    "rewriteDependencies"("org.openrewrite:rewrite-maven")
    "rewriteDependencies"("com.fasterxml.jackson.module:jackson-module-kotlin:2.17.2")
    "rewriteDependencies"("io.micrometer:micrometer-core:1.9.+")
    "rewriteDependencies"("org.rocksdb:rocksdbjni:8.8.1")
    implementation(platform("org.openrewrite:rewrite-bom:$latest"))
    compileOnly("com.android.tools.build:gradle:7.0.4")
    compileOnly("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")

    testImplementation(kotlin("stdlib"))
    testImplementation(platform("org.junit:junit-bom:5.+"))
    testImplementation("org.junit.jupiter:junit-jupiter-api")
    testImplementation("org.junit.jupiter:junit-jupiter-params")
    testImplementation("org.openrewrite.tools:jgit:latest.release")
    testImplementation("org.openrewrite:rewrite-test")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.assertj:assertj-core:3.+")
    testImplementation("com.android.tools.build:gradle:7.0.4")

    // On compileOnly and testImplementation rather than implementation, so they stay out of the published metadata
    constraints {
        compileOnly("org.jetbrains.kotlin:kotlin-reflect:2.4.20") {
            because("CVE-2026-53914")
        }
        testImplementation("org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.4.20") {
            because("CVE-2026-53914")
        }
        testImplementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.4.20") {
            because("CVE-2026-53914")
        }
    }

    modules {
        module("com.google.guava:listenablefuture") {
            replacedBy("com.google.guava:guava", "listenablefuture is part of guava")
        }
        module("com.google.collections:google-collections") {
            replacedBy("com.google.guava:guava", "google-collections is part of guava")
        }
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Hand the same credentials to the builds TestKit launches, so they resolve org.openrewrite from
    // where this build did. An argument provider without annotated inputs keeps them out of the task
    // input fingerprint.
    val codegenomeUsername = gradle.extra["cgpUsername"] as String
    val codegenomePassword = gradle.extra["cgpPassword"] as String
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        if (codegenomeUsername.isEmpty() || codegenomePassword.isEmpty()) {
            emptyList()
        } else {
            listOf("-DcodegenomeUsername=$codegenomeUsername", "-DcodegenomePassword=$codegenomePassword")
        }
    })
    // The environment is not a task input, so the mirror's credentials stay out of the fingerprint too
    @Suppress("UNCHECKED_CAST")
    environment(gradle.extra["mavenCentralMirrorEnvironment"] as Map<String, String>)
}

tasks.named<Copy>("processTestResources") {
    from(rootProject.file("gradle/maven-central-mirror.gradle"))
}

val gVP = tasks.register("generateVersionsProperties") {
    val outputFile = file("${project.layout.buildDirectory.get().asFile}/rewrite/versions.properties")
    description = "Creates a versions.properties in $outputFile"
    group = "Build"

    inputs.files(rewriteDependencies)
    inputs.property("releasing", project.hasProperty("releasing"))

    outputs.file(outputFile)

    doLast {
        if (outputFile.exists()) {
            outputFile.delete()
        } else {
            outputFile.parentFile.mkdirs()
        }
        val resolvedModules = rewriteDependencies.resolvedConfiguration.firstLevelModuleDependencies
        val props = Properties()
        for (module in resolvedModules) {
            props["${module.moduleGroup}:${module.moduleName}"] = module.moduleVersion
        }
        outputFile.outputStream().use {
            props.store(it, null)
        }
    }
}

tasks.named<Copy>("processResources") {
    into("rewrite/") {
        from(gVP)
    }
}

tasks.named<Test>("test") {
    systemProperty(
            "org.openrewrite.test.gradleVersion", project.findProperty("testedGradleVersion") ?: gradle.gradleVersion
    )
}

val testJvmTestSuite = testing.suites.named<JvmTestSuite>("test")
val testGradle4 = tasks.register<Test>("testGradle4") {
    systemProperty("org.openrewrite.test.gradleVersion", "4.10")
    systemProperty("jarLocationForTest", tasks.named<Jar>("jar").get().archiveFile.get().asFile.absolutePath)
    testClassesDirs = files(testJvmTestSuite.map { it.sources.output.classesDirs })
    classpath = files(testJvmTestSuite.map { it.sources.runtimeClasspath})
    // Gradle 4 predates support for Java 11
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(8))
    })
}
val testGradle8 = tasks.register<Test>("testGradle8") {
    systemProperty("org.openrewrite.test.gradleVersion", "8.14.3")
    systemProperty("jarLocationForTest", tasks.named<Jar>("jar").get().archiveFile.get().asFile.absolutePath)
    testClassesDirs = files(testJvmTestSuite.map { it.sources.output.classesDirs })
    classpath = files(testJvmTestSuite.map { it.sources.runtimeClasspath})
    // Gradle 8 predates support for Java 25
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
    })
}
val testGradle9 = tasks.register<Test>("testGradle9") {
    systemProperty("org.openrewrite.test.gradleVersion", "9.4.1")
    systemProperty("jarLocationForTest", tasks.named<Jar>("jar").get().archiveFile.get().asFile.absolutePath)
    testClassesDirs = files(testJvmTestSuite.map { it.sources.output.classesDirs })
    classpath = files(testJvmTestSuite.map { it.sources.runtimeClasspath})
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(25))
    })
}
val pluginReference = sourceSets.create("pluginReference")
dependencies {
    "pluginReferenceImplementation"(kotlin("stdlib"))
}

val pluginReferenceFile = rootProject.file("docs/plugin-reference.md")
fun JavaExec.runPluginReference(vararg extraArgs: String) {
    classpath = pluginReference.runtimeClasspath
    mainClass.set("org.openrewrite.gradle.docs.PluginReferenceKt")
    inputs.dir("src/main/java")
    args(listOf(file("src/main/java"), pluginReferenceFile) + extraArgs)
}
tasks.register<JavaExec>("generatePluginReference") {
    group = "documentation"
    description = "Generates docs/plugin-reference.md from the plugin sources."
    runPluginReference()
    outputs.file(pluginReferenceFile)
}
val checkPluginReference = tasks.register<JavaExec>("checkPluginReference") {
    group = "verification"
    description = "Fails when docs/plugin-reference.md is out of date with the plugin sources."
    runPluginReference("--check")
    inputs.file(pluginReferenceFile)
}

tasks.named("check").configure {
    dependsOn(testGradle4, testGradle8, testGradle9, checkPluginReference)
}

tasks.withType<Javadoc>().configureEach {
    title = "OpenRewrite Gradle Plugin API"
    (options as StandardJavadocDocletOptions).apply {
        addStringOption("Xdoclint:none", "-quiet")
        links("https://docs.gradle.org/current/javadoc/")
        links("https://docs.oracle.com/en/java/javase/17/docs/api/")
    }
}

configure<LicenseExtension> {
    ext.set("year", Calendar.getInstance().get(Calendar.YEAR))
    skipExistingHeaders = true
    header = project.rootProject.file("gradle/licenseHeader.txt")
    mapping(mapOf("kt" to "SLASHSTAR_STYLE", "java" to "SLASHSTAR_STYLE"))
    strictCheck = true
    exclude("**/versions.properties")
    exclude("**/*.txt")
}
